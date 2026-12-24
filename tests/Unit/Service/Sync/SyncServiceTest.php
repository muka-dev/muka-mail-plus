<?php

declare(strict_types=1);

/**
 * SPDX-FileCopyrightText: 2021 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */

namespace OCA\Mail\Tests\Unit\Service\Sync;

use OCA\Mail\Account;
use OCA\Mail\Contracts\IMailboxConnector;
use OCA\Mail\Contracts\IMailSearch;
use OCA\Mail\Contracts\IMessageConnector;
use OCA\Mail\Db\Mailbox;
use OCA\Mail\Db\Message;
use OCA\Mail\Db\MessageMapper;
use OCA\Mail\Db\MessageTagChangeMapper;
use OCA\Mail\Exception\MailboxLockedException;
use OCA\Mail\Exception\MailboxNotCachedException;
use OCA\Mail\IMAP\MailboxStats;
use OCA\Mail\IMAP\MailboxSync;
use OCA\Mail\IMAP\PreviewEnhancer;
use OCA\Mail\IMAP\Sync\Response;
use OCA\Mail\Protocol\ProtocolFactory;
use OCA\Mail\Service\Search\FilterStringParser;
use OCA\Mail\Service\Search\SearchQuery;
use OCA\Mail\Service\Sync\ImapToDbSynchronizer;
use OCA\Mail\Service\Sync\SyncService;
use OCP\AppFramework\Utility\ITimeFactory;
use PHPUnit\Framework\MockObject\MockObject;
use PHPUnit\Framework\TestCase;

final class SyncServiceTest extends TestCase {
	private const NOW = 1_000_000;
	private const MARKER = self::NOW - 60;
	private const KNOWN_MESSAGES = [
		1 => ['updatedAt' => null, 'sentAt' => 100, 'threadRootId' => '<thread-1@example.com>', 'messageId' => null],
		2 => ['updatedAt' => null, 'sentAt' => 200, 'threadRootId' => null, 'messageId' => null],
	];

	private ProtocolFactory&MockObject $protocolFactory;

	private IMailboxConnector&MockObject $mailboxConnector;

	private IMessageConnector&MockObject $messageConnector;

	private ITimeFactory&MockObject $timeFactory;

	private int $now = self::NOW;

	/** @var ImapToDbSynchronizer */
	private $synchronizer;

	/** @var MessageMapper */
	private $messageMapper;

	/** @var MailboxSync */
	private $mailboxSync;

	private IMailSearch&MockObject $mailSearch;

	private MessageTagChangeMapper&MockObject $messageTagChangeMapper;

	private FilterStringParser&MockObject $filterStringParser;

	private PreviewEnhancer&MockObject $previewEnhancer;

	/** @var SyncService */
	private $syncService;

	protected function setUp(): void {
		parent::setUp();

		$this->protocolFactory = $this->createMock(ProtocolFactory::class);
		$this->mailboxConnector = $this->createMock(IMailboxConnector::class);
		$this->messageConnector = $this->createMock(IMessageConnector::class);
		$this->synchronizer = $this->createMock(ImapToDbSynchronizer::class);
		$this->messageMapper = $this->createMock(MessageMapper::class);
		$this->mailboxSync = $this->createMock(MailboxSync::class);
		$this->timeFactory = $this->createMock(ITimeFactory::class);
		$this->timeFactory->method('getTime')->willReturnCallback(fn (): int => $this->now);
		$this->mailSearch = $this->createMock(IMailSearch::class);
		$this->messageTagChangeMapper = $this->createMock(MessageTagChangeMapper::class);
		$this->filterStringParser = $this->createMock(FilterStringParser::class);
		$this->previewEnhancer = $this->createMock(PreviewEnhancer::class);

		$this->protocolFactory->method('mailboxConnector')
			->willReturn($this->mailboxConnector);
		$this->protocolFactory->method('messageConnector')
			->willReturn($this->messageConnector);

		$this->syncService = new SyncService(
			$this->protocolFactory,
			$this->synchronizer,
			$this->filterStringParser,
			$this->messageMapper,
			$this->previewEnhancer,
			$this->createStub(\Psr\Log\LoggerInterface::class),
			$this->mailboxSync,
			$this->timeFactory,
			$this->mailSearch,
			$this->messageTagChangeMapper,
			$this->createStub(\OCA\Mail\Service\GovernanceLabelService::class),
		);
	}

