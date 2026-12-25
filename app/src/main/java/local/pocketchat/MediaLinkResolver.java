package local.pocketchat;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Clean-room GPL-3.0 native media & gallery resolver (Bilibili, Xiaohongshu, Douyin, Weibo, HLS .m3u8, direct media).
 * Pure JVM (zero Android SDK dependency) so host tests verify share-text extraction, DASH/HLS parsing, and HTML extraction.
 */
final class MediaLinkResolver {
  enum Platform {
    BILIBILI("B站", "Bilibili", "https://www.bilibili.com/"),
    XIAOHONGSHU("小红书", "Xiaohongshu", "https://www.xiaohongshu.com/"),
    DOUYIN("抖音", "Douyin", "https://www.douyin.com/"),
    WEIBO("微博", "Weibo", "https://weibo.com/"),
    YOUTUBE("YouTube", "YouTube", "https://www.youtube.com/"),
    X("X", "X", "https://x.com/"),
    HLS("HLS 流媒体", "HLS Stream", ""),
    DIRECT_MEDIA("直链媒体", "Direct Media", ""),
    WEBPAGE("网页媒体", "Web Media", ""),
    UNKNOWN("未知平台", "Unknown", "");

    final String labelZh;
    final String labelEn;
    final String loginUrl;

    Platform(String labelZh, String labelEn, String loginUrl) {
      this.labelZh = labelZh;
      this.labelEn = labelEn;
      this.loginUrl = loginUrl;
    }

    String label(boolean english) {
      return english ? labelEn : labelZh;
    }
  }

  interface HttpClient {
    String resolveRedirect(String url, Map<String, String> headers) throws IOException;
    CloudDriveResolver.HttpResponse get(String url, Map<String, String> headers) throws IOException;
    CloudDriveResolver.HttpResponse headOrProbe(String url, Map<String, String> headers) throws IOException;
  }

  static final class ExtractedLink {
    final Platform platform;
    final String url;
    final String bvid;
    final String rawText;

    ExtractedLink(Platform platform, String url, String bvid, String rawText) {
      this.platform = platform;
      this.url = url;
      this.bvid = bvid == null ? "" : bvid;
      this.rawText = rawText == null ? "" : rawText;
    }
  }

  static final class StreamOption {
    final String id;
    final String label;
    final String qualityBadge;
    final String ext;
    final String mime;
    final String videoUrl;
    final String audioUrl;
    final long sizeBytes;
    final boolean isAudioOnly;
    final boolean isHls;
    final String referer;
    final String userAgent;

    StreamOption(
        String id,
        String label,
        String qualityBadge,
        String ext,
        String mime,
        String videoUrl,
        String audioUrl,
        long sizeBytes,
        boolean isAudioOnly,
        boolean isHls,
        String referer,
        String userAgent) {
      this.id = id;
      this.label = label;
      this.qualityBadge = qualityBadge == null ? "" : qualityBadge;
      this.ext = ext == null ? "mp4" : ext;
      this.mime = mime == null ? "video/mp4" : mime;
      this.videoUrl = videoUrl == null ? "" : videoUrl;
      this.audioUrl = audioUrl == null ? "" : audioUrl;
      this.sizeBytes = sizeBytes;
      this.isAudioOnly = isAudioOnly;
      this.isHls = isHls;
      this.referer = referer == null ? "" : referer;
      this.userAgent = userAgent == null ? "" : userAgent;
    }

    boolean needsDashMux() {
      return !isAudioOnly && !isHls && !videoUrl.isEmpty() && !audioUrl.isEmpty();
    }
  }

  static final class GalleryImage {
    final String id;
    final String name;
    final String url;
    final String mime;
    final String referer;

    GalleryImage(String id, String name, String url, String mime, String referer) {
      this.id = id;
      this.name = name;
      this.url = url;
      this.mime = mime == null ? "image/jpeg" : mime;
      this.referer = referer == null ? "" : referer;
    }
  }

  static final class MediaResult {
    final Platform platform;
    final String title;
    final String author;
    final String durationLabel;
    final String coverUrl;
    final String pageUrl;
    final String loginUrl;
    final String notice;
    final boolean requiresAuth;
    final List<StreamOption> streams;
    final List<GalleryImage> images;

