<?php

declare(strict_types=1);

namespace GeoIPHub;

final class VerifyException extends \RuntimeException
{
}

final class Verifier
{
    public const ISSUER = 'https://s.geoiphub.com';
    public const JWKS_URL = 'https://s.geoiphub.com/.well-known/jwks.json';
    private const LEEWAY_S = 30;
    private const PROOF_MAX_AGE_S = 60;
    private const MAX_LIFETIME_S = ['gh-verdict+jwt' => 120, 'gh-inline+jwt' => 300];
    private const P256_SPKI_PREFIX = '3059301306072a8648ce3d020106082a8648ce3d030107034200';

    public static function verifyVerdict(string $token, array $o): array
    {
        $r = self::verifySigned($token, 'gh-verdict+jwt', $o);
        $c = $r['claims'];
        if (isset($o['nonce']) && ($c['nonce'] ?? null) !== $o['nonce']) {
            throw new VerifyException('nonce');
        }
        if (!is_string($c['act'] ?? null) || $c['act'] !== ($o['action'] ?? null)) {
            throw new VerifyException('action');
        }
        return $r;
    }

    public static function verifyInline(string $token, string $proof, array $o): array
    {
        $now = $o['now'] ?? time();
        $r = self::verifySigned($token, 'gh-inline+jwt', ['now' => $now] + $o);
        $p = self::decode($proof);
        if ($p === null) {
            throw new VerifyException('proof_malformed');
        }
        [$h, $c, $input, $sig] = $p;
        $jwk = $h['jwk'] ?? null;
        if (($h['typ'] ?? null) !== 'gh-proof+jwt' || ($h['alg'] ?? null) !== 'ES256' || !is_array($jwk)) {
            throw new VerifyException('proof_header');
        }
        $x = self::b64(is_string($jwk['x'] ?? null) ? $jwk['x'] : '');
        $y = self::b64(is_string($jwk['y'] ?? null) ? $jwk['y'] : '');
        if (($jwk['kty'] ?? null) !== 'EC' || ($jwk['crv'] ?? null) !== 'P-256' || $x === null || $y === null || strlen($x) !== 32 || strlen($y) !== 32) {
            throw new VerifyException('proof_header');
        }
        $jkt = $r['claims']['cnf']['jkt'] ?? null;
        if (!is_string($jkt) || !hash_equals(self::thumbprint($jwk), $jkt)) {
            throw new VerifyException('proof_key');
        }
        $pem = "-----BEGIN PUBLIC KEY-----\n" . chunk_split(base64_encode(hex2bin(self::P256_SPKI_PREFIX) . "\x04" . $x . $y), 64, "\n") . "-----END PUBLIC KEY-----\n";
        $key = openssl_pkey_get_public($pem);
        if ($key === false || strlen($sig) !== 64 || openssl_verify($input, self::derSignature($sig), $key, OPENSSL_ALGO_SHA256) !== 1) {
            throw new VerifyException('proof_signature');
        }
        if (($c['ath'] ?? null) !== self::sha256($token)) {
            throw new VerifyException('proof_ath');
        }
        if (($c['htm'] ?? null) !== strtoupper((string) ($o['method'] ?? ''))) {
            throw new VerifyException('proof_htm');
        }
        $htu = self::normaliseHtu((string) ($o['url'] ?? ''));
        if ($htu === null || ($c['htu'] ?? null) !== $htu) {
            throw new VerifyException('proof_htu');
        }
        if (!is_int($c['iat'] ?? null) || abs($now - $c['iat']) > self::PROOF_MAX_AGE_S) {
            throw new VerifyException('proof_age');
        }
        if (isset($o['seenJti'])) {
            $jti = $c['jti'] ?? null;
            if (!is_string($jti) || $jti === '') {
                throw new VerifyException('proof_malformed');
            }
            if (($o['seenJti'])($jti)) {
                throw new VerifyException('proof_replay');
            }
        }
        return $r;
    }

    public static function thumbprint(array $jwk): string
    {
        return self::sha256(sprintf('{"crv":"%s","kty":"%s","x":"%s","y":"%s"}', $jwk['crv'], $jwk['kty'], $jwk['x'], $jwk['y']));
    }

    public static function normaliseHtu(string $url): ?string
    {
        $u = parse_url($url);
        if ($u === false || !isset($u['scheme'], $u['host'])) {
            return null;
        }
        $scheme = strtolower($u['scheme']);
        $host = strtolower($u['host']);
        $port = $u['port'] ?? null;
        if ($port !== null && !(($scheme === 'https' && $port === 443) || ($scheme === 'http' && $port === 80))) {
            $host .= ':' . $port;
        }
        return $scheme . '://' . $host . ($u['path'] ?? '/');
    }

    public static function kidOf(string $token): ?string
    {
        $d = self::decode($token);
        return $d !== null && is_string($d[0]['kid'] ?? null) ? $d[0]['kid'] : null;
    }

