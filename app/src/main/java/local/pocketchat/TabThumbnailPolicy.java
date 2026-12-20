package local.pocketchat;

import java.util.Locale;

/**
 * Pure-Java policies for tab preview capture, CDP screenshot parsing, sample-size calculation,
 * blank-frame rejection, and environment-isolated thumbnail cache keys.
 */
final class TabThumbnailPolicy {
  private TabThumbnailPolicy() {}

  static final int TARGET_WIDTH = 480;
  static final int TARGET_HEIGHT = 768;
  static final int CACHE_SCHEMA_VERSION = 3;
  static final String CACHE_FILE_PREFIX = "thumb_v" + CACHE_SCHEMA_VERSION + "_";
  static final int MAX_DISK_FILES = 24;
  static final int JPEG_QUALITY = 78;
  static final long MIN_RECAPTURE_INTERVAL_MS = 1800L;
  static final long WINDOW_PIXELCOPY_SETTLE_MS = 450L;
  static final long CDP_TIMEOUT_MS = 1600L;
  static final long OVERALL_TIMEOUT_MS = 3200L;

  static final String CDP_CAPTURE_METHOD = "Page.captureScreenshot";
  static final String CDP_CAPTURE_PARAMS =
      "{\"format\":\"jpeg\",\"quality\":76,\"fromSurface\":true,\"optimizeForSpeed\":true}";

  /**
   * Extracts the Base64 image payload from a Chromium DevTools Page.captureScreenshot response.
   * Supports both unwrapped {@code {"data":"..."}} and envelope {@code {"result":{"data":"..."}}} forms.
   */
  static String extractCdpScreenshotBase64(String cdpJson) {
    if (cdpJson == null || cdpJson.isEmpty()) return "";
    int searchFrom = 0;
    int len = cdpJson.length();
    // If this looks like a CDP error response without a data payload, reject fast.
    while (searchFrom < len) {
      int keyPos = cdpJson.indexOf("\"data\"", searchFrom);
      if (keyPos < 0) return "";
      int pos = keyPos + 6;
      while (pos < len && isJsonWs(cdpJson.charAt(pos))) pos++;
      if (pos >= len || cdpJson.charAt(pos) != ':') {
        searchFrom = keyPos + 6;
        continue;
      }
      pos++;
      while (pos < len && isJsonWs(cdpJson.charAt(pos))) pos++;
      if (pos >= len || cdpJson.charAt(pos) != '"') {
        searchFrom = pos;
        continue;
      }
      pos++;
      StringBuilder sb = new StringBuilder(Math.min(65536, Math.max(64, len - pos)));
      while (pos < len) {
        char c = cdpJson.charAt(pos++);
        if (c == '"') return sb.toString();
        if (c == '\\' && pos < len) {
          char esc = cdpJson.charAt(pos++);
          if (esc == '/' || esc == '\\' || esc == '"') sb.append(esc);
          else if (esc == 'n' || esc == 'r' || esc == 't') {
            // Strip whitespace escapes inside base64 payload.
          } else {
            sb.append(esc);
          }
        } else if (!isJsonWs(c)) {
          sb.append(c);
        }
      }
      return "";
    }
    return "";
  }

  private static boolean isJsonWs(char c) {
    return c == ' ' || c == '\t' || c == '\r' || c == '\n';
  }

  /** Computes a power-of-2 BitmapFactory inSampleSize avoiding excessive full-resolution allocations. */
  static int computeDecodeSampleSize(int srcWidth, int srcHeight, int reqWidth, int reqHeight) {
    if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1;
    int effectiveReqH = Math.min(reqHeight, Math.max(1, (int) Math.round(reqWidth * (srcHeight / (double) srcWidth))));
    int sample = 1;
    while ((srcWidth / (sample * 2)) >= reqWidth && (srcHeight / (sample * 2)) >= effectiveReqH) {
      sample *= 2;
    }
    return sample;
  }

  /**
   * Computes the upper-viewport crop height for a source bitmap of size {@code srcW x srcH}
   * capped by the maximum target aspect ratio ({@code targetH / targetW}) while preserving 100% of source width.
   */
  static int computeTopCropHeight(int srcWidth, int srcHeight, int targetWidth, int targetHeight) {
    if (srcWidth <= 0 || srcHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) return Math.max(1, srcHeight);
    int desired = (int) Math.round(srcWidth * (targetHeight / (double) targetWidth));
    return Math.min(srcHeight, Math.max(1, desired));
  }

  /**
   * Computes {@code {cropHeight, outWidth, outHeight}} preserving 100% of the source horizontal width
   * and exact proportional aspect ratio (zero stretching, zero horizontal clipping) up to TARGET_WIDTH x TARGET_HEIGHT.
   */
  static int[] computeThumbnailGeometry(int srcWidth, int srcHeight) {
    if (srcWidth <= 0 || srcHeight <= 0) return new int[] {1, 1, 1};
    int cropH = computeTopCropHeight(srcWidth, srcHeight, TARGET_WIDTH, TARGET_HEIGHT);
    int outW = Math.min(TARGET_WIDTH, srcWidth);
    int outH = Math.max(1, (int) Math.round(outW * (cropH / (double) srcWidth)));
    return new int[] {cropH, outW, outH};
  }

  /**
   * Computes the uniform width-fit matrix scale so a webpage thumbnail always displays 100% of its
   * horizontal width top-aligned inside a card preview box without left/right cropping.
   */
  static float computeTopWidthFitScale(int viewWidth, int bitmapWidth) {
    if (viewWidth <= 0 || bitmapWidth <= 0) return 1f;
    return viewWidth / (float) bitmapWidth;
  }

