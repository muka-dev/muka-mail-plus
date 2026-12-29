/*
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package de.mko.mail

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import de.mko.mail.core.AccountFolders
import de.mko.mail.core.MailCache
import de.mko.mail.core.MailCache.Companion.MAX_BODY_CHARS
import de.mko.mail.core.MailCache.Companion.MAX_MESSAGES_PER_MAILBOX
import de.mko.mail.core.MailCache.Companion.MAX_TOTAL_BODY_CHARS
import de.mko.mail.core.Message
import de.mko.mail.core.MessageBody
import de.mko.mail.core.bodyFromCacheJson
import de.mko.mail.core.foldersFromCacheJson
import de.mko.mail.core.messageFromCacheJson
import de.mko.mail.core.toCacheJson

@Entity(tableName = "account")
class AccountRow(@PrimaryKey val position: Int, val json: String)

@Entity(tableName = "sync")
class SyncRow(@PrimaryKey val mailboxId: Int, val syncedAt: Long?)

@Entity(tableName = "message", indices = [Index("mailboxId", "sentAt")])
class MessageRow(@PrimaryKey val id: Int, val mailboxId: Int, val sentAt: Long, val json: String)

@Entity(
    tableName = "body",
    foreignKeys = [
        ForeignKey(MessageRow::class, parentColumns = ["id"], childColumns = ["messageId"], onDelete = ForeignKey.CASCADE),
    ],
)
class BodyRow(@PrimaryKey val messageId: Int, val size: Int, val readOrder: Long, val json: String?)

class BodySize(val messageId: Int, val size: Int)

@Dao
abstract class MailDao {
    @Query("SELECT json FROM account ORDER BY position")
    abstract suspend fun accounts(): List<String>

    @Query("SELECT json FROM message WHERE mailboxId = :mailboxId AND (:before IS NULL OR sentAt < :before) ORDER BY sentAt DESC, id DESC LIMIT :limit")
    abstract suspend fun messages(mailboxId: Int, limit: Int, before: Long?): List<String>

    @Query("SELECT syncedAt FROM sync WHERE mailboxId = :mailboxId")
    abstract suspend fun syncedAt(mailboxId: Int): Long?

    @Query(
        "SELECT id FROM (SELECT id, sentAt FROM message WHERE mailboxId = :mailboxId ORDER BY sentAt DESC, id DESC LIMIT :newest) " +
            "WHERE id NOT IN (SELECT messageId FROM body) ORDER BY sentAt DESC, id DESC",
    )
    abstract suspend fun idsWithoutBody(mailboxId: Int, newest: Int): List<Int>

    @Transaction
    open suspend fun replaceAccounts(rows: List<AccountRow>, mailboxIds: Set<Int>) {
        deleteAccounts()
        saveAccounts(rows)
        for (removed in storedMailboxIds() - mailboxIds) {
            deleteMessagesOf(removed)
            deleteSync(removed)
        }
    }

    @Transaction
    open suspend fun save(messages: List<MessageRow>, removedIds: List<Int> = emptyList(), sync: SyncRow? = null) {
        for (id in removedIds) deleteMessage(id)
        saveMessages(messages)
        for (mailboxId in messages.mapTo(mutableSetOf()) { it.mailboxId }) trim(mailboxId, MAX_MESSAGES_PER_MAILBOX)
        if (sync != null) saveSync(sync)
    }

    @Transaction
    open suspend fun readBody(messageId: Int): String? {
        touchBody(messageId)
        return body(messageId)
    }

    @Transaction
    open suspend fun saveBody(messageId: Int, json: String?) {
        if (!hasMessage(messageId)) return
        saveBody(BodyRow(messageId, json?.length ?: 0, nextReadOrder(), json))
        var total = 0L
        for (body in bodySizes()) {
            total += body.size
            if (total > MAX_TOTAL_BODY_CHARS) emptyBody(body.messageId)
        }
    }

    @Transaction
    open suspend fun clear() {
        deleteAccounts()
        deleteSyncs()
        deleteMessages()
    }

    @Upsert
    protected abstract suspend fun saveAccounts(rows: List<AccountRow>)

    @Upsert
    protected abstract suspend fun saveMessages(rows: List<MessageRow>)

    @Upsert
    protected abstract suspend fun saveSync(row: SyncRow)

    @Upsert
    protected abstract suspend fun saveBody(row: BodyRow)

    @Query("SELECT mailboxId FROM message UNION SELECT mailboxId FROM sync")
    protected abstract suspend fun storedMailboxIds(): List<Int>

    @Query(
        "DELETE FROM message WHERE mailboxId = :mailboxId AND id NOT IN " +
            "(SELECT id FROM message WHERE mailboxId = :mailboxId ORDER BY sentAt DESC, id DESC LIMIT :keep)",
    )
    protected abstract suspend fun trim(mailboxId: Int, keep: Int)

    @Query("SELECT EXISTS (SELECT 1 FROM message WHERE id = :id)")
    protected abstract suspend fun hasMessage(id: Int): Boolean

    @Query("SELECT json FROM body WHERE messageId = :messageId")
    protected abstract suspend fun body(messageId: Int): String?

    @Query("SELECT messageId, size FROM body ORDER BY readOrder DESC")
    protected abstract suspend fun bodySizes(): List<BodySize>

    @Query("SELECT COALESCE(MAX(readOrder), 0) + 1 FROM body")
    protected abstract suspend fun nextReadOrder(): Long

    @Query("UPDATE body SET readOrder = (SELECT MAX(readOrder) + 1 FROM body) WHERE messageId = :messageId")
    protected abstract suspend fun touchBody(messageId: Int)

    @Query("UPDATE body SET json = NULL, size = 0 WHERE messageId = :messageId")
    protected abstract suspend fun emptyBody(messageId: Int)

    @Query("DELETE FROM message WHERE id = :id")
    protected abstract suspend fun deleteMessage(id: Int)

    @Query("DELETE FROM message WHERE mailboxId = :mailboxId")
    protected abstract suspend fun deleteMessagesOf(mailboxId: Int)

    @Query("DELETE FROM sync WHERE mailboxId = :mailboxId")
    protected abstract suspend fun deleteSync(mailboxId: Int)

    @Query("DELETE FROM account")
    protected abstract suspend fun deleteAccounts()

    @Query("DELETE FROM sync")
    protected abstract suspend fun deleteSyncs()

    @Query("DELETE FROM message")
    protected abstract suspend fun deleteMessages()
}

/** Everything in here can be loaded again, so a new [Database.version] simply starts empty. */
@Database(
    entities = [AccountRow::class, SyncRow::class, MessageRow::class, BodyRow::class],
    version = 2,
    exportSchema = false,
)
abstract class MailDatabase : RoomDatabase() {
    abstract fun mail(): MailDao

