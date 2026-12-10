<?php

// php seed.php <host> <user> <count>  -- fills INBOX/Junk/Trash/Archive via IMAP APPEND
[, $host, $user, $n] = $argv;
$n = (int)$n;
$s = stream_socket_client("tcp://$host:143", $e, $es, 10);
$tag = 0;
$cmd = function (string $c, ?string $lit = null) use ($s, &$tag) {
	$t = 'a' . ++$tag;
	fwrite($s, "$t $c\r\n");
	if ($lit !== null) {
		fgets($s);
		fwrite($s, $lit . "\r\n");
	}
	while (($l = fgets($s)) !== false) {
		if (str_starts_with($l, "$t ")) {
			return $l;
		}
	}
};
fgets($s);
$cmd("LOGIN $user test");
foreach (['Archive', 'Junk', 'Trash', 'Drafts', 'Sent'] as $f) {
	$cmd("CREATE $f");
	$cmd("SUBSCRIBE $f");
}
$targets = ['INBOX' => 70, 'Junk' => 10, 'Trash' => 10, 'Archive' => 10];
for ($i = 0; $i < $n; $i++) {
	$r = $i % 100;
	$f = 'INBOX';
	if ($r >= 90) {
		$f = 'Archive';
	} elseif ($r >= 80) {
		$f = 'Trash';
	} elseif ($r >= 70) {
		$f = 'Junk';
	}
	$ts = time() - $i * 60;
	$m = 'From: Sender ' . ($i % 50) . ' <sender' . ($i % 50) . "@example.org>\r\nTo: $user@example.org\r\nSubject: Testmail $i thread " . intdiv($i, 5)
		. "\r\nDate: " . gmdate('r', $ts) . "\r\nMessage-ID: <seed-$i@example.org>\r\nMIME-Version: 1.0\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n"
		. str_repeat("lorem ipsum $i ", 40) . "\r\n";
	$fl = $i % 3 ? '(\Seen)' : '()';
	$cmd(sprintf('APPEND %s %s "%s" {%d}', $f, $fl, gmdate('d-M-Y H:i:s +0000', $ts), strlen($m)), $m);
}
echo "seeded $n\n";
