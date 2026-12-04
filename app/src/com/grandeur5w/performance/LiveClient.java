package com.grandeur5w.performance;

import android.content.Context;
import android.os.Binder;
import android.os.SystemClock;

import org.json.JSONObject;

import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reads live vehicle data for the visible dashboard screen.
 *
 * Read-only by design: no OEM startup, no setters, no arbitrary binder
 * transactions and no socket output.
 */
final class LiveClient implements Runnable, BinderAccess.Sink {

    private static final String VERSION = "1.0.36";
    private static final String THREAD_NAME = "v039-performance-reader";

    // User-facing status messages (Korean, shown on the dashboard)
    private static final String PHASE_CHECK_SOFTWARE = "현재 차량 소프트웨어 확인 필요"; // check vehicle software
    private static final String PHASE_CHECK_GEAR = "기어 구성 확인 필요";              // check gear configuration
    private static final String PHASE_CHECK_CONNECTION = "차량 연결 확인 필요";         // check vehicle connection
    private static final String MODE_CHECKING = "모드 신호 확인 중";                    // checking mode signal
    private static final String MODE_WAITING = "통신 대기";                             // waiting for communication

    // Timing
    private static final long NS_PER_MS = 1_000_000L;
    private static final long NS_PER_SECOND = 1_000_000_000L;
    private static final long LOOP_PERIOD_MS = 50;                     // main loop, ~20 Hz (speed)
    private static final long AUXILIARY_PERIOD_NS = 100 * NS_PER_MS;   // ~10 Hz (rpm, temperature readiness)
    private static final long TIRE_UNIT_PERIOD_NS = NS_PER_SECOND;     // 1 Hz
    private static final long DIAGNOSTIC_PERIOD_NS = NS_PER_SECOND;    // 1 Hz log sample

    // Queue sizes and per-loop drain limits
    private static final int TEMPERATURE_QUEUE_CAPACITY = 64;
    private static final int FRAME_QUEUE_CAPACITY = 256;
    private static final int MAX_TEMPERATURES_PER_DRAIN = 64;
    private static final int MAX_FRAMES_PER_DRAIN = 256;

    // Binder transaction codes (names inferred from how each is used)
    private static final int DATC_REGISTER = 1;
    private static final int DATC_UNREGISTER = 2;
    private static final int DATC_READY = 12;
    private static final int DATC_UNIT = 3;
    private static final int BCM_UNIT = 46;
    private static final int BCM_SPEED = 47;
    private static final int USM_TIRE_UNIT = 494;

    private static final String[] WHEELS = {"pressureFL", "pressureFR", "pressureRL", "pressureRR"};
    private static final String[] THERMAL = {"transmission", "coolant", "engineOil"};

    // Only one reader may run at a time, and an export cannot overlap a reader.
    private static final AtomicBoolean LEASE = new AtomicBoolean();
    private static final AtomicBoolean EXPORT_LEASE = new AtomicBoolean();
    private static final Object START_GATE = new Object();

    // Published state
    final LiveModel model = new LiveModel();
    final ModeLatch modeLatch = new ModeLatch();
    private final InitialDisplayMode initialDisplay = new InitialDisplayMode();
    private long seenModeRevision = -1;
    private boolean hadLiveModeFeed;

    private volatile Double brakeReferenceBar = PressureRatio.DEFAULT_REFERENCE_BAR;
    private volatile boolean throttleProfileReady;

    // Lifecycle
    private final Context context;
    private final AtomicBoolean active = new AtomicBoolean(true);
    private final AtomicBoolean datcActive = new AtomicBoolean();
    private final AtomicInteger callbackDrops = new AtomicInteger();

    // Queues filled by binder/stream callbacks and drained by the reader thread
    private final ArrayBlockingQueue<Temperature> temperatures = new ArrayBlockingQueue<>(TEMPERATURE_QUEUE_CAPACITY);
    private final ArrayBlockingQueue<HscanFrameDecoder.Frame> frames = new ArrayBlockingQueue<>(FRAME_QUEUE_CAPACITY);

    // CAN stream state, guarded by canGate
    private final Object canGate = new Object();
    private boolean canConnected;
    private SharedCanStream.Subscription can;
    private VerifiedGearConsumer gear;
    private long frameCount;

