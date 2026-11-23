# Verify a verdict token on your backend

Beta. The app calls `check("login", nonce)` and sends the token with the request. Your server checks it
**offline** with our public keys. No secret, no call to GeoIPHub.

JWKS: `https://s.geoiphub.com/.well-known/jwks.json`. Algorithm: `EdDSA` (Ed25519) only.

Source of every example: https://github.com/keplaris/geoiphub-sdk/tree/main/docs/backend

Every example does the same checks (full list in `../../protocol/token/TOKEN-SPEC.md` section 3):

1. Signature with a key from the JWKS, `alg` must be `EdDSA`, header `typ` must be `gh-verdict+jwt`.
2. `iss` is `https://s.geoiphub.com`, `aud` is your app key.
3. `exp` not passed (30 s leeway) and `exp - iat` ≤ 120.
4. `env` is `live` (allow `test` only outside production).
5. `act` and `nonce` equal what this request expects.
6. `jti` not seen in the last 5 minutes (use your cache; omitted below for brevity).
7. Apply `a` (or your own policy on `da`, `v`, `sr` while the app is in monitor mode).

Each folder below holds a small verifier with no JOSE library, and a test that runs every file in
`../../protocol/token/vectors/` against `../../protocol/token/test-jwks.json`. CI runs them all
(`.github/workflows/verifiers.yml`). Copy the file into your project, or use them as a reference for your own
JOSE library setup.

Every verifier returns the same error codes as the vectors (`TOKEN-SPEC.md` section 7). `action` is required.
`nonce` is checked when you pass it. `allowTest` is off by default; turn it on only outside production. Each
folder also has a small JWKS cache: it keeps the keys for 1 hour and refetches on an unknown `kid` at most once
per 5 minutes.

## Node

Folder: [`node/`](node/). Node 20 or later, built-in `crypto` only. Test: `node --test` in that folder.

```js
import { JwksCache, verifyVerdict } from "./verify.mjs";

const jwksCache = new JwksCache();
const APP_KEYS = ["ak_xxxxxxxxxxxxxxxxxxxxxxxx"];

const r = verifyVerdict(token, { jwks: await jwksCache.forToken(token), appKeys: APP_KEYS, action: "login", nonce });
if (!r.ok) treatAsNotChecked(r.error);
else if (!r.allow) refuse();
```

## Python

Folder: [`python/`](python/). Python 3.9 or later with `cryptography`. Test: `python test_vectors.py` in that
folder.

```python
from geoiphub_verify import JwksCache, verify_verdict

jwks_cache = JwksCache()
APP_KEYS = ["ak_xxxxxxxxxxxxxxxxxxxxxxxx"]

r = verify_verdict(token, jwks=jwks_cache.for_token(token), app_keys=APP_KEYS, action="login", nonce=nonce)
if not r["ok"]:
    treat_as_not_checked(r["error"])
elif not r["allow"]:
    refuse()
```

## Go

Folder: [`go/`](go/). Go 1.22 or later, standard library only. Test: `go test ./...` in that folder.

```go
var jwksCache = &verify.JWKSCache{}
var appKeys = []string{"ak_xxxxxxxxxxxxxxxxxxxxxxxx"}

jwks, err := jwksCache.ForToken(token)
if err != nil {
	return treatAsNotChecked("jwks")
}
r, err := verify.VerifyVerdict(token, verify.VerdictOptions{JWKS: jwks, AppKeys: appKeys, Action: "login", Nonce: nonce})
if err != nil {
	return treatAsNotChecked(err.Error())
}
if !r.Allow {
	return refuse()
}
```

## Java

Folder: [`java/`](java/). JDK 17 or later, `java.security` only (Ed25519 and P-256 are built in). Test:
`javac -d build *.java && java -cp build VectorTest` in that folder.

```java
static final GeoIPHubVerifier.JwksCache JWKS = new GeoIPHubVerifier.JwksCache();
static final List<String> APP_KEYS = List.of("ak_xxxxxxxxxxxxxxxxxxxxxxxx");

try {
  GeoIPHubVerifier.Result r = GeoIPHubVerifier.verifyVerdict(token,
      new GeoIPHubVerifier.VerdictOptions(JWKS.forToken(token), APP_KEYS, "login", nonce, null, false));
  if (!r.allow()) refuse();
} catch (GeoIPHubVerifier.VerifyException e) {
  treatAsNotChecked(e.code());
}
```

## PHP

Folder: [`php/`](php/). PHP 8.1 or later with `ext-sodium` and `ext-openssl`. Test: `php test_vectors.php` in
that folder.

```php
require 'GeoIPHubVerifier.php';

use GeoIPHub\JwksCache;
use GeoIPHub\Verifier;
use GeoIPHub\VerifyException;

$jwksCache = new JwksCache();
try {
    $r = Verifier::verifyVerdict($token, [
        'jwks' => $jwksCache->forToken($token),
        'appKeys' => ['ak_xxxxxxxxxxxxxxxxxxxxxxxx'],
        'action' => 'login',
        'nonce' => $nonce,
    ]);
    if (!$r['allow']) {
        refuse();
    }
} catch (VerifyException $e) {
    treatAsNotChecked($e->getMessage());
}
```

PHP runs one process per request, so the in-memory cache lives only for that request. Keep the JWKS in APCu
or your own cache for the hour instead.

## Account binding

If the app called `identify(userId)`, check that the token belongs to the signed-in user:

```js
import { createHash } from "node:crypto";
const accountHash = (appKey, userId) =>
  createHash("sha256").update(`gh-acct-v1\n${appKey}\n${userId}`).digest("base64url");
if (claims.uh && claims.uh !== accountHash(appKey, user.id)) reject();
```

## Inline mode

Inline tokens (`GeoIPHub-Token` + `GeoIPHub-Proof` headers) need the proof checks of TOKEN-SPEC section 4.
Every folder above has `verifyInline` (`verify_inline`, `VerifyInline`). It checks the inline token, then the
proof: header, key thumbprint against `cnf.jkt`, signature, `ath`, `htm`, `htu`, and `iat` within 60 s. Pass a
`jti` cache that forgets entries after 60 s to refuse replays.

```js
import { verifyInline } from "./verify.mjs";

const r = verifyInline(req.headers["geoiphub-token"], req.headers["geoiphub-proof"], {
  jwks: await jwksCache.forToken(req.headers["geoiphub-token"]),
  appKeys: APP_KEYS,
  method: req.method,
  url: `https://${req.headers.host}${req.url}`,
  seenJti: recentProofIds,
});
if (!r.ok) treatAsNotChecked(r.error);
```

Use the full public URL the app called. `htu` drops the query and the fragment, so a proxy that rewrites the
path or the host breaks the check.