    MediaResult(
        Platform platform,
        String title,
        String author,
        String durationLabel,
        String coverUrl,
        String pageUrl,
        String loginUrl,
        String notice,
        boolean requiresAuth,
        List<StreamOption> streams,
        List<GalleryImage> images) {
      this.platform = platform;
      this.title = title == null ? "" : title;
      this.author = author == null ? "" : author;
      this.durationLabel = durationLabel == null ? "" : durationLabel;
      this.coverUrl = coverUrl == null ? "" : coverUrl;
      this.pageUrl = pageUrl == null ? "" : pageUrl;
      this.loginUrl = loginUrl == null ? "" : loginUrl;
      this.notice = notice == null ? "" : notice;
      this.requiresAuth = requiresAuth;
      this.streams = Collections.unmodifiableList(streams);
      this.images = Collections.unmodifiableList(images);
    }
  }

  static final class HlsPlaylist {
    final boolean isMaster;
    final boolean hasUnsupportedDrm;
    final String initMapUrl;
    final List<StreamOption> variants;
    final List<String> segmentUrls;
    final double totalDurationSec;

    HlsPlaylist(
        boolean isMaster,
        boolean hasUnsupportedDrm,
        String initMapUrl,
        List<StreamOption> variants,
        List<String> segmentUrls,
        double totalDurationSec) {
      this.isMaster = isMaster;
      this.hasUnsupportedDrm = hasUnsupportedDrm;
      this.initMapUrl = initMapUrl == null ? "" : initMapUrl;
      this.variants = Collections.unmodifiableList(variants);
      this.segmentUrls = Collections.unmodifiableList(segmentUrls);
      this.totalDurationSec = totalDurationSec;
    }
  }

  private static final Pattern URL_PATTERN =
      Pattern.compile("https?://[^\\s\\u3000\"'<>\\]\\)）】，。；;！!]+", Pattern.CASE_INSENSITIVE);
  private static final Pattern BVID_PATTERN = Pattern.compile("\\b(BV[0-9A-Za-z]{10})\\b");
  private static final Set<String> DIRECT_MEDIA_EXTS = new LinkedHashSet<>();
  static {
    Collections.addAll(DIRECT_MEDIA_EXTS,
        "mp4", "webm", "mov", "m4v", "mkv", "m4a", "mp3", "aac", "flac", "wav", "ogg",
        "jpg", "jpeg", "png", "webp", "gif");
  }

  private MediaLinkResolver() {}

  static boolean looksLikeMediaShare(String rawText) {
    ExtractedLink link = extractLink(rawText);
    return link != null && link.platform != Platform.UNKNOWN && link.platform != Platform.WEBPAGE;
  }

  /** Extracts real URL (or bare BV ID) and platform from arbitrary social share copy. */
  static ExtractedLink extractLink(String rawText) {
    if (rawText == null || rawText.trim().isEmpty()) return null;
    Matcher m = URL_PATTERN.matcher(rawText);
    String url = null;
    while (m.find()) {
      String candidate = trimTrailingPunctuation(m.group());
      if (BrowserAddressPolicy.allowed(candidate)) {
        url = BrowserAddressPolicy.normalizeInput(candidate);
        break;
      }
    }
    String bvid = "";
    Matcher bv = BVID_PATTERN.matcher(rawText);
    if (bv.find()) bvid = bv.group(1);

    if (url == null && !bvid.isEmpty()) {
      url = "https://www.bilibili.com/video/" + bvid + "/";
    }
    if (url == null) return null;

    Platform platform = classifyUrl(url);
    if (bvid.isEmpty()) {
      Matcher uBv = BVID_PATTERN.matcher(url);
      if (uBv.find()) bvid = uBv.group(1);
    }
    return new ExtractedLink(platform, url, bvid, rawText);
  }

  static Platform classifyUrl(String url) {
    try {
      URI u = new URI(url);
      String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
      String path = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
      if (path.endsWith(".m3u8") || url.toLowerCase(Locale.ROOT).contains(".m3u8?")) return Platform.HLS;
      String ext = DownloadFileFormat.extension(path);
      if (!ext.isEmpty() && DIRECT_MEDIA_EXTS.contains(ext)) return Platform.DIRECT_MEDIA;
      if (host.endsWith("bilibili.com") || host.endsWith("b23.tv") || host.endsWith("bili2233.cn")) return Platform.BILIBILI;
      if (host.endsWith("xiaohongshu.com") || host.endsWith("xhslink.com")) return Platform.XIAOHONGSHU;
      if (host.endsWith("douyin.com") || host.endsWith("iesdouyin.com")) return Platform.DOUYIN;
      if (host.endsWith("weibo.com") || host.endsWith("weibo.cn")) return Platform.WEIBO;
      if (host.endsWith("youtube.com") || host.endsWith("youtu.be")) return Platform.YOUTUBE;
      if (host.endsWith("x.com") || host.endsWith("twitter.com") || host.endsWith("t.co")) return Platform.X;
      return Platform.WEBPAGE;
    } catch (Exception ignored) {
      return Platform.UNKNOWN;
    }
  }