    // Binder endpoints and temperature-callback registration
    private BinderAccess.Endpoint bcm;
    private BinderAccess.Endpoint hscan;
    private BinderAccess.Endpoint datc;
    private BinderAccess.Endpoint usm;
    private Binder datcListener;
    private Binder cookie;
    private boolean datcAttempted;
    private volatile boolean datcTrusted;

    // Logging
    private LiveLog log;
    private long lastDiagnosticNs;
    private int samples;
    private String lastGear = "";

    private static final class Temperature {
        final float c;       // temperature value
        final int state;     // reading state from the callback
        final long arrival;  // arrival time, elapsed-realtime ns

        Temperature(float c, int state, long arrival) {
            this.c = c;
            this.state = state;
            this.arrival = arrival;
        }
    }

    LiveClient(Context context) {
        this.context = context.getApplicationContext();
    }

    /** Sets the user's reference brake pressure. Invalid values are stored as null (no ratio). */
    void setBrakeReference(Double value) {
        brakeReferenceBar = PressureRatio.validReference(value) ? value : null;
    }

    // ---------------------------------------------------------------- leases

    static boolean workerActive() {
        return LEASE.get() || EXPORT_LEASE.get();
    }

    /** Claims the export lease. Fails if a reader is already running. */
    static boolean beginExport() {
        synchronized (START_GATE) {
            if (workerActive()) return false;
            EXPORT_LEASE.set(true);
            return true;
        }
    }

    static void endExport() {
        EXPORT_LEASE.set(false);
    }

    /** Starts the reader thread if no other reader or export holds the lease. */
    boolean start() {
        synchronized (START_GATE) {
            if (!active.get() || EXPORT_LEASE.get() || !LEASE.compareAndSet(false, true)) return false;
        }
        try {
            new Thread(this, THREAD_NAME).start();
            return true;
        } catch (RuntimeException | Error e) {
            LEASE.set(false);
            throw e;
        }
    }

    /** Stops the reader. Background mode can keep running; only this subscriber is released. */
    void stop() {
        synchronized (canGate) {
            throttleProfileReady = false;
            active.set(false);
            ThrottleTrace.stop(this, "reader_stopped");
        }
        modeLatch.clear();
        datcActive.set(false);
        model.stop();
    }

    boolean throttleReady() {
        synchronized (canGate) {
            return active.get() && throttleProfileReady && canConnected;
        }
    }

    boolean startThrottleTrace() {
        synchronized (canGate) {
            return throttleReady() && ThrottleTrace.start(context, this);
        }
    }

    // ---------------------------------------------------------------- helpers

    private static JSONObject obj() {
        return new JSONObject();
    }

    /** JSONObject.put that never throws; null values are stored as JSON null. */
    private static void put(JSONObject j, String key, Object value) {
        try {
            j.put(key, value == null ? JSONObject.NULL : value);
        } catch (Exception ignored) {
            // put() only fails for a null key, which never happens here.
        }
    }

    private void record(String type, JSONObject data) {
        if (log != null) log.event(type, data);
    }

    private BinderAccess.Endpoint lookup(String service, String descriptor) {
        if (!active.get()) return null;
        BinderAccess.Endpoint endpoint = BinderAccess.connect(service, descriptor, this);
        record("endpoint", endpoint.asJson());
        return endpoint;
    }

    private JSONObject read(BinderAccess.Endpoint endpoint, int code, boolean floating) {
        if (!active.get()) {
            JSONObject j = obj();
            put(j, "ok", false);
            return j;
        }
        return BinderAccess.read(endpoint, code, floating);
    }

    private static void close(BinderAccess.Endpoint endpoint) {
        if (endpoint != null) endpoint.close();
    }

    /** A read is usable if it succeeded and completed within the dynamic TTL. */
    private static boolean ok(JSONObject r) {
        return r != null
                && r.optBoolean("ok")
                && r.optLong("call_end_ns") - r.optLong("call_start_ns") < LiveModel.DYNAMIC_TTL_NS;
    }

    private static Double number(JSONObject r) {
        Object value = r == null ? null : r.opt("value");
        return ok(r) && value instanceof Number ? ((Number) value).doubleValue() : null;
    }

    private static boolean trueRead(JSONObject r) {
        return ok(r) && Boolean.TRUE.equals(r.opt("value"));
    }

    // ------------------------------------------------------ binder callbacks

