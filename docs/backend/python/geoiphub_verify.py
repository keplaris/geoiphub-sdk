import base64
import hashlib
import json
import re
import time
import urllib.request
from urllib.parse import urlsplit

from cryptography.exceptions import InvalidSignature
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey
from cryptography.hazmat.primitives.asymmetric.utils import encode_dss_signature

ISSUER = "https://s.geoiphub.com"
JWKS_URL = "https://s.geoiphub.com/.well-known/jwks.json"
LEEWAY_S = 30
PROOF_MAX_AGE_S = 60
MAX_LIFETIME_S = {"gh-verdict+jwt": 120, "gh-inline+jwt": 300}
_B64URL = re.compile(r"^[A-Za-z0-9_-]*$")


def _fail(error):
    return {"ok": False, "error": error}


def _b64(s):
    if not isinstance(s, str) or not _B64URL.match(s) or len(s) % 4 == 1:
        raise ValueError("b64")
    return base64.urlsafe_b64decode(s + "=" * (-len(s) % 4))


def _sha256(data):
    return base64.urlsafe_b64encode(hashlib.sha256(data.encode()).digest()).rstrip(b"=").decode()


def _is_int(v):
    return isinstance(v, int) and not isinstance(v, bool)


def _decode(token):
    if not isinstance(token, str) or len(token) > 4096:
        return None
    parts = token.split(".")
    if len(parts) != 3 or not parts[0] or not parts[1]:
        return None
    try:
        header = json.loads(_b64(parts[0]))
        claims = json.loads(_b64(parts[1]))
        sig = _b64(parts[2])
    except ValueError:
        return None
    if not isinstance(header, dict) or not isinstance(claims, dict):
        return None
    return header, claims, f"{parts[0]}.{parts[1]}".encode(), sig


def _verify_signed(token, typ, jwks, app_keys, now, allow_test):
    d = _decode(token)
    if d is None:
        return _fail("malformed")
    header, claims, signing_input, sig = d
    if header.get("alg") != "EdDSA":
        return _fail("alg")
    if header.get("typ") != typ:
        return _fail("typ")
    key = next((k for k in (jwks or {}).get("keys", []) if k.get("kid") == header.get("kid")
                and k.get("kty") == "OKP" and k.get("crv") == "Ed25519"), None)
    if key is None:
        return _fail("kid_unknown")
    try:
        Ed25519PublicKey.from_public_bytes(_b64(key["x"])).verify(sig, signing_input)
    except (InvalidSignature, ValueError, KeyError):
        return _fail("signature")
    if claims.get("iss") != ISSUER:
        return _fail("iss")
    if not isinstance(claims.get("aud"), str) or claims["aud"] not in app_keys:
        return _fail("aud")
    iat, exp = claims.get("iat"), claims.get("exp")
    if not _is_int(iat) or not _is_int(exp):
        return _fail("claims")
    if exp <= iat or exp - iat > MAX_LIFETIME_S[typ]:
        return _fail("lifetime")
    if now > exp + LEEWAY_S:
        return _fail("expired")
    if now < iat - LEEWAY_S:
        return _fail("not_yet_valid")
    env = claims.get("env")
    if env != "live" and not (allow_test and env == "test"):
        return _fail("test_env")
    return {"ok": True, "claims": claims, "kid": header["kid"]}


def _now(now):
    return int(time.time()) if now is None else now


def verify_verdict(token, *, jwks, app_keys, action, nonce=None, now=None, allow_test=False):
    r = _verify_signed(token, "gh-verdict+jwt", jwks, app_keys, _now(now), allow_test)
    if not r["ok"]:
        return r
    if nonce is not None and r["claims"].get("nonce") != nonce:
        return _fail("nonce")
    if r["claims"].get("act") != action:
        return _fail("action")
    r["allow"] = r["claims"].get("a") == "allow"
    return r


def jwk_thumbprint(jwk):
    return _sha256(f'{{"crv":"{jwk["crv"]}","kty":"{jwk["kty"]}","x":"{jwk["x"]}","y":"{jwk["y"]}"}}')


def normalise_htu(url):
    u = urlsplit(url)
    scheme = u.scheme.lower()
    host = u.netloc.rpartition("@")[2].lower()
    default = {"https": ":443", "http": ":80"}.get(scheme)
    if default and host.endswith(default):
        host = host[: -len(default)]
    return f"{scheme}://{host}{u.path or '/'}"


def _point(jwk):
    try:
        x, y = _b64(jwk.get("x")), _b64(jwk.get("y"))
    except ValueError:
        return None
    if len(x) != 32 or len(y) != 32:
        return None
    return int.from_bytes(x, "big"), int.from_bytes(y, "big")


def verify_inline(token, proof, *, jwks, app_keys, method, url, now=None, allow_test=False, seen_jti=None):
    t = _now(now)
    r = _verify_signed(token, "gh-inline+jwt", jwks, app_keys, t, allow_test)
    if not r["ok"]:
        return r
    p = _decode(proof)
    if p is None:
        return _fail("proof_malformed")
    header, c, signing_input, sig = p
    jwk = header.get("jwk")
    if header.get("typ") != "gh-proof+jwt" or header.get("alg") != "ES256" or not isinstance(jwk, dict):
        return _fail("proof_header")
    point = _point(jwk)
    if jwk.get("kty") != "EC" or jwk.get("crv") != "P-256" or point is None:
        return _fail("proof_header")
    cnf = r["claims"].get("cnf")
    if not isinstance(cnf, dict) or jwk_thumbprint(jwk) != cnf.get("jkt"):
        return _fail("proof_key")
    try:
        if len(sig) != 64:
            raise InvalidSignature()
        pub = ec.EllipticCurvePublicNumbers(point[0], point[1], ec.SECP256R1()).public_key()
        der = encode_dss_signature(int.from_bytes(sig[:32], "big"), int.from_bytes(sig[32:], "big"))
        pub.verify(der, signing_input, ec.ECDSA(hashes.SHA256()))
    except (InvalidSignature, ValueError):
        return _fail("proof_signature")
    if c.get("ath") != _sha256(token):
        return _fail("proof_ath")
    if c.get("htm") != str(method).upper():
        return _fail("proof_htm")
    try:
        htu = normalise_htu(url)
    except ValueError:
        return _fail("proof_htu")
    if c.get("htu") != htu:
        return _fail("proof_htu")
    if not _is_int(c.get("iat")) or abs(t - c["iat"]) > PROOF_MAX_AGE_S:
        return _fail("proof_age")
    if seen_jti is not None:
        jti = c.get("jti")
        if not isinstance(jti, str) or not jti:
            return _fail("proof_malformed")
        if jti in seen_jti:
            return _fail("proof_replay")
        seen_jti.add(jti)
    r["allow"] = r["claims"].get("a") == "allow"
    return r


class JwksCache:
    def __init__(self, url=JWKS_URL, fetch_jwks=None, clock=time.time):
        self.url = url
        self.fetch_jwks = fetch_jwks or (lambda u: json.load(urllib.request.urlopen(u, timeout=5)))
        self.clock = clock
        self.jwks = None
        self.fetched_at = float("-inf")

    def for_token(self, token):
        age = self.clock() - self.fetched_at
        d = _decode(token)
        kid = d[0].get("kid") if d else None
        known = self.jwks is not None and any(k.get("kid") == kid for k in self.jwks.get("keys", []))
        if self.jwks is None or age > 3600 or (not known and age >= 300):
            self.jwks = self.fetch_jwks(self.url)
            self.fetched_at = self.clock()
        return self.jwks