    private static function verifySigned(string $token, string $typ, array $o): array
    {
        $d = self::decode($token);
        if ($d === null) {
            throw new VerifyException('malformed');
        }
        [$h, $c, $input, $sig] = $d;
        if (($h['alg'] ?? null) !== 'EdDSA') {
            throw new VerifyException('alg');
        }
        if (($h['typ'] ?? null) !== $typ) {
            throw new VerifyException('typ');
        }
        $key = null;
        foreach ($o['jwks']['keys'] ?? [] as $k) {
            if (($k['kid'] ?? null) === ($h['kid'] ?? false) && ($k['kty'] ?? null) === 'OKP' && ($k['crv'] ?? null) === 'Ed25519') {
                $key = $k;
                break;
            }
        }
        if ($key === null) {
            throw new VerifyException('kid_unknown');
        }
        $pub = self::b64(is_string($key['x'] ?? null) ? $key['x'] : '');
        if ($pub === null || strlen($pub) !== SODIUM_CRYPTO_SIGN_PUBLICKEYBYTES || strlen($sig) !== SODIUM_CRYPTO_SIGN_BYTES || !sodium_crypto_sign_verify_detached($sig, $input, $pub)) {
            throw new VerifyException('signature');
        }
        if (($c['iss'] ?? null) !== self::ISSUER) {
            throw new VerifyException('iss');
        }
        if (!is_string($c['aud'] ?? null) || !in_array($c['aud'], $o['appKeys'] ?? [], true)) {
            throw new VerifyException('aud');
        }
        if (!is_int($c['iat'] ?? null) || !is_int($c['exp'] ?? null)) {
            throw new VerifyException('claims');
        }
        if ($c['exp'] <= $c['iat'] || $c['exp'] - $c['iat'] > self::MAX_LIFETIME_S[$typ]) {
            throw new VerifyException('lifetime');
        }
        $now = $o['now'] ?? time();
        if ($now > $c['exp'] + self::LEEWAY_S) {
            throw new VerifyException('expired');
        }
        if ($now < $c['iat'] - self::LEEWAY_S) {
            throw new VerifyException('not_yet_valid');
        }
        $env = $c['env'] ?? null;
        if ($env !== 'live' && !(($o['allowTest'] ?? false) && $env === 'test')) {
            throw new VerifyException('test_env');
        }
        return ['claims' => $c, 'kid' => $h['kid'], 'allow' => ($c['a'] ?? null) === 'allow'];
    }

    private static function decode(string $token): ?array
    {
        if (strlen($token) > 4096) {
            return null;
        }
        $parts = explode('.', $token);
        if (count($parts) !== 3 || $parts[0] === '' || $parts[1] === '') {
            return null;
        }
        $h = self::b64($parts[0]);
        $c = self::b64($parts[1]);
        $sig = self::b64($parts[2]);
        if ($h === null || $c === null || $sig === null) {
            return null;
        }
        try {
            $header = json_decode($h, true, 16, JSON_THROW_ON_ERROR);
            $claims = json_decode($c, true, 16, JSON_THROW_ON_ERROR);
        } catch (\JsonException) {
            return null;
        }
        if (!is_array($header) || !is_array($claims) || array_is_list($header) || array_is_list($claims)) {
            return null;
        }
        return [$header, $claims, $parts[0] . '.' . $parts[1], $sig];
    }

    private static function b64(string $s): ?string
    {
        if (preg_match('/^[A-Za-z0-9_-]*$/', $s) !== 1 || strlen($s) % 4 === 1) {
            return null;
        }
        $out = base64_decode(strtr($s, '-_', '+/'), true);
        return $out === false ? null : $out;
    }

    private static function sha256(string $s): string
    {
        return rtrim(strtr(base64_encode(hash('sha256', $s, true)), '+/', '-_'), '=');
    }

    private static function derSignature(string $raw): string
    {
        $int = static function (string $b): string {
            $b = ltrim($b, "\x00");
            if ($b === '' || ord($b[0]) & 0x80) {
                $b = "\x00" . $b;
            }
            return "\x02" . chr(strlen($b)) . $b;
        };
        $seq = $int(substr($raw, 0, 32)) . $int(substr($raw, 32));
        return "\x30" . chr(strlen($seq)) . $seq;
    }
}

final class JwksCache
{
    private ?array $jwks = null;
    private float $fetchedAt = -INF;
    private $fetch;
    private $clock;

    public function __construct(private string $url = Verifier::JWKS_URL, ?callable $fetch = null, ?callable $clock = null)
    {
        $this->fetch = $fetch ?? static fn (string $u): array => json_decode((string) file_get_contents($u, false, stream_context_create(['http' => ['timeout' => 5]])), true, 16, JSON_THROW_ON_ERROR);
        $this->clock = $clock ?? static fn (): float => microtime(true);
    }

    public function forToken(string $token): array
    {
        $age = ($this->clock)() - $this->fetchedAt;
        $kid = Verifier::kidOf($token);
        $known = false;
        foreach ($this->jwks['keys'] ?? [] as $k) {
            $known = $known || ($k['kid'] ?? null) === $kid;
        }
        if ($this->jwks === null || $age > 3600 || (!$known && $age >= 300)) {
            $this->jwks = ($this->fetch)($this->url);
            $this->fetchedAt = ($this->clock)();
        }
        return $this->jwks;
    }
}
