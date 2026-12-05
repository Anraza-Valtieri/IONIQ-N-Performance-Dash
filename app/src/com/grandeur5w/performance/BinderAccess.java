package com.grandeur5w.performance;

import android.os.Binder;
import android.os.DeadObjectException;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.json.JSONException;
import org.json.JSONObject;

/** SDK19 Binder reads with explicit errors; no OEM classes are bundled. */
public final class BinderAccess {

  private BinderAccess() {}

  public interface Sink {
    void event(String event, JSONObject data);
    void datc(float[] values, int[] states, long arrivalNs);
  }

  public static final class Endpoint implements IBinder.DeathRecipient {

    public volatile IBinder binder;
    public final String service;
    public final String descriptor;
    private final Sink sink;
    private String observedDescriptor;
    private String status = "connecting";
    private String errorKind;
    private String errorClass;
    private String errorMessage;
    private boolean closed;
    private boolean dead;
    private IBinder watched;
    private final long connectStartNs = SystemClock.elapsedRealtimeNanos();
    private long connectEndNs;

    private Endpoint(String service, String descriptor, Sink sink) {
      this.service = service;
      this.descriptor = descriptor;
      this.sink = sink;
    }

    private synchronized void fail(
      String kind,
      Throwable failure,
      String message
    ) {
      status = kind;
      errorKind = kind;
      errorClass = failure == null ? "" : failure.getClass().getName();
      errorMessage = bounded(
        message == null && failure != null ? failure.getMessage() : message
      );
      binder = null;
      connectEndNs = SystemClock.elapsedRealtimeNanos();
    }

    public synchronized JSONObject asJson() {
      JSONObject data = new JSONObject();
      put(data, "service", service);
      put(data, "expected_descriptor", descriptor);
      put(
        data,
        "observed_descriptor",
        observedDescriptor == null ? JSONObject.NULL : observedDescriptor
      );
      put(data, "status", status);
      put(
        data,
        "ok",
        binder != null && !closed && !dead && "connected".equals(status)
      );
      put(data, "connect_start_ns", connectStartNs);
      put(data, "connect_end_ns", connectEndNs);
      if (errorKind != null) put(
        data,
        "error",
        error(errorKind, errorClass, errorMessage)
      );
      return data;
    }

    public void binderDied() {
      synchronized (this) {
        dead = true;
        binder = null;
        if (!closed) {
          status = "dead_object";
          errorKind = "dead_object";
          errorClass = DeadObjectException.class.getName();
          errorMessage = "Binder death recipient notified";
        }
      }
      safeEvent(sink, "endpoint_dead", asJson());
    }

    public void close() {
      IBinder previous;
      synchronized (this) {
        if (closed) return;
        closed = true;
        status = "closed";
        previous = watched;
        watched = null;
        binder = null;
      }
      if (previous != null) {
        try {
          previous.unlinkToDeath(this, 0);
        } catch (RuntimeException ignored) {
          /* Death/removal can race. */
        }
      }
      safeEvent(sink, "endpoint_closed", asJson());
    }

    private synchronized boolean unavailable() {
      return closed || dead || binder == null || !"connected".equals(status);
    }
  }