  static MediaResult resolve(
      ExtractedLink link,
      String userAgent,
      String cookie,
      HttpClient http) throws IOException {
    if (link == null || link.url == null || link.url.isEmpty()) {
      throw new IOException("请先粘贴视频、图集或 .m3u8 链接");
    }
    String ua = (userAgent == null || userAgent.trim().isEmpty())
        ? "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        : userAgent.trim();

    switch (link.platform) {
      case BILIBILI:
        return resolveBilibili(link, ua, cookie, http);
      case HLS:
        return resolveHls(link.url, ua, cookie, http);
      case DIRECT_MEDIA:
        return resolveDirectMedia(link.url, ua, cookie, http);
      case XIAOHONGSHU:
      case DOUYIN:
      case WEIBO:
      case WEBPAGE:
        return resolveWebMedia(link, ua, cookie, http);
      case YOUTUBE:
      case X:
        return resolveExternalSite(link, ua, cookie, http);
      default:
        throw new IOException("无法识别该媒体链接");
    }
  }

  // ============================================================================
  // Bilibili Public Web API + DASH/MP4 Parser
  // ============================================================================

  static MediaResult resolveBilibili(ExtractedLink link, String ua, String cookie, HttpClient http) throws IOException {
    String targetUrl = link.url;
    String bvid = link.bvid;
    if (bvid.isEmpty()) {
      String expanded = http.resolveRedirect(targetUrl, headers(ua, "https://www.bilibili.com/", cookie));
      targetUrl = expanded;
      Matcher m = BVID_PATTERN.matcher(expanded);
      if (m.find()) bvid = m.group(1);
    }
    if (bvid.isEmpty()) {
      return new MediaResult(
          Platform.BILIBILI, "B站视频", "", "", "", targetUrl, Platform.BILIBILI.loginUrl,
          "未能从该链接提取到 BV 号，请确认是否为有效的 B站视频链接。", true,
          Collections.emptyList(), Collections.emptyList());
    }

    Map<String, String> h = headers(ua, "https://www.bilibili.com/video/" + bvid + "/", cookie);
    CloudDriveResolver.HttpResponse viewResp =
        http.get("https://api.bilibili.com/x/web-interface/view?bvid=" + bvid, h);
    JSONObject viewRoot = J.parse(viewResp.body);
    if (viewRoot.optInt("code", -1) != 0) {
      throw new IOException("B站视频信息获取失败：" + viewRoot.optString("message", "请稍后重试"));
    }
    JSONObject data = viewRoot.optJSONObject("data");
    if (data == null) throw new IOException("B站视频信息为空");
    String title = data.optString("title", bvid).trim();
    JSONObject owner = data.optJSONObject("owner");
    String author = owner == null ? "" : owner.optString("name", "").trim();
    int duration = data.optInt("duration", 0);
    String cover = data.optString("pic", "").trim();
    long cid = data.optLong("cid", 0L);

    // Try DASH first (fnval=16), then fallback to single MP4 (fnval=1)
    CloudDriveResolver.HttpResponse playResp = http.get(
        "https://api.bilibili.com/x/player/playurl?bvid=" + bvid + "&cid=" + cid + "&qn=80&fnval=16&fourk=1", h);
    List<StreamOption> streams = parseBilibiliPlayUrlJson(
        playResp.body, duration, "https://www.bilibili.com/video/" + bvid + "/", ua);
    if (streams.isEmpty()) {
      CloudDriveResolver.HttpResponse mp4Resp = http.get(
          "https://api.bilibili.com/x/player/playurl?bvid=" + bvid + "&cid=" + cid + "&qn=64&fnval=1", h);
      streams = parseBilibiliPlayUrlJson(
          mp4Resp.body, duration, "https://www.bilibili.com/video/" + bvid + "/", ua);
    }
    String notice = streams.isEmpty()
        ? "未获取到公开视频流（可能需要登录大会员或 Cookie），可点击下方在环境中打开原视频页。"
        : (streams.get(0).needsDashMux()
            ? "已解析 DASH 独立音视频流，下载时将通过 Android 原生 MediaMuxer 无损封装为标准 MP4。"
            : "已解析 B站视频直链，选择画质即可下载至下载中心。");
    return new MediaResult(
        Platform.BILIBILI,
        title,
        author,
        formatDuration(duration),
        cover,
        "https://www.bilibili.com/video/" + bvid + "/",
        Platform.BILIBILI.loginUrl,
        notice,
        streams.isEmpty(),
        streams,
        Collections.emptyList());
  }

