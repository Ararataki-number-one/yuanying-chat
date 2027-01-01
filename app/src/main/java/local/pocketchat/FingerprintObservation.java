package local.pocketchat;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Validates page-controlled self-test JSON and projects a saved receipt into a report snapshot. */
final class FingerprintObservation {
  private FingerprintObservation() {}

  private static final String[] REQUIRED = {"canvas", "webgl", "audio", "webrtc"};
  private static final String[] OPTIONAL = {"stealth", "offscreenCanvas", "clientRects"};

  private static boolean validState(String state) {
    return "page-observed".equals(state) || "unsupported".equals(state) || "failed".equals(state)
        || "not-requested".equals(state);
  }

  static boolean failed(JSONObject result, boolean restrictWorkers) {
    JSONObject observed = result.optJSONObject("fields");
    for (String name : REQUIRED) {
      if ("failed".equals(observed.optJSONObject(name).optString("state"))) return true;
    }
    if (!restrictWorkers) return false;
    JSONObject worker = result.optJSONObject("workerCreation");
    return worker == null || !"restrict".equals(worker.optString("mode"))
        || "failed".equals(worker.optString("state"));
  }

  static JSONObject parse(String raw) throws JSONException {
    if (raw == null || raw.length() > 32768) throw new JSONException("Self-test response size");
    JSONTokener outer = new JSONTokener(raw);
    Object decoded = outer.nextValue();
    JSONObject value;
    if (decoded instanceof String) {
      if (outer.nextClean() != 0) throw new JSONException("Self-test response trailing");
      JSONTokener inner = new JSONTokener((String) decoded);
      Object parsed = inner.nextValue();
      if (!(parsed instanceof JSONObject) || inner.nextClean() != 0)
        throw new JSONException("Self-test JSON differs");
      value = (JSONObject) parsed;
    } else if (decoded instanceof JSONObject && outer.nextClean() == 0) {
      value = (JSONObject) decoded;
    } else
      throw new JSONException("Self-test response missing");
    if (!Integer.valueOf(1).equals(value.opt("schema"))
        || !"document-start-frames".equals(value.optString("scope"))
        || !Boolean.FALSE.equals(value.opt("fingerprintProtectionVerified")))
      throw new JSONException("Self-test scope differs");
    JSONObject fields = value.getJSONObject("fields"), safe = new JSONObject();
    for (String name : REQUIRED) {
      JSONObject field = fields.getJSONObject(name);
      String status = field.getString("state");
      if (!validState(status)) throw new JSONException("Self-test field state differs");
      safe.put(name, J.obj("state", status));
    }
    for (String name : OPTIONAL) {
      JSONObject field = fields.optJSONObject(name);
      if (field != null) {
        String status = field.optString("state", "");
        if (validState(status)) safe.put(name, J.obj("state", status));
      }
    }
    JSONObject observed = J.obj(
        "schema", 1, "scope", "document-start-frames", "fingerprintProtectionVerified", false, "fields", safe);
    JSONObject env = value.optJSONObject("environment");
    if (env != null) {
      JSONObject safeEnv = new JSONObject();
      safeEnv.put("userAgent", trimStr(env, "userAgent", 320));
      safeEnv.put("platform", trimStr(env, "platform", 80));
      safeEnv.put("uaChAvailable", env.optBoolean("uaChAvailable", false));
      safeEnv.put("uaChPlatform", trimStr(env, "uaChPlatform", 64));
      safeEnv.put("uaChPlatformVersion", trimStr(env, "uaChPlatformVersion", 48));
      safeEnv.put("uaChModel", trimStr(env, "uaChModel", 64));
      safeEnv.put("uaChArchitecture", trimStr(env, "uaChArchitecture", 32));
      safeEnv.put("uaChBitness", trimStr(env, "uaChBitness", 16));
      safeEnv.put("uaChBrands", trimStr(env, "uaChBrands", 160));
      safeEnv.put("uaChMobile", env.optBoolean("uaChMobile", false));
      safeEnv.put("timezone", trimStr(env, "timezone", 80));
      safeEnv.put("tzOffsetMinutes", env.optInt("tzOffsetMinutes", -99999));
      safeEnv.put("intlLocale", trimStr(env, "intlLocale", 48));
      safeEnv.put("intlCalendar", trimStr(env, "intlCalendar", 48));
      safeEnv.put("locale", trimStr(env, "locale", 48));
      safeEnv.put("languages", trimStr(env, "languages", 160));
      safeEnv.put("webglContextAvailable", env.optBoolean("webglContextAvailable", false));
      safeEnv.put("webglVendor", trimStr(env, "webglVendor", 160));
      safeEnv.put("webglRenderer", trimStr(env, "webglRenderer", 220));
      safeEnv.put("webglMaxTextureSize", env.optInt("webglMaxTextureSize", 0));
      safeEnv.put("hardwareConcurrency", env.optInt("hardwareConcurrency", 0));
      safeEnv.put("deviceMemory", env.optDouble("deviceMemory", 0));
      safeEnv.put("maxTouchPoints", env.optInt("maxTouchPoints", 0));
      safeEnv.put("devicePixelRatio", env.optDouble("devicePixelRatio", 0));
      safeEnv.put("pointerFine", env.optBoolean("pointerFine", false));
      safeEnv.put("hoverHover", env.optBoolean("hoverHover", false));
      safeEnv.put("pointerCoarse", env.optBoolean("pointerCoarse", false));
      safeEnv.put("screenWidth", env.optInt("screenWidth", 0));
      safeEnv.put("screenHeight", env.optInt("screenHeight", 0));
      safeEnv.put("availHeight", env.optInt("availHeight", 0));
      safeEnv.put("colorDepth", env.optInt("colorDepth", 0));
      safeEnv.put("screenOrientation", trimStr(env, "screenOrientation", 32));
      safeEnv.put("webgpuAvailable", env.optBoolean("webgpuAvailable", false));
      safeEnv.put("webgpuChecked", env.optBoolean("webgpuChecked", false));
      safeEnv.put("webgpuVendor", trimStr(env, "webgpuVendor", 64));
      safeEnv.put("webgpuDescription", trimStr(env, "webgpuDescription", 180));
      safeEnv.put("batteryDesktopClean", env.optBoolean("batteryDesktopClean", false));
      safeEnv.put("batteryChecked", env.optBoolean("batteryChecked", false));
      safeEnv.put("rangeClientRectsOk", env.optBoolean("rangeClientRectsOk", false));
      safeEnv.put("measureTextOk", env.optBoolean("measureTextOk", false));
      safeEnv.put("iframeGuardChecked", env.optBoolean("iframeGuardChecked", false));
      safeEnv.put("iframeGuardOk", env.optBoolean("iframeGuardOk", false));
      safeEnv.put("iframeSample", trimStr(env, "iframeSample", 160));
      safeEnv.put("workerGuardChecked", env.optBoolean("workerGuardChecked", false));
      safeEnv.put("workerGuardOk", env.optBoolean("workerGuardOk", false));
      safeEnv.put("workerGuardStatus", trimStr(env, "workerGuardStatus", 32));
      safeEnv.put("workerSample", trimStr(env, "workerSample", 160));
      safeEnv.put("webglMode", trimStr(env, "webglMode", 24));
      safeEnv.put("webrtcMode", trimStr(env, "webrtcMode", 24));
      safeEnv.put("webrtcBlocked", env.optBoolean("webrtcBlocked", false));
      safeEnv.put("webrtcIceProbed", env.optBoolean("webrtcIceProbed", false));
      safeEnv.put("webrtcIceStatus", trimStr(env, "webrtcIceStatus", 32));
      safeEnv.put("webrtcIceIps", trimStr(env, "webrtcIceIps", 200));
      safeEnv.put("webrtcIceMdnsCount", env.optInt("webrtcIceMdnsCount", 0));
      safeEnv.put("geolocationChecked", env.optBoolean("geolocationChecked", false));
      safeEnv.put("geolocationMode", trimStr(env, "geolocationMode", 48));
      safeEnv.put("geolocationState", trimStr(env, "geolocationState", 32));
      if (env.has("geolocationLat") && !env.isNull("geolocationLat"))
        safeEnv.put("geolocationLat", env.optDouble("geolocationLat", Double.NaN));
      if (env.has("geolocationLon") && !env.isNull("geolocationLon"))
        safeEnv.put("geolocationLon", env.optDouble("geolocationLon", Double.NaN));
      safeEnv.put("toStringStealthOk", env.optBoolean("toStringStealthOk", false));
      safeEnv.put("toStringSample", trimStr(env, "toStringSample", 120));
      safeEnv.put("webdriver", env.optBoolean("webdriver", false));
      safeEnv.put("viewportDiag", trimStr(env, "viewportDiag", 200));
      safeEnv.put("hitTestDiag", trimStr(env, "hitTestDiag", 240));
      observed.put("environment", safeEnv);
    }
    if (value.has("workerCreation")) {
      observed.put("workerCreation", parseWorker(value.getJSONObject("workerCreation")));
    }
    return observed;
  }