  /** Lookup and descriptor verification only; returns a status object on failure. */
  public static Endpoint connect(String service, String descriptor, Sink sink) {
    Endpoint endpoint = new Endpoint(service, descriptor, sink);
    if (!ReadContract.allowedEndpoint(service, descriptor)) {
      endpoint.fail(
        "contract_rejected",
        null,
        "Service/descriptor pair is not allowlisted"
      );
      safeEvent(sink, "endpoint", endpoint.asJson());
      return endpoint;
    }
    try {
      Class<?> manager = Class.forName("android.os.ServiceManager");
      Method getter = manager.getMethod("getService", String.class);
      Object result = getter.invoke(null, service);
      if (!(result instanceof IBinder)) {
        endpoint.fail(
          "service_absent",
          null,
          "Service lookup returned no Binder"
        );
      } else {
        IBinder candidate = (IBinder) result;
        String actual = candidate.getInterfaceDescriptor();
        synchronized (endpoint) {
          endpoint.observedDescriptor = actual;
        }
        if (!descriptor.equals(actual)) {
          endpoint.fail(
            "descriptor_mismatch",
            null,
            "Observed interface descriptor differs"
          );
        } else {
          synchronized (endpoint) {
            endpoint.watched = candidate;
          }
          candidate.linkToDeath(endpoint, 0);
          synchronized (endpoint) {
            if (endpoint.dead || !candidate.isBinderAlive()) {
              endpoint.fail("dead_object", null, "Binder died during lookup");
            } else {
              endpoint.binder = candidate;
              endpoint.status = "connected";
              endpoint.connectEndNs = SystemClock.elapsedRealtimeNanos();
            }
          }
        }
      }
    } catch (Exception exception) {
      Throwable failure = unwrap(exception);
      endpoint.fail(kind(failure, "lookup_error"), failure, null);
    } catch (LinkageError failure) {
      endpoint.fail("lookup_linkage", failure, null);
    }
    safeEvent(sink, "endpoint", endpoint.asJson());
    return endpoint;
  }

  /** DATC cache subscription only; caller must first observe all-ready=true. */
  public static JSONObject cacheSubscription(
    Endpoint endpoint,
    int code,
    Binder listener,
    Binder cookie
  ) {
    if (
      endpoint == null ||
      !ReadContract.allowedCacheListener(endpoint.service, code) ||
      !(listener instanceof CacheBinder) ||
      cookie == null ||
      listener == cookie
    ) throw new IllegalArgumentException("DATC listener pair rejected");
    JSONObject result = new JSONObject();
    put(result, "service", endpoint.service);
    put(result, "code", code);
    put(result, "call_start_ns", SystemClock.elapsedRealtimeNanos());
    Parcel data = null,
      reply = null;
    try {
      if (endpoint.unavailable()) throw new RemoteException(
        "Endpoint unavailable"
      );
      IBinder remote = endpoint.binder;
      if (remote == null) throw new RemoteException("Endpoint unavailable");
      data = Parcel.obtain();
      reply = Parcel.obtain();
      data.writeInterfaceToken(endpoint.descriptor);
      data.writeStrongBinder(listener);
      data.writeStrongBinder(cookie);
      boolean handled = remote.transact(code, data, reply, 0);
      put(result, "transact_handled", handled);
      if (!handled) throw new RemoteException("Fixed transaction unhandled");
      reply.readException();
      if (reply.dataAvail() != 0) throw new IllegalArgumentException(
        "Unexpected DATC reply bytes"
      );
      put(result, "ok", true);
    } catch (Exception failure) {
      put(result, "ok", false);
      put(
        result,
        "error",
        error(
          kind(failure, "datc_subscription_error"),
          failure.getClass().getName(),
          failure.getMessage()
        )
      );
    } finally {
      put(result, "call_end_ns", SystemClock.elapsedRealtimeNanos());
      if (data != null) data.recycle();
      if (reply != null) reply.recycle();
    }
    return result;
  }

  public static Binder datcCallback(Sink sink, AtomicBoolean active) {
    return new CacheBinder(sink, active);
  }

  private static final class CacheBinder extends Binder implements IInterface {

    private final Sink sink;
    private final AtomicBoolean active;
    private final AtomicLong received = new AtomicLong(),
      ignored = new AtomicLong(),
      rejected = new AtomicLong();

    CacheBinder(Sink sink, AtomicBoolean active) {
      this.sink = sink;
      this.active = active;
      attachInterface(this, ReadContract.DATC_LISTENER_DESCRIPTOR);
    }

    public IBinder asBinder() {
      return this;
    }

