package com.grandeur5w.performance;

import android.content.Context;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** Gateway periodic mode authority; System listener is diagnostic plus reverse status only. */
final class AutoSportMonitor implements Runnable {

  interface Host {
    boolean enabled();
    boolean screenOn();
    boolean shouldRun();
    void status(String text);
    void launch(AutoSportMonitor owner, AutoSportPolicy policy, long ticket);
  }

  private static final AtomicBoolean LEASE = new AtomicBoolean();
  final AutoSportPolicy policy = new AutoSportPolicy();
  private final WakeModeWindow wake = new WakeModeWindow();
  private final Context context;
  private final Host host;
  private final Object callbackGate = new Object();
  private final GatewayModeGate gateway = new GatewayModeGate();
  private SharedCanStream.Subscription can;
  private long gatewayTraceAt = -1;
  private int tracedGatewayRaw = -2,
    lastGatewayMode = -1;
  private boolean gatewayResync = true;
  private final AtomicBoolean active = new AtomicBoolean(true);
  private volatile boolean broken;
  private final java.util.concurrent.atomic.AtomicLong session =
    new java.util.concurrent.atomic.AtomicLong();
  private long traceSampleAt = -1;
  private RawModeWatch rawWatch;
  private volatile DriveModeCapture capture;
  private volatile AutoSystemWatch reverse;
  private BinderAccess.Endpoint endpoint;

  private static final class ReverseEvent {

    final boolean value;
    final long at;

    ReverseEvent(boolean v, long t) {
      value = v;
      at = t;
    }
  }

  private final java.util.concurrent.ArrayBlockingQueue<ReverseEvent> reversals =
    new java.util.concurrent.ArrayBlockingQueue<ReverseEvent>(32);
  private volatile boolean registered;
  private volatile long lastStep;
  private volatile boolean terminal;
  private String previousStatus = "";

  AutoSportMonitor(Context c, Host h) {
    context = c.getApplicationContext();
    host = h;
  }

  boolean start() {
    if (!active.get() || !LEASE.compareAndSet(false, true)) return false;
    try {
      new Thread(this, "v039-sport-monitor").start();
      return true;
    } catch (RuntimeException e) {
      LEASE.set(false);
      throw e;
    } catch (Error e) {
      LEASE.set(false);
      throw e;
    }
  }

  boolean terminal() {
    return terminal;
  }

  static boolean workerActive() {
    return LEASE.get();
  }

  void display(boolean on) {
    synchronized (callbackGate) {
      if (!on) {
        wake.off();
        gateway.reset(SystemClock.elapsedRealtimeNanos());
        gatewayResync = true;
        policy.lost();
        AutoModeFeed.clear();
        reversals.clear();
      } else if (!wake.on(SystemClock.elapsedRealtimeNanos())) {
        gateway.reset(SystemClock.elapsedRealtimeNanos());
        gatewayResync = true;
        policy.lost();
        AutoModeFeed.clear();
      }
      log(
        "display_listener_retained",
        ModeTrace.info(
          "screen_on",
          on,
          "fresh_post_off_mode",
          wake.fresh(SystemClock.elapsedRealtimeNanos()),
          "registered",
          registered
        )
      );
    }
  }

  void cancelPending() {
    policy.enabled(false);
  }

  void stop() {
    active.set(false);
    invalidate();
  }

  private void invalidate() {
    synchronized (callbackGate) {
      broken = true;
      gateway.reset(SystemClock.elapsedRealtimeNanos());
      gatewayResync = true;
      wake.clear();
      session.incrementAndGet();
      policy.lost();
      AutoModeFeed.clear();
      DriveModeCapture c = capture;
      if (c != null) c.requestClose();
      AutoSystemWatch r = reverse;
      if (r != null) r.requestClose();
    }
  }

  void checkHealth(long ignored) {
    synchronized (callbackGate) {
      long now = SystemClock.elapsedRealtimeNanos();
      if (
        host.screenOn() &&
        lastStep != 0 &&
        now >= lastStep &&
        now - lastStep > 2000000000L &&
        !wake.fresh(now)
      ) invalidate();
    }
  }

  private boolean running() {
    return active.get() && host.shouldRun();
  }

  private boolean current(long epoch) {
    return running() && !broken && session.get() == epoch;
  }

