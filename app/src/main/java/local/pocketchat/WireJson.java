package local.pocketchat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

/** Strict, bounded syntax check before Android's permissive, recursive JSONTokener. */
final class WireJson {
  private static final int MAX_DEPTH = 64;
  private static final int MAX_VALUES = 1_000_000;
  private final String text;
  private int at, values;

  private WireJson(String text) { this.text = text; }

  static String utf8(byte[] bytes) throws IOException {
    if (bytes == null) throw invalid();
    return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
  }

  static JSONObject objectFromBytes(byte[] data) throws IOException { return object(utf8(data)); }

  static JSONObject object(String text) throws IOException {
    if (text == null) throw invalid();
    WireJson reader = new WireJson(text);
    reader.space();
    if (reader.peek() != '{') throw invalid();
    reader.value(0);
    reader.space();
    if (reader.at != text.length()) throw invalid();
    try {
      return new JSONObject(text);
    } catch (JSONException | RuntimeException bad) {
      throw invalid();
    }
  }

  private static IOException invalid() { return new IOException("Invalid JSON document"); }
  private char peek() { return at < text.length() ? text.charAt(at) : 0; }
  private boolean take(char c) {
    if (peek() != c) return false;
    at++;
    return true;
  }

  private void space() {
    while (take(' ') || take('\t') || take('\n') || take('\r')) { /* JSON whitespace */ }
  }

  private void value(int depth) throws IOException {
    if (++values > MAX_VALUES) throw invalid();
    space();
    char first = peek();
    if (first == '{' || first == '[') {
      if (depth >= MAX_DEPTH) throw invalid();
      at++;
      char end = first == '{' ? '}' : ']';
      space();
      if (take(end)) return;
      do {
        if (first == '{') {
          space();
          string();
          space();
          if (!take(':')) throw invalid();
        }
        value(depth + 1);
        space();
      } while (take(','));
      if (!take(end)) throw invalid();
    } else if (first == '"') {
      string();
    } else if (text.startsWith("null", at) || text.startsWith("true", at)) {
      at += 4;
    } else if (text.startsWith("false", at)) {
      at += 5;
    } else {
      int start = at;
      take('-');
      if (!take('0')) digits();
      if (take('.')) digits();
      if (take('e') || take('E')) {
        if (!take('+')) take('-');
        digits();
      }
      if (at - start > 1024) throw invalid();
    }
  }

  private void digits() throws IOException {
    int start = at;
    while (peek() >= '0' && peek() <= '9') at++;
    if (start == at) throw invalid();
  }

  private void string() throws IOException {
    if (!take('"')) throw invalid();
    boolean high = false;
    while (!take('"')) {
      char c = peek();
      if (c < ' ') throw invalid();
      at++;
      if (c == '\\') {
        if (take('u')) {
          int code = 0;
          for (int i = 0; i < 4; i++) {
            int digit = Character.digit(peek(), 16);
            if (digit < 0 || peek() > 127) throw invalid();
            code = code * 16 + digit;
            at++;
          }
          c = (char) code;
        } else {
          if ("\"\\/bfnrt".indexOf(peek()) < 0) throw invalid();
          c = text.charAt(at++);
        }
      }
      if (high != Character.isLowSurrogate(c)) throw invalid();
      high = Character.isHighSurrogate(c);
    }
    if (high) throw invalid();
  }
}