    /** Called by the binder layer for endpoint and lifecycle events. Must not block. */
    @Override
    public void event(String type, JSONObject data) {
        if ("endpoint_dead".equals(type) || "binder_died".equals(type)) {
            stop();
        } else if ("datc_callback_rejected".equals(type)) {
            datcTrusted = false;
        }
    }

    /** Temperature callback. Queues the sample (index 4) for the reader thread; never blocks. */
    @Override
    public void datc(float[] values, int[] states, long at) {
        if (!datcActive.get()) return;
        if (!temperatures.offer(new Temperature(values[4], states[4], at))) {
            callbackDrops.incrementAndGet();
            datcTrusted = false;
        }
    }

    // ---------------------------------------------------- temperature setup

    /** Checks the module is ready, then registers the temperature callback and confirms it works. */
    private void registerTemperature() {
        if (datc == null || datc.binder == null || !active.get()) return;

        JSONObject before = read(datc, DATC_READY, false);
        if (!trueRead(before)) {
            record("temperature_registration_skipped", before);
            return;
        }

        datcListener = BinderAccess.datcCallback(this, datcActive);
        cookie = new Binder();
        datcActive.set(true);
        datcAttempted = true;

        JSONObject registration = BinderAccess.cacheSubscription(datc, DATC_REGISTER, datcListener, cookie);
        JSONObject after = read(datc, DATC_READY, false);
        datcTrusted = registration.optBoolean("ok") && trueRead(after) && active.get();

        JSONObject info = obj();
        put(info, "registration", registration);
        put(info, "ready_before", before);
        put(info, "ready_after", after);
        put(info, "trusted", datcTrusted);
        put(info, "conditional_OEM_status_request_possible", true);
        record("temperature_registration", info);

        if (!datcTrusted) removeTemperature();
    }

    /** Stops temperature delivery, clears queued samples and unregisters the callback if it was registered. */
    private void removeTemperature() {
        datcActive.set(false);
        datcTrusted = false;
        model.temperatureReady(false, SystemClock.elapsedRealtimeNanos());
        temperatures.clear();

        if (datcAttempted && datc != null && datc.binder != null) {
            JSONObject r = BinderAccess.cacheSubscription(datc, DATC_UNREGISTER, datcListener, cookie);
            record("temperature_removed", r);
            if (r.optBoolean("ok")) datcAttempted = false;
        }
    }

    // --------------------------------------------------------- session setup

    /** Records the start event and checks that this app build and framework match. */
    private boolean verifySoftware() {
        Profile profile = new Profile();
        JSONObject framework = profile.verifyFramework();

        JSONObject start = obj();
        put(start, "version", VERSION);
        put(start, "uid", android.os.Process.myUid());
        put(start, "package", context.getPackageName());
        put(start, "build_matches", profile.matches);
        put(start, "framework", framework);
        record("start", start);

        if (!profile.matches || !framework.optBoolean("ok")) {
            model.phase(PHASE_CHECK_SOFTWARE);
            return false;
        }
        return true;
    }

    /**
     * Looks up the OEM endpoints, registers temperature, and subscribes to the CAN
     * stream if the gear profile is verified. Returns false if the reader was stopped.
     */
    private boolean connect() {
        Map<String, Object> config = OemFeatureReadPlan.read(true);
        boolean gearAllowed = CanProfile.matches(context, config);
        JSONObject observed = new JSONObject(config);
        put(observed, "verified_gear_profile", gearAllowed);
        record("configuration", observed);

        bcm = lookup(ReadContract.BCM_SERVICE, ReadContract.BCM_DESCRIPTOR);
        hscan = lookup(ReadContract.HSCAN_SERVICE, ReadContract.HSCAN_DESCRIPTOR);
        datc = lookup(ReadContract.DATC_SERVICE, ReadContract.DATC_DESCRIPTOR);
        usm = lookup(ReadContract.USM_SERVICE, ReadContract.USM_DESCRIPTOR);
        registerTemperature();
        if (!active.get()) return false;

        if (gearAllowed) {
            gear = new VerifiedGearConsumer(model);
            throttleProfileReady = true;
            can = SharedCanStream.subscribe("dashboard", canSink());
        } else {
            model.phase(PHASE_CHECK_GEAR);
        }
        return true;
    }

