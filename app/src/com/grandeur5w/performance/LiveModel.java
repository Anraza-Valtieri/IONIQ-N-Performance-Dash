package com.grandeur5w.performance;

/**
 * Holds the latest vehicle values, when each one arrived, and whether it is still fresh.
 * Contains no Android, OEM or I/O code.
 */
public final class LiveModel {

    /** A value older than this is treated as missing. */
    public static final long DYNAMIC_TTL_NS = 1_500_000_000L;

    private static final long NS_PER_MS = 1_000_000L;
    private static final int UNKNOWN = -1;

    // Plausibility limits for incoming values
    private static final double SPEED_MAX = 300;
    private static final double RPM_MAX = 8000;
    private static final double TEMP_MIN_EXCLUSIVE_C = -40;
    private static final double TEMP_MAX_C = 60;

    // Selector and tire-unit codes
    private static final int SELECTOR_PARK = 0;
    private static final int SELECTOR_REVERSE = 7;
    private static final int SELECTOR_NEUTRAL = 6;
    private static final int SELECTOR_DRIVE = 5;
    private static final int SELECTOR_MANUAL = 12;
    private static final int UNIT_PSI = 0;          // only this tire unit has a psi reference
    private static final int PRESSURE_STATUS_OK = 1;

    // Status text shown to the user (Korean)
    private static final String PHASE_INITIAL = "V039 연결 확인 중";   // checking V039 connection
    private static final String PHASE_ENDED = "연결 종료";             // connection ended
    private static final String GEAR_CHECKING = "기어 확인 중";        // checking gear
    private static final String MODE_PARK = "주차";                    // park
    private static final String MODE_REVERSE = "후진";                 // reverse
    private static final String MODE_NEUTRAL = "중립";                 // neutral
    private static final String MODE_AUTO = "자동";                    // automatic
    private static final String MODE_MANUAL = "수동";                  // manual
    private static final String STATUS_LIVE = "실차 수신 중";          // receiving vehicle data
    private static final String STATUS_CHECK_TEMP = "온도 수신 확인 중";     // checking temperature data
    private static final String STATUS_CHECK_GEAR = "기어 수신 확인 중";     // checking gear data
    private static final String STATUS_CHECK_OUTSIDE = "외기온 수신 확인 중"; // checking outside temperature
    private static final String AUX_LIVE = "전압·공기압 수신 중";        // receiving voltage and pressure
    private static final String AUX_CHECK_UNIT = "공기압 단위 확인 필요"; // check pressure unit
    private static final String AUX_WAITING = "전압·공기압 수신 대기";   // waiting for voltage and pressure
    private static final String DRIVING_LIVE = "페달·조향각 수신 중";    // receiving pedal and steering
    private static final String DRIVING_WAITING = "페달·조향각 수신 대기"; // waiting for pedal and steering
    private static final String CHASSIS_WAITING = "ESP12 수신 대기";     // waiting for ESP12
    private static final String CHASSIS_LIVE = "ESP12 참고 수신 중";     // receiving ESP12 (reference only)
    private static final String CHASSIS_CHECK = "ESP12 상태 확인 필요";   // check ESP12 status

    // ------------------------------------------------------------ chassis

    /** ESP12 chassis values. A value is shown only when its flags are exactly 0 and it is not at a boundary. */
    public static final class ChassisSnapshot {
        public final Double longitudinalG;
        public final Double lateralG;
        public final Double brakeBar;
        public final Double longitudinalMps2;
        public final Double lateralMps2;
        public final int longitudinalRaw;
        public final int lateralRaw;
        public final int pressureRaw;
        public final int longitudinalFlags;
        public final int lateralFlags;
        public final int pressureFlags;
        public final long ageMs;
        public final String status;