	public function testPartialSyncOfAnUncachedMailboxWithoutKnownIds(): void {
		$account = $this->createStub(Account::class);
		$mailbox = $this->createMock(Mailbox::class);
		$mailbox->expects($this->once())
			->method('isCached')
			->willReturn(false);

		$this->expectException(MailboxNotCachedException::class);
		$this->syncService->syncMailbox(
			$account,
			$mailbox,
			42,
			true,
			null,
			[],
			'DESC'
		);
	}

	public static function lockProvider(): \Iterator {
		yield 'new messages, initial sync' => ['setSyncNewLock', false];
		yield 'changed messages, partial sync' => ['setSyncChangedLock', true];
		yield 'vanished messages, partial sync' => ['setSyncVanishedLock', true];
	}

	/**
	 * @dataProvider lockProvider
	 */
	public function testSyncLockedMailbox(string $setLock, bool $partialOnly): void {
		$account = $this->createStub(Account::class);
		$mailbox = $this->createCachedMailbox();
		$mailbox->$setLock(self::NOW);
		$this->mailboxConnector->expects($this->never())->method('syncOne');
		$this->messageConnector->expects($this->never())->method('syncMailbox');
		$this->expectException(MailboxLockedException::class);

		$this->syncService->syncMailbox($account, $mailbox, 0, $partialOnly, null);
	}

	public function testPartialSyncOfALockedUncachedMailbox(): void {
		$account = $this->createStub(Account::class);
		$mailbox = new Mailbox();
		$mailbox->setSyncNewLock(self::NOW);
		$this->mailboxConnector->expects($this->never())->method('syncOne');
		$this->expectException(MailboxNotCachedException::class);

		$this->syncService->syncMailbox($account, $mailbox, 0, true, null);
	}

	public function testSyncMailboxWithAnExpiredLock(): void {
		$account = $this->createStub(Account::class);
		$mailbox = $this->createCachedMailbox();
		$mailbox->setSyncNewLock(self::NOW - Mailbox::LOCK_TIMEOUT);
		$this->mailboxConnector->expects($this->once())
			->method('syncOne')
			->with($account, $mailbox);
		$this->messageConnector->expects($this->once())
			->method('syncMailbox')
			->with($account, $mailbox, $this->isInstanceOf(\Psr\Log\LoggerInterface::class), 0, null)
			->willReturn(new \OCA\Mail\Protocol\SyncResult());

		$this->syncService->syncMailbox($account, $mailbox, 0, false, null);
	}

	public function testSyncMailboxReturnsFolderStats(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = new Mailbox();
		$mailbox->setMessages(42);
		$mailbox->setUnseen(10);
		$expectedResponse = new Response(
			[],
			[],
			[],
			new MailboxStats(42, 10, null)
		);
		$this->messageMapper
			->method('findUidsForIds')
			->with($mailbox, [])
			->willReturn([]);
		$this->mailboxConnector->expects($this->once())
			->method('syncOne')
			->with($account, $mailbox);
		$this->messageConnector->expects($this->once())
			->method('syncMailbox')
			->with(
				$account,
				$mailbox,
				$this->isInstanceOf(\Psr\Log\LoggerInterface::class),
				0,
				[]
			)
			->willReturn(new \OCA\Mail\Protocol\SyncResult());

		$response = $this->syncService->syncMailbox(
			$account,
			$mailbox,
			0,
			false,
			null,
			[]
		);

		$this->assertEquals($expectedResponse, $response);
	}

	public function testInitialSyncReturnsNoMessages(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = new Mailbox();
		$mailbox->setMessages(33000);
		$mailbox->setUnseen(24000);
		$this->messageConnector->expects($this->once())
			->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		// The client loads the first page itself, so the cache is not read
		$this->mailSearch->expects($this->never())
			->method('findMessages');
		$this->messageMapper->expects($this->never())
			->method('findNewIds');
		$this->messageMapper->expects($this->never())
			->method('findByMailboxAndIds');

		$response = $this->syncService->syncMailbox(
			$account,
			$mailbox,
			0,
			false,
			null,
			[]
		);

		$this->assertEquals(new Response([], [], [], new MailboxStats(33000, 24000, null)), $response);
	}

