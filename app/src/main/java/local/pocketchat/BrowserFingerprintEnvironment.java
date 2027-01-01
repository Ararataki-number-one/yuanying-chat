package local.pocketchat;

import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONObject;

/** Resolves current exit hints and the expected device profile used by both audits. */
final class BrowserFingerprintEnvironment {
  private final BrowserActivity a;

  BrowserFingerprintEnvironment(BrowserActivity activity) {
    a = activity;
  }

  String currentExitCountryCode() {
    String cc = a.networkUi != null ? a.networkUi.exitCountryCode() : "";
    if (!cc.isEmpty()) return cc;
    if (a.runtime != null && a.runtime.route != null) {
      ChromiumRuntime.Route route = a.runtime.route;
      if (route.receipt != null && a.runtime.network != null) {
        String ip = a.runtime.network.exitIp;
        cc = NetworkRegion.countryCode(a.runtime.context, ip);
        if (cc.isEmpty() && a.runtime.network.settings != null) {
          cc = NetworkCountryHint.code(a.runtime.network.settings.optString("exitRegion", ""));
        }
      } else if (route.remoteInternal != null) {
        cc = route.remoteInternal.exitCountryCode;
      }
    }
    return cc == null ? "" : cc.trim().toUpperCase(Locale.ROOT);
  }

  String currentExitTimezone() {
    String tz = a.networkUi != null ? a.networkUi.exitTimezone() : "";
    if (!tz.isEmpty()) return tz;
    if (a.runtime != null && a.runtime.route != null && a.runtime.route.receipt != null
        && a.runtime.network != null) {
      return NetworkRegion.timezone(a.runtime.context, a.runtime.network.exitIp);
    }
    return "";
  }

  String currentAppLanguage() {
    return AppLanguage.currentUiLanguage(a);
  }

  double[] currentExitCoordinates() {
    if (a.networkUi != null) {
      double lat = a.networkUi.exitLatitude(), lon = a.networkUi.exitLongitude();
      if (!Double.isNaN(lat) && !Double.isNaN(lon)) return new double[] {lat, lon};
    }
    if (a.runtime != null && a.runtime.route != null && a.runtime.route.receipt != null
        && a.runtime.network != null) {
      return NetworkRegion.coordinates(a.runtime.context, a.runtime.network.exitIp);
    }
    return null;
  }

  FingerprintEnvironmentPolicy.AuditReport audit(ChromiumFingerprintSpec activeSpec, String seed) {
    String exitCc = currentExitCountryCode();
    String exitTz = currentExitTimezone();
    String effTz =
        FingerprintEnvironmentPolicy.resolveEffectiveTimezone(activeSpec.timezoneMode, exitCc, exitTz);
    String effLocList = FingerprintEnvironmentPolicy.resolveEffectiveLocale(
        activeSpec.localeMode, exitCc, currentAppLanguage());
    String effLoc = FingerprintEnvironmentPolicy.primaryLocale(effLocList);
    boolean intentionalLocale = FingerprintEnvironmentPolicy.MODE_APP.equals(activeSpec.localeMode)
        || FingerprintEnvironmentPolicy.isCustomLocaleMode(activeSpec.localeMode);
    DeviceProfileCatalog.Profile dp =
        DeviceProfileCatalog.resolve(activeSpec.deviceProfile, seed, activeSpec.desktop());
    int cores = FingerprintEnvironmentPolicy.MODE_AUTO.equals(activeSpec.hardwareMode)
        ? dp.hardwareConcurrency
        : FingerprintEnvironmentPolicy.resolveHardwareConcurrency(
              activeSpec.hardwareMode, seed, activeSpec.desktop());
    return FingerprintEnvironmentPolicy.auditConsistency(exitCc, exitTz, effTz, TimeZone.getDefault().getID(),
        effLoc, Locale.getDefault().toLanguageTag(), activeSpec.desktop(), activeSpec.canvas,
        activeSpec.webglMode, activeSpec.audio, activeSpec.webrtcMode, activeSpec.clientRects, cores,
        intentionalLocale);
  }

