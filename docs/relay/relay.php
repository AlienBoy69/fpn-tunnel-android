<?php
// FPN Tunnel — control-plane relay (PHP variant).
//
// Shipped template. Same contract as worker.js in this directory, for
// users who already have HTTPS web hosting (PHP 7.3+ with the curl
// extension). Set $SECRET, upload as relay.php, then put the full
// URL — including ?secret=… — in the app:
// Settings > Relay — only if Mozilla is blocked. Full guide: README.md
// in this folder (راهنمای فارسی: README-fa.md).
//
// The client asks for relay.php?secret=…&url=<target>; the relay sends the
// same method, headers and body to the target and answers with its
// response. Only Mozilla hosts are relayed. VPN traffic never crosses it.
// The secret is mandatory: sign-in material and account tokens cross the
// relay, so a relay without a secret relays nothing.

$SECRET = '';

$ALLOWED_ROOTS = ['mozilla.org', 'mozilla.com', 'firefox.com'];

$DROP = ['host', 'connection', 'content-length', 'keep-alive',
    'proxy-authenticate', 'proxy-authorization', 'te', 'trailer',
    'transfer-encoding', 'upgrade', 'forwarded', 'x-forwarded-for',
    'x-forwarded-proto', 'x-forwarded-host', 'x-forwarded-client-cert',
    'x-real-ip', 'true-client-ip'];

function fail($status, $why) {
    http_response_code($status);
    header('X-Relay-Error: ' . $why);
    header('Content-Type: text/plain');
    echo $why;
    exit;
}

function health() {
    http_response_code(200);
    header('Content-Type: application/json');
    header('Cache-Control: no-store');
    echo json_encode(['relay' => 'fpn-tunnel', 'version' => 1, 'ready' => true]);
    exit;
}

if ($SECRET === '') fail(503, 'no secret is set in the relay');
if (!hash_equals($SECRET, (string)($_GET['secret'] ?? ''))) {
    fail(403, 'wrong secret');
}
if (($_GET['health'] ?? '') === '1') {
    if ($_SERVER['REQUEST_METHOD'] !== 'GET') fail(405, 'health requires GET');
    health();
}
if (!isset($_GET['url'])) health(); // bare authenticated URL = liveness

$target = (string)$_GET['url'];
$parts = parse_url($target);
if ($parts === false || ($parts['scheme'] ?? '') !== 'https'
    || isset($parts['user']) || isset($parts['pass'])
    || isset($parts['fragment'])
    || (isset($parts['port']) && $parts['port'] !== 443)) {
    fail(400, 'url must be an https URL');
}
$host = strtolower($parts['host'] ?? '');
$allowed = false;
foreach ($ALLOWED_ROOTS as $root) {
    if ($host === $root || substr($host, -strlen('.' . $root)) === '.' . $root) {
        $allowed = true;
        break;
    }
}
if (!$allowed) fail(403, 'host not allowed: ' . $host);

$headers = [];
foreach (getallheaders() as $name => $value) {
    $lower = strtolower($name);
    if (in_array($lower, $DROP, true) || strpos($lower, 'cf-') === 0) continue;
    $headers[] = $name . ': ' . $value;
}
$headers[] = 'Host: ' . $host;

$ch = curl_init($target);
$method = $_SERVER['REQUEST_METHOD'];
curl_setopt_array($ch, [
    CURLOPT_CUSTOMREQUEST => $method,
    CURLOPT_HTTPHEADER => $headers,
    CURLOPT_RETURNTRANSFER => false,
    CURLOPT_FOLLOWLOCATION => false, // redirects go back to the client
    CURLOPT_HEADERFUNCTION => function ($ch, $line) {
        $trimmed = trim($line);
        if (stripos($trimmed, 'Set-Cookie:') === 0) {
            // Bind cookies to the relay host (strip the Domain attribute).
            $trimmed = preg_replace('/;\s*domain=[^;]+/i', '', $trimmed);
        }
        if ($trimmed !== '' && stripos($trimmed, 'Content-Length:') !== 0
            && stripos($trimmed, 'Content-Encoding:') !== 0
            && stripos($trimmed, 'Transfer-Encoding:') !== 0) {
            header($trimmed, false);
        }
        return strlen($line);
    },
    CURLOPT_WRITEFUNCTION => function ($ch, $data) {
        echo $data;
        return strlen($data);
    },
]);
// Proof the response crossed this relay; set before the upstream runs so
// it survives header streaming.
header('X-Fpn-Relay: 1');
if ($method !== 'GET' && $method !== 'HEAD') {
    curl_setopt($ch, CURLOPT_POSTFIELDS, file_get_contents('php://input'));
}
if (curl_exec($ch) === false && !headers_sent()) {
    fail(502, 'upstream request failed');
}
curl_close($ch);
