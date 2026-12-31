package local.pocketchat;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.*;
import java.net.*;
import java.security.*;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.*;
import org.json.*;

/** Android and host JVM share the same bounded, no-redirect object transport. */
final class CloudSyncClient {
  static final String PROVIDER_WEBDAV = "webdav", PROVIDER_S3 = "s3";
  static final String DEFAULT_PATH = "/lumapocket-sync/";
  private static final String SCHEMA = "lumapocket.cloud.v2";
  private static final String INDEX = "manifest.json", SNAPSHOT = "vault-snapshot.lpenv";
  private static final int MAX_OBJECT = LumaLinkProtocol.MAX_LPENV_CIPHERTEXT_BYTES;
  private static final int TIMEOUT = 20000;
  private static final byte[] EMPTY = new byte[0];
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT)
      .withZone(ZoneOffset.UTC);

  static final class Config implements AutoCloseable {
    final String provider, endpointUrl, basePath, username;
    final String region, bucket, accessKeyId;
    final char[] passphrase, password, secretAccessKey;
    public void close() {
      for (char[] value : new char[][]{passphrase, password, secretAccessKey}) Arrays.fill(value, '\0');
    }
    final boolean autoSyncEnabled;

    Config(String provider, String endpointUrl, String basePath, String passphrase, String username,
        String password, String region, String bucket, String accessKeyId, String secretAccessKey) {
      this(provider, endpointUrl, basePath, passphrase, username, password, region, bucket, accessKeyId, secretAccessKey, false);
    }

    private static char[] copy(CharSequence text) {
      char[] chars = new char[text.length()];
      for (int i = 0; i < chars.length; i++) chars[i] = text.charAt(i);
      return chars;
    }

    Config(String provider, String endpointUrl, String basePath, CharSequence passphrase, String username,
        CharSequence password, String region, String bucket, String accessKeyId, CharSequence secretAccessKey, boolean autoSyncEnabled) {
      this.autoSyncEnabled = autoSyncEnabled;
      this.provider = provider;
      this.endpointUrl = endpointUrl.trim().replaceAll("/+$", "");
      this.basePath = basePath.trim().isEmpty() ? DEFAULT_PATH : ("/" + basePath.trim() + "/").replaceAll("/+", "/");
      this.passphrase = copy(passphrase);
      this.username = username.trim();
      this.password = copy(password);
      this.region = region.trim().isEmpty() ? "auto" : region.trim();
      this.bucket = bucket.trim();
      this.accessKeyId = accessKeyId.trim();
      this.secretAccessKey = copy(secretAccessKey);
    }
  }

  static final class Conflict extends IOException {
    Conflict() { super("云端备份已变更，请重新拉取后重试"); }
  }

  enum Problem {
    TRANSPORT("云端暂不可用或传输中断，请稍后重试"),
    AUTH("云端认证失败，请检查账号和访问权限"),
    MISSING("云端对象不存在"),
    DIGEST("云端快照摘要不一致"),
    STRUCTURE("云快照结构无效，无法恢复"),
    UNLOCK("无法解密当前快照，请确认独立口令和文件格式"),
    UNSUPPORTED("无法识别云端备份格式，请检查客户端版本"),
    CONFIRM_REPAIR("请重新拉取合并，确认后单独修复云端快照");

    final String message;
    Problem(String message) { this.message = message; }
    boolean allowsFallback() { return this == MISSING || this == DIGEST || this == STRUCTURE; }
  }

  static final class Failure extends IOException {
    final Problem problem;
    Failure(Problem problem) {
      super(problem == Problem.DIGEST ? "SHA-256 mismatch" : problem.message);
      this.problem = problem;
    }
  }

  private static Failure statusFailure(int status) {
    if (status == 401 || status == 403 || status == 407) return new Failure(Problem.AUTH);
    if (status == 404) return new Failure(Problem.MISSING);
    return new Failure(Problem.TRANSPORT);
  }

  static final class Manifest {
    final String schema, generation, snapshotPath, manifestPath, deviceName, snapshotSha256;
    final long updatedAtMs, sizeBytes;
    final Manifest previous;
    private final JSONObject fields;

    private Manifest(JSONObject o, boolean prior) throws IOException {
      fields = o;
      boolean legacy = !o.has("schema") || "lumapocket.cloud.v1".equals(o.opt("schema"));
      if ((!legacy && !SCHEMA.equals(o.opt("schema"))) ||
          (o.has("format") && !"age-v1".equals(o.opt("format")))) throw invalid();
      String gen = prior ? "previousGeneration" : "generation";
      boolean fixed = legacy || (prior && o.isNull(gen));
      generation = fixed ? null : o.optString(gen, "");
      schema = fixed ? "lumapocket.cloud.v1" : SCHEMA;
      snapshotPath = fixed ? SNAPSHOT : "snapshots/" + generation + ".lpenv";
      manifestPath = fixed ? null : "manifests/" + generation + ".json";
      if (!fixed && (!generation.matches("[0-9]{10,16}-[0-9a-f]{8}") ||
          (!prior && !manifestPath.equals(o.opt("manifestPath"))))) throw invalid();
      if ((!legacy || o.has("snapshotPath")) && !snapshotPath.equals(o.opt(prior ? "previousSnapshotPath" : "snapshotPath"))) throw invalid();
      if (!prior && o.has("sha256") && o.has("snapshotSha256") &&
          !Objects.equals(o.opt("sha256"), o.opt("snapshotSha256"))) throw invalid();
      Object digest = o.opt(prior ? "previousSha256" : o.has("sha256") ? "sha256" : "snapshotSha256");
      Object size = o.opt(prior ? "previousSizeBytes" : "sizeBytes");
      if (!(digest instanceof String) || !((String) digest).matches("[0-9a-fA-F]{64}") ||
          !(size instanceof Long || size instanceof Integer)) throw invalid();
      snapshotSha256 = ((String) digest).toLowerCase(Locale.ROOT);
      sizeBytes = ((Number) size).longValue();
      updatedAtMs = prior ? (fixed ? 0 : Long.parseLong(generation.split("-")[0])) : o.optLong("updatedAtMs", 0);
      deviceName = prior ? "上一份备份" : o.optString("deviceName", "");
      if (sizeBytes < 1 || sizeBytes > MAX_OBJECT || updatedAtMs < 0 || deviceName.length() > 512) throw invalid();
      previous = !legacy && !prior && (!o.isNull("previousSnapshotPath") || !o.isNull("previousGeneration")
          || !o.isNull("previousSha256") || !o.isNull("previousSizeBytes")) ? new Manifest(o, true) : null;
      if (previous != null && snapshotPath.equals(previous.snapshotPath)) throw invalid();
    }

    private static IOException invalid() { return new Failure(Problem.UNSUPPORTED); }
    byte[] encode() { return fields.toString().getBytes(UTF_8); }
    static Manifest decode(byte[] raw) throws IOException {
      if (raw == null || raw.length > 65536) throw invalid();
      try { return new Manifest(parse(raw), false); }
      catch (IOException malformed) { throw invalid(); }
    }

    static Manifest prepare(JSONObject bundle, String device, String node, byte[] data, Manifest old) throws IOException {
      long time = System.currentTimeMillis();
      String id = time + "-" + UUID.randomUUID().toString().substring(0, 8);
      String digest = sha256(data);
      int envs = bundle.optJSONArray("environments").length();
      int vault = bundle.optJSONArray("vault") == null ? 0 : bundle.optJSONArray("vault").length();
      int quota = old == null ? 0 : old.fields.optInt("aiQuotaCount", 0);
      JSONObject summary = J.obj("environments", envs, "vaultCount", vault, "aiQuotaCount", quota, "nodeId", node);
      JSONObject o = J.obj("schema", SCHEMA, "version", 2, "format", "age-v1", "updatedAtMs", time,
          "deviceName", device, "nodeId", node, "generation", id, "snapshotPath", "snapshots/" + id + ".lpenv",
          "manifestPath", "manifests/" + id + ".json", "sha256", digest, "snapshotSha256", digest,
          "sizeBytes", data.length, "envCount", envs, "vaultCount", vault, "aiQuotaCount", quota, "summary", summary,
          "previousGeneration", old == null || old.generation == null ? JSONObject.NULL : old.generation,
          "previousSnapshotPath", old == null ? null : old.snapshotPath,
          "previousSha256", old == null ? null : old.snapshotSha256, "previousSizeBytes", old == null ? null : old.sizeBytes);
      return new Manifest(o, false);
    }
  }

  private static JSONObject parse(byte[] bytes) throws IOException {
    return WireJson.objectFromBytes(bytes);
  }

  private final Config config;
  private final boolean s3;
  private final String root, prefix;
  Manifest lastManifest;
  boolean recoveredPrevious;
  Problem recoveryCause;
  private String pointerEtag;
  private String mergedBase;
  void requireBase(String value) { mergedBase=value; }
  // A previous Manifest retains the complete pointer in fields, including both generations.
  // Pin the exact pair and failure kind. Legacy repair/<generation>/<digest> cannot authorize repair.
  static String restoreBase(Manifest m, Problem cause) throws IOException {
    if (cause == null) return version(m);
    if (!cause.allowsFallback()) throw new Conflict();
    return "repair/" + cause.name() + "/" + sha256(m.encode());
  }
  static String version(Manifest m) {
    return m==null ? "" : (m.generation==null?"v1":m.generation)+"/"+m.snapshotSha256;
  }
  static void validateBundle(JSONObject bundle) throws IOException {
    try {
      String raw=bundle.toString();
      BundleLimits.checkRaw(raw);
      new RestorePlan("validate",WireJson.object(raw));
    } catch (BundleLimits.TooLarge limit) { throw limit; }
    catch (Exception invalid) { throw new Failure(Problem.STRUCTURE); }
  }

  // Match the desktop's Unicode White_Space check. Never silently trim a secret.
  private static boolean edgeSpace(char c) {
    return Character.isSpaceChar(c) || (c >= '\t' && c <= '\r') || c == 0x85;
  }

  CloudSyncClient(Config c) throws IOException {
    config = c;
    s3 = PROVIDER_S3.equals(c.provider);
    URI uri;
    try { uri = new URI(c.endpointUrl); }
    catch (URISyntaxException invalid) { throw new IOException("Invalid endpoint"); }
    String host = uri.getHost();
    // Plain HTTP is reserved for local loopback.
    boolean local = "localhost".equals(host) || "127.0.0.1".equals(host);
    if (c.autoSyncEnabled && !"https".equals(uri.getScheme())) throw new IOException("HTTPS required");
    if (host == null || uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
        || !("https".equals(uri.getScheme()) || (local && "http".equals(uri.getScheme())))
        || c.passphrase.length == 0 || edgeSpace(c.passphrase[0])
        || edgeSpace(c.passphrase[c.passphrase.length - 1]) || (!s3 && !PROVIDER_WEBDAV.equals(c.provider))
        || (s3 && (!c.bucket.matches("[a-zA-Z0-9][a-zA-Z0-9.-]*") || !c.region.matches("[a-z0-9-]+")
            || !c.accessKeyId.matches("[A-Za-z0-9_-]+") || c.secretAccessKey.length == 0))
        || (!s3 && (c.username.contains(":") || c.username.isEmpty() || c.password.length == 0))) {
      throw new IOException("Invalid configuration");
    }
    root = uri.getScheme() + "://" + uri.getRawAuthority() + path(uri.getPath()) + (s3 ? "/" + c.bucket : "");
    prefix = path(c.basePath) + "/";
  }

  private static String path(String value) throws IOException {
    StringBuilder result = new StringBuilder();
    for (String segment : value.split("/")) {
      if (".".equals(segment) || "..".equals(segment)) throw new IOException("Invalid path");
      if (!segment.isEmpty()) result.append('/').append(encode(segment));
    }
    return result.toString();
  }

  private static final String HEX = "0123456789abcdef";

  private static String encode(String value) {
    StringBuilder out = new StringBuilder();
    for (byte b : value.getBytes(UTF_8)) {
      int n = b & 255;
      if (n >= 'a' && n <= 'z' || n >= 'A' && n <= 'Z' || n >= '0' && n <= '9' || "-_.~".indexOf(n) >= 0) {
        out.append((char) n);
      } else {
        out.append('%').append(Character.toUpperCase(HEX.charAt(n >> 4)))
            .append(Character.toUpperCase(HEX.charAt(n & 15)));
      }
    }
    return out.toString();
  }

  private static String hex(byte[] bytes) {
    StringBuilder out = new StringBuilder(bytes.length * 2);
    for (byte b : bytes) out.append(HEX.charAt((b & 255) >> 4)).append(HEX.charAt(b & 15));
    return out.toString();
  }

  static String sha256(byte[] data) throws IOException {
    try { return hex(MessageDigest.getInstance("SHA-256").digest(data)); }
    catch (NoSuchAlgorithmException unavailable) { throw new IOException("SHA-256 unavailable"); }
  }

  private static byte[] hmac(byte[] key, String message) throws IOException {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key, "HmacSHA256"));
      return mac.doFinal(message.getBytes(UTF_8));
    } catch (GeneralSecurityException unavailable) {
      throw new IOException("HMAC unavailable");
    } finally { Arrays.fill(key, (byte) 0); }
  }

  static byte[] signingKey(String secret, String date, String region) throws IOException {
    char[] chars = secret.toCharArray();
    try { return signingKey(chars, date, region); }
    finally { Arrays.fill(chars, '\0'); }
  }

  private static byte[] combine(String prefix, char[] secret) {
    char[] chars = Arrays.copyOf(prefix.toCharArray(), prefix.length() + secret.length);
    System.arraycopy(secret, 0, chars, prefix.length(), secret.length);
    try { return AgeV1Codec.charsToUtf8(chars); }
    finally { Arrays.fill(chars, '\0'); }
  }

  private static byte[] signingKey(char[] secret, String date, String region) throws IOException {
    return hmac(hmac(hmac(hmac(combine("AWS4", secret), date), region), "s3"), "aws4_request");
  }

  static final class Signature {
    final String canonical, stringToSign, authorization;
    Signature(String request, String input, String auth) {
      canonical = request;
      stringToSign = input;
      authorization = auth;
    }
  }

  /** The path is the already encoded raw path sent on the wire. Query keys and values are decoded. */
  static Signature signAwsV4(Config c, String method, String rawPath, Map<String, String> query,
      Map<String, String> headers) throws IOException {
    SortedMap<String, String> normalized = new TreeMap<>();
    for (Map.Entry<String, String> h : headers.entrySet()) {
      normalized.put(h.getKey().toLowerCase(Locale.ROOT), h.getValue().trim().replaceAll("\\s+", " "));
    }
    SortedMap<String, String> params = new TreeMap<>();
    for (Map.Entry<String, String> q : query.entrySet()) params.put(encode(q.getKey()), encode(q.getValue()));
    StringJoiner pairs = new StringJoiner("&");
    params.forEach((k, v) -> pairs.add(k + "=" + v));
    String names = String.join(";", normalized.keySet());
    StringBuilder lines = new StringBuilder();
    normalized.forEach((k, v) -> lines.append(k).append(':').append(v).append('\n'));
    String canonical = method + "\n" + rawPath + "\n" + pairs + "\n" + lines + "\n" + names
        + "\n" + normalized.get("x-amz-content-sha256");
    String stamp = normalized.get("x-amz-date"), date = stamp.substring(0, 8);
    String scope = date + "/" + c.region + "/s3/aws4_request";
    String input = "AWS4-HMAC-SHA256\n" + stamp + "\n" + scope + "\n" + sha256(canonical.getBytes(UTF_8));
    String signature = hex(hmac(signingKey(c.secretAccessKey, date, c.region), input));
    return new Signature(canonical, input, "AWS4-HMAC-SHA256 Credential=" + c.accessKeyId + "/" + scope
        + ", SignedHeaders=" + names + ", Signature=" + signature);
  }

  private String basic() {
    byte[] raw = combine(config.username + ":", config.password);
    try { return "Basic " + Base64.getEncoder().encodeToString(raw); }
    finally { Arrays.fill(raw, (byte) 0); }
  }

  private static String authority(URL url) {
    return url.getHost().toLowerCase(Locale.ROOT) +
        (url.getPort() < 0 || url.getPort() == url.getDefaultPort() ? "" : ":" + url.getPort());
  }

  // HttpURLConnection rejects DAV verbs. We need only the status, so request a single-use connection.
  private int dav(String method, String suffix) throws IOException {
    URL url = new URL(root + suffix);
    int port = url.getPort() < 0 ? url.getDefaultPort() : url.getPort();
    try (Socket socket = new Socket()) {
      socket.connect(new InetSocketAddress(url.getHost(), port), TIMEOUT);
      socket.setSoTimeout(TIMEOUT);
      Socket channel = socket;
      if ("https".equals(url.getProtocol())) {
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket tls = (SSLSocket) factory.createSocket(socket, url.getHost(), port, true);
        SSLParameters params = tls.getSSLParameters();
        params.setEndpointIdentificationAlgorithm("HTTPS");
        tls.setSSLParameters(params);
        tls.startHandshake();
        channel = tls;
      }
      try (Socket active = channel) {
        String request = method + " " + url.getPath() + " HTTP/1.1\r\nHost: " + authority(url)
            + "\r\nAuthorization: " + basic() + "\r\nDepth: 0\r\nConnection: close\r\nContent-Length: 0\r\n\r\n";
        active.getOutputStream().write(request.getBytes(UTF_8));
        BufferedInputStream in = new BufferedInputStream(active.getInputStream());
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < 1024; i++) {
          int ch = in.read();
          if (ch == '\n' && line.toString().matches("HTTP/1\\.[01] [0-9]{3} .*\\r")) {
            return Integer.parseInt(line.substring(9, 12));
          }
          if (ch < 0 || ch == '\n') break;
          line.append((char) ch);
        }
        throw new IOException("Invalid DAV response");
      }
    } catch (IOException failed) {
      throw new Failure(Problem.TRANSPORT);
    }
  }

  private byte[] request(String method, String object, byte[] payload, boolean allowMissing) throws IOException {
    return request(method, object, payload, allowMissing, null);
  }

  private byte[] request(String method, String object, byte[] payload, boolean allowMissing, String condition)
      throws IOException {
    try {
      return exchange(method, object, payload, allowMissing, condition);
    } catch (Failure | Conflict | BundleLimits.TooLarge known) {
      throw known;
    } catch (IOException interrupted) {
      throw new Failure(Problem.TRANSPORT);
    }
  }

  private byte[] exchange(String method, String object, byte[] payload, boolean allowMissing, String condition)
      throws IOException {
    URL url = new URL(root + prefix + object);
    HttpURLConnection connection = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
    try {
      connection.setConnectTimeout(TIMEOUT);
      connection.setReadTimeout(TIMEOUT);
      connection.setInstanceFollowRedirects(false);
      connection.setUseCaches(false);
      connection.setRequestMethod(method);
      connection.setRequestProperty("Accept-Encoding", "identity");
      if (condition != null) connection.setRequestProperty("*".equals(condition) ? "If-None-Match" : "If-Match", condition);
      if (s3) {
        String hash = sha256(payload), stamp = DATE.format(Instant.now());
        connection.setRequestProperty("x-amz-date", stamp);
        connection.setRequestProperty("x-amz-content-sha256", hash);
        Signature signature = signAwsV4(config, method, url.getPath(), Collections.emptyMap(),
            Map.of("host", authority(url), "x-amz-content-sha256", hash, "x-amz-date", stamp));
        connection.setRequestProperty("Authorization", signature.authorization);
      } else {
        connection.setRequestProperty("Authorization", basic());
      }
      if ("PUT".equals(method)) {
        connection.setRequestProperty("Content-Type", object.endsWith(".json") ? "application/json" : "application/octet-stream");
        connection.setDoOutput(true);
        connection.setFixedLengthStreamingMode(payload.length);
        try (OutputStream out = connection.getOutputStream()) { out.write(payload); }
      }
      int status = connection.getResponseCode();
      if (status == 412) throw new Conflict();
      if ("GET".equals(method) && INDEX.equals(object)) {
        String tag = connection.getHeaderField("ETag");
        pointerEtag = tag != null && tag.startsWith("\"") && tag.endsWith("\"") ? tag : null;
      }
      if (allowMissing && status == 404) return null;
      if (status < 200 || status >= 300) throw statusFailure(status);
      if (!"GET".equals(method)) return EMPTY;
      if (status != 200 || connection.getHeaderField("Content-Range") != null)
        throw new Failure(Problem.TRANSPORT);
      try (InputStream in = connection.getInputStream()) {
        long declared = connection.getContentLengthLong();
        byte[] body;
        if (object.endsWith(".json")) body = J.read(in, 65536);
        else {
          if (declared > MAX_OBJECT) throw new BundleLimits.TooLarge(BundleLimits.Layer.CIPHERTEXT);
          try (BundleLimits.Buffer buffer = new BundleLimits.Buffer(BundleLimits.Layer.CIPHERTEXT)) {
            byte[] chunk = new byte[16384];
            for (int n; (n = in.read(chunk)) >= 0;) buffer.write(chunk, 0, n);
            body = buffer.copy();
          }
        }
        if (declared >= 0 && declared != body.length) throw new Failure(Problem.TRANSPORT);
        return body;
      }
    } finally { connection.disconnect(); }
  }

  Manifest testConnection() throws IOException {
    if (s3) {
      if (request("HEAD", INDEX, EMPTY, true) == null) return null;
    } else {
      int status = dav("PROPFIND", prefix);
      if (status == 404) return null;
      if (status != 200 && status != 207) throw statusFailure(status);
    }
    byte[] info = request("GET", INDEX, EMPTY, true);
    return info == null ? null : Manifest.decode(info);
  }

  /** The phone only carries the sealed envelope. It never opens the inner account pool. */
  static JSONObject sealedPool(JSONObject bundle) throws IOException {
    if (!bundle.has("aiQuotaPool")) return null;
    JSONObject pool = bundle.optJSONObject("aiQuotaPool");
    if (pool == null || pool.length() != 2 || !"age-v1".equals(pool.opt("format"))
        || !(pool.opt("ciphertext") instanceof String)) throw new IOException("Unsupported encrypted pool");
    String encoded = pool.optString("ciphertext","");
    try {
      byte[] value = Base64.getDecoder().decode(encoded);
      if (!Base64.getEncoder().encodeToString(value).equals(encoded) || !AgeV1Codec.isAgeV1File(value))
        throw new IOException("Invalid encrypted pool");
      return pool;
    } catch (IllegalArgumentException invalid) { throw new IOException("Invalid encrypted pool"); }
  }

  Manifest uploadSnapshot(JSONObject bundle, String device) throws IOException {
    return uploadSnapshot(bundle, device, "");
  }

  Manifest uploadSnapshot(JSONObject bundle, String device, String node) throws IOException {
    if (recoveredPrevious || (mergedBase != null && mergedBase.startsWith("repair/")))
      throw new Failure(Problem.CONFIRM_REPAIR);
    return publish(bundle, device, node, false);
  }

  Manifest repairSnapshot(JSONObject bundle, String device, String node) throws IOException {
    if (mergedBase == null || !mergedBase.startsWith("repair/")) throw new Conflict();
    return publish(bundle, device, node, true);
  }

  private void requireStillDamaged(Manifest head) throws IOException {
    if (head == null || head.previous == null) throw new Conflict();
    try {
      downloadAndVerifySnapshot(head);
    } catch (Failure failure) {
      if (!failure.problem.allowsFallback()) throw failure;
      if (!restoreBase(head, failure.problem).equals(mergedBase)) throw new Conflict();
      return;
    }
    throw new Conflict(); // The current object recovered. It must be merged before any upload.
  }

  private Manifest publish(JSONObject bundle, String device, String node, boolean repairing) throws IOException {
    if (!LumaLinkProtocol.SCHEMA_BUNDLE_V2.equals(bundle.opt("schema")) || bundle.optJSONArray("environments") == null)
      throw new IOException("Invalid bundle");
    byte[] index = request("GET", INDEX, EMPTY, true);
    String condition = index == null ? "*" : pointerEtag;
    Manifest head = index == null ? null : Manifest.decode(index);
    if (index != null && (condition == null || !condition.matches("\"[^\\x00-\\x20\\x7f\"]*\""))) throw new Conflict();
    if (repairing) requireStillDamaged(head);
    else if (mergedBase != null && !mergedBase.equals(version(head))) throw new Conflict();
    Manifest old = repairing ? head.previous : head;
    JSONObject pool = sealedPool(bundle);
    if (index != null) {
      // An unknown format, stale manifest or wrong passphrase must never erase an existing backup.
      pool = sealedPool(downloadAndVerifySnapshot(old));
    } else if (request("GET", SNAPSHOT, EMPTY, true) != null) {
      throw new IOException("Incomplete remote snapshot");
    }
    try {
      JSONObject outgoing = new JSONObject();
      for (Iterator<String> keys = bundle.keys(); keys.hasNext();) {
        String key = keys.next();
        outgoing.put(key, bundle.get(key));
      }
      outgoing.put("aiQuotaPool", pool);
      bundle = outgoing;
    } catch (JSONException invalid) { throw new IOException("Invalid bundle"); }
    validateBundle(bundle);
    byte[] compressed = BundleLimits.compress(bundle.toString());
    byte[] encrypted;
    try { encrypted = AgeV1Codec.encryptWithPassphrase(compressed, config.passphrase); }
    finally { Arrays.fill(compressed, (byte) 0); }
    Manifest info = Manifest.prepare(bundle, device, node, encrypted, old);
    if (!s3) {
      for (int i = 1; i < prefix.length(); i++) {
        if (prefix.charAt(i) != '/') continue;
        String dir = prefix.substring(0, i + 1);
        int status = dav("MKCOL", dir);
        if (status == 201 || status == 405) continue;
        if (status == 301 || status == 409) {
          int probe = dav("PROPFIND", dir);
          if (probe == 200 || probe == 207) continue;
        }
        throw statusFailure(status);
      }
      for (String sub : List.of("snapshots/", "manifests/")) {
        int status = dav("MKCOL", prefix + sub);
        if (status != 201 && status != 405 && !List.of(200, 207).contains(dav("PROPFIND", prefix + sub)))
          throw statusFailure(status);
      }
    }
    // Immutable uploads first. The pointer is the only publication point.
    request("PUT", info.snapshotPath, encrypted, false, "*");
    verify(info, request("GET", info.snapshotPath, EMPTY, false));
    byte[] raw = info.encode();
    request("PUT", info.manifestPath, raw, false, "*");
    if (!Arrays.equals(raw, request("GET", info.manifestPath, EMPTY, false)))
      throw new IOException("Archive verification failed");
    if (!Arrays.equals(index, request("GET", INDEX, EMPTY, true))) throw new Conflict();
    // Restoring a missing or damaged object does not necessarily change the pointer ETag.
    if (repairing) requireStillDamaged(head);
    try {
      request("PUT", INDEX, raw, false, condition);
    } catch (Conflict conflict) {
      throw conflict;
    } catch (IOException uncertain) {
      if (!Arrays.equals(raw, request("GET", INDEX, EMPTY, false))) throw uncertain;
      return info;
    }
    if (!Arrays.equals(raw, request("GET", INDEX, EMPTY, false))) throw new Conflict();
    // As on desktop, retain every immutable generation until a cross-writer lease exists.
    return info;
  }

  JSONObject downloadAndVerifySnapshot() throws IOException {
    lastManifest = null;
    recoveredPrevious = false;
    recoveryCause = null;
    Manifest current = Manifest.decode(request("GET", INDEX, EMPTY, false));
    try {
      JSONObject bundle = downloadAndVerifySnapshot(current);
      lastManifest = current;
      return bundle;
    } catch (Failure failed) {
      if (current.previous == null || !failed.problem.allowsFallback()) throw failed;
      JSONObject bundle = downloadAndVerifySnapshot(current.previous);
      lastManifest = current.previous;
      recoveryCause = failed.problem;
      recoveredPrevious = true;
      return bundle;
    }
  }

  private byte[] verified(Manifest info) throws IOException {
    byte[] bytes = request("GET", info.snapshotPath, EMPTY, false);
    verify(info, bytes);
    return bytes;
  }

  private static void verify(Manifest info, byte[] encrypted) throws IOException {
    // A close-delimited response can end early without an IOException. Never bless a short read.
    if (encrypted.length != info.sizeBytes) throw new Failure(Problem.TRANSPORT);
    if (!sha256(encrypted).equals(info.snapshotSha256)) throw new Failure(Problem.DIGEST);
  }

  private JSONObject downloadAndVerifySnapshot(Manifest info) throws IOException {
    byte[] encrypted = verified(info);
    byte[] compressed;
    try { compressed = AgeV1Codec.decryptWithPassphrase(encrypted, config.passphrase); }
    catch (IOException cannotUnlock) { throw new Failure(Problem.UNLOCK); }
    try {
      byte[] raw = BundleLimits.expand(compressed);
      try {
        JSONObject bundle = parse(raw);
        if (bundle.has("schema") && !LumaLinkProtocol.SCHEMA_BUNDLE_V2.equals(bundle.opt("schema")))
          throw new Failure(Problem.UNSUPPORTED);
        try { sealedPool(bundle); }
        catch (IOException unknownPool) { throw new Failure(Problem.UNSUPPORTED); }
        validateBundle(bundle);
        return bundle;
      } finally { Arrays.fill(raw, (byte) 0); }
    } catch (Failure | BundleLimits.TooLarge known) {
      throw known;
    } catch (IOException malformed) {
      // Only authenticated, local gzip / JSON validation reaches this branch.
      throw new Failure(Problem.STRUCTURE);
    } finally { Arrays.fill(compressed, (byte) 0); }
  }
}
