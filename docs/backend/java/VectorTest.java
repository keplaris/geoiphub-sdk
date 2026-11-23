import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

public final class VectorTest {
  private static int passed;
  private static int failed;

  private static void check(String name, boolean ok, String detail) {
    if (ok) passed++;
    else failed++;
    System.out.println((ok ? "ok   " : "FAIL ") + name + " (" + detail + ")");
  }

  private static Map<String, Object> load(Path p) throws Exception {
    return Json.object(Files.readString(p));
  }

  @SuppressWarnings("unchecked")
  private static String run(Map<String, Object> v, Map<String, Object> jwks, Set<String> seen) {
    Map<String, Object> o = (Map<String, Object>) v.get("verify");
    List<String> appKeys = (List<String>) o.get("appKeys");
    Long now = (Long) o.get("now");
    boolean allowTest = Boolean.TRUE.equals(o.get("allowTest"));
    try {
      if (v.containsKey("proof")) {
        Map<String, Object> req = (Map<String, Object>) v.get("request");
        GeoIPHubVerifier.verifyInline((String) v.get("token"), (String) v.get("proof"),
            new GeoIPHubVerifier.InlineOptions(jwks, appKeys, (String) req.get("method"), (String) req.get("url"), now, allowTest, seen));
      } else {
        GeoIPHubVerifier.verifyVerdict((String) v.get("token"),
            new GeoIPHubVerifier.VerdictOptions(jwks, appKeys, (String) o.get("action"), (String) o.get("nonce"), now, allowTest));
      }
      return "valid";
    } catch (GeoIPHubVerifier.VerifyException e) {
      return e.code();
    }
  }

  public static void main(String[] args) throws Exception {
    String env = System.getenv("GEOIPHUB_VECTORS");
    Path dir = Path.of(args.length > 0 ? args[0] : env != null ? env : "../../../protocol/token/vectors").toAbsolutePath().normalize();
    List<Path> files;
    try (Stream<Path> s = Files.list(dir)) {
      files = s.filter(p -> p.toString().endsWith(".json")).sorted().toList();
    }
    check("vector directory is not empty", !files.isEmpty(), dir.toString());
    for (Path f : files) {
      Map<String, Object> v = load(f);
      String got = run(v, load(f.resolveSibling((String) v.get("jwks")).normalize()), new HashSet<>());
      check((String) v.get("name"), got.equals(v.get("expect")), "got " + got + ", want " + v.get("expect"));
    }

    Map<String, Object> inline = load(dir.resolve("inline-valid.json"));
    Map<String, Object> jwks = load(dir.resolve((String) inline.get("jwks")).normalize());
    Set<String> seen = new HashSet<>();
    String first = run(inline, jwks, seen);
    String second = run(inline, jwks, seen);
    check("proof replay is refused", first.equals("valid") && second.equals("proof_replay"), first + ", " + second);

    Map<String, Object> unknown = load(dir.resolve("verdict-unknown-kid.json"));
    double[] clock = {1000};
    int[] fetches = {0};
    GeoIPHubVerifier.JwksCache cache = new GeoIPHubVerifier.JwksCache(GeoIPHubVerifier.JWKS_URL, u -> {
      fetches[0]++;
      return jwks;
    }, () -> clock[0]);
    cache.forToken((String) unknown.get("token"));
    clock[0] += 60;
    cache.forToken((String) unknown.get("token"));
    int afterMinute = fetches[0];
    clock[0] += 300;
    cache.forToken((String) unknown.get("token"));
    check("jwks cache refetches on unknown kid at most every 5 minutes", afterMinute == 1 && fetches[0] == 2, afterMinute + ", " + fetches[0]);

    System.out.println(passed + " passed, " + failed + " failed");
    System.exit(failed == 0 ? 0 : 1);
  }
}