  private static JSONObject parseWorker(JSONObject worker) throws JSONException {
    String mode = worker.getString("mode"), status = worker.getString("state");
    if (!"page-frame-new-workers-only".equals(worker.optString("scope"))
        || (!"allow".equals(mode) && !"restrict".equals(mode))
        || (!validState(status) && !"requested".equals(status))
        || !Boolean.FALSE.equals(worker.opt("existingExecutionControlled")))
      throw new JSONException("Worker observation scope differs");
    JSONObject current = J.obj("scope", "page-frame-new-workers-only", "mode", mode, "state", status,
        "existingExecutionControlled", false, "workerCoverageVerified", false);
    for (String name : new String[] {"dedicatedAvailable", "sharedAvailable", "dedicatedCreationDenied",
             "sharedCreationDenied", "serviceRegistrationAvailable", "serviceRegistrationGuardInstalled",
             "serviceRegistrationDenied"}) {
      Object flag = worker.get(name);
      if (!(flag instanceof Boolean)) throw new JSONException("Worker observation flag differs");
      current.put(name, flag);
    }
    boolean dedicated = worker.getBoolean("dedicatedAvailable"), shared = worker.getBoolean("sharedAvailable"),
            service = worker.getBoolean("serviceRegistrationAvailable");
    boolean dedicatedDenied = worker.getBoolean("dedicatedCreationDenied"),
            sharedDenied = worker.getBoolean("sharedCreationDenied"),
            guard = worker.getBoolean("serviceRegistrationGuardInstalled"),
            serviceDenied = worker.getBoolean("serviceRegistrationDenied");
    if (dedicatedDenied && !dedicated || sharedDenied && !shared || guard && !service
        || serviceDenied && (!service || !guard))
      throw new JSONException("Worker observation availability differs");
    if ("allow".equals(mode)) {
      if (!"not-requested".equals(status) || dedicatedDenied || sharedDenied || guard || serviceDenied)
        throw new JSONException("Unrestricted Worker observation differs");
    } else {
      if ("not-requested".equals(status) || "unsupported".equals(status) && (dedicated || shared || service))
        throw new JSONException("Restricted Worker observation differs");
      if ("page-observed".equals(status)
          && (!(dedicated || shared || service) || dedicated && !dedicatedDenied || shared && !sharedDenied
              || service && (!guard || !serviceDenied)))
        throw new JSONException("Worker restriction has not been observed");
      if ("requested".equals(status)
          && (!service || !guard || serviceDenied || dedicated && !dedicatedDenied || shared && !sharedDenied))
        throw new JSONException("Worker observation is not waiting on a registration promise");
    }
    return current;
  }