  private static JSONObject info(String key, Object value) {
    JSONObject j = new JSONObject();
    try {
      j.put(key, value);
    } catch (Exception ignored) {}
    return j;
  }

  private void dispatchReady(long epoch) {
    long ticket;
    synchronized (callbackGate) {
      long now = SystemClock.elapsedRealtimeNanos();
      if (
        !host.screenOn() ||
        !registered ||
        !current(epoch) ||
        !gateway.fresh(now)
      ) return;
      ticket = policy.reserve(now);
    }
    if (ticket != 0) {
      ModeTrace.event(
        "auto_candidate_post",
        ModeTrace.info(
          "monitor_epoch",
          epoch,
          "ticket",
          ticket,
          "policy",
          tracePolicy()
        )
      );
      host.launch(this, policy, ticket);
    }
  }

  boolean approve(long ticket, long now) {
    synchronized (callbackGate) {
      if (!running() || broken || !gateway.fresh(now)) {
        policy.release(ticket);
        return false;
      }
      return policy.approve(ticket, now);
    }
  }

  private boolean sourceFresh(long now) {
    synchronized (callbackGate) {
      return gateway.fresh(now);
    }
  }

  private void sourceLost(long epoch, long connection, String why) {
    synchronized (callbackGate) {
      if (!current(epoch) || !gateway.lost(connection)) return;
      gatewayResync = true;
      wake.clear();
      policy.lost();
      AutoModeFeed.clear();
      ModeTrace.event(
        "gateway_mode_lost",
        ModeTrace.info(
          "monitor_epoch",
          epoch,
          "connection",
          connection,
          "reason",
          why
        )
      );
    }
  }

  private void gatewayFrame(
    long epoch,
    long connection,
    HscanFrameDecoder.Frame frame
  ) {
    if (!GatewayMode.frame(frame)) return;
    for (HscanFrameDecoder.Record record : frame.records) {
      if (record.micomFunction != 0x7b) continue;
      GatewayMode mode = GatewayMode.decode(
        record.micomFunction,
        record.payloadBytes()
      );
      if (mode == null) continue;
      synchronized (callbackGate) {
        long now = SystemClock.elapsedRealtimeNanos();
        if (
          !current(epoch) ||
          !gateway.accept(
            connection,
            frame.completedArrivalNs,
            frame.streamOffset,
            record.index,
            now
          )
        ) continue;
        long at = frame.completedArrivalNs;
        int valid = mode.valid() ? 1 : 0;
        if (mode.valid()) wake.callback(at);
        else wake.clear();
        boolean sameRecovery =
          gatewayResync && mode.valid() && lastGatewayMode == mode.raw;
        policy.enabled(host.enabled() && host.screenOn());
        AutoModeFeed.contact(at);
        policy.contact(at);
        AutoModeFeed.mode(valid, mode.raw, at);
        policy.mode(valid, mode.raw, at, sameRecovery);
        if (mode.valid()) {
          lastGatewayMode = mode.raw;
          gatewayResync = false;
        } else gatewayResync = true;
        if (
          ModeTrace.collecting() &&
          (tracedGatewayRaw != mode.raw ||
            gatewayTraceAt < 0 ||
            at - gatewayTraceAt >= 1000000000L)
        ) {
          tracedGatewayRaw = mode.raw;
          gatewayTraceAt = at;
          ModeTrace.event(
            "gateway_mode_state",
            ModeTrace.info(
              "monitor_epoch",
              epoch,
              "connection",
              connection,
              "arrival_ns",
              at,
              "applied_ns",
              now,
              "bits",
              mode.bits,
              "input_valid",
              valid,
              "mode_raw",
              mode.raw,
              "source",
              "gateway_periodic_fn7b",
              "payload_hex",
              record.payloadHex(),
              "same_mode_recovery",
              sameRecovery,
              "policy",
              tracePolicy()
            )
          );
        }
      }
      dispatchReady(epoch);
    }
  }

  private org.json.JSONArray tracePolicy() {
    org.json.JSONArray j = new org.json.JSONArray();
    for (long value : policy.traceState()) j.put(value);
    return j;
  }

  private void syncRaw() {
    if (!ModeTrace.collecting()) {
      if (rawWatch != null) {
        rawWatch.close();
        rawWatch = null;
      }
      return;
    }
    if (rawWatch == null && capture != null) {
      rawWatch = new RawModeWatch(capture);
      rawWatch.start();
    }
  }

