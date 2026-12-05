package com.grandeur5w.performance;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import java.util.ArrayDeque;
import org.json.JSONObject;

/** Fixed passive system/BCM subscriptions and system cache49. Never BCM request12 or NMode requests. */
final class DriveModeCapture {

  interface Realtime {
    void mode(DriveModeData value, long at);
  }

  interface Sink {
    boolean emit(String type, JSONObject value);
  }

  static final int CAPACITY = 64;
  static final String SYSTEM = "com.hkmc.micom.ISystemService",
    N_LISTENER = "com.hkmc.micom.INModeListener",
    BCM = "com.hkmc.bcm.IBCMService",
    B_LISTENER = "com.hkmc.bcm.IBCMListener";
  private final Sink sink;
  private final Realtime realtime;
  private final ArrayDeque<Sample> queue = new ArrayDeque<Sample>();
  private final Binder nListener = new ModeListener(false),
    bListener = new ModeListener(true),
    cookie = new Binder();
  private IBinder system, bcm;
  private volatile boolean accepting = true,
    nRegistering,
    bRegistering;
  private boolean started, nAttempted, bAttempted, closed;
  private long arrived,
    accepted,
    dropped,
    malformed,
    late,
    ignored,
    emitted,
    unlogged,
    rawSeen,
    rawSuppressed,
    lastRawLogNs,
    lastPollNs = -1;
  private final long[] rejectedBySource = new long[2];
  private final JSONObject[] lastRejected = new JSONObject[2];
  private final long[] lastFlags = new long[2];
  private long nIndex, bIndex, rawIndex;
  private String previousRaw;
  private Integer generation;
  private JSONObject latestSystem, latestBcm, latestRaw, latestCache;

  private static final class Sample {

    final String kind;
    final Object value;
    final long at, index;
    final boolean during;

    Sample(String k, Object v, long t, long n, boolean d) {
      kind = k;
      value = v;
      at = t;
      index = n;
      during = d;
    }
  }

  DriveModeCapture(Sink value) {
    this(value, null);
  }

  DriveModeCapture(Sink value, Realtime fast) {
    sink = value;
    realtime = fast;
  }

  private static void put(JSONObject j, String k, Object v) {
    try {
      j.put(k, v == null ? JSONObject.NULL : v);
    } catch (Exception ignored) {}
  }

  void generation(JSONObject read) {
    if (
      read != null &&
      read.optBoolean("ok") &&
      read.opt("value") instanceof Number
    ) {
      Number n = (Number) read.opt("value");
      double d = n.doubleValue();
      generation = d == n.intValue() && d >= 0 ? n.intValue() : null;
    } else generation = null;
  }

  private void offer(Sample s) {
    synchronized (queue) {
      if (!accepting) {
        late++;
        return;
      }
      if (queue.size() >= CAPACITY) {
        dropped++;
        return;
      }
      queue.addLast(s);
      accepted++;
    }
  }

  private static int ignoredIntCount(int code) {
    switch (code) {
      case 2:
        return 10;
      case 16:
        return 9;
      case 8:
      case 9:
      case 13:
      case 25:
      case 26:
      case 30:
        return 4;
      case 33:
      case 38:
        return 3;
      case 12:
      case 18:
      case 19:
      case 20:
      case 42:
        return 2;
      case 34:
        return 4;
      default:
        return 1;
    }
  }

  private static void ignoredArray(Parcel data) {
    int n = data.readInt();
    if (
      !ModeBytes.validArrayLayout(n, data.dataAvail())
    ) throw new IllegalArgumentException("ignored callback byte array");
  }

  private final class ModeListener extends Binder {

    final boolean legacy;

    ModeListener(boolean b) {
      legacy = b;
      attachInterface(null, b ? B_LISTENER : N_LISTENER);
    }