    /** Receives CAN frames and passes them to the reader queue. Overflow stops the reader. */
    private SharedCanStream.Sink canSink() {
        return new SharedCanStream.Sink() {
            @Override
            public void frame(long connection, HscanFrameDecoder.Frame f) {
                synchronized (canGate) {
                    if (!active.get()) return;
                    ThrottleTrace.frame(LiveClient.this, connection, f);
                    canConnected = true;
                    if (!frames.offer(f)) {
                        callbackDrops.incrementAndGet();
                        canConnected = false;
                        frames.clear();
                        active.set(false);
                        ThrottleTrace.stop(LiveClient.this, "dashboard_queue_overflow");
                        model.stop();
                    }
                }
            }

            @Override
            public void lost(long connection, String why) {
                synchronized (canGate) {
                    ThrottleTrace.stop(LiveClient.this, "stream_lost");
                    canConnected = false;
                    frames.clear();
                    model.streamClosed();
                }
            }
        };
    }

    // -------------------------------------------------------------- main loop

    /** Moves queued temperature and CAN data into the model. Called from the reader thread only. */
    private void drain(VerifiedGearConsumer gearConsumer) {
        for (int i = 0; i < MAX_TEMPERATURES_PER_DRAIN && active.get(); i++) {
            Temperature t = temperatures.poll();
            if (t == null) break;
            if (datcTrusted) model.temperature(t.c, t.state, t.arrival);
        }

        if (gearConsumer == null) return;
        for (int i = 0; i < MAX_FRAMES_PER_DRAIN && active.get(); i++) {
            synchronized (canGate) {
                if (!canConnected) {
                    frames.clear();
                    break;
                }
                HscanFrameDecoder.Frame f = frames.poll();
                if (f == null) break;
                gearConsumer.onFrame(f);
                frameCount++;
            }
        }
    }

    @Override
    public void run() {
        gear = null;
        try {
            log = new LiveLog(context);
            if (!verifySoftware() || !active.get()) return;
            if (!connect()) return;
            pollLoop();
        } catch (Throwable e) {
            JSONObject error = obj();
            put(error, "class", e.getClass().getName());
            record("error", error);
            model.phase(PHASE_CHECK_CONNECTION);
        } finally {
            closeSession();
        }
    }

    /**
     * Reads the sensors in a loop until stopped. Speed runs every pass (~20 Hz);
     * rpm and temperature readiness run every 100 ms; tire unit runs once per second.
     */
    private void pollLoop() throws InterruptedException {
        long lastAuxiliaryNs = -1;
        long lastTireUnitNs = -1;
        JSONObject rpm = null;
        JSONObject ready = null;
        JSONObject unit = null;
        JSONObject tireUnit = null;
        boolean referenceLogged = false;
        Double lastReference = null;

        while (active.get()) {
            long at = SystemClock.elapsedRealtimeNanos();
            boolean auxiliaryUpdated = false;

            // Log whenever the user's reference pressure changes.
            Double reference = brakeReferenceBar;
            if (!referenceLogged || !(lastReference == null ? reference == null : lastReference.equals(reference))) {
                JSONObject info = obj();
                put(info, "brakeReferenceBar", reference);
                put(info, "source", "user_reference_pressure");
                put(info, "actual_pedal_position", false);
                record("brake_reference_changed", info);
                referenceLogged = true;
                lastReference = reference;
            }

            // Tire unit (1 Hz).
            if (lastTireUnitNs < 0 || at - lastTireUnitNs >= TIRE_UNIT_PERIOD_NS) {
                tireUnit = read(usm, USM_TIRE_UNIT, false);
                Double value = number(tireUnit);
                boolean isWhole = value != null && value == Math.rint(value);
                model.tireUnit(isWhole ? value.intValue() : -1, SystemClock.elapsedRealtimeNanos());
                lastTireUnitNs = at;
            }
            drain(gear);

            // Speed (every pass). Only trusted if the unit reads the same before and after,
            // and is 0 or 1.
            JSONObject unitBefore = read(bcm, BCM_UNIT, false);
            JSONObject speed = read(bcm, BCM_SPEED, true);
            JSONObject unitAfter = read(bcm, BCM_UNIT, false);
            Double u1 = number(unitBefore);
            Double u2 = number(unitAfter);
            boolean unitGood = u1 != null && u1.equals(u2) && (u1 == 0 || u1 == 1);
            model.speed(unitGood ? number(speed) : null, SystemClock.elapsedRealtimeNanos());

            // Auxiliary values (10 Hz).
            if (lastAuxiliaryNs < 0 || at - lastAuxiliaryNs >= AUXILIARY_PERIOD_NS) {
                rpm = active.get() ? BinderAccess.rpmRead(hscan) : null;
                model.rpm(number(rpm), SystemClock.elapsedRealtimeNanos());

                ready = read(datc, DATC_READY, false);
                unit = read(datc, DATC_UNIT, false);
                Double unitValue = number(unit);
                boolean validReady = datcTrusted && trueRead(ready) && unitValue != null && unitValue == 1;
                model.temperatureReady(validReady, SystemClock.elapsedRealtimeNanos());
                if (datcAttempted && !trueRead(ready)) removeTemperature();

                lastAuxiliaryNs = at;
                auxiliaryUpdated = true;
            }
            drain(gear);
            samples++;

            LiveModel.Snapshot snapshot = model.snapshot(SystemClock.elapsedRealtimeNanos());
            String label = snapshot.gear == null ? "" : snapshot.gear;

            if (auxiliaryUpdated && ThrottleTrace.collecting()) {
                traceThrottle(snapshot, rpm, speed, unitBefore, unitAfter);
            }

            // Log once per second, or immediately when the gear changes.
            if (at - lastDiagnosticNs >= DIAGNOSTIC_PERIOD_NS || !label.equals(lastGear)) {
                JSONObject info = displayLive(snapshot, reference);
                put(info, "samples", samples);
                put(info, "unit_before", unitBefore);
                put(info, "unit_after", unitAfter);
                put(info, "speed_read", speed);
                put(info, "rpm_read", rpm);
                put(info, "temperature_ready", ready);
                put(info, "temperature_unit", unit);
                put(info, "tire_unit_read", tireUnit);
                record("sample", info);
                lastDiagnosticNs = at;
                lastGear = label;
            }

            // Keep the loop near LOOP_PERIOD_MS regardless of how long the reads took.
            long elapsedMs = (SystemClock.elapsedRealtimeNanos() - at) / NS_PER_MS;
            long pause = LOOP_PERIOD_MS - elapsedMs;
            if (pause > 0) Thread.sleep(pause);
        }
    }