  private void log(String type, JSONObject value) {
    if (ModeTrace.busy()) try {
      value.put("monitor_epoch", session.get());
    } catch (Exception ignored) {}
    AutoSportLog.event(context, type, value);
  }

  private void state(String text) {
    host.status(text);
    if (!text.equals(previousStatus)) {
      previousStatus = text;
      log("monitor_state", info("status", text));
    }
  }

  private AutoSystemWatch reverseWatch(final long epoch) {
    return new AutoSystemWatch(
      endpoint.binder,
      new AutoSystemWatch.Sink() {
        public void reverse(boolean value, long at) {
          synchronized (callbackGate) {
            if (current(epoch)) {
              policy.reverse(value, at);
              if (!reversals.offer(new ReverseEvent(value, at))) invalidate();
            }
          }
          dispatchReady(epoch);
        }

        public void rejected() {
          if (current(epoch)) invalidate();
        }
      }
    );
  }

  private void disconnect() {
    if (can != null) {
      can.close();
      can = null;
    }
    if (rawWatch != null) {
      rawWatch.close();
      rawWatch = null;
    }
    invalidate();
    AutoSystemWatch r = reverse;
    reverse = null;
    if (r != null) r.close();
    DriveModeCapture c = capture;
    capture = null;
    if (c != null) c.close();
    if (endpoint != null) {
      endpoint.close();
      endpoint = null;
    }
  }