	public function testInitialSyncRequestForACachedMailboxReadsTheCache(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$cached = [new Message()];
		$this->messageConnector->expects($this->once())
			->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->mailSearch->expects($this->once())
			->method('findMessages')
			->willReturn($cached);

		$response = $this->syncService->syncMailbox(
			$account,
			$mailbox,
			0,
			false,
			null,
			[]
		);

		$this->assertEquals(new Response($cached, [], [], new MailboxStats(20000, 3, null), self::NOW - SyncService::CHANGE_MARGIN), $response);
	}

	public function testPartialSyncChecksCachedDeletedMessagesForFlagChanges(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$this->messageMapper->method('findUidsForIds')
			->with($mailbox, [1])
			->willReturn([10]);
		$this->messageMapper->method('findDeletedUids')
			->with($mailbox)
			->willReturn([30, 10]);
		$this->messageConnector->expects($this->once())
			->method('syncMailbox')
			->with($account, $mailbox, $this->isInstanceOf(\Psr\Log\LoggerInterface::class), 0, [10, 30])
			->willReturn(new \OCA\Mail\Protocol\SyncResult());

		$this->syncService->syncMailbox($account, $mailbox, 0, true, null, [1]);
	}

	/**
	 * @dataProvider threadedProvider
	 */
	public function testPartialSyncReadsTheCache(bool $threaded): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$this->messageConnector->expects($this->once())
			->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')
			->with($mailbox, [1, 2])
			->willReturn(self::KNOWN_MESSAGES);
		$this->messageMapper->expects($this->once())
			->method('findNewIds')
			->with($mailbox, [1 => 100, 2 => 200], null, IMailSearch::ORDER_NEWEST_FIRST, $threaded)
			->willReturn([3]);
		$this->messageMapper->expects($this->once())
			->method('findByMailboxAndIds')
			->with($mailbox, 'user', [3, 1, 2], true)
			->willReturn([]);

		$response = $this->syncService->syncMailbox(
			$account,
			$mailbox,
			0,
			true,
			null,
			[1, 2],
			threaded: $threaded,
		);