  FingerprintLiveReport.Report report(
      ChromiumFingerprintSpec activeSpec, String seed, JSONObject targetReceipt, String pageUrl) {
    FingerprintLiveReport.Snapshot snap = FingerprintObservation.snapshot(targetReceipt, pageUrl);
    if (snap == null) return null;
    String exitCc = currentExitCountryCode();
    String exitTz = currentExitTimezone();
    DeviceProfileCatalog.Profile dp =
        DeviceProfileCatalog.resolve(activeSpec.deviceProfile, seed, activeSpec.desktop());
    int expectedCores = FingerprintEnvironmentPolicy.MODE_AUTO.equals(activeSpec.hardwareMode)
        ? dp.hardwareConcurrency
        : FingerprintEnvironmentPolicy.resolveHardwareConcurrency(
              activeSpec.hardwareMode, seed, activeSpec.desktop());

    FingerprintLiveReport.Expected exp = new FingerprintLiveReport.Expected();
    exp.exitCountryCode = exitCc;
    exp.exitGeoTimezone = exitTz;
    exp.desktop = activeSpec.desktop();
    exp.deviceProfileLabel = dp.label;
    exp.expectedPlatform = dp.platform;
    exp.expectedModel = dp.model;
    exp.expectedTimezone =
        FingerprintEnvironmentPolicy.resolveEffectiveTimezone(activeSpec.timezoneMode, exitCc, exitTz);
    String resolvedLocList = FingerprintEnvironmentPolicy.resolveEffectiveLocale(
        activeSpec.localeMode, exitCc, currentAppLanguage());
    exp.expectedLocale = FingerprintEnvironmentPolicy.primaryLocale(resolvedLocList);
    exp.expectedLocaleList = resolvedLocList;
    exp.appLocaleMode = FingerprintEnvironmentPolicy.MODE_APP.equals(activeSpec.localeMode);
    exp.customLocaleOverride = FingerprintEnvironmentPolicy.isCustomLocaleMode(activeSpec.localeMode);
    exp.expectedCores = expectedCores;
    exp.expectedDeviceMemory =
        FingerprintEnvironmentPolicy.resolveDeviceMemory(activeSpec.deviceMemoryMode, dp.deviceMemory);
    exp.webglMode = activeSpec.webglMode;
    exp.expectedWebglVendor = dp.webglVendor;
    exp.expectedWebglRenderer = dp.webglRenderer;
    int[] expScreen = activeSpec.desktop() ? FingerprintEnvironmentPolicy.resolveScreenSize(
                                                 activeSpec.resolutionMode, dp.screenWidth, dp.screenHeight)
                                           : new int[] {dp.screenWidth, dp.screenHeight};
    exp.expectedScreenWidth = expScreen[0];
    exp.expectedScreenHeight = expScreen[1];
    exp.expectedWebgpuVendor = dp.webgpuVendor();
    exp.webrtcMode = activeSpec.webrtcMode;
    exp.geolocationMode = activeSpec.geolocationMode;
    double[] exitCoords = currentExitCoordinates();
    exp.exitLat = exitCoords != null ? exitCoords[0] : Double.NaN;
    exp.exitLon = exitCoords != null ? exitCoords[1] : Double.NaN;
    FingerprintEnvironmentPolicy.GeoPoint expGeo = FingerprintEnvironmentPolicy.resolveEffectiveGeolocation(
        activeSpec.geolocationMode, exitCc, exp.exitLat, exp.exitLon, seed);
    if (expGeo.hasCoords()) {
      exp.expectedGeoLat = expGeo.latitude;
      exp.expectedGeoLon = expGeo.longitude;
    }
    exp.blockThirdPartyCookies = activeSpec.blockThirdPartyCookies;
    exp.canvasEnabled = activeSpec.canvas;
    exp.audioEnabled = activeSpec.audio;
    exp.clientRectsEnabled = activeSpec.clientRects;

    exp.rustAudit = PortableFingerprint.audit(activeSpec, dp, exp, snap);
    return FingerprintLiveReport.evaluate(snap, exp);
  }
}
