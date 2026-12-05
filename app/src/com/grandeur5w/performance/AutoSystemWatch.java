package com.grandeur5w.performance;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;

/** Proven passive System1/2 listener; callback8 only supplies reverse ON/OFF. */
final class AutoSystemWatch {

  interface Sink {
    void reverse(boolean value, long at);
    void rejected();
  }

  static final String LISTENER = "com.hkmc.micom.ISystemListener";
  private final Sink sink;
  private final Binder listener;
  private final IBinder remote;
  private volatile boolean active = true;
  private boolean attempted, closed;

  AutoSystemWatch(IBinder binder, Sink receiver) {
    remote = binder;
    sink = receiver;
    listener = new Binder() {
      {
        attachInterface(null, LISTENER);
      }

      @Override
      protected boolean onTransact(
        int code,
        Parcel data,
        Parcel reply,
        int flags
      ) throws RemoteException {
        if (code == IBinder.INTERFACE_TRANSACTION) {
          if (reply != null) reply.writeString(LISTENER);
          return true;
        }
        if (code < 1 || code > 31) return false;
        if (!active) return true;
        try {
          if (
            (flags & IBinder.FLAG_ONEWAY) == 0
          ) throw new IllegalArgumentException("system callback oneway");
          data.enforceInterface(LISTENER);
          if (code == 8) {
            if (data.dataAvail() != 4) throw new IllegalArgumentException(
              "reverse length"
            );
            int value = data.readInt();
            if (value != 0 && value != 1) throw new IllegalArgumentException(
              "reverse boolean"
            );
            if (active) sink.reverse(
              value == 1,
              SystemClock.elapsedRealtimeNanos()
            );
          }
          // Other System callbacks are not used for gear inference or vehicle control.
        } catch (RuntimeException e) {
          if (active) sink.rejected();
        }
        return true;
      }
    };
  }

  private boolean subscription(int code) {
    Parcel data = Parcel.obtain(),
      reply = Parcel.obtain();
    try {
      if (
        (code != 1 && code != 2) ||
        remote == null ||
        !ReadContract.SYSTEM_DESCRIPTOR.equals(remote.getInterfaceDescriptor())
      ) return false;
      data.writeInterfaceToken(ReadContract.SYSTEM_DESCRIPTOR);
      data.writeStrongBinder(listener);
      if (!remote.transact(code, data, reply, 0)) return false;
      reply.readException();
      return reply.dataAvail() == 0;
    } catch (Exception e) {
      return false;
    } finally {
      reply.recycle();
      data.recycle();
    }
  }

  boolean start() {
    if (closed || !active) return false;
    attempted = true;
    return subscription(1);
  }

  void requestClose() {
    active = false;
  }

  void close() {
    requestClose();
    if (closed) return;
    closed = true;
    if (attempted) subscription(2);
  }
}
