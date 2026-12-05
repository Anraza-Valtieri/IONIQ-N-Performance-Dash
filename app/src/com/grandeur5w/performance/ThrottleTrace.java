package com.grandeur5w.performance;

import android.content.Context;
import android.os.SystemClock;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Opt-in, foreground-only candidate capture. Caller must pass the verified LiveClient owner. */
final class ThrottleTrace {

  static final String START_EXTRA = "throttle_probe_start";
  static final int SECONDS = 120,
    QUEUE_CAPACITY = 512,
    FILE_LIMIT = 6291456,
    TOTAL_LIMIT = 25165824;
  private static volatile Session current;
  private static volatile ViewState latest = new ViewState(
    0,
    SECONDS,
    0,
    0,
    null,
    null,
    null,
    -1,
    "스로틀 후보 기록 대기"
  );

  static final class ViewState {

    final int elapsedSeconds, remainingSeconds;
    final long records, drops, lastRawAgeMs;
    final Integer latestRaw, latestPedalRaw;
    final Float latestCandidate;
    final String status;

    ViewState(
      int elapsed,
      int remaining,
      long records,
      long drops,
      Integer raw,
      Integer pedal,
      Float candidate,
      long age,
      String status
    ) {
      elapsedSeconds = elapsed;
      remainingSeconds = remaining;
      this.records = records;
      this.drops = drops;
      latestRaw = raw;
      latestPedalRaw = pedal;
      latestCandidate = candidate;
      lastRawAgeMs = age;
      this.status = status;
    }
  }

  static boolean busy() {
    return current != null;
  }

  static boolean collecting() {
    Session s = current;
    return s != null && s.collecting();
  }

  static ViewState view() {
    Session s = current;
    return s == null ? latest : s.view(null);
  }

  static String status() {
    return view().status;
  }

  static synchronized boolean start(Context context, Object owner) {
    if (
      context == null || owner == null || current != null || ModeTrace.busy()
    ) return false;
    Session s = new Session(context.getApplicationContext(), owner);
    current = s;
    try {
      new Thread(s, "nperf-throttle-trace-writer").start();
      return true;
    } catch (RuntimeException e) {
      current = null;
      latest = new ViewState(
        0,
        0,
        0,
        0,
        null,
        null,
        null,
        -1,
        "스로틀 후보 기록 시작 실패"
      );
      return false;
    }
  }

  static void frame(
    Object owner,
    long connection,
    HscanFrameDecoder.Frame frame
  ) {
    Session s = current;
    if (s != null) s.frame(owner, connection, frame);
  }

  /** Transfers a newly built, immutable-after-enqueue JSON object from the reader worker. */
  static void reference(Object owner, JSONObject data) {
    Session s = current;
    if (s != null) s.reference(owner, data);
  }

  static void marker(String label) {
    Session s = current;
    if (s != null && allowedMarker(label)) s.marker(label);
  }

  static void stop(Object owner, String why) {
    Session s = current;
    if (s != null) s.stop(owner, why);
  }

  static void stop(String why) {
    Session s = current;
    if (s != null) s.stop(s.owner, why);
  }

  private static boolean allowedMarker(String s) {
    return (
      "IDLE".equals(s) ||
      "PEDAL_LIGHT".equals(s) ||
      "PEDAL_RELEASE".equals(s) ||
      "AC_ON".equals(s) ||
      "AC_OFF".equals(s) ||
      "NOTE".equals(s)
    );
  }

  private static String bounded(String s) {
    if (s == null) return "user_stop";
    s = s.replace('\r', ' ').replace('\n', ' ');
    return s.length() > 120 ? s.substring(0, 120) : s;
  }

  private static boolean strict(HscanFrameDecoder.Frame f) {
    return (
      f != null &&
      f.sender == 0x0b &&
      f.receiver == 0x8e &&
      f.type == 1 &&
      f.function == 0x8bc7 &&
      !f.canFdHypothesis &&
      f.completeBatch
    );
  }