  /** Pure-JVM parser for Bilibili playurl JSON (both DASH video+audio & durl MP4). */
  static List<StreamOption> parseBilibiliPlayUrlJson(String jsonText, int durationSec, String referer, String ua) {
    JSONObject root = J.parse(jsonText);
    if (root.optInt("code", -1) != 0) return Collections.emptyList();
    JSONObject data = root.optJSONObject("data");
    if (data == null) return Collections.emptyList();

    List<StreamOption> out = new ArrayList<>();
    JSONObject dash = data.optJSONObject("dash");
    if (dash != null) {
      JSONArray videos = dash.optJSONArray("video");
      JSONArray audios = dash.optJSONArray("audio");
      String bestAudioUrl = "";
      long bestAudioBw = 0L;
      if (audios != null) {
        for (int i = 0; i < audios.length(); i++) {
          JSONObject a = audios.optJSONObject(i);
          if (a == null) continue;
          String u = a.optString("baseUrl", a.optString("base_url", "")).trim();
          long bw = a.optLong("bandwidth", 0L);
          if (!u.isEmpty() && BrowserAddressPolicy.allowed(u) && bw >= bestAudioBw) {
            bestAudioBw = bw;
            bestAudioUrl = u;
          }
        }
      }
      if (videos != null) {
        Set<Integer> seenQuality = new LinkedHashSet<>();
        for (int i = 0; i < videos.length(); i++) {
          JSONObject v = videos.optJSONObject(i);
          if (v == null) continue;
          int qn = v.optInt("id", 0);
          String codecs = v.optString("codecs", "");
          // Prefer AVC/H.264 for universal Android MediaMuxer compatibility when same qn appears multiple times
          if (seenQuality.contains(qn) && !codecs.startsWith("avc")) continue;
          String vUrl = v.optString("baseUrl", v.optString("base_url", "")).trim();
          if (vUrl.isEmpty() || !BrowserAddressPolicy.allowed(vUrl)) continue;
          long vBw = v.optLong("bandwidth", 0L);
          long estBytes = durationSec > 0 && (vBw + bestAudioBw) > 0
              ? ((vBw + bestAudioBw) / 8L) * durationSec : -1L;
          String qLabel = bilibiliQualityLabel(qn, v.optInt("height", 0));
          StreamOption opt = new StreamOption(
              "bili-v-" + qn + "-" + i,
              qLabel + (bestAudioUrl.isEmpty() ? " (MP4)" : " (DASH 无损合流)"),
              qLabel,
              "mp4",
              "video/mp4",
              vUrl,
              bestAudioUrl,
              estBytes,
              false,
              false,
              referer,
              ua);
          if (seenQuality.contains(qn)) {
            for (int k = 0; k < out.size(); k++) {
              if (out.get(k).id.startsWith("bili-v-" + qn + "-")) {
                out.set(k, opt);
                break;
              }
            }
          } else {
            seenQuality.add(qn);
            out.add(opt);
          }
        }
      }
      if (!bestAudioUrl.isEmpty()) {
        long estAudio = durationSec > 0 && bestAudioBw > 0 ? (bestAudioBw / 8L) * durationSec : -1L;
        out.add(new StreamOption(
            "bili-audio-best",
            "仅音频 (M4A 高码率)",
            "M4A",
            "m4a",
            "audio/mp4",
            "",
            bestAudioUrl,
            estAudio,
            true,
            false,
            referer,
            ua));
      }
    }

    if (out.isEmpty()) {
      JSONArray durl = data.optJSONArray("durl");
      if (durl != null && durl.length() > 0) {
        JSONObject first = durl.optJSONObject(0);
        if (first != null) {
          String u = first.optString("url", "").trim();
          if (!u.isEmpty() && BrowserAddressPolicy.allowed(u)) {
            long sz = first.optLong("size", -1L);
            String qLabel = bilibiliQualityLabel(data.optInt("quality", 64), 0);
            out.add(new StreamOption(
                "bili-durl-0",
                qLabel + " (MP4 直链)",
                qLabel,
                "mp4",
                "video/mp4",
                u,
                "",
                sz,
                false,
                false,
                referer,
                ua));
          }
        }
      }
    }
    return out;
  }