    @Override
    protected boolean onTransact(
      int code,
      Parcel data,
      Parcel reply,
      int flags
    ) throws RemoteException {
      String descriptor = legacy ? B_LISTENER : N_LISTENER;
      if (code == IBinder.INTERFACE_TRANSACTION) {
        if (reply != null) reply.writeString(descriptor);
        return true;
      }
      if (code < 1 || code > (legacy ? 55 : 13)) return false;
      long at = SystemClock.elapsedRealtimeNanos();
      synchronized (queue) {
        arrived++;
        if (!accepting) {
          late++;
          if (legacy && reply != null) reply.writeNoException();
          return true;
        }
      }
      String stage = "flags";
      int remaining = -1,
        parcelBytes = data.dataAvail();
      try {
        if (
          ((flags & IBinder.FLAG_ONEWAY) != 0) == legacy ||
          (legacy && reply == null)
        ) throw new IllegalArgumentException("callback flags");
        stage = "token";
        data.enforceInterface(descriptor);
        remaining = data.dataAvail();
        stage = "payload";
        synchronized (queue) {
          lastFlags[legacy ? 1 : 0] = flags;
        }
        if (legacy) {
          if (code == 17) {
            if (data.dataAvail() != 4) throw new IllegalArgumentException(
              "BCM mode size"
            );
            int value = data.readInt();
            long index;
            synchronized (queue) {
              index = ++bIndex;
            }
            offer(
              new Sample("bcm", Integer.valueOf(value), at, index, bRegistering)
            );
          } else {
            if (code == 37 || code == 39) ignoredArray(data);
            else if (
              data.dataAvail() != ignoredIntCount(code) * 4
            ) throw new IllegalArgumentException("BCM ignored shape");
            synchronized (queue) {
              ignored++;
            }
          }
          reply.writeNoException();
        } else {
          if (code == 1) {
            DriveModeData value = DriveModeData.read(data);
            if (realtime != null && accepting) realtime.mode(value, at);
            long index;
            synchronized (queue) {
              index = ++nIndex;
            }
            offer(new Sample("system", value, at, index, nRegistering));
          } else {
            ignoredArray(data);
            synchronized (queue) {
              ignored++;
            }
          }
          // execTransact may supply a wrapper even for oneway. Never write it.
        }
      } catch (RuntimeException error) {
        synchronized (queue) {
          malformed++;
          int origin = legacy ? 1 : 0;
          rejectedBySource[origin]++;
          JSONObject diagnostic = new JSONObject();
          put(diagnostic, "source", legacy ? "bcm" : "system");
          put(diagnostic, "code", code);
          put(diagnostic, "flags", flags);
          put(diagnostic, "payload_bytes", remaining);
          put(diagnostic, "parcel_bytes", parcelBytes);
          put(diagnostic, "stage", stage);
          put(diagnostic, "error_type", error.getClass().getName());
          put(diagnostic, "arrival_ns", at);
          lastRejected[origin] = diagnostic;
        }
        if (legacy && reply != null) reply.writeException(
          new IllegalArgumentException("mode callback rejected")
        );
      }
      return true;
    }
  }

  private JSONObject subscription(IBinder remote, boolean legacy, int code) {
    JSONObject j = new JSONObject();
    put(j, "transaction", code);
    put(j, "source", legacy ? "bcm" : "system");
    put(j, "call_start_ns", SystemClock.elapsedRealtimeNanos());
    if (remote == null) {
      put(j, "ok", false);
      put(j, "status", "endpoint_unavailable");
      return j;
    }
    Parcel data = Parcel.obtain(),
      reply = Parcel.obtain();
    try {
      String descriptor = legacy ? BCM : SYSTEM;
      if (
        !descriptor.equals(remote.getInterfaceDescriptor())
      ) throw new SecurityException("mode endpoint descriptor");
      data.writeInterfaceToken(descriptor);
      data.writeStrongBinder(legacy ? bListener : nListener);
      if (legacy) data.writeStrongBinder(cookie);
      if (legacy) {
        if (code != 1 && code != 2) throw new IllegalArgumentException(
          "BCM subscription allowlist"
        );
        if (code == 1) bAttempted = true;
      } else {
        if (code != 43 && code != 44) throw new IllegalArgumentException(
          "system subscription allowlist"
        );
        if (code == 43) nAttempted = true;
      }
      if (!remote.transact(code, data, reply, 0)) throw new RemoteException(
        "mode subscription transact=false"
      );
      reply.readException();
      if (reply.dataAvail() != 0) throw new IllegalArgumentException(
        "subscription trailing reply"
      );
      put(j, "ok", true);
      put(j, "registration_is_vehicle_data_proof", false);
    } catch (Exception error) {
      put(j, "ok", false);
      put(j, "error_type", error.getClass().getName());
      put(j, "status", "ipc_error");
    } finally {
      put(j, "call_end_ns", SystemClock.elapsedRealtimeNanos());
      reply.recycle();
      data.recycle();
    }
    return j;
  }

