package local.pocketchat;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

/**
 * Pure-JVM host test for Mobile evening roll-call crypto, address normalization,
 * cookie bundle parsing, vacation/location-pool/jitter, and full loopback HTTP mock
 * (cookie login, off-campus SSO + SMS 2FA with Csrf-Key/Csrf-Value verification,
 * init, check FPosition shape, currentTimestamp, and clockIn).
 */
public final class RollCallProtocolTest {
  public static void main(String[] args) throws Exception {
    testCrypto();
    testAddressNormalization();
    testCookieBundle();
    testVacationAndLocationPool();
    testEndToEndLoopbackHttp();
    System.out.println("PASS RollCallProtocolTest (all crypto, address, cookie, pool, SSO/SMS, check & clockIn assertions)");
  }

  private static void assertEq(Object actual, Object expected, String msg) {
    if (actual == null ? expected != null : !actual.equals(expected)) {
      throw new AssertionError(msg + ": expected=[" + expected + "] actual=[" + actual + "]");
    }
  }

  private static void assertTrue(boolean cond, String msg) {
    if (!cond) throw new AssertionError(msg);
  }

  private static void testCrypto() throws Exception {
    assertEq(RollCallCrypto.md5Hex(new byte[0]), "d41d8cd98f00b204e9800998ecf8427e", "md5 empty");
    assertEq(RollCallCrypto.md5Hex("abc".getBytes(StandardCharsets.UTF_8)), "900150983cd24fb0d6963f7d28e17f72", "md5 abc");
    assertEq(RollCallCrypto.escapeNonAscii("{\"city\":\"福州\"}"), "{\"city\":\"\\u798f\\u5dde\"}", "escape non-ascii");

    String json = "{\"city\":\"福州\",\"ok\":true}";
    String cipher = RollCallCrypto.encryptParamsJson(json);
    String plain = RollCallCrypto.decryptParams(cipher);
    assertEq(plain, "{\"city\":\"\\u798f\\u5dde\",\"ok\":true}", "AES-CBC round-trip");

    assertEq(RollCallCrypto.percentEncode("a+b/c="), "a%2Bb%2Fc%3D", "percent encode");
    assertEq(RollCallCrypto.encodeParam("a+b="), "a%252Bb%253D", "double encode");

    byte[] ecb = RollCallCrypto.encryptEcbBlock("0123456789abcdef".getBytes(StandardCharsets.US_ASCII), "hello".getBytes(StandardCharsets.UTF_8));
    assertEq(ecb.length, 16, "AES-ECB block len");

    String[] csrf = RollCallCrypto.generateCsrfHeaders();
    assertEq(csrf[0].length(), 32, "csrf key len");
    assertEq(csrf[1], RollCallCrypto.computeCsrfValue(csrf[0]), "csrf val match");
  }

  private static void testAddressNormalization() {
    String canonical = "旗山校区 福建省福州市闽侯县乌龙江北大道2号靠近福州大学旗山校区生活区X号楼";
    assertEq(RollCallModel.normalizeActualLocation(canonical), canonical, "canonical idempotent");
    String dup = "旗山校区 福建省福州市闽侯县上街镇福州大学旗山校区生活区X号楼靠近福州大学旗山校区生活区X号楼";
    assertEq(
        RollCallModel.normalizeActualLocation(dup),
        "旗山校区 福建省福州市闽侯县上街镇福州大学旗山校区生活区X号楼",
        "dedupe near clause");
    String missingCampus = "福建省福州市闽侯县闽侯县乌龙江北大道2号";
    assertEq(
        RollCallModel.normalizeActualLocation(missingCampus),
        "旗山校区 福建省福州市闽侯县乌龙江北大道2号",
        "add campus & collapse adjacent repeat");
  }

  private static void testCookieBundle() throws Exception {
    assertTrue(RollCallAuth.parseCookieBundle("Cookie: a=1; SESSION=abc-123").startsWith("SESSION=abc-123"), "header");
    assertTrue(RollCallAuth.parseCookieBundle("[{\"name\":\"x\",\"value\":\"1\"},{\"name\":\"SESSION\",\"value\":\"tok9\"}]").startsWith("SESSION=tok9"), "json");
    assertEq(RollCallAuth.parseCookieBundle("#HttpOnly_sso.fzu.edu.cn\tFALSE\t/\tTRUE\t0\tSESSION\tnets123"), "SESSION=nets123", "netscape");
    assertEq(RollCallAuth.parseCookieBundle("0f1e2d3c-4b5a-6789-abcd-ef0123456789"), "SESSION=0f1e2d3c-4b5a-6789-abcd-ef0123456789", "bare uuid");
  }