  private static final class Entry {

    final int kind;
    final long seq, at, connection;
    final HscanFrameDecoder.Frame frame;
    final HscanFrameDecoder.Record record;
    final JSONObject data;
    final String label;

    Entry(
      int kind,
      long seq,
      long at,
      long connection,
      HscanFrameDecoder.Frame frame,
      HscanFrameDecoder.Record record,
      JSONObject data,
      String label
    ) {
      this.kind = kind;
      this.seq = seq;
      this.at = at;
      this.connection = connection;
      this.frame = frame;
      this.record = record;
      this.data = data;
      this.label = label;
    }
  }

  private static final class Session implements Runnable {

    final Context context;
    final Object owner;
    final String id = UUID.randomUUID().toString();
    final long start = SystemClock.elapsedRealtimeNanos(),
      wall = System.currentTimeMillis();
    final ArrayBlockingQueue<Entry> queue = new ArrayBlockingQueue<Entry>(
      QUEUE_CAPACITY
    );
    volatile long until = start + SECONDS * 1000000000L;
    private volatile boolean accepting = true;
    private long offered, accepted, dropped, written, bytes, rawRecords, referenceSamples, failedEntries, ignoredOwner, ignoredTime, ignoredReferenceTime;
    private long latestArrival = -1;
    private Integer raw, pedal;
    private Float candidate;
    private String reason = "duration_complete",
      error = "";

    Session(Context c, Object owner) {
      context = c;
      this.owner = owner;
    }

    boolean collecting() {
      return accepting && SystemClock.elapsedRealtimeNanos() < until;
    }

    synchronized ViewState view(String result) {
      long now = SystemClock.elapsedRealtimeNanos();
      int elapsed = (int) Math.max(
        0,
        Math.min(SECONDS, (Math.min(now, until) - start) / 1000000000L)
      );
      int remaining = collecting()
        ? (int) Math.max(0, (until - now + 999999999L) / 1000000000L)
        : 0;
      long age =
        latestArrival >= 0 && now >= latestArrival
          ? (now - latestArrival) / 1000000L
          : -1;
      String status =
        result != null
          ? result
          : collecting()
            ? "스로틀 후보 기록 중 · 남은 " + remaining + "초"
            : "스로틀 후보 기록 저장 중";
      return new ViewState(
        elapsed,
        remaining,
        rawRecords,
        dropped,
        raw,
        pedal,
        candidate,
        age,
        status
      );
    }

    private boolean owner(Object value) {
      if (value == owner) return true;
      ignoredOwner++;
      return false;
    }

    private void stopLocked(String why, long at) {
      if (!accepting) return;
      accepting = false;
      if (at < until) {
        until = Math.max(start, at);
        reason = bounded(why);
      }
    }

    synchronized void stop(Object value, String why) {
      if (owner(value)) stopLocked(why, SystemClock.elapsedRealtimeNanos());
    }

    private void offer(Entry e) {
      offered++;
      if (queue.offer(e)) accepted++;
      else {
        dropped++;
        stopLocked("queue_full", e.at);
      }
    }

    synchronized void frame(
      Object value,
      long connection,
      HscanFrameDecoder.Frame f
    ) {
      if (!owner(value) || !collecting() || !strict(f)) return;
      long now = SystemClock.elapsedRealtimeNanos();
      if (
        connection <= 0 ||
        f.firstByteArrivalNs < 0 ||
        f.firstByteArrivalNs > f.completedArrivalNs ||
        f.completedArrivalNs < start ||
        f.completedArrivalNs > until ||
        f.completedArrivalNs > now
      ) {
        ignoredTime++;
        return;
      }
      for (HscanFrameDecoder.Record r : f.records) {
        if (r.micomFunction != 0x73 || r.length != 8) continue;
        if (!collecting()) break;
        // Frame/Record payload storage is immutable. No clone, JSON or hex work on this callback.
        offer(new Entry(0, offered + 1, now, connection, f, r, null, null));
      }
    }