  /**
   * Rejects 100% uniform solid frames (e.g., all-black or all-white uncomposited surfaces) while
   * accepting real light/dark webpages that contain any visible UI/text contrast.
   */
  static boolean hasMeaningfulVisualContent(int[] sampleRgb) {
    if (sampleRgb == null || sampleRgb.length < 4) return false;
    int base = sampleRgb[0];
    int br = (base >> 16) & 0xff;
    int bg = (base >> 8) & 0xff;
    int bb = base & 0xff;
    int distinct = 0;
    for (int i = 1; i < sampleRgb.length; i++) {
      int p = sampleRgb[i];
      int dr = Math.abs(((p >> 16) & 0xff) - br);
      int dg = Math.abs(((p >> 8) & 0xff) - bg);
      int db = Math.abs((p & 0xff) - bb);
      if (dr + dg + db >= 12) {
        distinct++;
        if (distinct >= 2) return true;
      }
    }
    return false;
  }

  /** Canonicalizes a webpage URL for cache keying (strips fragment and trailing whitespace). */
  static String canonicalCacheUrl(String url) {
    if (url == null) return "";
    String s = url.trim();
    if (s.isEmpty()) return "";
    int hash = s.indexOf('#');
    if (hash >= 0) s = s.substring(0, hash);
    if (!s.regionMatches(true, 0, "http://", 0, 7) && !s.regionMatches(true, 0, "https://", 0, 8)) {
      return "";
    }
    return s;
  }

  /** Builds an isolated, deterministic cache filename bound to environment identity, generation, and URL. */
  static String cacheFileName(String environmentId, int generation, String url) {
    return cacheFileName(environmentId, generation, "", url);
  }

  /**
   * Builds a per-tab isolated cache filename bound to environment identity, generation, tab ID, and URL
   * so two tabs sharing the same URL or origin can never overwrite or cross-contaminate each other's preview.
   */
  static String cacheFileName(String environmentId, int generation, String tabId, String url) {
    String cleanUrl = canonicalCacheUrl(url);
    if (cleanUrl.isEmpty()) return "";
    String env = environmentId == null ? "" : environmentId.trim();
    if (env.isEmpty() || generation < 0) return "";
    String cleanTab = tabId == null ? "" : tabId.trim();
    String key = cleanTab.isEmpty()
        ? (env + "|v" + CACHE_SCHEMA_VERSION + "|" + generation + "|" + cleanUrl)
        : (env + "|v" + CACHE_SCHEMA_VERSION + "|" + generation + "|tab:" + cleanTab + "|" + cleanUrl);
    String digest = Sha256.hash(key).toLowerCase(Locale.ROOT);
    return CACHE_FILE_PREFIX + digest.substring(0, 24) + ".jpg";
  }

  /** Returns true for older pre-v3 thumbnail cache files that should be purged on upgrade. */
  static boolean isLegacyCacheFile(String fileName) {
    if (fileName == null || !fileName.endsWith(".jpg")) return false;
    return !fileName.startsWith(CACHE_FILE_PREFIX);
  }

  /**
   * Returns true only when Chromium's live rendered document matches the tab's URL origin and has
   * committed without load failure, preventing a pending cross-origin navigation from capturing the
   * previous page's pixels under the new URL.
   */
  static boolean canCaptureLiveSurface(String tabUrl, String liveWebUrl, boolean committedPage, boolean failed) {
    if (!committedPage || failed) return false;
    String expected = canonicalCacheUrl(tabUrl);
    String actual = canonicalCacheUrl(liveWebUrl);
    if (expected.isEmpty() || actual.isEmpty()) return false;
    return BrowserStabilityPolicy.sameOrigin(expected, actual);
  }

  /** Returns true when a stored thumbnail's recorded URL still matches the tab's current origin. */
  static boolean matchesTabThumbnailUrl(String tabUrl, String thumbnailUrl) {
    return acceptsCapturedUrl(tabUrl, thumbnailUrl);
  }

  /**
   * Window PixelCopy composites the foreground Activity window; restrict it strictly to a settled,
   * committed, visible, non-loading selected tab so it can never capture a previous tab's SurfaceControl
   * frame or the startup overlay.
   */
  static boolean canUseWindowPixelCopy(
      boolean isSelected,
      boolean foreground,
      boolean windowSecure,
      boolean startStageVisible,
      boolean committedPage,
      boolean loading,
      boolean failed,
      boolean surfaceResumed,
      long surfaceShownAgeMs) {
    return isSelected && foreground && !windowSecure && !startStageVisible
        && committedPage && !loading && !failed && surfaceResumed
        && surfaceShownAgeMs >= WINDOW_PIXELCOPY_SETTLE_MS;
  }

  /** SurfaceView PixelCopy is only valid for the currently visible, resumed, committed selected tab. */
  static boolean canUseSurfaceViewCapture(
      boolean isSelected,
      boolean committedPage,
      boolean loading,
      boolean failed,
      boolean surfaceResumed) {
    return isSelected && committedPage && !loading && !failed && surfaceResumed;
  }

  /** Returns true when a finished async capture still belongs to the tab's current site/origin. */
  static boolean acceptsCapturedUrl(String currentTabUrl, String capturedUrl) {
    String a = canonicalCacheUrl(currentTabUrl);
    String b = canonicalCacheUrl(capturedUrl);
    if (a.isEmpty() || b.isEmpty()) return false;
    return BrowserStabilityPolicy.sameOrigin(a, b);
  }
}
