# Verify a verdict token on your backend

Beta. The app calls `check("login", nonce)` and sends the token with the request. Your server checks it
**offline** with our public keys. No secret, no call to GeoIPHub.

JWKS: `https://s.geoiphub.com/.well-known/jwks.json`. Algorithm: `EdDSA` (Ed25519) only.

Every example does the same checks (full list in `../../protocol/token/TOKEN-SPEC.md` section 3):

1. Signature with a key from the JWKS, `alg` must be `EdDSA`, header `typ` must be `gh-verdict+jwt`.
2. `iss` is `https://s.geoiphub.com`, `aud` is your app key.
3. `exp` not passed (30 s leeway) and `exp - iat` ≤ 120.
4. `env` is `live` (allow `test` only outside production).
5. `act` and `nonce` equal what this request expects.
6. `jti` not seen in the last 5 minutes (use your cache; omitted below for brevity).
7. Apply `a` (or your own policy on `da`, `v`, `sr` while the app is in monitor mode).

Test your code against `../../protocol/token/vectors/` with `../../protocol/token/test-jwks.json`. These snippets are not yet run in CI; the verifier helpers (beta workstream W10) carry tested versions.

## Node (jose)

```js
import { createRemoteJWKSet, jwtVerify } from "jose";

const JWKS = createRemoteJWKSet(new URL("https://s.geoiphub.com/.well-known/jwks.json"));
const APP_KEYS = ["ak_xxxxxxxxxxxxxxxxxxxxxxxx"];

export async function verifyVerdict(token, { action, nonce }) {
  try {
    const { payload, protectedHeader } = await jwtVerify(token, JWKS, {
      algorithms: ["EdDSA"],
      issuer: "https://s.geoiphub.com",
      audience: APP_KEYS,
      typ: "gh-verdict+jwt",
      maxTokenAge: 120,
      clockTolerance: 30,
    });
    if (payload.env !== "live") return { ok: false, error: "test_env" };
    if (payload.act !== action) return { ok: false, error: "action" };
    if (payload.nonce !== nonce) return { ok: false, error: "nonce" };
    if (payload.exp - payload.iat > 120) return { ok: false, error: "lifetime" };
    return { ok: true, allow: payload.a === "allow", claims: payload, kid: protectedHeader.kid };
  } catch (e) {
    return { ok: false, error: e.code ?? "invalid" };
  }
}
```

## Python (PyJWT ≥ 2.8 with cryptography)

```python
import jwt
from jwt import PyJWKClient

JWKS = PyJWKClient("https://s.geoiphub.com/.well-known/jwks.json", cache_keys=True, lifespan=3600)
APP_KEYS = ["ak_xxxxxxxxxxxxxxxxxxxxxxxx"]

def verify_verdict(token: str, action: str, nonce: str) -> dict:
    try:
        header = jwt.get_unverified_header(token)
        if header.get("typ") != "gh-verdict+jwt" or header.get("alg") != "EdDSA":
            return {"ok": False, "error": "typ"}
        key = JWKS.get_signing_key_from_jwt(token).key
        c = jwt.decode(token, key, algorithms=["EdDSA"], audience=APP_KEYS,
                       issuer="https://s.geoiphub.com", leeway=30,
                       options={"require": ["exp", "iat", "aud", "iss", "sub", "jti"]})
    except jwt.PyJWTError as e:
        return {"ok": False, "error": type(e).__name__}
    if c["exp"] - c["iat"] > 120:
        return {"ok": False, "error": "lifetime"}
    if c.get("env") != "live":
        return {"ok": False, "error": "test_env"}
    if c.get("act") != action or c.get("nonce") != nonce:
        return {"ok": False, "error": "binding"}
    return {"ok": True, "allow": c["a"] == "allow", "claims": c}
```

## Go (github.com/lestrrat-go/jwx/v2)