  private static String trimStr(JSONObject obj, String key, int max) {
    String val = obj.optString(key, "");
    if (val == null) return "";
    return val.length() > max ? val.substring(0, max) : val;
  }

  private static JSONObject selfTest(JSONObject targetReceipt) {
    if (targetReceipt == null) return null;
    JSONObject fields = targetReceipt.optJSONObject("fields");
    if (fields == null) fields = targetReceipt;
    JSONObject selfTest = fields.optJSONObject("pageSelfTest");
    JSONObject selfVal = selfTest == null ? null : selfTest.optJSONObject("value");
    if (selfVal == null) return null;
    JSONObject env = selfVal.optJSONObject("environment");
    if (env == null) return null;
    if (env.optString("userAgent", "").isEmpty() && env.optString("timezone", "").isEmpty()) return null;
    return selfVal;
  }

  static boolean hasReport(JSONObject targetReceipt) {
    return selfTest(targetReceipt) != null;
  }

  static FingerprintLiveReport.Snapshot snapshot(JSONObject targetReceipt, String pageUrl) {
    JSONObject selfVal = selfTest(targetReceipt);
    if (selfVal == null) return null;
    JSONObject env = selfVal.optJSONObject("environment");
    JSONObject obsFields = selfVal.optJSONObject("fields");

    FingerprintLiveReport.Snapshot snap = new FingerprintLiveReport.Snapshot();
    snap.pageUrl = pageUrl == null ? "" : pageUrl;
    snap.userAgent = env.optString("userAgent", "");
    snap.platform = env.optString("platform", "");
    snap.uaChAvailable = env.optBoolean("uaChAvailable", false);
    snap.uaChPlatform = env.optString("uaChPlatform", "");
    snap.uaChPlatformVersion = env.optString("uaChPlatformVersion", "");
    snap.uaChModel = env.optString("uaChModel", "");
    snap.uaChArchitecture = env.optString("uaChArchitecture", "");
    snap.uaChBitness = env.optString("uaChBitness", "");
    snap.uaChBrands = env.optString("uaChBrands", "");
    snap.uaChMobile = env.optBoolean("uaChMobile", false);
    snap.timezone = env.optString("timezone", "");
    int rawOffset = env.optInt("tzOffsetMinutes", -99999);
    snap.tzOffsetMinutes = (rawOffset > -900 && rawOffset < 900) ? rawOffset : Integer.MIN_VALUE;
    snap.intlLocale = env.optString("intlLocale", "");
    snap.intlCalendar = env.optString("intlCalendar", "");
    snap.language = env.optString("locale", "");
    snap.languages = env.optString("languages", "");
    snap.webglContextAvailable = env.optBoolean("webglContextAvailable", false);
    snap.webglVendor = env.optString("webglVendor", "");
    snap.webglRenderer = env.optString("webglRenderer", "");
    snap.webglMaxTextureSize = env.optInt("webglMaxTextureSize", 0);
    snap.hardwareConcurrency = env.optInt("hardwareConcurrency", 0);
    snap.deviceMemory = env.optDouble("deviceMemory", 0);
    snap.maxTouchPoints = env.optInt("maxTouchPoints", 0);
    snap.devicePixelRatio = env.optDouble("devicePixelRatio", 0);
    snap.pointerFine = env.optBoolean("pointerFine", false);
    snap.hoverHover = env.optBoolean("hoverHover", false);
    snap.pointerCoarse = env.optBoolean("pointerCoarse", false);
    snap.screenWidth = env.optInt("screenWidth", 0);
    snap.screenHeight = env.optInt("screenHeight", 0);
    snap.availHeight = env.optInt("availHeight", 0);
    snap.colorDepth = env.optInt("colorDepth", 0);
    snap.screenOrientation = env.optString("screenOrientation", "");
    snap.webgpuAvailable = env.optBoolean("webgpuAvailable", false);
    snap.webgpuChecked = env.optBoolean("webgpuChecked", false);
    snap.webgpuVendor = env.optString("webgpuVendor", "");
    snap.webgpuDescription = env.optString("webgpuDescription", "");
    snap.batteryDesktopClean = env.optBoolean("batteryDesktopClean", false);
    snap.batteryChecked = env.optBoolean("batteryChecked", false);
    snap.rangeClientRectsOk = env.optBoolean("rangeClientRectsOk", false);
    snap.measureTextOk = env.optBoolean("measureTextOk", false);
    snap.iframeGuardChecked = env.optBoolean("iframeGuardChecked", false);
    snap.iframeGuardOk = env.optBoolean("iframeGuardOk", false);
    snap.iframeSample = env.optString("iframeSample", "");
    snap.workerGuardChecked = env.optBoolean("workerGuardChecked", false);
    snap.workerGuardOk = env.optBoolean("workerGuardOk", false);
    snap.workerGuardStatus = env.optString("workerGuardStatus", "");
    snap.workerSample = env.optString("workerSample", "");
    snap.webrtcMode = env.optString("webrtcMode", "");
    snap.webrtcBlocked = env.optBoolean("webrtcBlocked", false);
    snap.webrtcIceProbed = env.optBoolean("webrtcIceProbed", false);
    snap.webrtcIceStatus = env.optString("webrtcIceStatus", "");
    snap.webrtcIceIps = env.optString("webrtcIceIps", "");
    snap.webrtcIceMdnsCount = env.optInt("webrtcIceMdnsCount", 0);
    snap.geolocationChecked = env.optBoolean("geolocationChecked", false);
    snap.geolocationMode = env.optString("geolocationMode", "");
    snap.geolocationState = env.optString("geolocationState", "");
    snap.geolocationLat = env.has("geolocationLat") ? env.optDouble("geolocationLat", Double.NaN) : Double.NaN;
    snap.geolocationLon = env.has("geolocationLon") ? env.optDouble("geolocationLon", Double.NaN) : Double.NaN;
    snap.toStringStealthOk = env.optBoolean("toStringStealthOk", false);
    snap.toStringSample = env.optString("toStringSample", "");
    snap.webdriver = env.optBoolean("webdriver", false);
    snap.viewportDiag = env.optString("viewportDiag", "");
    snap.hitTestDiag = env.optString("hitTestDiag", "");
    if (obsFields != null) {
      JSONObject c = obsFields.optJSONObject("canvas");
      if (c != null) snap.canvasState = c.optString("state", "");
      JSONObject oc = obsFields.optJSONObject("offscreenCanvas");
      if (oc != null) snap.offscreenCanvasState = oc.optString("state", "");
      JSONObject au = obsFields.optJSONObject("audio");
      if (au != null) snap.audioState = au.optString("state", "");
      JSONObject cr = obsFields.optJSONObject("clientRects");
      if (cr != null) snap.clientRectsState = cr.optString("state", "");
    }
    return snap;
  }
}