  void start(IBinder verifiedSystem, IBinder verifiedBcm) {
    if (started || closed || !accepting) return;
    started = true;
    system = verifiedSystem;
    bcm = verifiedBcm;
    JSONObject config = new JSONObject();
    put(config, "system_register", 43);
    put(config, "system_unregister", 44);
    put(config, "system_cache_read", 49);
    put(config, "system_callback", 1);
    put(config, "bcm_register", 1);
    put(config, "bcm_unregister", 2);
    put(config, "bcm_callback", 17);
    put(config, "bcm_legacy_runtime_update_path_unconfirmed", true);
    put(config, "explicit_vehicle_requests", false);
    put(config, "physical_mapping_verified", false);
    sink.emit("drive_mode_configuration", config);
    nRegistering = true;
    try {
      sink.emit("drive_mode_register", subscription(system, false, 43));
    } finally {
      nRegistering = false;
    }
    if (accepting && bcm != null) {
      bRegistering = true;
      try {
        sink.emit("drive_mode_register", subscription(bcm, true, 1));
      } finally {
        bRegistering = false;
      }
    }
  }

  void raw(int receiver, int function, byte[] value, long at) {
    if (receiver != 0x8a || function != 0x8140) return;
    if (value != null && value.length > ModeBytes.MAX_RAW_BYTES) {
      synchronized (queue) {
        malformed++;
      }
      return;
    }
    long index;
    synchronized (queue) {
      index = ++rawIndex;
    }
    offer(
      new Sample("raw", value == null ? null : value.clone(), at, index, false)
    );
  }

  void pollCache() {
    long now = SystemClock.elapsedRealtimeNanos();
    if (
      !started ||
      !accepting ||
      system == null ||
      (lastPollNs >= 0 && now - lastPollNs < 1000000000L)
    ) return;
    lastPollNs = now;
    JSONObject j = new JSONObject();
    put(j, "transaction", 49);
    put(j, "call_start_ns", now);
    put(j, "snapshot_only", true);
    Parcel data = Parcel.obtain(),
      reply = Parcel.obtain();
    try {
      if (
        !SYSTEM.equals(system.getInterfaceDescriptor())
      ) throw new SecurityException("mode cache descriptor");
      data.writeInterfaceToken(SYSTEM);
      if (!system.transact(49, data, reply, 0)) throw new RemoteException(
        "mode cache transact=false"
      );
      reply.readException();
      DriveModeData value = DriveModeData.read(reply);
      put(j, "ok", true);
      put(j, "null_object", value == null);
      if (value != null) put(j, "data", value.json(generation));
    } catch (Exception error) {
      put(j, "ok", false);
      put(j, "error_type", error.getClass().getName());
    } finally {
      put(j, "call_end_ns", SystemClock.elapsedRealtimeNanos());
      reply.recycle();
      data.recycle();
    }
    put(j, "upstream_sample_time_known", false);
    put(j, "physical_mapping_verified", false);
    latestCache = j;
    sink.emit("drive_mode_cache", j);
  }

