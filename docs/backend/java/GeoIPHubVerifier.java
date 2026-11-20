import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.EdECPoint;
import java.security.spec.EdECPublicKeySpec;
import java.security.spec.NamedParameterSpec;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.regex.Pattern;

public final class GeoIPHubVerifier {
  public static final String ISSUER = "https://s.geoiphub.com";
  public static final String JWKS_URL = "https://s.geoiphub.com/.well-known/jwks.json";
  private static final long LEEWAY_S = 30;
  private static final long PROOF_MAX_AGE_S = 60;
  private static final Map<String, Long> MAX_LIFETIME_S = Map.of("gh-verdict+jwt", 120L, "gh-inline+jwt", 300L);
  private static final Pattern B64URL = Pattern.compile("^[A-Za-z0-9_-]*$");

  private GeoIPHubVerifier() {}

  public static final class VerifyException extends Exception {
    private final String code;

    public VerifyException(String code) {
      super(code);
      this.code = code;
    }

    public String code() {
      return code;
    }
  }

  public record Result(Map<String, Object> claims, String kid, boolean allow) {}

  public record VerdictOptions(Map<String, Object> jwks, List<String> appKeys, String action, String nonce, Long now, boolean allowTest) {}

  public record InlineOptions(Map<String, Object> jwks, List<String> appKeys, String method, String url, Long now, boolean allowTest, Set<String> seenJti) {}

  private record Decoded(Map<String, Object> header, Map<String, Object> claims, byte[] input, byte[] sig) {}

  public static Result verifyVerdict(String token, VerdictOptions o) throws VerifyException {
    Result r = verifySigned(token, "gh-verdict+jwt", o.jwks(), o.appKeys(), now(o.now()), o.allowTest());
    if (o.nonce() != null && !o.nonce().equals(r.claims().get("nonce"))) throw new VerifyException("nonce");
    if (o.action() == null || !o.action().equals(r.claims().get("act"))) throw new VerifyException("action");
    return r;
  }

  public static Result verifyInline(String token, String proof, InlineOptions o) throws VerifyException {
    long now = now(o.now());
    Result r = verifySigned(token, "gh-inline+jwt", o.jwks(), o.appKeys(), now, o.allowTest());
    Decoded p = decode(proof);
    if (p == null) throw new VerifyException("proof_malformed");
    Map<String, Object> jwk = map(p.header().get("jwk"));
    if (!"gh-proof+jwt".equals(p.header().get("typ")) || !"ES256".equals(p.header().get("alg")) || jwk == null) {
      throw new VerifyException("proof_header");
    }
    byte[] x = b64(jwk.get("x"));
    byte[] y = b64(jwk.get("y"));
    if (!"EC".equals(jwk.get("kty")) || !"P-256".equals(jwk.get("crv")) || x == null || y == null || x.length != 32 || y.length != 32) {
      throw new VerifyException("proof_header");
    }
    PublicKey pub = p256(x, y);
    if (pub == null) throw new VerifyException("proof_header");
    Map<String, Object> cnf = map(r.claims().get("cnf"));
    if (cnf == null || !thumbprint(jwk).equals(cnf.get("jkt"))) throw new VerifyException("proof_key");
    if (p.sig().length != 64 || !verifySig("SHA256withECDSAinP1363Format", pub, p.input(), p.sig())) {
      throw new VerifyException("proof_signature");
    }
    Map<String, Object> c = p.claims();
    if (!sha256(token).equals(c.get("ath"))) throw new VerifyException("proof_ath");
    if (o.method() == null || !o.method().toUpperCase(Locale.ROOT).equals(c.get("htm"))) throw new VerifyException("proof_htm");
    String htu = normaliseHtu(o.url());
    if (htu == null || !htu.equals(c.get("htu"))) throw new VerifyException("proof_htu");
    if (!(c.get("iat") instanceof Long iat) || Math.abs(now - iat) > PROOF_MAX_AGE_S) throw new VerifyException("proof_age");
    if (o.seenJti() != null) {
      if (!(c.get("jti") instanceof String jti) || jti.isEmpty()) throw new VerifyException("proof_malformed");
      if (!o.seenJti().add(jti)) throw new VerifyException("proof_replay");
    }
    return r;
  }

