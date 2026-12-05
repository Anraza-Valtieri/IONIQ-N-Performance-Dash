package com.grandeur5w.performance;

import android.content.Context;
import android.os.SystemClock;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Finite, opt-in diagnostics. One bounded writer; no disk IO on UI/Binder callers. */
final class ModeTrace {

  static final String START_EXTRA = "mode_trace_start";
  static final int SECONDS = 120,
    QUEUE_CAPACITY = 1024,
    FILE_LIMIT = 6291456,
    TOTAL_LIMIT = 50331648;
  private static volatile Session current;
  private static volatile String latest = "모드 추적 대기";

  static boolean collecting() {
    Session s = current;
    return s != null && s.collecting();
  }

  static boolean busy() {
    return current != null;
  }

  static int pid() {
    return android.os.Process.myPid();
  }

  static boolean checkpoint(Runnable after) {
    Session s = current;
    return s != null && s.checkpoint("N_logo_back", after);
  }

  static String status() {
    Session s = current;
    return s == null
      ? latest
      : s.collecting()
        ? "모드 추적 중 · 남은 " +
          Math.max(
            0,
            (s.until - SystemClock.elapsedRealtimeNanos() + 999999999L) /
              1000000000L
          ) +
          "초"
        : "모드 추적 저장 중";
  }

  static synchronized boolean start(Context context) {
    if (current != null || ThrottleTrace.busy()) return false;
    Session s = new Session(context.getApplicationContext());
    current = s;
    latest = "모드 추적 준비";
    try {
      new Thread(s, "nperf-mode-trace-writer").start();
      return true;
    } catch (RuntimeException e) {
      current = null;
      latest = "모드 추적 시작 실패";
      return false;
    }
  }

  static void stop() {
    Session s = current;
    if (s != null) s.stop("user_stop");
  }

  static void event(String type, JSONObject data) {
    Session s = current;
    if (s != null) s.offer(type, data);
  }

  static JSONObject info(Object... pairs) {
    JSONObject j = new JSONObject();
    try {
      for (int i = 0; i + 1 < pairs.length; i += 2) j.put(
        String.valueOf(pairs[i]),
        pairs[i + 1] == null ? JSONObject.NULL : pairs[i + 1]
      );
    } catch (Exception ignored) {}
    return j;
  }

  static void marker(String label) {
    if (collecting()) event(
      "cluster_reference",
      info(
        "label",
        label,
        "reference",
        "user_read_cluster_then_tap",
        "physical_button_time_known",
        false
      )
    );
  }

  static String script(String body) {
    return (
      "(function(){var r=(" +
      body +
      ");var g=window.GrandeurLive;return [r,g&&g.traceState?g.traceState():null];})()"
    );
  }

  static void submit(
    String ui,
    LatestUiBridge.Request r,
    boolean visible,
    boolean focus
  ) {
    JSONObject data = info(
      "ui_session",
      ui,
      "bridge_id",
      r.id,
      "epoch",
      r.epoch,
      "clear",
      r.clear,
      "captured_ns",
      r.capturedNs,
      "submitted_ns",
      r.submittedNs,
      "visible",
      visible,
      "focus",
      focus
    );
    if (!r.clear) try {
      JSONObject p = new JSONObject(r.payload);
      JSONArray d = p.optJSONArray("d");
      data.put("mode", d == null ? JSONObject.NULL : d.opt(38));
      data.put("mode_live", d == null ? JSONObject.NULL : d.opt(39));
      data.put("mode_event_ms", p.opt("m"));
      data.put("initial_default", p.optBoolean("b"));
    } catch (Exception ignored) {}
    event("ui_mode_submit", data);
  }

  static String reply(
    String ui,
    LatestUiBridge.Request r,
    String value,
    String ack,
    boolean visible,
    boolean focus
  ) {
    Object result = JSONObject.NULL,
      state = JSONObject.NULL;
    String unwrapped = "null",
      error = "";
    try {
      JSONArray a = new JSONArray(value);
      result = a.get(0);
      state = a.opt(1);
      unwrapped = result == JSONObject.NULL ? "null" : result.toString();
    } catch (Exception e) {
      error = "invalid_trace_reply";
    }
    event(
      "ui_mode_reply",
      info(
        "ui_session",
        ui,
        "bridge_id",
        r.id,
        "epoch",
        r.epoch,
        "ack",
        ack,
        "visible",
        visible,
        "focus",
        focus,
        "clear",
        r.clear,
        "result",
        result,
        "dom_state",
        state,
        "error",
        error,
        "is_GPU_paint_or_OEM_compositor_confirmation",
        false
      )
    );
    return unwrapped;
  }

  private static final class Entry {

    final String type;
    final JSONObject data;
    final long at, seq;
    final Runnable after;

    Entry(String t, JSONObject d, long a, long n) {
      this(t, d, a, n, null);
    }