		$this->assertEquals(new Response([], [], [], new MailboxStats(20000, 3, null), self::NOW - SyncService::CHANGE_MARGIN, $threaded ? [] : null), $response);
	}

	public function testPartialSyncWithAMarkerOnlyLoadsChangedAndRefreshedMessages(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')
			->with($mailbox, [1, 2, 3, 4, 5])
			->willReturn([
				1 => ['updatedAt' => null, 'sentAt' => 100, 'threadRootId' => null, 'messageId' => null],
				2 => ['updatedAt' => self::MARKER - 1, 'sentAt' => 200, 'threadRootId' => null, 'messageId' => null],
				3 => ['updatedAt' => self::MARKER, 'sentAt' => 300, 'threadRootId' => null, 'messageId' => null],
				4 => ['updatedAt' => null, 'sentAt' => 400, 'threadRootId' => null, 'messageId' => null],
			]);
		$this->messageMapper->method('findNewIds')
			->willReturn([6]);
		$this->messageMapper->expects($this->once())
			->method('findByMailboxAndIds')
			->with($mailbox, 'user', [6, 3, 4])
			->willReturn([]);

		$response = $this->syncService->syncMailbox($account, $mailbox, 0, true, null, [1, 2, 3, 4, 5], changedSince: self::MARKER, refreshIds: [4, 5]);

		$this->assertEquals(new Response([], [], [5], new MailboxStats(20000, 3, null), self::NOW - SyncService::CHANGE_MARGIN), $response);
	}

	public function testPartialSyncWithAMarkerAndAFilterOnlyLoadsMatchingChangedAndRefreshedMessages(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')
			->willReturn([
				1 => ['updatedAt' => self::MARKER + 100, 'sentAt' => 100, 'threadRootId' => null, 'messageId' => null],
				2 => ['updatedAt' => self::MARKER + 100, 'sentAt' => 200, 'threadRootId' => null, 'messageId' => null],
				3 => ['updatedAt' => null, 'sentAt' => 300, 'threadRootId' => null, 'messageId' => null],
				4 => ['updatedAt' => null, 'sentAt' => 400, 'threadRootId' => null, 'messageId' => null],
			]);
		$this->messageMapper->method('findNewIds')->willReturn([]);
		$this->filterStringParser->method('parse')->willReturn(new SearchQuery());
		$this->messageMapper->method('findIdsByQuery')
			->willReturnCallback(static fn (Mailbox $mailbox, SearchQuery $query, string $sortOrder, ?int $limit, ?array $uids, array $ids): array => array_values(array_intersect($ids, [2, 3, 4])));
		$this->messageMapper->expects($this->once())
			->method('findByMailboxAndIds')
			->with($mailbox, 'user', [2, 3])
			->willReturn([]);

		$response = $this->syncService->syncMailbox($account, $mailbox, 0, true, null, [1, 2, 3, 4], IMailSearch::ORDER_NEWEST_FIRST, 'is:unread', false, changedSince: self::MARKER, refreshIds: [1, 3]);

		$this->assertSame([1], $response->jsonSerialize()['vanishedMessages']);
	}

	public function testPartialSyncWithAMarkerLoadsKnownMessagesWhoseTagsChanged(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')
			->willReturn([
				1 => ['updatedAt' => null, 'sentAt' => 100, 'threadRootId' => null, 'messageId' => '<unchanged@example.com>'],
				2 => ['updatedAt' => null, 'sentAt' => 200, 'threadRootId' => null, 'messageId' => '<retagged@example.com>'],
				3 => ['updatedAt' => null, 'sentAt' => 300, 'threadRootId' => null, 'messageId' => null],
			]);
		$this->messageMapper->method('findNewIds')->willReturn([]);
		$this->messageTagChangeMapper->method('findMessageIdsChangedSince')
			->with('user', self::MARKER)
			->willReturn(['<retagged@example.com>', '<elsewhere@example.com>', '<retagged@example.com>']);
		$this->messageMapper->expects($this->once())
			->method('findByMailboxAndIds')
			->with($mailbox, 'user', [2])
			->willReturn([]);

		$this->syncService->syncMailbox($account, $mailbox, 0, true, null, [1, 2, 3], changedSince: self::MARKER);
	}

	public function testPartialSyncIgnoresAMarkerThatTheTagChangeLogNoLongerCoversAfterTheImapSync(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$this->messageConnector->method('syncMailbox')
			->willReturnCallback(function (): \OCA\Mail\Protocol\SyncResult {
				$this->now++;
				return new \OCA\Mail\Protocol\SyncResult();
			});
		$this->messageMapper->method('findSyncStateByIds')
			->willReturn(self::KNOWN_MESSAGES);
		$this->messageMapper->method('findNewIds')->willReturn([]);
		$this->messageTagChangeMapper->expects($this->never())
			->method('findMessageIdsChangedSince');
		$this->messageMapper->expects($this->once())
			->method('findByMailboxAndIds')
			->with($mailbox, 'user', [1, 2])
			->willReturn([]);

		$this->syncService->syncMailbox($account, $mailbox, 0, true, null, [1, 2], changedSince: self::NOW + SyncService::CHANGE_MARGIN - MessageTagChangeMapper::RETENTION);
	}

	public function testPartialSyncReportsAKnownMessageThatReturnsDuringTheSyncAsNewOnly(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')
			->willReturn([1 => self::KNOWN_MESSAGES[1]]);
		$this->messageMapper->method('findNewIds')->willReturn([2]);
		$returned = new Message();
		$returned->setId(2);
		$this->messageMapper->method('findByMailboxAndIds')->willReturn([$returned]);
		$this->previewEnhancer->method('process')->willReturnArgument(2);

		$response = $this->syncService->syncMailbox($account, $mailbox, 0, true, null, [1, 2]);

		$this->assertSame([$returned], $response->getNewMessages());
		$this->assertSame([], $response->jsonSerialize()['vanishedMessages']);
	}

	public static function threadedProvider(): \Iterator {
		yield 'threaded' => [true];
		yield 'not threaded' => [false];
	}

	/**
	 * @dataProvider threadedProvider
	 */
	public function testPartialSyncWithAFilterFollowsTheView(bool $threaded): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')->willReturn(self::KNOWN_MESSAGES);
		$this->messageMapper->method('findNewIds')->willReturn([3]);
		$this->messageMapper->method('findByMailboxAndIds')->willReturn([]);
		$query = new SearchQuery();
		$this->filterStringParser->method('parse')->willReturn($query);
		$this->messageMapper->expects($this->exactly(2))
			->method('findIdsByQuery')
			->with($mailbox, $query, $this->anything(), null, null, $this->anything(), $threaded)
			->willReturn([]);
		$this->messageMapper->expects($threaded ? $this->once() : $this->never())
			->method('findIdsInUnreadThreads')
			->with($mailbox, [])
			->willReturn([]);

		$this->syncService->syncMailbox($account, $mailbox, 0, true, null, [1, 2], IMailSearch::ORDER_NEWEST_FIRST, 'is:unread', $threaded);

		self::assertSame($threaded, $query->getThreaded());
	}

	public function testPartialSyncFlagsThreadsWithUnreadMessages(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = new Mailbox();
		$mailbox->setMessages(3);
		$mailbox->setUnseen(1);
		$mailbox->setSyncNewToken('token');
		$mailbox->setSyncChangedToken('token');
		$mailbox->setSyncVanishedToken('token');
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')->willReturn(self::KNOWN_MESSAGES);
		$this->messageMapper->method('findNewIds')->willReturn([3, 4]);
		$new = new Message();
		$new->setId(3);
		$new->setThreadRootId('<thread-3@example.com>');
		$newInAReadThread = new Message();
		$newInAReadThread->setId(4);
		$newInAReadThread->setThreadRootId('<thread-4@example.com>');
		$changed = new Message();
		$changed->setId(1);
		$this->messageMapper->method('findByMailboxAndIds')
			->willReturn([$new, $newInAReadThread, $changed]);
		$this->messageMapper->expects($this->once())
			->method('findIdsInUnreadThreads')
			->with($mailbox, [1 => '<thread-1@example.com>', 2 => null, 3 => '<thread-3@example.com>', 4 => '<thread-4@example.com>'])
			->willReturn([1, 3]);
		$this->previewEnhancer->method('process')->willReturnArgument(2);

		$response = $this->syncService->syncMailbox($account, $mailbox, 0, true, null, [1, 2], IMailSearch::ORDER_NEWEST_FIRST, null, true);

		$this->assertSame([$new, $newInAReadThread], $response->getNewMessages());
		$this->assertSame([$changed], $response->getChangedMessages());
		$this->assertTrue($new->jsonSerialize()['threadHasUnread']);
		$this->assertFalse($newInAReadThread->jsonSerialize()['threadHasUnread']);
		$this->assertTrue($changed->jsonSerialize()['threadHasUnread']);
		$this->assertSame([1, 3], $response->jsonSerialize()['unreadThreadIds']);
	}

	public function testPartialSyncReportsKnownDeletedMessagesAsVanished(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$kept = $this->createMessage(1, false);
		$deleted = $this->createMessage(2, true);
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')->willReturn(self::KNOWN_MESSAGES);
		$this->messageMapper->method('findNewIds')->willReturn([]);
		$this->messageMapper->method('findByMailboxAndIds')
			->willReturnCallback(static fn (Mailbox $mailbox, string $userId, array $ids) => $ids === [1, 2] ? [$kept, $deleted] : []);

		$response = $this->createSyncService()->syncMailbox($account, $mailbox, 0, true, null, [1, 2]);

		$this->assertSame([$kept], $response->getChangedMessages());
		$this->assertSame([2], $response->getVanishedMessageUids());
	}

	public function testPartialSyncSkipsNewDeletedMessages(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$deleted = $this->createMessage(3, true);
		$kept = $this->createMessage(4, false);
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')->willReturn([1 => self::KNOWN_MESSAGES[1]]);
		$this->messageMapper->method('findNewIds')->willReturn([3, 4]);
		$this->messageMapper->method('findByMailboxAndIds')
			->with($mailbox, 'user', [3, 4, 1], true)
			->willReturn([$deleted, $kept]);
		$previewEnhancer = $this->createMock(PreviewEnhancer::class);
		$previewEnhancer->expects($this->once())
			->method('process')
			->with($account, $mailbox, [$kept])
			->willReturnArgument(2);

		$response = $this->createSyncService($previewEnhancer)->syncMailbox($account, $mailbox, 0, true, null, [1]);

		$this->assertSame([$kept], $response->getNewMessages());
	}

	public function testPartialSyncKeepsDeletedMessagesInTrash(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$mailbox->setSpecialUse('["trash"]');
		$newDeleted = $this->createMessage(3, true);
		$changedDeleted = $this->createMessage(2, true);
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')->willReturn([2 => self::KNOWN_MESSAGES[2]]);
		$this->messageMapper->method('findNewIds')->willReturn([3]);
		$this->messageMapper->method('findByMailboxAndIds')
			->with($mailbox, 'user', [3, 2], true)
			->willReturn([$newDeleted, $changedDeleted]);

		$response = $this->createSyncService()->syncMailbox($account, $mailbox, 0, true, null, [2]);

		$this->assertSame([$newDeleted], $response->getNewMessages());
		$this->assertSame([$changedDeleted], $response->getChangedMessages());
		$this->assertSame([], $response->getVanishedMessageUids());
	}

	public function testPartialSyncWithAFilterSkipsDeletedMessages(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$kept = $this->createMessage(1, false);
		$deleted = $this->createMessage(2, true);
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')->willReturn(self::KNOWN_MESSAGES);
		$this->messageMapper->method('findNewIds')->willReturn([]);
		$this->messageMapper->method('findIdsByQuery')->willReturnArgument(5);
		$this->messageMapper->method('findByMailboxAndIds')
			->willReturnCallback(static fn (Mailbox $mailbox, string $userId, array $ids) => $ids === [1, 2] ? [$kept, $deleted] : []);
		$filterStringParser = $this->createMock(FilterStringParser::class);
		$filterStringParser->method('parse')->willReturn(new SearchQuery());

		$response = $this->createSyncService(null, $filterStringParser)
			->syncMailbox($account, $mailbox, 0, true, null, [1, 2], 'newest', 'is:unread');

		$this->assertSame([$kept], $response->getChangedMessages());
		$this->assertSame([2], $response->getVanishedMessageUids());
	}

	public function testPartialSyncComputesThreadUnreadStateWithoutDeletedMessages(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$newKept = $this->createMessage(4, false);
		$changedKept = $this->createMessage(1, false);
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')->willReturn(self::KNOWN_MESSAGES);
		$this->messageMapper->method('findNewIds')->willReturn([3, 4]);
		$this->messageMapper->method('findByMailboxAndIds')
			->with($mailbox, 'user', [3, 4, 1, 2], true)
			->willReturn([$this->createMessage(3, true), $newKept, $changedKept, $this->createMessage(2, true)]);
		$this->messageMapper->expects($this->once())
			->method('findIdsInUnreadThreads')
			->with($mailbox, [1 => '<thread-1@example.com>', 4 => null])
			->willReturn([]);

		$response = $this->createSyncService()->syncMailbox($account, $mailbox, 0, true, null, [1, 2], 'newest', null, true);

		$this->assertSame([2], $response->getVanishedMessageUids());
	}

	public function testPartialSyncKeepsMessagesWithoutAKnownDeletedFlag(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$unflagged = $this->createMessage(1, null);
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->messageMapper->method('findSyncStateByIds')->willReturn([1 => self::KNOWN_MESSAGES[1]]);
		$this->messageMapper->method('findNewIds')->willReturn([]);
		$this->messageMapper->method('findByMailboxAndIds')->willReturn([$unflagged]);

		$response = $this->createSyncService()->syncMailbox($account, $mailbox, 0, true, null, [1]);

		$this->assertSame([$unflagged], $response->getChangedMessages());
		$this->assertSame([], $response->getVanishedMessageUids());
	}

	public static function firstPageRequests(): \Iterator {
		yield 'empty list, oldest first, filtered, threaded' => [[], IMailSearch::ORDER_OLDEST_FIRST, 'is:unread', true, IMailSearch::VIEW_THREADED];
		yield 'no list, newest first, unfiltered, not threaded' => [null, IMailSearch::ORDER_NEWEST_FIRST, null, false, IMailSearch::VIEW_SINGLETON];
		yield 'only vanished known IDs' => [[1, 2], IMailSearch::ORDER_NEWEST_FIRST, null, true, IMailSearch::VIEW_THREADED];
		yield 'known IDs, refresh after the cache was cleared' => [[1, 2], IMailSearch::ORDER_NEWEST_FIRST, null, true, IMailSearch::VIEW_THREADED, true, null];
		yield 'known IDs, initial sync after the cache was cleared' => [[1, 2], IMailSearch::ORDER_NEWEST_FIRST, null, true, IMailSearch::VIEW_THREADED, false, null];
	}

	/**
	 * @dataProvider firstPageRequests
	 */
	public function testSyncWithoutSurvivingKnownIdsReturnsTheFirstPage(?array $knownIds, string $sortOrder, ?string $filter, bool $threaded, string $view, bool $partialOnly = true, ?string $syncNewToken = 'abc'): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$mailbox->setSyncNewToken($syncNewToken);
		$firstPage = [new Message(), new Message()];
		$this->messageConnector->expects($this->once())
			->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->mailSearch->expects($this->once())
			->method('findMessages')
			->with($account, $mailbox, $sortOrder, $filter, null, SyncService::FIRST_PAGE_SIZE, 'user', $view, true)
			->willReturn($firstPage);
		$this->messageMapper->expects($this->never())
			->method('findNewIds');

		$response = $this->syncService->syncMailbox($account, $mailbox, 0, $partialOnly, null, $knownIds, $sortOrder, $filter, $threaded);

		$this->assertEquals(new Response($firstPage, [], $knownIds ?? [], new MailboxStats(20000, 3, null), self::NOW - SyncService::CHANGE_MARGIN), $response);
	}

	public function testPartialSyncWithKnownIdsVanishingDuringTheSyncReturnsTheFirstPage(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$firstPage = [new Message()];
		$synced = false;
		$this->messageConnector->method('syncMailbox')
			->willReturnCallback(static function () use (&$synced): \OCA\Mail\Protocol\SyncResult {
				$synced = true;
				return new \OCA\Mail\Protocol\SyncResult();
			});
		$this->messageMapper->method('findSyncStateByIds')
			->with($mailbox, [1, 2])
			->willReturnCallback(static function () use (&$synced): array {
				return $synced ? [] : self::KNOWN_MESSAGES;
			});
		$this->mailSearch->expects($this->once())
			->method('findMessages')
			->willReturn($firstPage);
		$this->messageMapper->expects($this->never())
			->method('findNewIds');

		$response = $this->syncService->syncMailbox($account, $mailbox, 0, true, null, [1, 2]);

		$this->assertEquals(new Response($firstPage, [], [1, 2], new MailboxStats(20000, 3, null), self::NOW - SyncService::CHANGE_MARGIN), $response);
	}

	public function testPartialSyncWithoutKnownIdsPropagatesSearchErrors(): void {
		$account = $this->createMock(Account::class);
		$account->method('getUserId')->willReturn('user');
		$mailbox = $this->createCachedMailbox();
		$this->messageConnector->method('syncMailbox')
			->willReturn(new \OCA\Mail\Protocol\SyncResult());
		$this->mailSearch->method('findMessages')
			->willThrowException(MailboxLockedException::from($mailbox));

		$this->expectException(MailboxLockedException::class);

		$this->syncService->syncMailbox($account, $mailbox, 0, true, null, []);
	}

	private function createMessage(int $id, ?bool $deleted): Message {
		$message = new Message();
		$message->setId($id);
		$message->setFlagDeleted($deleted);
		return $message;
	}

	private function createSyncService(?PreviewEnhancer $previewEnhancer = null, ?FilterStringParser $filterStringParser = null): SyncService {
		if ($previewEnhancer === null) {
			$previewEnhancer = $this->createMock(PreviewEnhancer::class);
			$previewEnhancer->method('process')->willReturnArgument(2);
		}

		return new SyncService(
			$this->protocolFactory,
			$this->synchronizer,
			$filterStringParser ?? $this->createStub(FilterStringParser::class),
			$this->messageMapper,
			$previewEnhancer,
			$this->createStub(\Psr\Log\LoggerInterface::class),
			$this->mailboxSync,
			$this->timeFactory,
			$this->mailSearch,
			$this->messageTagChangeMapper,
			$this->createStub(\OCA\Mail\Service\GovernanceLabelService::class),
		);
	}

	private function createCachedMailbox(): Mailbox {
		$mailbox = new Mailbox();
		$mailbox->setMessages(20000);
		$mailbox->setUnseen(3);
		$mailbox->setSyncNewToken('abc');
		$mailbox->setSyncChangedToken('def');
		$mailbox->setSyncVanishedToken('ghi');
		return $mailbox;
	}
}