  public static String thumbprint(Map<String, Object> jwk) {
    return sha256("{\"crv\":\"" + jwk.get("crv") + "\",\"kty\":\"" + jwk.get("kty") + "\",\"x\":\"" + jwk.get("x") + "\",\"y\":\"" + jwk.get("y") + "\"}");
  }

  public static String normaliseHtu(String url) {
    try {
      URI u = new URI(url);
      if (u.getScheme() == null || u.getRawAuthority() == null) return null;
      String scheme = u.getScheme().toLowerCase(Locale.ROOT);
      String auth = u.getRawAuthority();
      String host = auth.substring(auth.lastIndexOf('@') + 1).toLowerCase(Locale.ROOT);
      if ((scheme.equals("https") && host.endsWith(":443")) || (scheme.equals("http") && host.endsWith(":80"))) {
        host = host.substring(0, host.lastIndexOf(':'));
      }
      String path = u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath();
      return scheme + "://" + host + path;
    } catch (Exception e) {
      return null;
    }
  }

  public static String kidOf(String token) {
    Decoded d = decode(token);
    return d != null && d.header().get("kid") instanceof String k ? k : null;
  }

  private static Result verifySigned(String token, String typ, Map<String, Object> jwks, List<String> appKeys, long now, boolean allowTest) throws VerifyException {
    Decoded d = decode(token);
    if (d == null) throw new VerifyException("malformed");
    if (!"EdDSA".equals(d.header().get("alg"))) throw new VerifyException("alg");
    if (!typ.equals(d.header().get("typ"))) throw new VerifyException("typ");
    Object kid = d.header().get("kid");
    Map<String, Object> key = null;
    if (jwks != null && jwks.get("keys") instanceof List<?> keys) {
      for (Object k : keys) {
        Map<String, Object> m = map(k);
        if (m != null && kid != null && kid.equals(m.get("kid")) && "OKP".equals(m.get("kty")) && "Ed25519".equals(m.get("crv"))) {
          key = m;
          break;
        }
      }
    }
    if (key == null) throw new VerifyException("kid_unknown");
    byte[] x = b64(key.get("x"));
    PublicKey pub = x == null || x.length != 32 ? null : ed25519(x);
    if (pub == null || d.sig().length != 64 || !verifySig("Ed25519", pub, d.input(), d.sig())) throw new VerifyException("signature");
    Map<String, Object> c = d.claims();
    if (!ISSUER.equals(c.get("iss"))) throw new VerifyException("iss");
    if (!(c.get("aud") instanceof String aud) || appKeys == null || !appKeys.contains(aud)) throw new VerifyException("aud");
    if (!(c.get("iat") instanceof Long iat) || !(c.get("exp") instanceof Long exp)) throw new VerifyException("claims");
    if (exp <= iat || exp - iat > MAX_LIFETIME_S.get(typ)) throw new VerifyException("lifetime");
    if (now > exp + LEEWAY_S) throw new VerifyException("expired");
    if (now < iat - LEEWAY_S) throw new VerifyException("not_yet_valid");
    Object env = c.get("env");
    if (!"live".equals(env) && !(allowTest && "test".equals(env))) throw new VerifyException("test_env");
    return new Result(c, (String) kid, "allow".equals(c.get("a")));
  }