        ChassisSnapshot(Esp12Candidate c, long ageMs, boolean live) {
            this.ageMs = ageMs;
            longitudinalRaw = c == null ? UNKNOWN : c.longitudinalRaw;
            lateralRaw = c == null ? UNKNOWN : c.lateralRaw;
            pressureRaw = c == null ? UNKNOWN : c.pressureRaw;
            longitudinalFlags = c == null ? UNKNOWN : c.longitudinalFlags();
            lateralFlags = c == null ? UNKNOWN : c.lateralFlags();
            pressureFlags = c == null ? UNKNOWN : c.pressureFlags();

            // Only the observed flag value 0 is shown. This is not an OEM "normal" check.
            boolean lon = live && c != null && !c.longitudinalBoundary && longitudinalFlags == 0;
            boolean lat = live && c != null && !c.lateralBoundary && lateralFlags == 0;
            boolean pressure = live && c != null && !c.pressureBoundary && pressureFlags == 0;

            longitudinalG = lon ? c.longitudinalG : null;
            lateralG = lat ? c.lateralG : null;
            brakeBar = pressure ? c.pressureBar : null;
            longitudinalMps2 = lon ? c.longitudinalMps2 : null;
            lateralMps2 = lat ? c.lateralMps2 : null;

            if (!live) status = CHASSIS_WAITING;
            else if (lon && lat && pressure) status = CHASSIS_LIVE;
            else status = CHASSIS_CHECK;
        }
    }

    // ------------------------------------------------------------ state

    private Double speed;
    private Double rpm;
    private Double outside;
    private Double voltage;
    private Double pedal;
    private Double steering;
    private Esp12Candidate chassis;
    private long chassisAt = -1;

    private long speedAt = -1;
    private long rpmAt = -1;
    private long temperatureAt = -1;
    private long readyAt = -1;
    private long selectorAt = -1;
    private long currentAt = -1;
    private long streamAt = -1;
    private long manualSince = -1;

    private int pedalRaw = UNKNOWN;
    private int steeringRaw = UNKNOWN;
    private int steeringSignedRaw = 0;
    private int steeringStatusRaw = UNKNOWN;
    private long pedalAt = -1;
    private long steeringAt = -1;

    private int voltageRaw = UNKNOWN;
    private int voltageState = UNKNOWN;
    private int voltageInvalid = UNKNOWN;
    private int voltageError = UNKNOWN;
    private int intakeRaw = UNKNOWN;
    private int tireUnit = UNKNOWN;
    private int pressureStatus = UNKNOWN;
    private long voltageAt = -1;
    private long intakeAt = -1;
    private long pressureAt = -1;
    private long tireUnitAt = -1;
    private final int[] pressureRaw = {UNKNOWN, UNKNOWN, UNKNOWN, UNKNOWN};

    private final Double[] thermal = new Double[3];
    private final int[] thermalRaw = {UNKNOWN, UNKNOWN, UNKNOWN};
    private final long[] thermalAt = {-1, -1, -1};

    private int selector = UNKNOWN;
    private int current = UNKNOWN;

    private boolean stream;
    private boolean temperatureTrusted;
    private boolean stopped;
    private String phase = PHASE_INITIAL;

    // ------------------------------------------------------------ snapshot

    /** The state read by the UI at one moment. Field names are part of the UI contract. */
    public static final class Snapshot {
        public final Double speed;
        public final Double rpm;
        public final Double outside;
        public final Double transmission;
        public final Double coolant;
        public final Double engineOil;
        public final int[] thermalRaw;
        public final long[] thermalAgeMs;
        public final String gear;
        public final String gearMode;
        public final String status;
        public final boolean complete;
        public final boolean streamLive;
        public final long temperatureAgeMs;

        public final Double voltage;
        public final Double[] pressures;
        public final int voltageRaw;
        public final int voltageState;
        public final int voltageInvalid;
        public final int voltageError;
        public final int intakeRaw;
        public final int tireUnit;
        public final int pressureStatus;
        public final int[] pressureRaw;
        public final long voltageAgeMs;
        public final long pressureAgeMs;
        public final long intakeAgeMs;
        public final String auxiliaryStatus;

        public final Double pedal;
        public final Double steering;
        public final int pedalRaw;
        public final int steeringRaw;
        public final int steeringSignedRaw;
        public final int steeringStatusRaw;
        public final long pedalAgeMs;
        public final long steeringAgeMs;
        public final String drivingStatus;

        public final ChassisSnapshot chassis;
        public final long capturedNs;
        public final long[] remainingMs;