  private static void testVacationAndLocationPool() throws Exception {
    List<RollCallModel.VacationRange> skips = Collections.singletonList(
        new RollCallModel.VacationRange("寒假", "2026-01-15", "2026-02-25"));
    List<RollCallModel.LocationItem> pool = Arrays.asList(
        new RollCallModel.LocationItem("119.20463", "26.04920", "旗山校区 福建省福州市闽侯县乌龙江北大道2号靠近A楼", 1.0),
        new RollCallModel.LocationItem("119.20510", "26.04880", "旗山校区 福建省福州市闽侯县乌龙江北大道2号靠近B楼", 3.0));
    RollCallModel.Config cfg = new RollCallModel.Config(
        true, "2220001", "pw", "tok", "", "", "", "", pool, 150.0,
        RollCallModel.ScheduleConfig.defaults(), skips, RollCallModel.NotifyConfig.defaults(), 0L);

    assertEq(RollCallClient.matchedVacation(cfg, LocalDate.of(2026, 2, 1)), "寒假", "vacation hit");
    assertEq(RollCallClient.matchedVacation(cfg, LocalDate.of(2026, 3, 1)), null, "vacation miss");

    RollCallClient.ResolvedPlace p = RollCallClient.resolveLocation(cfg, () -> 0.8);
    assertEq(p.label, "locations[1]", "weighted pool pick");
    double[] pt = RollCallClient.jitterLocation(p.lon, p.lat, 150.0, () -> 0.25);
    assertTrue(Math.abs(pt[0] - p.lon) < 0.005 && Math.abs(pt[1] - p.lat) < 0.005, "jitter bounds");
  }