    protected boolean onTransact(
      int code,
      Parcel data,
      Parcel reply,
      int flags
    ) throws RemoteException {
      long arrival = SystemClock.elapsedRealtimeNanos();
      if (code == IBinder.INTERFACE_TRANSACTION) {
        if (reply != null) reply.writeString(
          ReadContract.DATC_LISTENER_DESCRIPTOR
        );
        return true;
      }
      if (code < 1 || code > 7) return false;
      data.enforceInterface(ReadContract.DATC_LISTENER_DESCRIPTOR);
      if ((flags & IBinder.FLAG_ONEWAY) != 0 || reply == null) {
        reject("unexpected_sync_transport");
        return false;
      }
      try {
        if (code == 1) {
          if (data.dataAvail() != 64) {
            return rejectSync("temperature_payload_length", reply);
          }
          float[] values = new float[8];
          int[] states = new int[8];
          for (int i = 0; i < 8; i++) {
            values[i] = data.readFloat();
            states[i] = data.readInt();
            if (Float.isNaN(values[i]) || Float.isInfinite(values[i])) {
              return rejectSync("nonfinite_temperature", reply);
            }
          }
          if (active.get()) {
            increment(received);
            if (sink != null) sink.datc(values, states, arrival);
          }
        } else {
          int length = data.dataAvail();
          if (code == 3) {
            if (length != 4 && length != 320) {
              return rejectSync("status_payload_length", reply);
            }
            int present = data.readInt();
            if (
              (present == 0 && length != 4) ||
              (present == 1 && length != 320) ||
              (present != 0 && present != 1)
            ) {
              return rejectSync("status_presence", reply);
            }
            // 79 scalar words are deliberately not decoded or copied.
            data.setDataPosition(data.dataPosition() + data.dataAvail());
          } else {
            if (length != (code == 2 ? 8 : 4)) {
              return rejectSync("auxiliary_payload_length", reply);
            }
            int value = data.readInt();
            if (code == 6 && value != 0 && value != 1) {
              return rejectSync("ig3_boolean", reply);
            }
            if (code == 2) data.readInt();
          }
          if (active.get()) increment(ignored);
        }
        // All seven V039 DATC callbacks are synchronous, including initial replay.
        reply.writeNoException();
        return true;
      } catch (RuntimeException error) {
        return rejectSync("datc_callback_error", reply);
      }
    }

    private boolean rejectSync(String reason, Parcel reply) {
      reject(reason);
      reply.writeNoException();
      return true;
    }

    private void reject(String reason) {
      if (increment(rejected) == 1 && active.get()) {
        JSONObject info = new JSONObject();
        put(info, "reason", reason);
        safeEvent(sink, "datc_callback_rejected", info);
      }
    }

    JSONObject stats() {
      JSONObject out = new JSONObject();
      put(out, "temperature", received.get());
      put(out, "auxiliary_acked", ignored.get());
      put(out, "rejected", rejected.get());
      return out;
    }
  }

  public static JSONObject read(Endpoint endpoint, int code, boolean floating) {
    if (
      endpoint != null &&
      !ReadContract.allowedRead(endpoint.service, code, floating)
    ) throw new IllegalArgumentException("Read contract");
    return query(endpoint, code, floating, false);
  }

  public static JSONObject rpmRead(Endpoint endpoint) {
    if (
      endpoint != null && !ReadContract.HSCAN_SERVICE.equals(endpoint.service)
    ) throw new IllegalArgumentException("RPM endpoint");
    return query(endpoint, 37, true, true);
  }

  public static JSONObject callbackStats(Binder binder) {
    return binder instanceof CacheBinder
      ? ((CacheBinder) binder).stats()
      : new JSONObject();
  }