    synchronized void reference(Object value, JSONObject data) {
      if (!owner(value) || !collecting() || data == null) return;
      long now = SystemClock.elapsedRealtimeNanos();
      Object stamp = data.opt("snapshot_ns");
      if (!(stamp instanceof Number)) {
        ignoredReferenceTime++;
        return;
      }
      long snapshot = ((Number) stamp).longValue();
      if (
        ((Number) stamp).doubleValue() != snapshot ||
        snapshot < start ||
        snapshot > until ||
        snapshot > now
      ) {
        ignoredReferenceTime++;
        return;
      }
      offer(new Entry(1, offered + 1, now, 0, null, null, data, null));
    }

    synchronized void marker(String label) {
      if (collecting()) offer(
        new Entry(
          2,
          offered + 1,
          SystemClock.elapsedRealtimeNanos(),
          0,
          null,
          null,
          null,
          label
        )
      );
    }

    private void write(
      OutputStream out,
      String event,
      JSONObject data,
      long at,
      long seq,
      boolean terminal
    ) throws Exception {
      JSONObject row = ModeTrace.info(
        "event",
        event,
        "trace_id",
        id,
        "seq",
        seq,
        "observed_ns",
        at,
        "pid",
        ModeTrace.pid(),
        "data",
        data
      );
      byte[] block = (row.toString() + "\n").getBytes("UTF-8");
      if (
        block.length > 32768 ||
        bytes + block.length > (terminal ? FILE_LIMIT : FILE_LIMIT - 8192)
      ) throw new IOException("trace_size_limit");
      out.write(block);
      bytes += block.length;
      written++;
    }

    private void process(OutputStream out, Entry e) throws Exception {
      if (e.kind == 0) {
        byte[] payload = e.record.payloadBytes();
        ThrottleShadow c = ThrottleShadow.decode(
          e.record.micomFunction,
          payload
        );
        if (c == null) throw new IOException("candidate_contract_changed");
        HscanFrameDecoder.Frame f = e.frame;
        write(
          out,
          "throttle_candidate",
          ModeTrace.info(
            "source",
            "hscan_mux_received_candidate",
            "arrival_ns",
            f.completedArrivalNs,
            "first_byte_arrival_ns",
            f.firstByteArrivalNs,
            "completed_arrival_ns",
            f.completedArrivalNs,
            "connection",
            e.connection,
            "stream_offset",
            f.streamOffset,
            "record_index",
            e.record.index,
            "sender",
            f.sender,
            "receiver",
            f.receiver,
            "type",
            f.type,
            "outer_function",
            f.function,
            "inner_function",
            e.record.micomFunction,
            "length",
            e.record.length,
            "can_fd_hypothesis",
            f.canFdHypothesis,
            "complete_batch",
            f.completeBatch,
            "payload_hex",
            ModeBytes.hex(payload),
            "raw5",
            c.raw,
            "pedal_raw6",
            c.pedalRaw,
            "candidate_percent",
            c.candidate,
            "in_nominal_0_100",
            c.candidate >= 0 && c.candidate <= 100,
            "physical_mapping_verified",
            false,
            "units_verified",
            false,
            "invalid_flags_known",
            false,
            "transport_timestamp_is_ECU_sensor_timestamp",
            false
          ),
          e.at,
          e.seq,
          false
        );
        synchronized (this) {
          rawRecords++;
          raw = c.raw;
          pedal = c.pedalRaw;
          candidate = c.candidate;
          latestArrival = f.completedArrivalNs;
        }
      } else if (e.kind == 1) {
        write(out, "reference_sample", e.data, e.at, e.seq, false);
        synchronized (this) {
          referenceSamples++;
        }
      } else write(
        out,
        "phase_marker",
        ModeTrace.info(
          "label",
          e.label,
          "reference",
          "user_observation_then_marker",
          "physical_action_time_known",
          false
        ),
        e.at,
        e.seq,
        false
      );
    }