```go
package verdict

import (
	"context"
	"errors"
	"time"

	"github.com/lestrrat-go/jwx/v2/jwa"
	"github.com/lestrrat-go/jwx/v2/jwk"
	"github.com/lestrrat-go/jwx/v2/jws"
	"github.com/lestrrat-go/jwx/v2/jwt"
)

const jwksURL = "https://s.geoiphub.com/.well-known/jwks.json"

var cache = jwk.NewCache(context.Background())

func init() { _ = cache.Register(jwksURL, jwk.WithMinRefreshInterval(5*time.Minute)) }

func Verify(ctx context.Context, token, appKey, action, nonce string) (jwt.Token, error) {
	msg, err := jws.Parse([]byte(token))
	if err != nil || len(msg.Signatures()) != 1 {
		return nil, errors.New("malformed")
	}
	h := msg.Signatures()[0].ProtectedHeaders()
	if h.Algorithm() != jwa.EdDSA || h.Type() != "gh-verdict+jwt" {
		return nil, errors.New("typ")
	}
	set, err := cache.Get(ctx, jwksURL)
	if err != nil {
		return nil, err
	}
	t, err := jwt.Parse([]byte(token), jwt.WithKeySet(set, jws.WithRequireKid(true)),
		jwt.WithIssuer("https://s.geoiphub.com"), jwt.WithAudience(appKey),
		jwt.WithAcceptableSkew(30*time.Second), jwt.WithValidate(true))
	if err != nil {
		return nil, err
	}
	if t.Expiration().Sub(t.IssuedAt()) > 120*time.Second {
		return nil, errors.New("lifetime")
	}
	env, _ := t.Get("env")
	act, _ := t.Get("act")
	n, _ := t.Get("nonce")
	if env != "live" || act != action || n != nonce {
		return nil, errors.New("binding")
	}
	return t, nil
}
```

## Java (Nimbus JOSE + JWT ≥ 9.37 with Tink for Ed25519)

```java
import com.nimbusds.jose.*;
import com.nimbusds.jose.jwk.source.*;
import com.nimbusds.jose.proc.*;
import com.nimbusds.jwt.*;
import com.nimbusds.jwt.proc.*;
import java.net.URL;
import java.util.*;

public final class VerdictVerifier {
  private final ConfigurableJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();

  public VerdictVerifier(String appKey) throws Exception {
    JWKSource<SecurityContext> keys = JWKSourceBuilder
        .create(new URL("https://s.geoiphub.com/.well-known/jwks.json")).retrying(true).build();
    processor.setJWSTypeVerifier(new DefaultJOSEObjectTypeVerifier<>(new JOSEObjectType("gh-verdict+jwt")));
    processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.EdDSA, keys));
    DefaultJWTClaimsVerifier<SecurityContext> claims = new DefaultJWTClaimsVerifier<>(
        appKey, new JWTClaimsSet.Builder().issuer("https://s.geoiphub.com").claim("env", "live").build(),
        new HashSet<>(Arrays.asList("sub", "iat", "exp", "jti", "act", "a")));
    claims.setMaxClockSkew(30);
    processor.setJWTClaimsSetVerifier(claims);
  }

  public JWTClaimsSet verify(String token, String action, String nonce) throws Exception {
    JWTClaimsSet c = processor.process(token, null);
    long life = (c.getExpirationTime().getTime() - c.getIssueTime().getTime()) / 1000;
    if (life > 120) throw new BadJOSEException("lifetime");
    if (!action.equals(c.getStringClaim("act")) || !nonce.equals(c.getStringClaim("nonce"))) {
      throw new BadJOSEException("binding");
    }
    return c;
  }
}
```

## PHP (firebase/php-jwt ≥ 6.10, ext-sodium)

```php
use Firebase\JWT\CachedKeySet;
use Firebase\JWT\JWT;

function verify_verdict(string $token, string $appKey, string $action, string $nonce, CachedKeySet $keys): ?object
{
    [$h] = explode('.', $token, 2);
    $header = json_decode(JWT::urlsafeB64Decode($h));
    if (($header->typ ?? '') !== 'gh-verdict+jwt' || ($header->alg ?? '') !== 'EdDSA') {
        return null;
    }
    JWT::$leeway = 30;
    try {
        $c = JWT::decode($token, $keys);
    } catch (Throwable $e) {
        return null;
    }
    if ($c->iss !== 'https://s.geoiphub.com' || $c->aud !== $appKey || ($c->env ?? '') !== 'live') {
        return null;
    }
    if ($c->exp - $c->iat > 120 || ($c->act ?? '') !== $action || ($c->nonce ?? '') !== $nonce) {
        return null;
    }
    return $c;
}

$keys = new CachedKeySet('https://s.geoiphub.com/.well-known/jwks.json', $httpClient, $requestFactory, $psr6Cache, 3600, true, 'EdDSA');
```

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
Use the open verifier middleware for your edge or framework (`geoiphub-verify`, coming with the beta) instead
of writing them by hand.