  private static JSONObject query(
    Endpoint endpoint,
    int code,
    boolean floating,
    boolean rpm
  ) {
    JSONObject out = new JSONObject();
    put(out, "service", endpoint == null ? JSONObject.NULL : endpoint.service);
    put(out, "code", code);
    put(out, "call_start_ns", SystemClock.elapsedRealtimeNanos());
    Parcel request = null,
      reply = null;
    try {
      if (endpoint == null || endpoint.unavailable()) throw new RemoteException(
        "Endpoint unavailable"
      );
      IBinder remote = endpoint.binder;
      if (remote == null) throw new RemoteException("Endpoint unavailable");
      request = Parcel.obtain();
      reply = Parcel.obtain();
      request.writeInterfaceToken(endpoint.descriptor);
      if (rpm) {
        request.writeInt(3);
        request.writeInt(0);
        put(out, "fixed_type", 3);
        put(out, "fixed_unused_arg", 0);
      }
      boolean handled = remote.transact(code, request, reply, 0);
      put(out, "transact_handled", handled);
      if (!handled) throw new RemoteException("Fixed read unhandled");
      reply.readException();
      if (reply.dataAvail() != 4) throw new IllegalArgumentException(
        "Typed reply size"
      );
      if (floating) {
        float value = reply.readFloat();
        if (
          Float.isNaN(value) || Float.isInfinite(value)
        ) throw new IllegalArgumentException("Nonfinite result");
        put(out, "value", (double) value);
      } else {
        int value = reply.readInt();
        if (ReadContract.DATC_SERVICE.equals(endpoint.service) && code == 12) {
          if (value != 0 && value != 1) throw new IllegalArgumentException(
            "Boolean reply"
          );
          put(out, "value", value == 1);
        } else put(out, "value", value);
      }
      put(out, "ok", true);
    } catch (Exception failure) {
      put(out, "ok", false);
      put(
        out,
        "error",
        error(
          kind(failure, "read_error"),
          failure.getClass().getName(),
          failure.getMessage()
        )
      );
    } finally {
      put(out, "call_end_ns", SystemClock.elapsedRealtimeNanos());
      if (request != null) request.recycle();
      if (reply != null) reply.recycle();
    }
    return out;
  }

  private static long increment(AtomicLong counter) {
    long current;
    do {
      current = counter.get();
      if (current == Long.MAX_VALUE) return current;
    } while (!counter.compareAndSet(current, current + 1));
    return current + 1;
  }

  private static void safeEvent(Sink sink, String name, JSONObject data) {
    try {
      if (sink != null) sink.event(name, data);
    } catch (RuntimeException ignored) {
      /* A diagnostic sink must not break Binder dispatch. */
    }
  }

  private static Throwable unwrap(Throwable failure) {
    for (
      int i = 0;
      i < 4 && failure instanceof InvocationTargetException;
      i++
    ) {
      Throwable target = (
        (InvocationTargetException) failure
      ).getTargetException();
      if (target == null || target == failure) break;
      failure = target;
    }
    return failure;
  }

  private static String kind(Throwable failure, String fallback) {
    if (failure instanceof DeadObjectException) return "dead_object";
    if (failure instanceof SecurityException) return "security";
    if (failure instanceof RemoteException) return "remote";
    if (
      failure instanceof ClassNotFoundException ||
      failure instanceof NoSuchMethodException ||
      failure instanceof IllegalAccessException
    ) return "lookup_reflection";
    return fallback;
  }

  private static JSONObject error(String kind, String klass, String message) {
    JSONObject error = new JSONObject();
    put(error, "kind", kind);
    put(error, "class", bounded(klass));
    put(error, "message", bounded(message));
    return error;
  }

  private static String bounded(String value) {
    if (value == null) return "";
    value = value.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
    return value.length() <= 160 ? value : value.substring(0, 160);
  }

  private static void put(JSONObject target, String key, Object value) {
    try {
      target.put(key, value == null ? JSONObject.NULL : value);
    } catch (JSONException ignored) {
      /* Inputs are bounded strings or finite primitives. */
    }
  }
}