    companion object {
        @Volatile
        private var instance: MailDatabase? = null

        fun get(context: Context): MailDatabase = instance ?: synchronized(this) {
            instance ?: open(context.applicationContext).also { instance = it }
        }

        private fun open(context: Context) = Room.databaseBuilder(context, MailDatabase::class.java, "mail-cache.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }
}

class RoomMailCache(database: MailDatabase) : MailCache {
    private val dao = database.mail()

    override suspend fun folders() = dao.accounts().map(::foldersFromCacheJson)

    override suspend fun saveFolders(folders: List<AccountFolders>) = dao.replaceAccounts(
        folders.mapIndexed { position, entry -> AccountRow(position, entry.toCacheJson()) },
        folders.flatMapTo(mutableSetOf()) { entry -> entry.mailboxes.map { it.id } },
    )

    override suspend fun messages(mailboxId: Int, limit: Int, before: Long?) =
        dao.messages(mailboxId, limit, before).map(::messageFromCacheJson)

    override suspend fun saveMessages(messages: List<Message>) = dao.save(messages.map(::toRow))

    override suspend fun deleteMessages(ids: List<Int>) = dao.save(emptyList(), removedIds = ids)

    override suspend fun syncedAt(mailboxId: Int) = dao.syncedAt(mailboxId)

    override suspend fun saveSync(mailboxId: Int, saved: List<Message>, removedIds: List<Int>, syncedAt: Long?) =
        dao.save(saved.map(::toRow), removedIds, SyncRow(mailboxId, syncedAt))

    override suspend fun body(messageId: Int) = dao.readBody(messageId)?.let(::bodyFromCacheJson)

    override suspend fun saveBody(messageId: Int, body: MessageBody) {
        dao.saveBody(messageId, body.toCacheJson().takeIf { it.length <= MAX_BODY_CHARS })
    }

    override suspend fun idsWithoutBody(mailboxId: Int, newest: Int) = dao.idsWithoutBody(mailboxId, newest)

    override suspend fun clear() = dao.clear()

    private fun toRow(message: Message) = MessageRow(message.id, message.mailboxId, message.sentAt, message.toCacheJson())
}