    public void run() {
      File file = new File(
        context.getFilesDir(),
        "throttle-trace-" + id + ".jsonl"
      );
      FileOutputStream rawOut = null;
      BufferedOutputStream out = null;
      Entry processing = null;
      try {
        long total = 0;
        File[] all = context.getFilesDir().listFiles();
        if (all != null) for (File f : all)
          if (f.getName().matches("throttle-trace-[a-f0-9-]{36}\\.jsonl")) {
            if (!regular(f, context.getFilesDir())) throw new IOException(
              "trace_source_not_regular"
            );
            total += f.length();
          }
        if (total > TOTAL_LIMIT - FILE_LIMIT) throw new IOException(
          "trace_total_budget"
        );
        rawOut = new FileOutputStream(file);
        out = new BufferedOutputStream(rawOut, 32768);
        write(
          out,
          "throttle_trace_start",
          ModeTrace.info(
            "version",
            "1.0.36",
            "capture_kind",
            "throttle_candidate",
            "wall_start_ms",
            wall,
            "start_ns",
            start,
            "capture_start_ns",
            start,
            "requested_seconds",
            SECONDS,
            "queue_capacity",
            QUEUE_CAPACITY,
            "file_limit",
            FILE_LIMIT,
            "total_limit",
            TOTAL_LIMIT,
            "profile_gate",
            "caller_verified_V039_3_0_LPI_framework_and_CanProfile",
            "additional_subscriptions",
            0,
            "additional_ECU_requests",
            0,
            "SPORT_preference_changed",
            false,
            "capture_requires_foreground_reader",
            true,
            "candidate_contract",
            "complete classic outer0b/8e/type1/8bc7, inner73 length8, payload5",
            "candidate_formula",
            "float32(raw5*0.4694836d-15.0234742d)",
            "pedal_raw_offset",
            6,
            "product_actual_throttle_connected",
            false,
            "physical_mapping_verified",
            false,
            "units_verified",
            false,
            "invalid_flags_known",
            false,
            "sensor_freshness_proven",
            false
          ),
          start,
          0,
          false
        );
        long flushed = start;
        while (collecting()) {
          processing = queue.poll(50, TimeUnit.MILLISECONDS);
          if (processing != null) {
            process(out, processing);
            processing = null;
          }
          long now = SystemClock.elapsedRealtimeNanos();
          if (now - flushed >= 1000000000L) {
            out.flush();
            flushed = now;
          }
        }
        synchronized (this) {
          accepting = false;
        }
        while ((processing = queue.poll()) != null) {
          process(out, processing);
          processing = null;
        }
      } catch (Exception failure) {
        synchronized (this) {
          if (processing != null) failedEntries++;
          error =
            failure.getClass().getSimpleName() +
            ":" +
            bounded(failure.getMessage());
          if (accepting) {
            until = Math.min(until, SystemClock.elapsedRealtimeNanos());
            accepting = false;
          }
          reason = "trace_failure";
        }
      } finally {
        long pending;
        JSONObject end;
        synchronized (this) {
          accepting = false;
          pending = queue.size();
          queue.clear();
          end = ModeTrace.info(
            "reason",
            reason,
            "error",
            error,
            "capture_start_ns",
            start,
            "capture_end_ns",
            until,
            "capture_seconds",
            (until - start) / 1000000000.0,
            "offered",
            offered,
            "accepted",
            accepted,
            "queue_dropped",
            dropped,
            "written_before_end",
            written,
            "pending_discarded",
            pending,
            "failed_entries",
            failedEntries,
            "raw_records_written",
            rawRecords,
            "reference_samples_written",
            referenceSamples,
            "wrong_owner_ignored",
            ignoredOwner,
            "frame_time_ignored",
            ignoredTime,
            "reference_time_ignored",
            ignoredReferenceTime,
            "accepted_entry_ledger_matches",
            accepted == Math.max(0, written - 1) + pending + failedEntries,
            "physical_mapping_verified",
            false,
            "product_actual_throttle_connected",
            false
          );
        }
        try {
          if (out != null) {
            write(
              out,
              "throttle_trace_end",
              end,
              SystemClock.elapsedRealtimeNanos(),
              offered + 1,
              true
            );
            out.flush();
            rawOut.getFD().sync();
          }
        } catch (Exception failure) {
          error += ";end_write_failure";
        }
        try {
          if (out != null) out.close();
          else if (rawOut != null) rawOut.close();
        } catch (Exception failure) {
          error += ";close_failure";
        }
        String result =
          "스로틀 후보 기록 종료: " +
          reason +
          (error.length() == 0 ? "" : " · " + bounded(error));
        try {
          if (file.isFile() && file.length() > 0) {
            File parent = context.getExternalFilesDir(null);
            if (parent == null) throw new IOException("external_unavailable");
            File dir = new File(parent, "N_THROTTLE_TRACE_" + id);
            if (!dir.mkdir()) throw new IOException("export_directory");
            copy(file, dir);
            result += " · 자동 복사/해시 확인 완료";
          } else result += " · 내부 기록 파일 없음";
        } catch (Exception failure) {
          result += " · 외부 복사 실패 (내부 원본 유지)";
        }
        ViewState done = view(result);
        synchronized (ThrottleTrace.class) {
          if (current == this) {
            latest = done;
            current = null;
          }
        }
      }
    }
  }