        Snapshot(Double speed, Double rpm, Double outside, String gear, String gearMode, String status,
                 boolean complete, boolean streamLive, long temperatureAgeMs,
                 Double[] thermalValues, int[] thermalRaw, long[] thermalAges,
                 Double voltage, Double[] pressures, int[] pressureRaw,
                 int voltageRaw, int voltageState, int voltageInvalid, int voltageError,
                 int intakeRaw, int tireUnit, int pressureStatus,
                 long voltageAgeMs, long pressureAgeMs, long intakeAgeMs, String auxiliaryStatus,
                 Double pedal, Double steering, int pedalRaw, int steeringRaw,
                 int steeringSignedRaw, int steeringStatusRaw, long pedalAgeMs, long steeringAgeMs,
                 String drivingStatus, ChassisSnapshot chassis, long capturedNs, long[] remainingMs) {
            this.speed = speed;
            this.rpm = rpm;
            this.outside = outside;
            this.gear = gear;
            this.gearMode = gearMode;
            this.status = status;
            this.complete = complete;
            this.streamLive = streamLive;
            this.temperatureAgeMs = temperatureAgeMs;
            this.transmission = thermalValues[0];
            this.coolant = thermalValues[1];
            this.engineOil = thermalValues[2];
            this.thermalRaw = thermalRaw.clone();
            this.thermalAgeMs = thermalAges.clone();
            this.voltage = voltage;
            this.pressures = pressures.clone();
            this.pressureRaw = pressureRaw.clone();
            this.voltageRaw = voltageRaw;
            this.voltageState = voltageState;
            this.voltageInvalid = voltageInvalid;
            this.voltageError = voltageError;
            this.intakeRaw = intakeRaw;
            this.tireUnit = tireUnit;
            this.pressureStatus = pressureStatus;
            this.voltageAgeMs = voltageAgeMs;
            this.pressureAgeMs = pressureAgeMs;
            this.intakeAgeMs = intakeAgeMs;
            this.auxiliaryStatus = auxiliaryStatus;
            this.pedal = pedal;
            this.steering = steering;
            this.pedalRaw = pedalRaw;
            this.steeringRaw = steeringRaw;
            this.steeringSignedRaw = steeringSignedRaw;
            this.steeringStatusRaw = steeringStatusRaw;
            this.pedalAgeMs = pedalAgeMs;
            this.steeringAgeMs = steeringAgeMs;
            this.drivingStatus = drivingStatus;
            this.chassis = chassis;
            this.capturedNs = capturedNs;
            this.remainingMs = remainingMs.clone();
        }
    }

    // ------------------------------------------------------------ helpers

    private static boolean finite(double x) {
        return !Double.isNaN(x) && !Double.isInfinite(x);
    }

    /** True if the value arrived no earlier than now, and within the TTL. */
    private static boolean fresh(long at, long now) {
        return at >= 0 && now >= at && now - at < DYNAMIC_TTL_NS;
    }

    /** Time left before the value goes stale, in whole milliseconds. Zero if not fresh. */
    private static long remaining(long at, long now) {
        return fresh(at, now) ? (DYNAMIC_TTL_NS - (now - at)) / NS_PER_MS : 0;
    }

    /** Age in whole milliseconds, or -1 if the value has never arrived. */
    private static long age(long at, long now) {
        return at >= 0 && now >= at ? (now - at) / NS_PER_MS : -1;
    }

    /** Returns the value if it is finite and within [0, max]; otherwise null. */
    private static Double bounded(Double value, double max) {
        return value != null && finite(value) && value >= 0 && value <= max ? value : null;
    }

    private static boolean isValidOutsideTemperature(float c, int state) {
        return finite(c) && c > TEMP_MIN_EXCLUSIVE_C && c <= TEMP_MAX_C
                && state != 0 && state != 1 && state != 254 && state != 255;
    }

    private static int thermalIndex(int functionCode) {
        if (functionCode == TemperatureCandidate.TRANSMISSION_FUNCTION) return 0;
        if (functionCode == TemperatureCandidate.COOLANT_FUNCTION) return 1;
        return 2; // engine oil
    }

