package com.grandeur5w.performance;

import android.os.*;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** The probe1.3.2 passive 0x8A subscription, attached only during a finite trace. */
final class RawModeWatch {

  static final String SERVICE = "com.hkmc.micom.micomdata",
    DESCRIPTOR = "com.hkmc.micom.IMicomDataService",
    CALLBACK = "com.hkmc.micom.IMicomDataCallback";
  private final DriveModeCapture capture;
  private final String name =
    "com.grandeur5w.performance.trace." + UUID.randomUUID().toString();
  private volatile boolean active = true;
  private IBinder remote;
  private boolean attempted, closed;
  private final AtomicLong selected = new AtomicLong(),
    ignored = new AtomicLong(),
    rejected = new AtomicLong();
  private final Binder callback = new Binder() {
    {
      attachInterface(null, CALLBACK);
    }

    @Override
    protected boolean onTransact(
      int code,
      Parcel data,
      Parcel reply,
      int flags
    ) throws RemoteException {
      long at = SystemClock.elapsedRealtimeNanos();
      if (code == IBinder.INTERFACE_TRANSACTION) {
        if (reply != null) reply.writeString(CALLBACK);
        return true;
      }
      if (code != 1) return false;
      if (!active || !ModeTrace.collecting()) return true;
      try {
        data.enforceInterface(CALLBACK);
        if (
          (flags & IBinder.FLAG_ONEWAY) == 0 || data.dataAvail() < 16
        ) throw new IllegalArgumentException("raw_transport");
        int r = data.readInt(),
          hi = data.readInt(),
          lo = data.readInt();
        if (
          r < -128 ||
          r > 127 ||
          hi < -128 ||
          hi > 127 ||
          lo < -128 ||
          lo > 127 ||
          (r & 255) != 0x8a
        ) throw new IllegalArgumentException("raw_header");
        int function = ((hi & 255) << 8) | (lo & 255);
        if (function != 0x8140) {
          ignored.incrementAndGet();
          return true;
        }
        int position = data.dataPosition(),
          length = data.readInt();
        if (
          !ModeBytes.validArrayLayout(length, data.dataAvail())
        ) throw new IllegalArgumentException("raw_layout");
        data.setDataPosition(position);
        byte[] value = data.createByteArray();
        if (
          data.dataAvail() != 0 ||
          (value == null ? length != -1 : value.length != length)
        ) throw new IllegalArgumentException("raw_trailing");
        if (active && ModeTrace.collecting()) {
          selected.incrementAndGet();
          capture.raw(0x8a, function, value, at);
        }
        return true;
      } catch (RuntimeException e) {
        long n = rejected.incrementAndGet();
        if (n <= 4) ModeTrace.event(
          "raw_callback_rejected",
          ModeTrace.info(
            "arrival_ns",
            at,
            "reason",
            e.getClass().getSimpleName(),
            "count",
            n
          )
        );
        return false;
      }
    }
  };

  RawModeWatch(DriveModeCapture c) {
    capture = c;
  }

  boolean start() {
    try {
      Method get = Class.forName("android.os.ServiceManager").getMethod(
        "getService",
        String.class
      );
      Object value = get.invoke(null, SERVICE);
      if (!(value instanceof IBinder)) throw new RemoteException("raw_absent");
      remote = (IBinder) value;
      if (
        !DESCRIPTOR.equals(remote.getInterfaceDescriptor())
      ) throw new SecurityException("raw_descriptor");
      attempted = true;
      return subscribe(1);
    } catch (Exception e) {
      ModeTrace.event(
        "raw_subscription_error",
        ModeTrace.info("error", e.getClass().getSimpleName())
      );
      return false;
    }
  }

  private boolean subscribe(int code) {
    if (code != 1 && code != 2) throw new IllegalArgumentException(
      "raw_allowlist"
    );
    long at = SystemClock.elapsedRealtimeNanos();
    boolean ok = false;
    String error = "";
    Parcel data = Parcel.obtain(),
      reply = Parcel.obtain();
    try {
      if (
        remote == null || !DESCRIPTOR.equals(remote.getInterfaceDescriptor())
      ) throw new SecurityException("raw_descriptor");
      data.writeInterfaceToken(DESCRIPTOR);
      data.writeString(name);
      data.writeByte((byte) 0x8a);
      data.writeStrongBinder(callback);
      if (!remote.transact(code, data, reply, 0)) throw new RemoteException(
        "raw_unhandled"
      );
      reply.readException();
      if (reply.dataAvail() != 4) throw new IllegalArgumentException(
        "raw_reply"
      );
      int returned = reply.readInt();
      if (returned != 0 && returned != 1) throw new IllegalArgumentException(
        "raw_boolean"
      );
      ok = returned == 1;
    } catch (Exception e) {
      error = e.getClass().getSimpleName();
    } finally {
      reply.recycle();
      data.recycle();
    }
    ModeTrace.event(
      code == 1 ? "raw_registered" : "raw_unregistered",
      ModeTrace.info(
        "ok",
        ok,
        "transaction",
        code,
        "subscription",
        name,
        "receiver",
        138,
        "call_start_ns",
        at,
        "call_end_ns",
        SystemClock.elapsedRealtimeNanos(),
        "error",
        error
      )
    );
    return ok;
  }

  void close() {
    active = false;
    if (closed) return;
    closed = true;
    if (attempted) subscribe(2);
    ModeTrace.event(
      "raw_end",
      ModeTrace.info(
        "selected",
        selected.get(),
        "ignored",
        ignored.get(),
        "rejected",
        rejected.get()
      )
    );
    remote = null;
  }
}