  private static void testEndToEndLoopbackHttp() throws Exception {
    AtomicInteger clockInCount = new AtomicInteger(0);
    HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    int port = srv.getAddress().getPort();
    String base = "http://127.0.0.1:" + port;

    srv.createContext("/login", ex -> {
      String method = ex.getRequestMethod();
      String cookie = ex.getRequestHeaders().getFirst("Cookie");
      String body = readAll(ex.getRequestBody());
      if ("GET".equals(method)) {
        if (cookie != null && cookie.contains("SESSION=valid-cookie-session")) {
          ex.getResponseHeaders().add("Location", "/cb?token=COOKIE1234567890ABCDEFGHIJ");
          ex.sendResponseHeaders(302, -1);
        } else {
          String croypto = Base64.getEncoder().encodeToString("0123456789abcdef".getBytes(StandardCharsets.US_ASCII));
          String html = "<html><p id=\"login-croypto\">" + croypto + "</p><p id=\"login-page-flowkey\">flow-1</p></html>";
          ex.getResponseHeaders().add("Set-Cookie", "SESSION=preauth; Path=/");
          sendText(ex, 200, html);
        }
      } else if ("POST".equals(method)) {
        if (body.contains("type=UsernamePassword")) {
          String html = "<html><p id=\"sso-second\">true</p><p id=\"second-auth-tip\">校外IP请短信验证</p>"
              + "<p id=\"phone-number\">13800138000</p><p id=\"second-auth-user-id\">2220001</p>"
              + "<p id=\"login-page-flowkey\">flow-sms-2</p></html>";
          sendText(ex, 200, html);
        } else if (body.contains("type=smsLogin") && body.contains("password=654321")) {
          ex.getResponseHeaders().add("Location", "/auth?token=SMSTOKEN9876543210ABCDEFG");
          ex.sendResponseHeaders(302, -1);
        } else {
          sendText(ex, 401, "bad");
        }
      }
      ex.close();
    });

    srv.createContext("/api/protected/sms/publicNoToken/sendSmsCode", ex -> {
      String k = ex.getRequestHeaders().getFirst("Csrf-Key");
      String v = ex.getRequestHeaders().getFirst("Csrf-Value");
      if (k == null || !RollCallCrypto.computeCsrfValue(k).equals(v)) {
        sendText(ex, 401, "{\"code\":401,\"message\":\"Unauthorized\"}");
      } else {
        sendText(ex, 200, "{\"code\":200,\"data\":{\"result\":true,\"sendInterval\":60,\"expireTime\":300}}");
      }
      ex.close();
    });

    srv.createContext("/api/protected/sms/checkTokenResult", ex -> {
      String body = readAll(ex.getRequestBody());
      if (body.contains("654321")) sendText(ex, 200, "{\"code\":200,\"data\":true}");
      else sendText(ex, 200, "{\"code\":412,\"data\":{\"errorCode\":1320009}}");
      ex.close();
    });

    srv.createContext("/livecloud/project/fzu/attn/init.action", ex -> {
      String fpos = "{\\\"range\\\":[{\\\"id\\\":\\\"c1\\\",\\\"points\\\":[]}],\\\"mapType\\\":\\\"amap\\\"}";
      String resp = "{\"success\":true,\"code\":1,\"data\":{\"userData\":{\"FState\":\"未签到\",\"FDefaultCampus\":\"c1\",\"FCollUnit\":\"u1\",\"FWay\":1},"
          + "\"paramsData\":{\"FStartTime\":\"21:30\",\"FEndTime\":\"23:59\",\"FLateTime\":\"23:59\"},"
          + "\"schoolData\":[{\"FPosition\":\"" + fpos + "\"}]}}";
      sendText(ex, 200, resp);
      ex.close();
    });

    srv.createContext("/livecloud/project/fzu/attn/check.action", ex -> {
      String q = ex.getRequestURI().getRawQuery();
      String rawParam = q != null && q.startsWith("param=") ? q.substring(6) : "";
      String once = URLDecoder.decode(rawParam, "UTF-8");
      String cipher = URLDecoder.decode(once, "UTF-8");
      try {
        String plain = RollCallCrypto.decryptParams(cipher);
        JSONObject o = new JSONObject(plain);
        String range = o.optString("range", "");
        if (range.startsWith("{") && range.contains("\"mapType\":\"amap\"")) {
          sendText(ex, 200, "{\"success\":true,\"code\":1,\"data\":[{\"id\":\"c1\",\"name\":\"旗山校区\"}]}");
        } else {
          sendText(ex, 200, "{\"success\":false,\"code\":0,\"msg\":\"bad range shape\"}");
        }
      } catch (Exception e) {
        sendText(ex, 500, e.getMessage());
      }
      ex.close();
    });

    srv.createContext("/livecloud/project/fzu/attn/currentTimestamp.action", ex -> {
      sendText(ex, 200, "{\"success\":true,\"code\":1,\"data\":{\"timestamp\":1767015000000}}");
      ex.close();
    });

    srv.createContext("/livecloud/project/fzu/attn/clockIn.action", ex -> {
      clockInCount.incrementAndGet();
      sendText(ex, 200, "{\"success\":true,\"code\":1,\"data\":{\"attn\":{\"ok\":true}}}");
      ex.close();
    });

    srv.start();
    try {
      String cookieTok = RollCallAuth.cookieLoginAt(base + "/login", base + "/cb", "SESSION=valid-cookie-session");
      assertEq(cookieTok, "COOKIE1234567890ABCDEFGHIJ", "cookie exchange token");

      RollCallAuth.AuthOutcome out = RollCallAuth.startSsoLoginAt(base + "/login", base + "/cb", "2220001", "pw123");
      assertTrue(out.pendingSms != null, "expected off-campus SMS 2FA");
      assertEq(out.pendingSms.phoneMasked(), "138****8000", "masked phone");
      RollCallAuth.SmsSendResult send = out.pendingSms.sendCode();
      assertEq(send.intervalSecs, 60, "sms send interval");
      String smsTok = out.pendingSms.verifyCode("654321");
      assertEq(smsTok, "SMSTOKEN9876543210ABCDEFG", "sms verified token");

      RollCallClient client = new RollCallClient(base, smsTok);
      RollCallClient.ParsedPlan plan = RollCallClient.parseInit(client.initPlan());
      assertTrue(plan.hasPlan && !plan.checked && plan.polygonCount == 1, "init plan parsed");

      RollCallModel.Config cfg = new RollCallModel.Config(
          true, "2220001", "pw123", smsTok, "", "119.20463", "26.04920",
          "福建省福州市闽侯县乌龙江北大道2号靠近福州大学旗山校区生活区X号楼",
          Collections.emptyList(), 50.0, RollCallModel.ScheduleConfig.defaults(),
          Collections.emptyList(), RollCallModel.NotifyConfig.defaults(), 0L);

      List<String> logs = new ArrayList<>();
      RollCallClient.CheckinOutcome res = RollCallClient.doCheckin(client, cfg, plan, () -> 0.25, logs);
      assertEq(res.campus, "c1", "campus id");
      assertEq(clockInCount.get(), 1, "clockIn called once");
    } finally {
      srv.stop(0);
    }
  }

  private static String readAll(InputStream is) throws java.io.IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[4096];
    int n;
    while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
    return new String(out.toByteArray(), StandardCharsets.UTF_8);
  }

  private static void sendText(com.sun.net.httpserver.HttpExchange ex, int status, String text) throws java.io.IOException {
    byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
    ex.sendResponseHeaders(status, bytes.length);
    try (OutputStream os = ex.getResponseBody()) {
      os.write(bytes);
    }
  }
}