  private static boolean regular(File file, File parent) throws IOException {
    return (
      file.isFile() &&
      file
        .getCanonicalFile()
        .getParentFile()
        .equals(parent.getCanonicalFile()) &&
      file.getCanonicalFile().getName().equals(file.getName())
    );
  }

  private static void copy(File source, File dir) throws Exception {
    long size = source.length();
    if (size < 1 || size > FILE_LIMIT) throw new IOException(
      "trace_export_size"
    );
    String before = FileDigest.hash(source);
    File pending = new File(dir, source.getName() + ".pending"),
      target = new File(dir, source.getName());
    FileInputStream in = new FileInputStream(source);
    FileOutputStream out = new FileOutputStream(pending);
    try {
      byte[] block = new byte[8192];
      int n;
      long copied = 0;
      while ((n = in.read(block)) != -1) {
        copied += n;
        if (copied > size) throw new IOException("trace_changed");
        out.write(block, 0, n);
      }
      out.flush();
      out.getFD().sync();
    } finally {
      in.close();
      out.close();
    }
    if (
      size != source.length() ||
      size != pending.length() ||
      !before.equals(FileDigest.hash(source)) ||
      !before.equals(FileDigest.hash(pending))
    ) throw new IOException("trace_export_hash");
    if (!pending.renameTo(target)) throw new IOException("trace_publish");
    File receiptPending = new File(
        dir,
        source.getName() + ".sha256.json.pending"
      ),
      receiptTarget = new File(dir, source.getName() + ".sha256.json");
    FileOutputStream receipt = new FileOutputStream(receiptPending);
    try {
      receipt.write(
        (
          ModeTrace.info(
            "file",
            source.getName(),
            "bytes",
            size,
            "sha256",
            before
          ).toString() + "\n"
        ).getBytes("UTF-8")
      );
      receipt.flush();
      receipt.getFD().sync();
    } finally {
      receipt.close();
    }
    if (!receiptPending.renameTo(receiptTarget)) throw new IOException(
      "trace_receipt_publish"
    );
  }

  static int export(Context context, File dir) throws Exception {
    if (busy()) throw new IOException("스로틀 후보 기록 종료 후 내보내세요");
    int count = 0;
    long total = 0;
    File[] all = context.getFilesDir().listFiles();
    if (all != null) for (File f : all)
      if (f.getName().matches("throttle-trace-[a-f0-9-]{36}\\.jsonl")) {
        if (!regular(f, context.getFilesDir())) throw new IOException(
          "trace_source_not_regular"
        );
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
