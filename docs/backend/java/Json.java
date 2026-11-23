import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Json {
  private final String s;
  private int i;

  private Json(String s) {
    this.s = s;
  }

  public static Object parse(String s) {
    Json p = new Json(s);
    p.ws();
    Object v = p.value(0);
    p.ws();
    if (p.i != s.length()) throw p.error();
    return v;
  }

  @SuppressWarnings("unchecked")
  public static Map<String, Object> object(String s) {
    Object v = parse(s);
    if (!(v instanceof Map)) throw new IllegalArgumentException("not an object");
    return (Map<String, Object>) v;
  }

  private IllegalArgumentException error() {
    return new IllegalArgumentException("bad json at " + i);
  }

  private void ws() {
    while (i < s.length() && " \t\r\n".indexOf(s.charAt(i)) >= 0) i++;
  }

  private char peek() {
    if (i >= s.length()) throw error();
    return s.charAt(i);
  }

  private void expect(char c) {
    if (peek() != c) throw error();
    i++;
  }

  private Object value(int depth) {
    if (depth > 32) throw error();
    char c = peek();
    if (c == '{') return obj(depth);
    if (c == '[') return arr(depth);
    if (c == '"') return str();
    if (s.startsWith("true", i)) return lit("true", Boolean.TRUE);
    if (s.startsWith("false", i)) return lit("false", Boolean.FALSE);
    if (s.startsWith("null", i)) return lit("null", null);
    return num();
  }

  private Object lit(String word, Object v) {
    i += word.length();
    return v;
  }

  private Map<String, Object> obj(int depth) {
    Map<String, Object> m = new LinkedHashMap<>();
    expect('{');
    ws();
    if (peek() == '}') {
      i++;
      return m;
    }
    while (true) {
      ws();
      String k = str();
      ws();
      expect(':');
      ws();
      m.put(k, value(depth + 1));
      ws();
      if (peek() == ',') {
        i++;
        continue;
      }
      expect('}');
      return m;
    }
  }

  private List<Object> arr(int depth) {
    List<Object> l = new ArrayList<>();
    expect('[');
    ws();
    if (peek() == ']') {
      i++;
      return l;
    }
    while (true) {
      ws();
      l.add(value(depth + 1));
      ws();
      if (peek() == ',') {
        i++;
        continue;
      }
      expect(']');
      return l;
    }
  }

  private String str() {
    expect('"');
    StringBuilder b = new StringBuilder();
    while (true) {
      char c = peek();
      i++;
      if (c == '"') return b.toString();
      if (c < 0x20) throw error();
      if (c != '\\') {
        b.append(c);
        continue;
      }
      char e = peek();
      i++;
      switch (e) {
        case '"', '\\', '/' -> b.append(e);
        case 'b' -> b.append('\b');
        case 'f' -> b.append('\f');
        case 'n' -> b.append('\n');
        case 'r' -> b.append('\r');
        case 't' -> b.append('\t');
        case 'u' -> {
          if (i + 4 > s.length()) throw error();
          try {
            b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
          } catch (NumberFormatException x) {
            throw error();
          }
          i += 4;
        }
        default -> throw error();
      }
    }
  }

  private Object num() {
    int start = i;
    if (i < s.length() && s.charAt(i) == '-') i++;
    boolean integral = true;
    while (i < s.length()) {
      char c = s.charAt(i);
      if (c >= '0' && c <= '9') {
        i++;
      } else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') {
        integral = false;
        i++;
      } else {
        break;
      }
    }
    String t = s.substring(start, i);
    if (t.isEmpty() || t.equals("-")) throw error();
    try {
      if (integral) return Long.parseLong(t);
      return Double.parseDouble(t);
    } catch (NumberFormatException x) {
      throw error();
    }
  }
}