    Entry(String t, JSONObject d, long a, long n, Runnable r) {
      type = t;
      data = d;
      at = a;
      seq = n;
      after = r;
    }
  }

  private static final class Session implements Runnable {

    final Context context;
    final String id = UUID.randomUUID().toString();
    final long start = SystemClock.elapsedRealtimeNanos(),
      wall = System.currentTimeMillis();
    final ArrayBlockingQueue<Entry> queue = new ArrayBlockingQueue<Entry>(
      QUEUE_CAPACITY
    );
    volatile long until = start + SECONDS * 1000000000L;
    private volatile boolean accepting = true;
    private long offered, dropped, written, bytes;
    private String reason = "duration_complete",
      error = "";

    Session(Context c) {
      context = c;
    }

    boolean collecting() {
      return accepting && SystemClock.elapsedRealtimeNanos() < until;
    }

    synchronized void stop(String why) {
      until = Math.min(until, SystemClock.elapsedRealtimeNanos());
      reason = why;
    }

    synchronized void offer(String type, JSONObject data) {
      if (
        !accepting || SystemClock.elapsedRealtimeNanos() > until + 1500000000L
      ) return;
      // The caller transfers a freshly built, immutable-after-enqueue diagnostic object.
      if (
        !queue.offer(
          new Entry(type, data, SystemClock.elapsedRealtimeNanos(), ++offered)
        )
      ) dropped++;
    }

    synchronized boolean checkpoint(String why, Runnable after) {
      if (
        !accepting || SystemClock.elapsedRealtimeNanos() > until + 1500000000L
      ) return false;
      Entry e = new Entry(
        "trace_checkpoint",
        info("reason", why),
        SystemClock.elapsedRealtimeNanos(),
        ++offered,
        after
      );
      if (!queue.offer(e)) {
        dropped++;
        return false;
      }
      return true;
    }

    private boolean slot;

    private void process(
      Entry e,
      BufferedOutputStream out,
      FileOutputStream raw,
      File file
    ) throws Exception {
      write(out, e.type, e.data, e.at, e.seq);
      if ("trace_checkpoint".equals(e.type)) try {
        out.flush();
        raw.getFD().sync();
        File parent = context.getExternalFilesDir(null);
        if (parent == null) throw new IOException("external_unavailable");
        File dir = new File(
          parent,
          "N_MODE_TRACE_" + id + "_CHECKPOINT_" + (slot ? "B" : "A")
        );
        slot = !slot;
        if (!dir.exists() && !dir.mkdir()) throw new IOException(
          "checkpoint_directory"
        );
        copy(file, dir);
      } catch (Exception failure) {
        offer(
          "checkpoint_export_error",
          info("error", failure.getClass().getSimpleName())
        );
      } finally {
        if (e.after != null) e.after.run();
      }
    }

    private void write(
      OutputStream out,
      String type,
      JSONObject data,
      long at,
      long seq
    ) throws Exception {
      JSONObject j = info(
        "event",
        type,
        "trace_id",
        id,
        "seq",
        seq,
        "observed_ns",
        at,
        "pid",
        pid(),
        "data",
        data
      );
      byte[] block = (j.toString() + "\n").getBytes("UTF-8");
      if (
        block.length > 32768 ||
        bytes + block.length >
          ("trace_end".equals(type) ? FILE_LIMIT : FILE_LIMIT - 4096)
      ) throw new IOException("trace_size_limit");
      out.write(block);
      bytes += block.length;
      written++;
    }