    /** Logs a throttle-trace observation. The timestamp is a cache-read time, not an ECU time. */
    private void traceThrottle(LiveModel.Snapshot snapshot, JSONObject rpm, JSONObject speed,
                               JSONObject unitBefore, JSONObject unitAfter) {
        JSONObject info = obj();
        put(info, "snapshot_ns", snapshot.capturedNs);
        put(info, "speed_value", snapshot.speed);
        put(info, "rpm_value", snapshot.rpm);
        put(info, "gear", snapshot.gear);
        put(info, "gear_mode", snapshot.gearMode);
        put(info, "speed_remaining_ms", snapshot.remainingMs[0]);
        put(info, "rpm_remaining_ms", snapshot.remainingMs[1]);
        put(info, "stream_live", snapshot.streamLive);
        put(info, "pedal_value", snapshot.pedal);
        put(info, "pedal_raw", snapshot.pedalRaw);
        put(info, "rpm_read", rpm);
        put(info, "speed_read", speed);
        put(info, "unit_before", unitBefore);
        put(info, "unit_after", unitAfter);
        put(info, "source", "nearby_cache_read_observation_not_ECU_timestamp");
        ThrottleTrace.reference(this, info);
    }

    /** Shuts everything down and releases the reader lease. Runs in the reader thread's finally block. */
    private void closeSession() {
        try {
            synchronized (canGate) {
                throttleProfileReady = false;
                active.set(false);
                ThrottleTrace.stop(this, "reader_closed");
            }
            datcActive.set(false);
            if (can != null) {
                can.close();
                record("shared_socket_end", SharedCanStream.stats());
            }
            removeTemperature();
            close(bcm);
            close(hscan);
            close(datc);
            close(usm);
            modeLatch.clear();
            model.streamClosed();
            if (gear != null) recordEnd(gear);
        } finally {
            try {
                if (log != null) log.close();
            } finally {
                LEASE.set(false);
            }
        }
    }

