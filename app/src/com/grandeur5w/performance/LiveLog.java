package com.grandeur5w.performance;

import android.content.Context;
import android.os.SystemClock;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.JSONObject;

/** Optional bounded diagnostics; reaching the log budget never stops the screen. */
final class LiveLog {

  private static final long LOG_BUDGET = 2L * 1024 * 1024;
  private static final long INITIAL_BUDGET = LOG_BUDGET - 262144;
  private static final long EXPORT_BUDGET = LOG_BUDGET + 262144;
  private static final long LOG_LIMIT = 250000;
  private static final long LOG_WRITE_LIMIT = 258048;
  private static final long FILE_EXPORT_LIMIT = 262144;
  private static final String LIVE_LOG_PREFIX = "performance-";
  private static final String LIVE_LOG_SUFFIX = ".jsonl";
  private static final String LIVE_LOG_PATTERN =
    "^performance-[a-f0-9-]{36}\\.jsonl$";

  private FileOutputStream output;
  private long bytes;
  private long seq;

  LiveLog(Context context) {
    File file = new File(
      context.getFilesDir(),
      LIVE_LOG_PREFIX + UUID.randomUUID() + LIVE_LOG_SUFFIX
    );

    try {
      long total = totalLiveLogBytes(context);
      if (total > INITIAL_BUDGET) {
        throw new IOException("diagnostic budget");
      }
      output = new FileOutputStream(file, false);
    } catch (Exception e) {
      output = null;
    }
  }

  private static long totalLiveLogBytes(Context context) {
    long total = 0;
    File[] files = context.getFilesDir().listFiles();
    if (files != null) {
      for (File candidate : files) {
        if (candidate.getName().matches(LIVE_LOG_PATTERN)) {
          total += candidate.length();
        }
      }
    }
    return total;
  }

  synchronized void event(String type, JSONObject data) {
    if (output == null || bytes > LOG_LIMIT) {
      return;
    }

    try {
      data.put("event", type);
      data.put("seq", ++seq);
      data.put("elapsed_ns", SystemClock.elapsedRealtimeNanos());

      byte[] block = (data.toString() + "\n").getBytes(StandardCharsets.UTF_8);
      if (bytes + block.length > LOG_WRITE_LIMIT) {
        return;
      }

      output.write(block);
      bytes += block.length;
    } catch (Exception ignored) {
      closeOutput();
    }
  }

  synchronized void close() {
    if (output == null) {
      return;
    }

    try {
      output.flush();
      output.getFD().sync();
    } catch (Exception ignored) {
    } finally {
      closeOutput();
    }
  }

  private void closeOutput() {
    if (output != null) {
      try {
        output.close();
      } catch (Exception ignored) {
        // Disable the stream regardless of close failure.
      } finally {
        output = null;
      }
    }
  }

  static File export(Context context) throws Exception {
    File parent = context.getExternalFilesDir(null);
    if (parent == null || !parent.isDirectory()) {
      throw new IOException("앱 외부폴더 없음");
    }

    File dir = new File(parent, "N_PERFORMANCE_" + UUID.randomUUID());
    if (!dir.mkdir()) {
      throw new IOException("새 폴더 생성 실패");
    }

    File[] all = context.getFilesDir().listFiles();
    int count = 0;
    long total = 0;

    if (all != null) {
      for (File source : all) {
        if (isLiveLogFile(context, source)) {
          long size = source.length();
          if (size > FILE_EXPORT_LIMIT || total + size > EXPORT_BUDGET) {
            throw new IOException("진단 복사 한도");
          }

          copyLiveLog(dir, source, size);
          total += size;
          count++;
        }
      }
    }

    count += AutoSportLog.export(context, dir);
    count += ModeTrace.export(context, dir);
    count += ThrottleTrace.export(context, dir);

    if (count == 0) {
      throw new IOException("복사할 진단 없음");
    }
    return dir;
  }

  private static boolean isLiveLogFile(
    Context context,
    File source
  ) throws IOException {
    return (
      source.isFile() &&
      source
        .getCanonicalFile()
        .getParentFile()
        .equals(context.getFilesDir().getCanonicalFile()) &&
      source.getName().matches(LIVE_LOG_PATTERN)
    );
  }

  private static void copyLiveLog(
    File dir,
    File source,
    long size
  ) throws Exception {
    String before = FileDigest.hash(source);
    File destination = new File(dir, source.getName());

    try (
      FileInputStream input = new FileInputStream(source);
      FileOutputStream output = new FileOutputStream(destination)
    ) {
      byte[] buffer = new byte[8192];
      int read;
      long copied = 0;
      while ((read = input.read(buffer)) != -1) {
        copied += read;
        if (copied > size) {
          throw new IOException("닫히지 않은 로그");
        }
        output.write(buffer, 0, read);
      }
      output.flush();
      output.getFD().sync();
    }

    if (
      size != source.length() ||
      size != destination.length() ||
      !before.equals(FileDigest.hash(source)) ||
      !before.equals(FileDigest.hash(destination))
    ) {
      throw new IOException("로그 재해시 불일치");
    }

    writeReceipt(dir, source.getName(), size, before);
  }

  private static void writeReceipt(
    File dir,
    String name,
    long size,
    String sha256
  ) throws Exception {
    JSONObject receipt = new JSONObject();
    receipt.put("file", name);
    receipt.put("bytes", size);
    receipt.put("sha256", sha256);

    File receiptFile = new File(dir, name + ".sha256.json");
    try (FileOutputStream output = new FileOutputStream(receiptFile)) {
      output.write(
        (receipt.toString() + "\n").getBytes(StandardCharsets.UTF_8)
      );
    }
  }
}