  void drain() {
    for (int i = 0; i < CAPACITY; i++) {
      Sample s;
      synchronized (queue) {
        s = queue.pollFirst();
      }
      if (s == null) break;
      JSONObject j;
      String event;
      if ("raw".equals(s.kind)) {
        rawSeen++;
        j = DriveModeData.raw((byte[]) s.value, generation);
        event = "drive_mode_raw";
        put(j, "receiver", 0x8a);
        put(j, "function_code", 0x8140);
        put(j, "arrival_ns", s.at);
        put(j, "observation_index", s.index);
        put(j, "source", "raw");
        put(j, "during_registration", s.during);
        latestRaw = j;
        String signature = j.optString("raw_hex", "null");
        previousRaw = signature;
        lastRawLogNs = s.at;
      } else if ("system".equals(s.kind)) {
        DriveModeData value = (DriveModeData) s.value;
        j = value == null ? new JSONObject() : value.json(generation);
        put(j, "null_object", value == null);
        latestSystem = j;
        event = "drive_mode_system_callback";
      } else {
        int raw = (Integer) s.value;
        j = new JSONObject();
        put(j, "raw_value", raw);
        put(j, "mode_label_candidate", DriveModeData.bcmLabel(raw));
        put(j, "initial_cache_candidate", s.index == 1);
        put(j, "legacy_runtime_update_path_unconfirmed", true);
        put(j, "physical_mapping_verified", false);
        latestBcm = j;
        event = "drive_mode_bcm_callback";
      }
      put(j, "arrival_ns", s.at);
      put(j, "observation_index", s.index);
      put(j, "during_registration", s.during);
      put(j, "source", s.kind);
      put(j, "upstream_sample_time_known", false);
      put(j, "physical_mapping_verified", false);
      if (sink.emit(event, j)) emitted++;
      else unlogged++;
    }
  }

  boolean systemRejected() {
    synchronized (queue) {
      return rejectedBySource[0] != 0;
    }
  }

  boolean registering() {
    return nRegistering;
  }

  void requestClose() {
    accepting = false;
  }

  void close() {
    requestClose();
    if (closed) return;
    closed = true;
    drain();
    if (nAttempted) sink.emit(
      "drive_mode_unregister",
      subscription(system, false, 44)
    );
    if (bAttempted) sink.emit(
      "drive_mode_unregister",
      subscription(bcm, true, 2)
    );
    sink.emit("drive_mode_end", telemetry());
    system = null;
    bcm = null;
  }

  JSONObject telemetry() {
    JSONObject j = new JSONObject();
    synchronized (queue) {
      put(j, "callbacks_arrived", arrived);
      put(j, "accepted", accepted);
      put(j, "queue_dropped", dropped);
      put(j, "malformed", malformed);
      put(j, "late_ignored", late);
      put(j, "ignored_other_callbacks", ignored);
      put(j, "pending", queue.size());
    }
    synchronized (queue) {
      put(j, "system_rejected", rejectedBySource[0]);
      put(j, "bcm_rejected", rejectedBySource[1]);
      put(j, "system_last_rejected", lastRejected[0]);
      put(j, "bcm_last_rejected", lastRejected[1]);
      put(j, "system_last_flags", lastFlags[0]);
      put(j, "bcm_last_flags", lastFlags[1]);
    }
    put(j, "started", started);
    put(j, "system_subscription_attempted", nAttempted);
    put(j, "bcm_subscription_attempted", bAttempted);
    put(j, "events_emitted", emitted);
    put(j, "consumed_not_logged", unlogged);
    put(j, "raw_observations", rawSeen);
    put(j, "raw_sampled_out", rawSuppressed);
    put(j, "candb_generation", generation);
    put(j, "latest_system_callback", latestSystem);
    put(j, "latest_bcm_callback", latestBcm);
    put(j, "latest_raw", latestRaw);
    put(j, "latest_cache", latestCache);
    put(j, "physical_mapping_verified", false);
    return j;
  }
}