  private static String bilibiliQualityLabel(int qn, int height) {
    switch (qn) {
      case 120: return "4K 超清";
      case 116: return "1080P 60帧";
      case 112: return "1080P 高码率";
      case 80: return "1080P 高清";
      case 64: return "720P 高清";
      case 32: return "480P 清晰";
      case 16: return "360P 流畅";
      default: return height > 0 ? height + "P" : "标清";
    }
  }

  // ============================================================================
  // HLS (.m3u8) Master & Media Playlist Parser
  // ============================================================================

  static MediaResult resolveHls(String url, String ua, String cookie, HttpClient http) throws IOException {
    CloudDriveResolver.HttpResponse resp = http.get(url, headers(ua, url, cookie));
    if (resp.status < 200 || resp.status >= 400) {
      throw new IOException("HLS 播放列表加载失败（HTTP " + resp.status + "）");
    }
    String finalUrl = resp.finalUrl.isEmpty() ? url : resp.finalUrl;
    HlsPlaylist playlist = parseHlsPlaylist(resp.body, finalUrl, ua);
    if (playlist.hasUnsupportedDrm) {
      return new MediaResult(
          Platform.HLS, guessTitleFromUrl(finalUrl), "", formatDuration((int) playlist.totalDurationSec),
          "", finalUrl, "", "该 HLS 流包含加密保护（SAMPLE-AES / DRM），无法直接解密下载。",
          true, Collections.emptyList(), Collections.emptyList());
    }
    List<StreamOption> options = new ArrayList<>();
    if (playlist.isMaster && !playlist.variants.isEmpty()) {
      options.addAll(playlist.variants);
    } else if (!playlist.segmentUrls.isEmpty()) {
      String ext = playlist.initMapUrl.isEmpty() ? "ts" : "mp4";
      String mime = playlist.initMapUrl.isEmpty() ? "video/mp2t" : "video/mp4";
      options.add(new StreamOption(
          "hls-direct",
          "HLS 媒体流（" + playlist.segmentUrls.size() + " 个分片）",
          "HLS",
          ext,
          mime,
          finalUrl,
          "",
          -1L,
          false,
          true,
          finalUrl,
          ua));
    }
    return new MediaResult(
        Platform.HLS,
        guessTitleFromUrl(finalUrl),
        "",
        playlist.totalDurationSec > 0 ? formatDuration((int) Math.round(playlist.totalDurationSec)) : "",
        "",
        finalUrl,
        "",
        options.isEmpty() ? "未在 .m3u8 播放列表中找到有效分片。" : "已解析 HLS 播放列表，下载时将按顺序合并所有分片并存入下载中心。",
        options.isEmpty(),
        options,
        Collections.emptyList());
  }

  /** Pure-JVM parser for both HLS Master (#EXT-X-STREAM-INF) and Media (#EXTINF) playlists. */
  static HlsPlaylist parseHlsPlaylist(String content, String baseUrl, String ua) {
    if (content == null || !content.contains("#EXTM3U")) {
      return new HlsPlaylist(false, false, "", Collections.emptyList(), Collections.emptyList(), 0.0);
    }
    String[] lines = content.replace("\r\n", "\n").replace("\r", "\n").split("\n");
    boolean isMaster = content.contains("#EXT-X-STREAM-INF");
    boolean unsupportedDrm = false;
    String initMap = "";
    List<StreamOption> variants = new ArrayList<>();
    List<String> segments = new ArrayList<>();
    double totalSec = 0.0;

    String pendingResolution = "";
    long pendingBandwidth = 0L;
    boolean expectVariantUrl = false;

    for (String raw : lines) {
      String line = raw.trim();
      if (line.isEmpty()) continue;
      if (line.startsWith("#EXT-X-KEY:")) {
        if (line.contains("SAMPLE-AES") || line.contains("METHOD=AES-128")) {
          unsupportedDrm = true;
        }
        continue;
      }
      if (line.startsWith("#EXT-X-MAP:")) {
        Matcher m = Pattern.compile("URI=\"([^\"]+)\"").matcher(line);
        if (m.find()) {
          String resolved = resolveUrlSafe(baseUrl, m.group(1));
          if (!resolved.isEmpty()) initMap = resolved;
        }
        continue;
      }
      if (line.startsWith("#EXT-X-STREAM-INF:")) {
        expectVariantUrl = true;
        Matcher res = Pattern.compile("RESOLUTION=(\\d+x\\d+)").matcher(line);
        pendingResolution = res.find() ? res.group(1) : "";
        Matcher bw = Pattern.compile("BANDWIDTH=(\\d+)").matcher(line);
        pendingBandwidth = bw.find() ? safeLong(bw.group(1), 0L) : 0L;
        continue;
      }
      if (line.startsWith("#EXTINF:")) {
        String durPart = line.substring("#EXTINF:".length()).split(",", 2)[0].trim();
        try {
          double sec = Double.parseDouble(durPart);
          if (sec > 0) totalSec += sec;
        } catch (NumberFormatException ignored) {}
        continue;
      }
      if (line.startsWith("#")) continue;

      String resolved = resolveUrlSafe(baseUrl, line);
      if (resolved.isEmpty()) continue;
      if (expectVariantUrl) {
        expectVariantUrl = false;
        String badge = !pendingResolution.isEmpty() ? pendingResolution
            : (pendingBandwidth > 0 ? (pendingBandwidth / 1000) + " kbps" : "HLS");
        variants.add(new StreamOption(
            "hls-var-" + variants.size(),
            "HLS " + badge,
            badge,
            "ts",
            "video/mp2t",
            resolved,
            "",
            -1L,
            false,
            true,
            baseUrl,
            ua));
      } else if (!isMaster) {
        segments.add(resolved);
      }
    }
    return new HlsPlaylist(isMaster, unsupportedDrm, initMap, variants, segments, totalSec);
  }

