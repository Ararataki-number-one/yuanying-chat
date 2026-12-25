package local.pocketchat;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/**
 * Clean-room native HLS (.m3u8) sequential segment downloader & assembler.
 * Routes all segment fetches through the user's chosen environment route via PluginRouteClient
 * and publishes the merged output transactionally into BrowserDownloadStore / DownloadLibrary.
 */
final class HlsSegmentDownloader {
  private static final int MAX_SEGMENT_BYTES = 16 * 1024 * 1024;
  private static final long MAX_TOTAL_BYTES = 512L * 1024 * 1024;

  interface Progress {
    void onProgress(int completedSegments, int totalSegments, long totalBytes);
  }

  private HlsSegmentDownloader() {}

  static JSONObject downloadAndSave(
      Context context,
      PluginRouteClient.BoundRoute route,
      String playlistUrl,
      String title,
      String userAgent,
      String referer,
      String cookie,
      BooleanSupplier cancelled,
      Progress progress) throws IOException {
    Map<String, String> h = PluginRouteClient.headersWith(userAgent, referer, cookie);
    PluginRouteClient.Response listResp = PluginRouteClient.get(route, playlistUrl, h, 2 * 1024 * 1024);
    if (listResp.status < 200 || listResp.status >= 400) {
      throw new IOException("HLS 播放列表下载失败（HTTP " + listResp.status + "）");
    }
    String baseUrl = listResp.finalUrl.isEmpty() ? playlistUrl : listResp.finalUrl;
    MediaLinkResolver.HlsPlaylist parsed = MediaLinkResolver.parseHlsPlaylist(listResp.text(), baseUrl, userAgent);
    if (parsed.hasUnsupportedDrm) {
      throw new IOException("该 HLS 流受加密保护，暂不支持直接下载");
    }
    if (parsed.isMaster && !parsed.variants.isEmpty()) {
      String variantUrl = parsed.variants.get(0).videoUrl;
      PluginRouteClient.Response sub = PluginRouteClient.get(route, variantUrl, h, 2 * 1024 * 1024);
      parsed = MediaLinkResolver.parseHlsPlaylist(sub.text(), sub.finalUrl.isEmpty() ? variantUrl : sub.finalUrl, userAgent);
    }
    if (parsed.segmentUrls.isEmpty()) {
      throw new IOException("HLS 播放列表中没有可下载的分片");
    }

    boolean isFmp4 = !parsed.initMapUrl.isEmpty();
    String ext = isFmp4 ? ".mp4" : ".ts";
    String mime = isFmp4 ? "video/mp4" : "video/mp2t";
    File cacheDir = PluginRouteClient.pluginCacheDir(context);
    File outTmp = File.createTempFile("hls-merged-", ext, cacheDir);
    long totalBytes = 0L;
    int totalSegments = parsed.segmentUrls.size();
    try {
      try (FileOutputStream out = new FileOutputStream(outTmp)) {
        if (isFmp4) {
          if (cancelled != null && cancelled.getAsBoolean()) throw new IOException("下载已取消");
          PluginRouteClient.Response initResp = PluginRouteClient.get(route, parsed.initMapUrl, h, MAX_SEGMENT_BYTES);
          if (initResp.status < 200 || initResp.status >= 300) {
            throw new IOException("HLS 初始化分片下载失败（HTTP " + initResp.status + "）");
          }
          out.write(initResp.body);
          totalBytes += initResp.body.length;
        }
        for (int i = 0; i < totalSegments; i++) {
          if (cancelled != null && cancelled.getAsBoolean()) throw new IOException("下载已取消");
          PluginRouteClient.Response seg = PluginRouteClient.get(route, parsed.segmentUrls.get(i), h, MAX_SEGMENT_BYTES);
          if (seg.status < 200 || seg.status >= 300) {
            throw new IOException("HLS 分片 " + (i + 1) + "/" + totalSegments + " 下载失败（HTTP " + seg.status + "）");
          }
          totalBytes += seg.body.length;
          if (totalBytes > MAX_TOTAL_BYTES) {
            throw new IOException("合并后流媒体超出 512 MB 限额");
          }
          out.write(seg.body);
          if (progress != null) progress.onProgress(i + 1, totalSegments, totalBytes);
        }
        out.getFD().sync();
      }
      String baseName = (title == null || title.trim().isEmpty()) ? "hls_video" : title.trim();
      if (!baseName.toLowerCase(java.util.Locale.ROOT).endsWith(ext)) {
        baseName = baseName + ext;
      }
      return PluginRouteClient.saveLocalFileToDownloads(context, route.slot, outTmp, baseName, mime, baseUrl);
    } finally {
      if (outTmp.exists()) outTmp.delete();
    }
  }
}