    /** Writes a summary of the session: frames delivered and record counts per message type. */
    private void recordEnd(VerifiedGearConsumer g) {
        JSONObject p = obj();
        put(p, "shared_reader", true);
        put(p, "frames_delivered_to_dashboard", frameCount);
        put(p, "selector_records", g.selectorRecords);
        put(p, "current_records", g.currentRecords);
        put(p, "thermal_records", g.thermalRecords);
        put(p, "thermal_boundary_records", g.thermalBoundaryRecords);
        put(p, "voltage_records", g.voltageRecords);
        put(p, "intake_records", g.intakeRecords);
        put(p, "pressure_records", g.pressureRecords);
        put(p, "pedal_records", g.pedalRecords);
        put(p, "steering_records", g.steeringRecords);
        put(p, "esp12_records", g.esp12Records);
        put(p, "callback_drops", callbackDrops.get());
        record("end", p);
    }

    // ------------------------------------------------------- UI / mode output

    /** Reads the mode feed and updates the mode latch. Only accepts a new value when the feed has advanced. */
    synchronized AutoModeFeed.Observation modeObservation() {
        AutoModeFeed.Observation feed = AutoModeFeed.read(SystemClock.elapsedRealtimeNanos());
        boolean live = active.get() && feed.healthy;
        if (live) {
            modeLatch.generation(true);
            if (feed.revision > seenModeRevision) {
                modeLatch.accept(feed.valid, feed.raw, feed.at);
                seenModeRevision = feed.revision;
            }
            hadLiveModeFeed = true;
        } else {
            modeLatch.clear();
            if (hadLiveModeFeed) seenModeRevision = Math.max(seenModeRevision, feed.revision);
        }
        return feed;
    }

    /** Builds the packet sent to the UI. "b" and "m" are short keys: initial-default flag and mode event time (ms). */
    synchronized JSONObject uiPayload(LiveModel.Snapshot s, Double reference, int epoch, long wall) {
        UiPayload.ModeState mode = uiMode();
        JSONObject packet = UiPayload.pack(s, reference, mode.mode, mode.live, mode.leaseMs, epoch, wall);
        put(packet, "b", mode.initial);
        put(packet, "m", mode.eventMs);
        return packet;
    }

    synchronized UiPayload.ModeState uiMode() {
        AutoModeFeed.Observation feed = modeObservation();
        boolean live = active.get() && feed.healthy;
        boolean unknownEventTime = !live || feed.initial || feed.at < 0;
        return new UiPayload.ModeState(
                modeLatch.value(live),
                live,
                feed.remainingHealthMs,
                initialDisplay.observe(live, feed.at),
                unknownEventTime ? -1 : feed.at / NS_PER_MS);
    }

    /** Full display payload: the snapshot plus mode fields and diagnostic metadata. */
    synchronized JSONObject displayLive(LiveModel.Snapshot s, Double reference) {
        AutoModeFeed.Observation feed = modeObservation();
        boolean live = active.get() && feed.healthy;

        JSONObject j = display(s, reference);
        put(j, "driveModeInitialDefault", initialDisplay.observe(live, feed.at));
        put(j, "driveModeLive", live);
        put(j, "driveMode", modeLatch.value(live));
        put(j, "driveModeEventNs", !live || feed.initial ? JSONObject.NULL : modeLatch.eventAt());
        put(j, "driveModeObservedStartNs", feed.at);
        put(j, "driveModeObservedEndNs", feed.observedEnd);
        put(j, "driveModeSource", !live || feed.at < 0 ? "unknown" : "gateway_periodic_fn7b");
        put(j, "driveModeStatus", live ? MODE_CHECKING : MODE_WAITING);
        return j;
    }

    static JSONObject display(LiveModel.Snapshot s) {
        return display(s, PressureRatio.DEFAULT_REFERENCE_BAR);
    }

    /** Converts a snapshot into the JSON the dashboard reads. Keys are part of the UI contract. */
    static JSONObject display(LiveModel.Snapshot s, Double reference) {
        JSONObject j = obj();
        put(j, "source", "v039");
        put(j, "speed", s.speed);
        put(j, "rpm", s.rpm);
        put(j, "outside", s.outside);
        put(j, "transmission", s.transmission);
        put(j, "coolant", s.coolant);
        put(j, "engineOil", s.engineOil);
        putThermal(j, s);
        putVoltage(j, s);
        putWheels(j, s);
        putIntake(j, s);
        putPedalAndSteering(j, s);
        putChassis(j, s);
        putBrakeRatio(j, s, reference);
        put(j, "gear", s.gear);
        put(j, "gearMode", s.gearMode);
        put(j, "status", s.status);
        put(j, "complete", s.complete);
        put(j, "streamLive", s.streamLive);
        put(j, "temperatureAgeMs", s.temperatureAgeMs);
        return j;
    }