  // ============================================================================
  // Xiaohongshu / Douyin / Weibo / General HTML5 & OpenGraph Extractor
  // ============================================================================

  static MediaResult resolveWebMedia(ExtractedLink link, String ua, String cookie, HttpClient http) throws IOException {
    String mobileUa = "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36";
    String reqUa = (link.platform == Platform.DOUYIN || link.platform == Platform.XIAOHONGSHU) ? mobileUa : ua;
    String finalUrl = link.url;
    if (link.url.contains("xhslink.com") || link.url.contains("v.douyin.com")) {
      finalUrl = http.resolveRedirect(link.url, headers(reqUa, link.platform.loginUrl, cookie));
    }
    CloudDriveResolver.HttpResponse resp = http.get(finalUrl, headers(reqUa, link.platform.loginUrl, cookie));
    if (resp.status < 200 || resp.status >= 400) {
      throw new IOException("页面读取失败（HTTP " + resp.status + "）");
    }
    String pageUrl = resp.finalUrl.isEmpty() ? finalUrl : resp.finalUrl;
    return parseHtmlMedia(link.platform, pageUrl, resp.body, reqUa);
  }

  /** Pure-JVM HTML/JSON media & gallery extractor for Xiaohongshu, Douyin, Weibo, and standard OpenGraph pages. */
  static MediaResult parseHtmlMedia(Platform platform, String pageUrl, String html, String ua) {
    String body = html == null ? "" : html;
    String title = firstMeta(body, "og:title");
    if (title.isEmpty()) {
      Matcher tm = Pattern.compile("<title[^>]*>([^<]{1,180})</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(body);
      if (tm.find()) title = tm.group(1).replaceAll("\\s+", " ").trim();
    }
    if (title.isEmpty()) title = platform.labelZh + "内容";
    String author = firstMeta(body, "author");
    String cover = firstMeta(body, "og:image");

    List<StreamOption> streams = new ArrayList<>();
    List<GalleryImage> images = new ArrayList<>();
    Set<String> seenVideo = new LinkedHashSet<>();
    Set<String> seenImage = new LinkedHashSet<>();

    // 1. OpenGraph video tags
    for (String metaKey : new String[] { "og:video:secure_url", "og:video:url", "og:video" }) {
      String v = cleanEscapedUrl(firstMeta(body, metaKey));
      if (!v.isEmpty() && BrowserAddressPolicy.allowed(v) && seenVideo.add(v)) {
        boolean isHls = v.toLowerCase(Locale.ROOT).contains(".m3u8");
        streams.add(new StreamOption(
            "og-v-" + streams.size(),
            isHls ? "网页 HLS 视频流" : "网页高清视频 (MP4)",
            isHls ? "HLS" : "MP4",
            isHls ? "ts" : "mp4",
            isHls ? "video/mp2t" : "video/mp4",
            v, "", -1L, false, isHls, pageUrl, ua));
      }
    }

    // 2. HTML5 <video> / <source> direct video streams
    Matcher vidTag = Pattern.compile("<(?:video|source)[^>]+src=[\"'](https?://[^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(body);
    while (vidTag.find() && streams.size() < 6) {
      String v = cleanEscapedUrl(vidTag.group(1));
      if (BrowserAddressPolicy.allowed(v) && seenVideo.add(v)) {
        boolean isHls = v.toLowerCase(Locale.ROOT).contains(".m3u8");
        streams.add(new StreamOption(
            "html-v-" + streams.size(),
            isHls ? "HLS 视频流" : "MP4 视频流",
            isHls ? "HLS" : "MP4",
            isHls ? "ts" : "mp4",
            isHls ? "video/mp2t" : "video/mp4",
            v, "", -1L, false, isHls, pageUrl, ua));
      }
    }

    // 3. Xiaohongshu / Douyin embedded JSON URLs (masterUrl / originVideoKey / urlDefault / url_list)
    Matcher masterVideo = Pattern.compile("\"(?:masterUrl|play_url|playAddr|video_url)\"\\s*:\\s*\"(https?:\\\\?/\\\\?/[^\"]+)\"").matcher(body);
    while (masterVideo.find() && streams.size() < 6) {
      String v = cleanEscapedUrl(masterVideo.group(1)).replace("playwm", "play");
      if (BrowserAddressPolicy.allowed(v) && seenVideo.add(v)) {
        streams.add(new StreamOption(
            "json-v-" + streams.size(),
            platform.labelZh + "无水印视频 (MP4)",
            "MP4",
            "mp4",
            "video/mp4",
            v, "", -1L, false, false, pageUrl, ua));
      }
    }

    // 4. Gallery images (Xiaohongshu urlDefault/infoList or multiple og:image tags)
    Matcher xhsImg = Pattern.compile("\"(?:urlDefault|urlPre|originUrl)\"\\s*:\\s*\"(https?:\\\\?/\\\\?/[^\"]+)\"").matcher(body);
    while (xhsImg.find() && images.size() < 18) {
      String imgUrl = cleanEscapedUrl(xhsImg.group(1));
      if (BrowserAddressPolicy.allowed(imgUrl) && seenImage.add(imgUrl)) {
        int idx = images.size() + 1;
        images.add(new GalleryImage("img-" + idx, DownloadFileFormat.safeName(title + "_" + idx + ".jpg"), imgUrl, "image/jpeg", pageUrl));
      }
    }
    Matcher ogImg = Pattern.compile("<meta[^>]+(?:property|name)=[\"']og:image[\"'][^>]+content=[\"'](https?://[^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(body);
    while (ogImg.find() && images.size() < 18) {
      String imgUrl = cleanEscapedUrl(ogImg.group(1));
      if (BrowserAddressPolicy.allowed(imgUrl) && seenImage.add(imgUrl)) {
        int idx = images.size() + 1;
        images.add(new GalleryImage("og-img-" + idx, DownloadFileFormat.safeName(title + "_" + idx + ".jpg"), imgUrl, "image/jpeg", pageUrl));
      }
    }

    boolean empty = streams.isEmpty() && images.isEmpty();
    String notice = empty
        ? platform.labelZh + "当前页面触发了风控验证或需要登录会话，建议点击「在环境中打开网页」登录后重试，或粘贴已登录环境的 Cookie。"
        : (streams.isEmpty()
            ? "已解析出 " + images.size() + " 张高清图文原图，勾选后可批量存入下载中心。"
            : "已解析出 " + streams.size() + " 路视频流" + (images.isEmpty() ? "" : "及 " + images.size() + " 张配图") + "。");

    return new MediaResult(
        platform, title, author, "", cover, pageUrl, platform.loginUrl, notice, empty, streams, images);
  }

  static MediaResult resolveDirectMedia(String url, String ua, String cookie, HttpClient http) throws IOException {
    CloudDriveResolver.HttpResponse head = http.headOrProbe(url, headers(ua, url, cookie));
    if (head.status < 200 || head.status >= 400) {
      throw new IOException("直链媒体访问失败（HTTP " + head.status + "）");
    }
    String finalUrl = head.finalUrl.isEmpty() ? url : head.finalUrl;
    String title = guessTitleFromUrl(finalUrl);
    String ext = DownloadFileFormat.extension(title);
    if (ext.isEmpty()) ext = "mp4";
    String mime = DownloadFileFormat.mimeForName(title, head.contentType, e -> "");
    boolean isImage = mime.startsWith("image/") || ext.equals("jpg") || ext.equals("jpeg") || ext.equals("png") || ext.equals("webp");
    boolean isAudio = mime.startsWith("audio/") || ext.equals("mp3") || ext.equals("m4a") || ext.equals("flac") || ext.equals("wav");
    if (isImage) {
      GalleryImage img = new GalleryImage("direct-img", DownloadFileFormat.safeName(title), finalUrl, mime, finalUrl);
      return new MediaResult(
          Platform.DIRECT_MEDIA, title, "", "", finalUrl, finalUrl, "",
          "已探测到直链图片，可直接保存至下载中心。", false, Collections.emptyList(), Collections.singletonList(img));
    }
    StreamOption opt = new StreamOption(
        "direct-stream",
        (isAudio ? "直链音频" : "直链视频") + " (" + ext.toUpperCase(Locale.ROOT) + ")",
        ext.toUpperCase(Locale.ROOT),
        ext,
        mime,
        isAudio ? "" : finalUrl,
        isAudio ? finalUrl : "",
        head.contentLength,
        isAudio,
        false,
        finalUrl,
        ua);
    return new MediaResult(
        Platform.DIRECT_MEDIA, title, "", "", "", finalUrl, "",
        "已探测到直链媒体，点击下方按钮立即下载至下载中心。", false, Collections.singletonList(opt), Collections.emptyList());
  }

  static MediaResult resolveExternalSite(ExtractedLink link, String ua, String cookie, HttpClient http) {
    String title = link.platform.labelZh + " 视频";
    String cover = "";
    try {
      CloudDriveResolver.HttpResponse resp = http.get(link.url, headers(ua, link.platform.loginUrl, cookie));
      String t = firstMeta(resp.body, "og:title");
      if (!t.isEmpty()) title = t;
      cover = firstMeta(resp.body, "og:image");
    } catch (IOException ignored) {}
    return new MediaResult(
        link.platform,
        title,
        "",
        "",
        cover,
        link.url,
        link.platform.loginUrl,
        link.platform.labelZh + "采用动态签名流媒体保护，受 Android 15 W^X 合规限制未内置第三方二进制解析器；可点击下方在所选代理环境中直接打开原网页观看或粘贴真实 .m3u8 / 直链进行下载。",
        true,
        Collections.emptyList(),
        Collections.emptyList());
  }

  static String formatDuration(int seconds) {
    if (seconds <= 0) return "";
    int h = seconds / 3600;
    int m = (seconds % 3600) / 60;
    int s = seconds % 60;
    if (h > 0) return String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s);
    return String.format(Locale.ROOT, "%02d:%02d", m, s);
  }

  private static String firstMeta(String html, String property) {
    if (html == null || html.isEmpty()) return "";
    String q = Pattern.quote(property);
    Matcher m1 = Pattern.compile("<meta[^>]+(?:property|name)=[\"']" + q + "[\"'][^>]+content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
    if (m1.find()) return decodeHtmlEntities(m1.group(1).trim());
    Matcher m2 = Pattern.compile("<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']" + q + "[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
    if (m2.find()) return decodeHtmlEntities(m2.group(1).trim());
    return "";
  }

  private static String decodeHtmlEntities(String s) {
    return s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">");
  }

  private static String cleanEscapedUrl(String raw) {
    if (raw == null) return "";
    return decodeHtmlEntities(raw.replace("\\u002F", "/").replace("\\u0026", "&").replace("\\/", "/")).trim();
  }

  private static String resolveUrlSafe(String base, String rel) {
    try {
      String out = new URL(new URL(base), rel).toExternalForm();
      return BrowserAddressPolicy.allowed(out) ? out : "";
    } catch (Exception ignored) {
      return "";
    }
  }

  private static String guessTitleFromUrl(String url) {
    try {
      String path = new URL(url).getPath();
      if (path != null && !path.isEmpty()) {
        int slash = path.lastIndexOf('/');
        String seg = slash >= 0 ? path.substring(slash + 1) : path;
        if (!seg.trim().isEmpty()) return java.net.URLDecoder.decode(seg.trim(), "UTF-8");
      }
    } catch (Exception ignored) {}
    return "media_download";
  }

  private static String trimTrailingPunctuation(String raw) {
    String s = raw;
    while (!s.isEmpty()) {
      char c = s.charAt(s.length() - 1);
      if (c == '.' || c == ',' || c == ';' || c == ':' || c == ')' || c == ']' || c == '!' || c == '?') {
        s = s.substring(0, s.length() - 1);
      } else {
        break;
      }
    }
    return s;
  }

  private static long safeLong(String s, long fallback) {
    try {
      return Long.parseLong(s.trim());
    } catch (Exception ignored) {
      return fallback;
    }
  }

  private static Map<String, String> headers(String ua, String referer, String cookie) {
    Map<String, String> map = new LinkedHashMap<>();
    map.put("User-Agent", ua);
    if (referer != null && !referer.isEmpty()) map.put("Referer", referer);
    if (cookie != null && !cookie.trim().isEmpty()) map.put("Cookie", cookie.trim());
    return map;
  }
}