    /** Clears the pressure readings and their timestamp. */
    private void clearPressure() {
        pressureAt = -1;
        for (int i = 0; i < 4; i++) pressureRaw[i] = UNKNOWN;
    }

    /** Result of reading the gear selector. */
    private static final class Gear {
        final String label;       // e.g. "P", "D", "D3", "5"; null if not known
        final String mode;        // Korean mode name
        final boolean fromCurrent; // label came from the current-gear reading

        Gear(String label, String mode, boolean fromCurrent) {
            this.label = label;
            this.mode = mode;
            this.fromCurrent = fromCurrent;
        }
    }

    private Gear gearAt(boolean wire, long now) {
        if (!wire || !fresh(selectorAt, now)) return new Gear(null, GEAR_CHECKING, false);

        boolean currentFresh = current >= 1 && current <= 6 && fresh(currentAt, now);
        switch (selector) {
            case SELECTOR_PARK:
                return new Gear("P", MODE_PARK, false);
            case SELECTOR_REVERSE:
                return new Gear("R", MODE_REVERSE, false);
            case SELECTOR_NEUTRAL:
                return new Gear("N", MODE_NEUTRAL, false);
            case SELECTOR_DRIVE:
                return currentFresh
                        ? new Gear("D" + current, MODE_AUTO, true)
                        : new Gear("D", MODE_AUTO, false);
            case SELECTOR_MANUAL: {
                boolean usable = currentFresh && currentAt >= manualSince;
                return usable
                        ? new Gear(Integer.toString(current), MODE_MANUAL, true)
                        : new Gear(null, MODE_MANUAL, false);
            }
            default:
                return new Gear(null, GEAR_CHECKING, false);
        }
    }

    private static String statusText(boolean stopped, boolean complete, boolean basic,
                                     Double speed, Double rpm, Double outside, String gear, String phase) {
        if (stopped) return PHASE_ENDED;
        if (complete) return STATUS_LIVE;
        if (basic) return STATUS_CHECK_TEMP;
        if (speed != null || rpm != null) {
            if (gear == null) return STATUS_CHECK_GEAR;
            if (outside == null) return STATUS_CHECK_OUTSIDE;
            return STATUS_LIVE;
        }
        return phase;
    }

    // ------------------------------------------------------------ setters

    public synchronized void phase(String text) {
        phase = text;
    }

    public synchronized void speed(Double value, long at) {
        speed = bounded(value, SPEED_MAX);
        speedAt = at;
    }

    public synchronized void rpm(Double value, long at) {
        rpm = bounded(value, RPM_MAX);
        rpmAt = at;
    }

    public synchronized void stream(long at) {
        if (stopped) return;
        stream = true;
        streamAt = at;
    }

    /** Clears everything that depends on the CAN stream. Speed, rpm and outside temperature are kept. */
    public synchronized void streamClosed() {
        chassis = null;
        chassisAt = -1;
        for (int i = 0; i < 3; i++) {
            thermal[i] = null;
            thermalRaw[i] = UNKNOWN;
            thermalAt[i] = -1;
        }
        pedal = null;
        steering = null;
        pedalRaw = UNKNOWN;
        steeringRaw = UNKNOWN;
        steeringStatusRaw = UNKNOWN;
        steeringSignedRaw = 0;
        pedalAt = -1;
        steeringAt = -1;

        voltage = null;
        voltageRaw = UNKNOWN;
        voltageState = UNKNOWN;
        voltageInvalid = UNKNOWN;
        voltageError = UNKNOWN;
        intakeRaw = UNKNOWN;
        voltageAt = -1;
        intakeAt = -1;
        clearPressure();
        pressureStatus = UNKNOWN;

        stream = false;
        selector = UNKNOWN;
        current = UNKNOWN;
        selectorAt = -1;
        currentAt = -1;
        manualSince = -1;
    }

    public synchronized void selector(int value, long at) {
        if (stopped) return;
        if (value == SELECTOR_MANUAL && selector != SELECTOR_MANUAL) manualSince = at;
        if (value != SELECTOR_MANUAL) manualSince = -1;
        selector = value;
        selectorAt = at;
    }