  public void run() {
    try {
      Profile profile = new Profile();
      JSONObject verified = profile.verifyFramework();
      log("profile", verified);
      if (!profile.matches || !verified.optBoolean("ok")) {
        terminal = true;
        state("차량 소프트웨어 확인 필요");
        return;
      }
      boolean configured = false;
      while (running()) {
        if (!configured) {
          configured = CanProfile.matches(
            context,
            OemFeatureReadPlan.read(true)
          );
          if (!configured) {
            state("차량 CAN 구성 확인 중");
            Thread.sleep(1000);
            continue;
          }
        }
        lastStep = 0;
        reversals.clear();
        broken = false;
        final long epoch = session.incrementAndGet();
        policy.lost();
        policy.enabled(host.enabled());
        AutoModeFeed.clear();
        registered = false;
        try {
          endpoint = BinderAccess.connect(
            ReadContract.SYSTEM_SERVICE,
            ReadContract.SYSTEM_DESCRIPTOR,
            new BinderAccess.Sink() {
              public void event(String type, JSONObject j) {
                if (
                  "endpoint_dead".equals(type) && session.get() == epoch
                ) invalidate();
              }

              public void datc(float[] v, int[] s, long t) {}
            }
          );
          log("endpoint", endpoint.asJson());
          if (endpoint.binder == null) throw new IllegalStateException(
            "system unavailable"
          );
          JSONObject generation = BinderAccess.read(endpoint, 34, false);
          log("generation", generation);
          if (
            !generation.optBoolean("ok") ||
            !Integer.valueOf(0).equals(generation.opt("value"))
          ) throw new IllegalStateException("generation unavailable");
          reverse = reverseWatch(epoch);
          if (!reverse.start()) throw new IllegalStateException(
            "reverse subscription"
          );
          capture = new DriveModeCapture(
            new DriveModeCapture.Sink() {
              public boolean emit(String type, JSONObject j) {
                if (
                  "drive_mode_register".equals(type) &&
                  "system".equals(j.optString("source"))
                ) registered = j.optBoolean("ok");
                log(type, j);
                return true;
              }
            },
            new DriveModeCapture.Realtime() {
              public void mode(DriveModeData value, long at) {
                if (current(epoch)) ModeTrace.event(
                  "system_mode_diagnostic",
                  ModeTrace.info(
                    "monitor_epoch",
                    epoch,
                    "arrival_ns",
                    at,
                    "input_valid",
                    value == null ? 0 : value.valid,
                    "input_raw",
                    value == null ? -1 : value.current,
                    "used_for_UI_or_auto_launch",
                    false
                  )
                );
              }
            }
          );
          capture.generation(generation);
          syncRaw();
          capture.start(endpoint.binder, null);
          if (!registered || !current(epoch)) throw new IllegalStateException(
            "mode subscription"
          );
          can = SharedCanStream.subscribe(
            "mode",
            new SharedCanStream.Sink() {
              public void frame(
                long connection,
                HscanFrameDecoder.Frame value
              ) {
                gatewayFrame(epoch, connection, value);
              }

              public void lost(long connection, String reason) {
                sourceLost(epoch, connection, reason);
              }
            }
          );
          dispatchReady(epoch);
          long now = SystemClock.elapsedRealtimeNanos();
          lastStep = now;
          long health = now;
          InitialModeCache.Plan initialPlan = new InitialModeCache.Plan(now);
          while (current(epoch)) {
            now = SystemClock.elapsedRealtimeNanos();
            if (!host.screenOn()) {
              lastStep = now;
              syncRaw();
              capture.drain();
              while (reversals.poll() != null) {}
              if (capture.systemRejected()) break;
              Thread.sleep(250);
              continue;
            }
            synchronized (callbackGate) {
              now = SystemClock.elapsedRealtimeNanos();
              if (
                now < lastStep ||
                (now - lastStep > 1500000000L && !wake.fresh(now))
              ) break;
              lastStep = now;
            }
            policy.enabled(host.enabled());
            if (now - health >= 1000000000L) {
              JSONObject read = BinderAccess.read(endpoint, 34, false);
              long end = SystemClock.elapsedRealtimeNanos();
              if (
                !read.optBoolean("ok") ||
                !Integer.valueOf(0).equals(read.opt("value")) ||
                end - now > 250000000L
              ) break;
              if (!current(epoch)) break;
              health = end;
            }
            synchronized (callbackGate) {
              long check = SystemClock.elapsedRealtimeNanos();
              if (gateway.expired(check)) {
                gateway.reset(check);
                gatewayResync = true;
                wake.clear();
                policy.lost();
                AutoModeFeed.clear();
                ModeTrace.event(
                  "gateway_mode_lost",
                  ModeTrace.info("monitor_epoch", epoch, "reason", "mode_TTL")
                );
              }
            }
            if (
              ModeTrace.collecting() &&
              initialPlan.take(SystemClock.elapsedRealtimeNanos(), false)
            ) {
              InitialModeCache.Result cached = InitialModeCache.read(
                endpoint.binder
              );
              boolean seeded = false;
              try {
                cached.diagnostic.put("used_for_UI", seeded);
              } catch (Exception ignored) {}
              log("mode_initial_cache", cached.diagnostic);
            }
            syncRaw();
            capture.drain();
            if (
              ModeTrace.collecting() &&
              (traceSampleAt < 0 || now - traceSampleAt >= 1000000000L)
            ) {
              traceSampleAt = now;
              ModeTrace.event(
                "mode_pipeline_sample",
                ModeTrace.info(
                  "monitor_epoch",
                  epoch,
                  "registered",
                  registered,
                  "production_mode_source",
                  "gateway_periodic_fn7b",
                  "gateway_fresh",
                  sourceFresh(now),
                  "policy",
                  tracePolicy(),
                  "capture",
                  capture.telemetry()
                )
              );
            }
            if (capture.systemRejected()) break;
            for (int i = 0; i < 32; i++) {
              ReverseEvent r = reversals.poll();
              if (r == null) break;
              JSONObject j = info("reverse", r.value);
              try {
                j.put("arrival_ns", r.at);
              } catch (Exception ignored) {}
              log("reverse_callback", j);
            }
            if (!current(epoch)) break;
            if (policy.takeReverseRefresh()) {
              reverse.close();
              if (!current(epoch)) break;
              reverse = reverseWatch(epoch);
              if (!reverse.start()) break;
              log("reverse_refreshed", info("cached_off_required", true));
            }
            dispatchReady(epoch);
            state(policy.status(SystemClock.elapsedRealtimeNanos()));
            Thread.sleep(100);
          }
        } catch (Exception error) {
          log("monitor_retry", info("error", error.getClass().getSimpleName()));
        } finally {
          disconnect();
        }
        if (running()) {
          state("차량 모드 연결 확인 중");
          Thread.sleep(1000);
        }
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Exception e) {
      state("SPORT 감시 재시도 대기");
      log("monitor_error", info("error", e.getClass().getSimpleName()));
    } finally {
      try {
        disconnect();
      } finally {
        LEASE.set(false);
      }
    }
  }
}
