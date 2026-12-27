package local.pocketchat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkFrameCodec {
  private LinkFrameCodec() {}

  static byte[] encodeFrame(byte[] payload) throws IOException {
    if (payload == null || payload.length == 0) throw new IOException("Refusing to encode empty RPC frame");
    if (payload.length > MAX_RPC_FRAME_BYTES) {
      throw new IOException("RPC frame exceeds 8 MiB limit: " + payload.length);
    }
    byte[] out = new byte[4 + payload.length];
    int len = payload.length;
    out[0] = (byte) (len >>> 24);
    out[1] = (byte) (len >>> 16);
    out[2] = (byte) (len >>> 8);
    out[3] = (byte) len;
    System.arraycopy(payload, 0, out, 4, len);
    return out;
  }

  @SuppressWarnings("deprecation") // ASCII-only bulk copy, API 1+.
  static byte[] encodeJsonFrame(JSONObject obj) throws IOException {
    if (obj == null) throw new IOException("JSON frame object is null");
    String text = obj.toString();
    if (text.length() < 65536) return encodeFrame(text.getBytes(StandardCharsets.UTF_8));
    // Most large frames are ASCII (armored payloads). Bulk-copy only after
    // proving every code unit is 7-bit. Other payloads use the standard UTF-8 encoder.
    for (int start = 0; start < text.length();) {
      int end = start + Math.min(16384, text.length() - start);
      int mask = 0;
      for (int i = start; i < end; i++) mask |= text.charAt(i);
      if (mask > 127) return encodeFrame(text.getBytes(StandardCharsets.UTF_8));
      start = end;
    }
    int size = text.length();
    if (size > MAX_RPC_FRAME_BYTES) throw new IOException("RPC frame exceeds 8 MiB limit: " + size);
    byte[] frame = new byte[size + 4];
    frame[0] = (byte) (size >>> 24);
    frame[1] = (byte) (size >>> 16);
    frame[2] = (byte) (size >>> 8);
    frame[3] = (byte) size;
    text.getBytes(0, size, frame, 4);
    return frame;
  }

  static int decodeFrameLengthHeader(byte[] header4) throws IOException {
    if (header4 == null || header4.length != 4) throw new IOException("Invalid frame length header");
    long len = ((long) (header4[0] & 0xFF) << 24)
        | ((long) (header4[1] & 0xFF) << 16)
        | ((long) (header4[2] & 0xFF) << 8)
        | ((long) (header4[3] & 0xFF));
    if (len <= 0 || len > MAX_RPC_FRAME_BYTES) {
      throw new IOException("Incoming RPC frame length out of bounds: " + len);
    }
    return (int) len;
  }

  static void writeFrame(OutputStream out, byte[] payload) throws IOException {
    out.write(encodeFrame(payload));
    out.flush();
  }

  static byte[] readFrame(InputStream in) throws IOException {
    byte[] hdr = readExact(in, 4);
    int len = decodeFrameLengthHeader(hdr);
    return readExact(in, len);
  }

  static JSONObject readJsonFrame(InputStream in) throws IOException {
    byte[] raw = readFrame(in);
    try {
      return new JSONObject(new String(raw, StandardCharsets.UTF_8));
    } catch (JSONException e) {
      throw new IOException("Invalid JSON in RPC frame", e);
    }
  }

  static byte[] readExact(InputStream in, int length) throws IOException {
    byte[] buf = new byte[length];
    int off = 0;
    while (off < length) {
      int n = in.read(buf, off, length - off);
      if (n < 0) throw new IOException("Unexpected EOF while reading frame");
      off += n;
    }
    return buf;
  }
}