    public void run() {
      File file = new File(
        context.getFilesDir(),
        "mode-trace-" + id + ".jsonl"
      );
      FileOutputStream raw = null;
      BufferedOutputStream out = null;
      try {
        long total = 0;
        File[] all = context.getFilesDir().listFiles();
        if (all != null) for (File f : all)
          if (f.getName().matches("mode-trace-[a-f0-9-]{36}\\.jsonl")) total +=
            f.length();
        if (total > TOTAL_LIMIT - FILE_LIMIT) throw new IOException(
          "trace_total_budget"
        );
        raw = new FileOutputStream(file);
        out = new BufferedOutputStream(raw, 32768);
        write(
          out,
          "trace_start",
          info(
            "version",
            "1.0.36",
            "wall_start_ms",
            wall,
            "start_ns",
            start,
            "requested_seconds",
            SECONDS,
            "queue_capacity",
            QUEUE_CAPACITY,
            "file_limit",
            FILE_LIMIT,
            "auto_enabled",
            AutoSportService.enabled(context),
            "physical_reference_automatic",
            false,
            "cluster_shadow_scope",
            "shared_foreground_and_background_reader",
            "production_mode_source",
            "gateway_periodic_fn7b",
            "production_mode_formula",
            "payload[0]&3:0COMFORT,1SPORT,3ECO,2unknown",
            "cluster_shadow_functions",
            "0x12/len8,0x7b/len6",
            "cluster_shadow_sampling",
            "every_matching_record_no_same_value_sampling",
            "cluster_candidate_used_for_UI_or_auto_launch",
            false
          ),
          start,
          0
        );
        long flushed = start,
          nextCheckpoint = start + 5000000000L;
        while (SystemClock.elapsedRealtimeNanos() < until + 1500000000L) {
          Entry e = queue.poll(100, TimeUnit.MILLISECONDS);
          if (e != null) process(e, out, raw, file);
          long now = SystemClock.elapsedRealtimeNanos();
          if (now >= nextCheckpoint) {
            checkpoint("periodic_5s", null);
            nextCheckpoint = now + 5000000000L;
          }
          if (now - flushed >= 1000000000L) {
            out.flush();
            flushed = now;
          }
        }
        synchronized (this) {
          accepting = false;
        }
        Entry e;
        while ((e = queue.poll()) != null) process(e, out, raw, file);
      } catch (Exception e) {
        error =
          e.getClass().getSimpleName() + ":" + String.valueOf(e.getMessage());
        reason = "trace_failure";
      } finally {
        synchronized (this) {
          accepting = false;
        }
        try {
          if (out != null) {
            write(
              out,
              "trace_end",
              info(
                "reason",
                reason,
                "error",
                error,
                "capture_end_ns",
                until,
                "capture_seconds",
                (until - start) / 1000000000.0,
                "offered",
                offered,
                "queue_dropped",
                dropped,
                "written_before_end",
                written,
                "pending_discarded",
                queue.size()
              ),
              SystemClock.elapsedRealtimeNanos(),
              offered + 1
            );
            out.flush();
            raw.getFD().sync();
          }
        } catch (Exception e) {
          error += ";end_write_failure";
        }
        try {
          if (out != null) out.close();
          else if (raw != null) raw.close();
        } catch (Exception ignored) {}
        String result = "모드 추적 종료: " + reason;
        try {
          if (file.isFile() && file.length() > 0) {
            File parent = context.getExternalFilesDir(null);
            if (parent == null) throw new IOException("external_unavailable");
            File dir = new File(parent, "N_MODE_TRACE_" + id);
            if (!dir.mkdir()) throw new IOException("export_directory");
            copy(file, dir);
            result += " · 자동 복사/해시 확인 완료";
          } else result += " · 기록 파일 없음";
        } catch (Exception e) {
          result += " · 외부 복사 실패 (내부 원본 유지)";
        }
        latest = result;
        synchronized (ModeTrace.class) {
          if (current == this) current = null;
        }
      }
    }
  }

  private static void copy(File f, File dir) throws Exception {
    long size = f.length();
    String hash = FileDigest.hash(f);
    File target = new File(dir, f.getName()),
      pending = new File(dir, f.getName() + ".pending");
    FileInputStream in = new FileInputStream(f);
    FileOutputStream out = new FileOutputStream(pending);
    try {
      byte[] b = new byte[8192];
      int n;
      long count = 0;
      while ((n = in.read(b)) != -1) {
        count += n;
        if (count > size) throw new IOException("trace_changed");
        out.write(b, 0, n);
      }
      out.flush();
      out.getFD().sync();
    } finally {
      in.close();
      out.close();
    }
    if (
      size != f.length() ||
      size != pending.length() ||
      !hash.equals(FileDigest.hash(f)) ||
      !hash.equals(FileDigest.hash(pending))
    ) throw new IOException("trace_hash");
    if (!pending.renameTo(target)) throw new IOException("trace_publish");
    File receiptPending = new File(dir, f.getName() + ".sha256.json.pending"),
      receiptTarget = new File(dir, f.getName() + ".sha256.json");
    FileOutputStream receipt = new FileOutputStream(receiptPending);
    try {
      receipt.write(
        (
          info("file", f.getName(), "bytes", size, "sha256", hash).toString() +
          "\n"
        ).getBytes("UTF-8")
      );
      receipt.flush();
      receipt.getFD().sync();
    } finally {
      receipt.close();
    }
    if (!receiptPending.renameTo(receiptTarget)) throw new IOException(
      "receipt_publish"
    );
  }

  static int export(Context c, File dir) throws Exception {
    if (busy()) throw new IOException("모드 추적 종료 후 내보내세요");
    int count = 0;
    long total = 0;
    File[] all = c.getFilesDir().listFiles();
    if (all != null) for (File f : all)
      if (
        f.isFile() &&
        f.getName().matches("mode-trace-[a-f0-9-]{36}\\.jsonl") &&
        f
          .getCanonicalFile()
          .getParentFile()
          .equals(c.getFilesDir().getCanonicalFile())
      ) {
        total += f.length();
        if (
          f.length() > FILE_LIMIT || total > TOTAL_LIMIT
        ) throw new IOException("trace_export_budget");
        copy(f, dir);
        count++;
      }
    return count;
  }
}
