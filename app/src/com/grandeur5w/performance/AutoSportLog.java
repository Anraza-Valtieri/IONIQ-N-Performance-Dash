package com.grandeur5w.performance;

import android.content.Context;
import android.os.SystemClock;
import java.io.*;
import org.json.JSONObject;

/** Two bounded own logs, closed between writes. Export takes the same lock as rotation. */
final class AutoSportLog {

  static final int LIMIT = 131072;
  private static final Object LOCK = new Object();

  private static File own(Context c, String suffix) {
    return new File(c.getFilesDir(), "auto-sport-" + suffix + ".jsonl");
  }

  static void event(Context c, String type, JSONObject value) {
    synchronized (LOCK) {
      try {
        value.put("event", type);
        value.put("elapsed_ns", SystemClock.elapsedRealtimeNanos());
        byte[] bytes = (value.toString() + "\n").getBytes("UTF-8");
        if (bytes.length > 8192) return;
        File current = own(c, "current"),
          previous = own(c, "previous");
        if (current.length() + bytes.length > LIMIT) {
          if (previous.exists() && !previous.delete()) return;
          if (current.exists() && !current.renameTo(previous)) return;
        }
        FileOutputStream out = new FileOutputStream(current, true);
        try {
          out.write(bytes);
          out.flush();
        } finally {
          out.close();
        }
      } catch (Exception ignored) {
        /* Diagnostics never stop monitoring. */
      } finally {
        ModeTrace.event(type, value);
      }
    }
  }

  static int export(Context c, File dir) throws Exception {
    synchronized (LOCK) {
      int count = 0;
      for (String suffix : new String[] { "previous", "current" }) {
        File f = own(c, suffix);
        if (!f.exists()) continue;
        if (
          !f.isFile() ||
          !f
            .getCanonicalFile()
            .getParentFile()
            .equals(c.getFilesDir().getCanonicalFile()) ||
          f.length() > LIMIT
        ) throw new IOException("auto log bounds");
        long size = f.length();
        String hash = FileDigest.hash(f);
        File copy = new File(dir, f.getName());
        FileInputStream in = new FileInputStream(f);
        FileOutputStream out = new FileOutputStream(copy);
        try {
          byte[] buffer = new byte[8192];
          int n;
          long total = 0;
          while ((n = in.read(buffer)) != -1) {
            total += n;
            if (total > size) throw new IOException("auto log changed");
            out.write(buffer, 0, n);
          }
          out.flush();
          out.getFD().sync();
        } finally {
          in.close();
          out.close();
        }
        if (
          size != f.length() ||
          size != copy.length() ||
          !hash.equals(FileDigest.hash(f)) ||
          !hash.equals(FileDigest.hash(copy))
        ) throw new IOException("auto log hash");
        JSONObject receipt = new JSONObject();
        receipt.put("file", f.getName());
        receipt.put("bytes", size);
        receipt.put("sha256", hash);
        FileOutputStream r = new FileOutputStream(
          new File(dir, f.getName() + ".sha256.json")
        );
        try {
          r.write((receipt.toString() + "\n").getBytes("UTF-8"));
        } finally {
          r.close();
        }
        count++;
      }
      return count;
    }
  }
}
