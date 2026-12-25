package local.pocketchat;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.function.BooleanSupplier;

/**
 * 100% Android-native lossless DASH video + audio remuxer using MediaExtractor + MediaMuxer.
 * Zero FFmpeg, zero external binaries, fully compliant with Android 15 (targetSdk 35) W^X policy.
 */
final class DashMediaMuxer {
  private static final int INITIAL_BUFFER_BYTES = 1024 * 1024;
  private static final int MAX_BUFFER_BYTES = 8 * 1024 * 1024;

  private DashMediaMuxer() {}

  static void muxToMp4(File videoFile, File audioFile, File outputMp4, BooleanSupplier cancelled) throws IOException {
    if (videoFile == null || !videoFile.isFile() || audioFile == null || !audioFile.isFile()) {
      throw new IOException("缺少音视频轨源文件，无法无损合流");
    }
    MediaExtractor videoExtractor = new MediaExtractor();
    MediaExtractor audioExtractor = new MediaExtractor();
    MediaMuxer muxer = null;
    boolean started = false;
    boolean success = false;
    try {
      videoExtractor.setDataSource(videoFile.getAbsolutePath());
      audioExtractor.setDataSource(audioFile.getAbsolutePath());

      int videoSrcTrack = selectTrackByPrefix(videoExtractor, "video/");
      int audioSrcTrack = selectTrackByPrefix(audioExtractor, "audio/");
      if (videoSrcTrack < 0 || audioSrcTrack < 0) {
        throw new IOException("未能识别有效的视频轨或音频轨");
      }

      videoExtractor.selectTrack(videoSrcTrack);
      audioExtractor.selectTrack(audioSrcTrack);
      MediaFormat videoFormat = videoExtractor.getTrackFormat(videoSrcTrack);
      MediaFormat audioFormat = audioExtractor.getTrackFormat(audioSrcTrack);

      muxer = new MediaMuxer(outputMp4.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
      int outVideoTrack = muxer.addTrack(videoFormat);
      int outAudioTrack = muxer.addTrack(audioFormat);
      muxer.start();
      started = true;

      ByteBuffer buffer = ByteBuffer.allocateDirect(INITIAL_BUFFER_BYTES);
      copyTrack(videoExtractor, muxer, outVideoTrack, buffer, cancelled);
      copyTrack(audioExtractor, muxer, outAudioTrack, buffer, cancelled);

      muxer.stop();
      started = false;
      success = true;
    } catch (IOException e) {
      throw e;
    } catch (RuntimeException e) {
      throw new IOException("原生 MP4 无损封装失败：" + e.getMessage(), e);
    } finally {
      try { videoExtractor.release(); } catch (RuntimeException ignored) {}
      try { audioExtractor.release(); } catch (RuntimeException ignored) {}
      if (muxer != null) {
        if (started) {
          try { muxer.stop(); } catch (RuntimeException ignored) {}
        }
        try { muxer.release(); } catch (RuntimeException ignored) {}
      }
      if (!success && outputMp4 != null && outputMp4.exists()) {
        outputMp4.delete();
      }
    }
  }

  private static int selectTrackByPrefix(MediaExtractor extractor, String mimePrefix) {
    int count = extractor.getTrackCount();
    for (int i = 0; i < count; i++) {
      MediaFormat format = extractor.getTrackFormat(i);
      String mime = format.getString(MediaFormat.KEY_MIME);
      if (mime != null && mime.startsWith(mimePrefix)) {
        return i;
      }
    }
    return -1;
  }

  private static void copyTrack(
      MediaExtractor extractor,
      MediaMuxer muxer,
      int outTrackIndex,
      ByteBuffer initialBuffer,
      BooleanSupplier cancelled) throws IOException {
    ByteBuffer buffer = initialBuffer;
    MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    long lastPtsUs = -1L;

    while (true) {
      if (cancelled != null && cancelled.getAsBoolean()) {
        throw new IOException("合流已取消");
      }
      buffer.clear();
      int sampleSize;
      try {
        sampleSize = extractor.readSampleData(buffer, 0);
      } catch (IllegalArgumentException tooSmall) {
        if (buffer.capacity() >= MAX_BUFFER_BYTES) {
          throw new IOException("媒体帧超出原生封装缓冲上限", tooSmall);
        }
        buffer = ByteBuffer.allocateDirect(Math.min(MAX_BUFFER_BYTES, buffer.capacity() * 2));
        sampleSize = extractor.readSampleData(buffer, 0);
      }
      if (sampleSize < 0) break;

      long pts = extractor.getSampleTime();
      if (pts < 0L) pts = lastPtsUs < 0L ? 0L : lastPtsUs + 1L;
      if (lastPtsUs >= 0L && pts < lastPtsUs) pts = lastPtsUs;
      lastPtsUs = pts;

      info.offset = 0;
      info.size = sampleSize;
      info.presentationTimeUs = pts;
      info.flags = mapSampleFlags(extractor.getSampleFlags());
      muxer.writeSampleData(outTrackIndex, buffer, info);
      extractor.advance();
    }
  }

  private static int mapSampleFlags(int extractorFlags) {
    int codecFlags = 0;
    if ((extractorFlags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
      codecFlags |= MediaCodec.BUFFER_FLAG_KEY_FRAME;
    }
    if ((extractorFlags & MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
      codecFlags |= MediaCodec.BUFFER_FLAG_PARTIAL_FRAME;
    }
    return codecFlags;
  }
}
