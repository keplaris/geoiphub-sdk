<?php

declare(strict_types=1);

require __DIR__ . '/GeoIPHubVerifier.php';

use GeoIPHub\JwksCache;
use GeoIPHub\Verifier;
use GeoIPHub\VerifyException;

$dir = getenv('GEOIPHUB_VECTORS') ?: __DIR__ . '/../../../protocol/token/vectors';
$load = static fn (string $f): array => json_decode((string) file_get_contents($f), true, 64, JSON_THROW_ON_ERROR);
$failures = 0;
$passed = 0;

$check = static function (string $name, bool $ok, string $detail = '') use (&$failures, &$passed): void {
    $ok ? $passed++ : $failures++;
    echo ($ok ? 'ok   ' : 'FAIL ') . $name . ($detail !== '' ? " ($detail)" : '') . "\n";
};

$seenSet = static function (): callable {
    $seen = [];
    return static function (string $jti) use (&$seen): bool {
        $was = isset($seen[$jti]);
        $seen[$jti] = true;
        return $was;
    };
};

$run = static function (array $v, array $jwks, callable $seen): string {
    $o = $v['verify'];
    $opts = ['jwks' => $jwks, 'appKeys' => $o['appKeys'], 'now' => $o['now'], 'allowTest' => $o['allowTest'] ?? false];
    try {
        if (isset($v['proof'])) {
            Verifier::verifyInline($v['token'], $v['proof'], $opts + ['method' => $v['request']['method'], 'url' => $v['request']['url'], 'seenJti' => $seen]);
        } else {
            Verifier::verifyVerdict($v['token'], $opts + ['action' => $o['action'] ?? null, 'nonce' => $o['nonce'] ?? null]);
        }
        return 'valid';
    } catch (VerifyException $e) {
        return $e->getMessage();
    }
};

$files = glob($dir . '/*.json');
sort($files);
$check('vector directory is not empty', count($files) > 0, $dir);
foreach ($files as $f) {
    $v = $load($f);
    $got = $run($v, $load(dirname($f) . '/' . $v['jwks']), $seenSet());
    $check($v['name'], $got === $v['expect'], "got $got, want {$v['expect']}");
}

$v = $load($dir . '/inline-valid.json');
$jwks = $load($dir . '/' . $v['jwks']);
$seen = $seenSet();
$first = $run($v, $jwks, $seen);
$second = $run($v, $jwks, $seen);
$check('proof replay is refused', $first === 'valid' && $second === 'proof_replay', "$first, $second");

$v = $load($dir . '/verdict-unknown-kid.json');
$clock = 1000.0;
$fetches = 0;
$cache = new JwksCache(Verifier::JWKS_URL, static function () use (&$fetches, $jwks): array {
    $fetches++;
    return $jwks;
}, static function () use (&$clock): float {
    return $clock;
});
$cache->forToken($v['token']);
$clock += 60;
$cache->forToken($v['token']);
$afterMinute = $fetches;
$clock += 300;
$cache->forToken($v['token']);
$check('jwks cache refetches on unknown kid at most every 5 minutes', $afterMinute === 1 && $fetches === 2, "$afterMinute, $fetches");

echo "$passed passed, $failures failed\n";
exit($failures === 0 ? 0 : 1);