    public synchronized void current(int value, long at) {
        if (stopped) return;
        current = value;
        currentAt = at;
    }

    public synchronized void temperatureReady(boolean trusted, long at) {
        temperatureTrusted = trusted;
        readyAt = at;
    }

    public synchronized void temperature(float c, int state, long at) {
        outside = isValidOutsideTemperature(c, state) ? Double.valueOf(c) : null;
        temperatureAt = at;
    }

    public synchronized void thermal(TemperatureCandidate c, long at) {
        if (stopped || c == null) return;
        int i = thermalIndex(c.functionCode);
        thermalRaw[i] = c.rawValue;
        thermalAt[i] = at;
        // The meaning of the raw 0/255 boundary is unverified. Keep the raw value for diagnostics, hide the number.
        thermal[i] = c.boundaryValue ? null : Double.valueOf(c.convertedC);
    }

    /** Handles the intake-air and voltage record. The voltage is hidden if any invalid or error bit is set. */
    public synchronized void auxiliary(IntakeVoltageCandidate c, long at) {
        if (stopped || c == null) return;
        if (c.functionCode == IntakeVoltageCandidate.INTAKE_FUNCTION) {
            intakeRaw = c.rawValue;
            intakeAt = at;
            return;
        }
        voltageAt = at;
        voltageRaw = c.rawValue;
        voltageState = c.stateBit;
        voltageInvalid = c.invalidBit;
        voltageError = c.errorBit;
        // State 1 was observed with valid readings. Unknown boundary values are hidden.
        voltage = !c.boundaryValue && c.invalidBit == 0 && c.errorBit == 0 ? c.candidate : null;
    }

    public synchronized void pressure(PressureCandidate c, long at) {
        if (stopped || c == null) return;
        System.arraycopy(c.slots, 0, pressureRaw, 0, 4);
        pressureStatus = c.header1;
        pressureAt = at;
    }

    public synchronized void chassis(Esp12Candidate c, long at) {
        if (stopped || c == null) return;
        chassis = c;
        chassisAt = at;
    }

    /** Records the tire unit. Changing it, or leaving the psi unit, invalidates the pressure readings. */
    public synchronized void tireUnit(int raw, long at) {
        if (stopped) return;
        if (raw != UNIT_PSI || tireUnit != UNIT_PSI) clearPressure();
        tireUnit = raw;
        tireUnitAt = at;
    }

    public synchronized void pedal(PedalThrottleCandidate c, long at) {
        if (stopped || c == null) return;
        pedalRaw = c.rawValue;
        pedalAt = at;
        pedal = c.boundaryValue ? null : c.candidate;
    }

    public synchronized void steering(SteeringCandidate c, long at) {
        if (stopped || c == null) return;
        steeringRaw = c.rawValue;
        steeringSignedRaw = c.signedRaw;
        steeringStatusRaw = c.statusRaw;
        steeringAt = at;
        steering = c.boundaryValue ? null : c.candidate;
    }

    public synchronized void stop() {
        stopped = true;
        speed = null;
        rpm = null;
        outside = null;
        streamClosed();
        phase = PHASE_ENDED;
    }

    // ------------------------------------------------------------ snapshot