    private static void putThermal(JSONObject j, LiveModel.Snapshot s) {
        for (int i = 0; i < THERMAL.length; i++) {
            put(j, THERMAL[i] + "Raw", s.thermalRaw[i] < 0 ? JSONObject.NULL : s.thermalRaw[i]);
            put(j, THERMAL[i] + "AgeMs", s.thermalAgeMs[i] < 0 ? JSONObject.NULL : s.thermalAgeMs[i]);
        }
    }

    private static void putVoltage(JSONObject j, LiveModel.Snapshot s) {
        put(j, "voltage", s.voltage);
        put(j, "voltageRaw", s.voltageRaw);
        put(j, "voltageAgeMs", s.voltageAgeMs);
        put(j, "voltageState", s.voltageState);
        put(j, "voltageInvalid", s.voltageInvalid);
        put(j, "voltageError", s.voltageError);
    }

    private static void putWheels(JSONObject j, LiveModel.Snapshot s) {
        for (int i = 0; i < WHEELS.length; i++) {
            put(j, WHEELS[i], s.pressures[i]);
            put(j, WHEELS[i] + "Raw", s.pressureRaw[i]);
        }
        put(j, "pressureAgeMs", s.pressureAgeMs);
        put(j, "tireUnitRaw", s.tireUnit);
        put(j, "pressureStatusRaw", s.pressureStatus);
        put(j, "pressureOrder", "FL_FR_RL_RR_user_confirmed_20261031");
    }

    private static void putIntake(JSONObject j, LiveModel.Snapshot s) {
        put(j, "intake", JSONObject.NULL); // not available; kept for the UI contract
        put(j, "intakeRaw", s.intakeRaw);
        put(j, "intakeAgeMs", s.intakeAgeMs);
        put(j, "auxiliaryStatus", s.auxiliaryStatus);
    }

    private static void putPedalAndSteering(JSONObject j, LiveModel.Snapshot s) {
        put(j, "pedal", s.pedal);
        put(j, "steering", s.steering);
        put(j, "pedalRaw", s.pedalRaw);
        put(j, "steeringRaw", s.steeringRaw);
        put(j, "steeringSignedRaw", s.steeringSignedRaw);
        put(j, "steeringStatusRaw", s.steeringStatusRaw);
        put(j, "pedalAgeMs", s.pedalAgeMs);
        put(j, "steeringAgeMs", s.steeringAgeMs);
        put(j, "drivingStatus", s.drivingStatus);
    }

    private static void putChassis(JSONObject j, LiveModel.Snapshot s) {
        put(j, "longitudinalG", s.chassis.longitudinalG);
        put(j, "lateralG", s.chassis.lateralG);
        put(j, "brakePressureBar", s.chassis.brakeBar);
        put(j, "longitudinalMps2", s.chassis.longitudinalMps2);
        put(j, "lateralMps2", s.chassis.lateralMps2);
        put(j, "esp12LongRaw", s.chassis.longitudinalRaw);
        put(j, "esp12LatRaw", s.chassis.lateralRaw);
        put(j, "esp12PressureRaw", s.chassis.pressureRaw);
        put(j, "esp12LongFlags", s.chassis.longitudinalFlags);
        put(j, "esp12LatFlags", s.chassis.lateralFlags);
        put(j, "esp12PressureFlags", s.chassis.pressureFlags);
        put(j, "esp12AgeMs", s.chassis.ageMs);
        put(j, "esp12Status", s.chassis.status);
        put(j, "esp12ReferenceOnly", true);          // values are not calibrated
        put(j, "esp12CalibrationVerified", false);
    }

    /** Brake pressure as a percentage of the user's reference pressure. This is not pedal position. */
    private static void putBrakeRatio(JSONObject j, LiveModel.Snapshot s, Double reference) {
        put(j, "brakeReferenceBar", PressureRatio.validReference(reference) ? reference : null);
        put(j, "brakePressureRatioPercent", PressureRatio.percent(s.chassis.brakeBar, reference));
        put(j, "brakeRatioSource", "user_reference_pressure");
        put(j, "brakeRatioIsPedalPosition", false);
    }
}
