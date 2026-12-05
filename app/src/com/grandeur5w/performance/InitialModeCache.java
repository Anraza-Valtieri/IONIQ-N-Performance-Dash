package com.grandeur5w.performance;

import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import org.json.JSONObject;

/** Bounded passive bootstrap. No vehicle requests; a snapshot never drives automatic launch. */
final class InitialModeCache {

  static final class Plan {

    private static final long[] OFFSETS = {
      0, 1000000000L, 2000000000L, 4000000000L, 8000000000L,
    };
    private final long begin;
    private int index;

    Plan(long at) {
      begin = at;
    }

    boolean take(long now, boolean received) {
      if (received) {
        index = OFFSETS.length;
        return false;
      }
      if (
        index >= OFFSETS.length || now < begin || now - begin < OFFSETS[index]
      ) return false;
      index++;
      return true;
    }
  }

  static final class Result {

    final boolean ok;
    final DriveModeData data;
    final long start, end;
    final JSONObject diagnostic;

    Result(boolean success, DriveModeData value, long a, long b, JSONObject j) {
      ok = success;
      data = value;
      start = a;
      end = b;
      diagnostic = j;
    }
  }

  private static void put(JSONObject j, String k, Object v) {
    try {
      j.put(k, v == null ? JSONObject.NULL : v);
    } catch (Exception ignored) {}
  }

  static Result read(IBinder remote) {
    final long start = SystemClock.elapsedRealtimeNanos();
    Parcel data = Parcel.obtain(),
      reply = Parcel.obtain();
    JSONObject j = new JSONObject();
    boolean ok = false;
    DriveModeData value = null;
    put(j, "transaction", 49);
    put(j, "source", "system_initial_cache");
    put(j, "call_start_ns", start);
    put(j, "snapshot_only", true);
    put(j, "upstream_sample_time_known", false);
    put(j, "used_for_auto_launch", false);
    try {
      if (
        remote == null ||
        !ReadContract.SYSTEM_DESCRIPTOR.equals(remote.getInterfaceDescriptor())
      ) throw new SecurityException("System descriptor");
      data.writeInterfaceToken(ReadContract.SYSTEM_DESCRIPTOR);
      if (!remote.transact(49, data, reply, 0)) throw new IllegalStateException(
        "initial cache unhandled"
      );
      reply.readException();
      value = DriveModeData.read(reply);
      ok = true;
      put(j, "null_object", value == null);
      if (value != null) put(j, "data", value.json(0));
    } catch (Exception error) {
      put(j, "error", error.getClass().getSimpleName());
    } finally {
      reply.recycle();
      data.recycle();
    }
    final long end = SystemClock.elapsedRealtimeNanos();
    put(j, "ok", ok);
    put(j, "call_end_ns", end);
    return new Result(ok, value, start, end, j);
  }
}