    /** Builds the UI snapshot. Values that are stale or invalid come back as null. */
    public synchronized Snapshot snapshot(long now) {
        Double s = !stopped && fresh(speedAt, now) ? speed : null;
        Double r = !stopped && fresh(rpmAt, now) ? rpm : null;
        // The DATC callback reports changes, so a readiness refresh does not count as a new temperature arrival.
        Double t = !stopped && temperatureTrusted && fresh(readyAt, now)
                && temperatureAt >= 0 && now >= temperatureAt ? outside : null;

        boolean wire = !stopped && stream && fresh(streamAt, now);
        Gear gear = gearAt(wire, now);
        String g = gear.label;

        Double[] thermalValues = new Double[3];
        long[] thermalAges = new long[3];
        for (int i = 0; i < 3; i++) {
            thermalValues[i] = wire && fresh(thermalAt[i], now) ? thermal[i] : null;
            thermalAges[i] = age(thermalAt[i], now);
        }

        boolean basic = s != null && r != null && t != null && g != null;
        boolean complete = basic && thermalValues[0] != null && thermalValues[1] != null && thermalValues[2] != null;
        String status = statusText(stopped, complete, basic, s, r, t, g, phase);

        Double volts = wire && fresh(voltageAt, now) ? voltage : null;

        boolean unitGood = !stopped && tireUnit == UNIT_PSI && fresh(tireUnitAt, now);
        Double[] psi = new Double[4];
        boolean allPressure = true;
        for (int i = 0; i < 4; i++) {
            boolean valid = pressureRaw[i] > 0 && pressureRaw[i] < 255;
            psi[i] = wire && unitGood && pressureStatus == PRESSURE_STATUS_OK && fresh(pressureAt, now) && valid
                    ? Double.valueOf(pressureRaw[i]) : null;
            allPressure &= psi[i] != null;
        }
        String aux = auxiliaryText(stopped, volts != null && allPressure, unitGood);

        Double ped = wire && fresh(pedalAt, now) ? pedal : null;
        Double steer = wire && fresh(steeringAt, now) ? steering : null;
        String driving = stopped ? PHASE_ENDED
                : ped != null && steer != null ? DRIVING_LIVE : DRIVING_WAITING;

        // Leases: how long each value stays fresh. Each is capped by the stream lease so a
        // dead stream cannot keep a value alive. Used by the UI to decide when to refresh.
        long wireLease = wire ? remaining(streamAt, now) : 0;
        long selectorLease = wire ? Math.min(wireLease, remaining(selectorAt, now)) : 0;
        long gearLease;
        if (g == null) gearLease = 0;
        else if (gear.fromCurrent) gearLease = Math.min(selectorLease, remaining(currentAt, now));
        else gearLease = selectorLease;

        long[] leases = {
                s == null ? 0 : remaining(speedAt, now),
                r == null ? 0 : remaining(rpmAt, now),
                t == null ? 0 : remaining(readyAt, now),
                gearLease,
                selectorLease,
                wireLease,
                leaseIf(thermalValues[0] != null, thermalAt[0], wireLease, now),
                leaseIf(thermalValues[1] != null, thermalAt[1], wireLease, now),
                leaseIf(thermalValues[2] != null, thermalAt[2], wireLease, now),
                leaseIf(volts != null, voltageAt, wireLease, now),
                unitGood ? Math.min(wireLease, Math.min(remaining(pressureAt, now), remaining(tireUnitAt, now))) : 0,
                leaseIf(ped != null, pedalAt, wireLease, now),
                leaseIf(steer != null, steeringAt, wireLease, now),
                Math.min(wireLease, remaining(chassisAt, now))
        };

        ChassisSnapshot chassisSnapshot = new ChassisSnapshot(chassis, age(chassisAt, now),
                wire && fresh(chassisAt, now));

        return new Snapshot(
                s, r, t, g, gear.mode, status,
                complete, wire, age(temperatureAt, now),
                thermalValues, thermalRaw, thermalAges,
                volts, psi, pressureRaw,
                voltageRaw, voltageState, voltageInvalid, voltageError,
                intakeRaw, tireUnit, pressureStatus,
                age(voltageAt, now), age(pressureAt, now), age(intakeAt, now), aux,
                ped, steer, pedalRaw, steeringRaw, steeringSignedRaw, steeringStatusRaw,
                age(pedalAt, now), age(steeringAt, now),
                driving,
                chassisSnapshot,
                now,
                leases);
    }

    /** Remaining lease for a value, capped by the stream lease, or 0 if the value is absent. */
    private static long leaseIf(boolean present, long at, long cap, long now) {
        return present ? Math.min(cap, remaining(at, now)) : 0;
    }

    private static String auxiliaryText(boolean stopped, boolean voltageAndPressureLive, boolean unitGood) {
        if (stopped) return PHASE_ENDED;
        if (voltageAndPressureLive) return AUX_LIVE;
        if (!unitGood) return AUX_CHECK_UNIT;
        return AUX_WAITING;
    }
}