  private static long now(Long now) {
    return now != null ? now : System.currentTimeMillis() / 1000;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> map(Object o) {
    return o instanceof Map ? (Map<String, Object>) o : null;
  }

  private static Decoded decode(String token) {
    if (token == null || token.length() > 4096) return null;
    String[] parts = token.split("\\.", -1);
    if (parts.length != 3 || parts[0].isEmpty() || parts[1].isEmpty()) return null;
    byte[] h = b64(parts[0]);
    byte[] c = b64(parts[1]);
    byte[] sig = b64(parts[2]);
    if (h == null || c == null || sig == null) return null;
    try {
      Map<String, Object> header = Json.object(utf8(h));
      Map<String, Object> claims = Json.object(utf8(c));
      return new Decoded(header, claims, (parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII), sig);
    } catch (IllegalArgumentException | java.nio.charset.CharacterCodingException e) {
      return null;
    }
  }

  private static String utf8(byte[] b) throws java.nio.charset.CharacterCodingException {
    return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)).toString();
  }

  private static byte[] b64(Object o) {
    if (!(o instanceof String s) || !B64URL.matcher(s).matches() || s.length() % 4 == 1) return null;
    try {
      return Base64.getUrlDecoder().decode(s);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static String sha256(String s) {
    try {
      byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(h);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static boolean verifySig(String alg, PublicKey key, byte[] input, byte[] sig) {
    try {
      Signature v = Signature.getInstance(alg);
      v.initVerify(key);
      v.update(input);
      return v.verify(sig);
    } catch (Exception e) {
      return false;
    }
  }

  private static PublicKey ed25519(byte[] x) {
    try {
      byte[] le = x.clone();
      boolean xOdd = (le[31] & 0x80) != 0;
      le[31] &= 0x7f;
      byte[] be = new byte[32];
      for (int i = 0; i < 32; i++) be[i] = le[31 - i];
      EdECPoint point = new EdECPoint(xOdd, new BigInteger(1, be));
      return KeyFactory.getInstance("Ed25519").generatePublic(new EdECPublicKeySpec(NamedParameterSpec.ED25519, point));
    } catch (Exception e) {
      return null;
    }
  }

  private static PublicKey p256(byte[] xb, byte[] yb) {
    try {
      AlgorithmParameters ap = AlgorithmParameters.getInstance("EC");
      ap.init(new ECGenParameterSpec("secp256r1"));
      ECParameterSpec spec = ap.getParameterSpec(ECParameterSpec.class);
      BigInteger p = ((ECFieldFp) spec.getCurve().getField()).getP();
      BigInteger x = new BigInteger(1, xb);
      BigInteger y = new BigInteger(1, yb);
      if (x.compareTo(p) >= 0 || y.compareTo(p) >= 0) return null;
      BigInteger rhs = x.pow(3).add(spec.getCurve().getA().multiply(x)).add(spec.getCurve().getB()).mod(p);
      if (!y.modPow(BigInteger.TWO, p).equals(rhs)) return null;
      return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), spec));
    } catch (Exception e) {
      return null;
    }
  }

  public static final class JwksCache {
    private final String url;
    private final Function<String, Map<String, Object>> fetch;
    private final DoubleSupplier clock;
    private Map<String, Object> jwks;
    private double fetchedAt = Double.NEGATIVE_INFINITY;

    public JwksCache() {
      this(JWKS_URL, JwksCache::httpGet, () -> System.currentTimeMillis() / 1000.0);
    }

    public JwksCache(String url, Function<String, Map<String, Object>> fetch, DoubleSupplier clock) {
      this.url = url;
      this.fetch = fetch;
      this.clock = clock;
    }

    private static Map<String, Object> httpGet(String url) {
      try {
        HttpClient c = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5)).build();
        HttpResponse<String> res = c.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) throw new IllegalStateException("jwks: HTTP " + res.statusCode());
        return Json.object(res.body());
      } catch (Exception e) {
        throw new IllegalStateException(e);
      }
    }

    public synchronized Map<String, Object> forToken(String token) {
      double age = clock.getAsDouble() - fetchedAt;
      String kid = kidOf(token);
      boolean known = false;
      if (jwks != null && jwks.get("keys") instanceof List<?> keys) {
        for (Object k : keys) known = known || (map(k) != null && kid != null && kid.equals(map(k).get("kid")));
      }
      if (jwks == null || age > 3600 || (!known && age >= 300)) {
        jwks = fetch.apply(url);
        fetchedAt = clock.getAsDouble();
      }
      return jwks;
    }
  }
}
