package com.grandeur5w.performance;

import org.json.JSONArray;
import org.json.JSONObject;

/** Compact UI-only protocol. Full raw/diagnostic JSON remains in LiveClient. */
final class UiPayload {

  /** Immutable mode observation; encoding need not hold LiveClient's mode lock. */
  static final class ModeState {

    final String mode;
    final boolean live, initial;
    final long leaseMs, eventMs;

    ModeState(
      String mode,
      boolean live,
      long leaseMs,
      boolean initial,
      long eventMs
    ) {
      this.mode = mode;
      this.live = live;
      this.leaseMs = leaseMs;
      this.initial = initial;
      this.eventMs = eventMs;
    }
  }

  /** Main-thread owned reusable buffer. Same v13 schema, without a temporary JSON tree. */
  static final class Encoder {

    private final StringBuilder out = new StringBuilder(768);
    private boolean first;
    private final String[] quotedInput = new String[3],
      quotedJson = new String[3];

    private void separator() {
      if (first) first = false;
      else out.append(',');
    }

    private void value(Double value) {
      separator();
      if (value == null) out.append("null");
      else try {
        out.append(JSONObject.numberToString(value));
      } catch (org.json.JSONException error) {
        throw new IllegalArgumentException("Non-finite UI value", error);
      }
    }

    private void value(int value) {
      separator();
      out.append(value);
    }

    private void value(long value) {
      separator();
      out.append(value);
    }

    private void value(boolean value) {
      separator();
      out.append(value);
    }

    private void text(String value, int slot) {
      separator();
      if (value == null) {
        out.append("null");
        return;
      }
      if (!value.equals(quotedInput[slot])) {
        quotedJson[slot] = JSONObject.quote(value);
        quotedInput[slot] = value;
      }
      out.append(quotedJson[slot]);
    }

    String encode(
      LiveModel.Snapshot s,
      Double reference,
      ModeState mode,
      int epoch,
      long wall
    ) {
      out.setLength(0);
      out
        .append("{\"v\":13,\"e\":")
        .append(epoch)
        .append(",\"t\":")
        .append(wall)
        .append(",\"d\":[");
      first = true;
      value(s.speed);
      value(s.rpm);
      value(s.outside);
      value(s.transmission);
      value(s.coolant);
      value(s.engineOil);
      value(s.voltage);
      text(s.gear, 0);
      text(s.gearMode, 1);
      for (int i = 0; i < 4; i++) value(s.pressures[i]);
      value(s.tireUnit);
      value(s.pedal);
      value(s.pedalRaw);
      value(s.steering);
      value(s.steeringRaw);
      value(s.steeringAgeMs);
      value(s.chassis.longitudinalG);
      value(s.chassis.lateralG);
      value(s.chassis.brakeBar);
      value(s.chassis.longitudinalMps2);
      value(s.chassis.lateralMps2);
      value(s.chassis.longitudinalRaw);
      value(s.chassis.lateralRaw);
      value(s.chassis.pressureRaw);
      value(s.chassis.longitudinalFlags);
      value(s.chassis.lateralFlags);
      value(s.chassis.pressureFlags);
      value(s.chassis.ageMs);
      value(true);
      value(false);
      value(PressureRatio.validReference(reference) ? reference : null);
      value(PressureRatio.percent(s.chassis.brakeBar, reference));
      separator();
      out.append("\"user_reference_pressure\"");
      value(false);
      value(s.streamLive);
      text(mode == null ? null : mode.mode, 2);
      value(mode != null && mode.live);
      out.append("],\"l\":[");
      first = true;
      for (long remaining : s.remainingMs) value(remaining);
      value(mode != null && mode.live ? mode.leaseMs : 0);
      out.append(']');
      if (mode != null) out
        .append(",\"b\":")
        .append(mode.initial)
        .append(",\"m\":")
        .append(mode.eventMs);
      return out.append('}').toString();
    }
  }

  static final String[] FIELDS = {
    "speed",
    "rpm",
    "outside",
    "transmission",
    "coolant",
    "engineOil",
    "voltage",
    "gear",
    "gearMode",
    "pressureFL",
    "pressureFR",
    "pressureRL",
    "pressureRR",
    "tireUnitRaw",
    "pedal",
    "pedalRaw",
    "steering",
    "steeringRaw",
    "steeringAgeMs",
    "longitudinalG",
    "lateralG",
    "brakePressureBar",
    "longitudinalMps2",
    "lateralMps2",
    "esp12LongRaw",
    "esp12LatRaw",
    "esp12PressureRaw",
    "esp12LongFlags",
    "esp12LatFlags",
    "esp12PressureFlags",
    "esp12AgeMs",
    "esp12ReferenceOnly",
    "esp12CalibrationVerified",
    "brakeReferenceBar",
    "brakePressureRatioPercent",
    "brakeRatioSource",
    "brakeRatioIsPedalPosition",
    "streamLive",
    "driveMode",
    "driveModeLive",
  };

  static JSONObject pack(
    LiveModel.Snapshot s,
    Double reference,
    String mode,
    boolean modeLive,
    long modeLeaseMs,
    int epoch,
    long wall
  ) {
    JSONArray data = new JSONArray();
    Object[] values = {
      s.speed,
      s.rpm,
      s.outside,
      s.transmission,
      s.coolant,
      s.engineOil,
      s.voltage,
      s.gear,
      s.gearMode,
      s.pressures[0],
      s.pressures[1],
      s.pressures[2],
      s.pressures[3],
      s.tireUnit,
      s.pedal,
      s.pedalRaw,
      s.steering,
      s.steeringRaw,
      s.steeringAgeMs,
      s.chassis.longitudinalG,
      s.chassis.lateralG,
      s.chassis.brakeBar,
      s.chassis.longitudinalMps2,
      s.chassis.lateralMps2,
      s.chassis.longitudinalRaw,
      s.chassis.lateralRaw,
      s.chassis.pressureRaw,
      s.chassis.longitudinalFlags,
      s.chassis.lateralFlags,
      s.chassis.pressureFlags,
      s.chassis.ageMs,
      true,
      false,
      PressureRatio.validReference(reference) ? reference : null,
      PressureRatio.percent(s.chassis.brakeBar, reference),
      "user_reference_pressure",
      false,
      s.streamLive,
      mode,
      modeLive,
    };
    for (Object value : values)
      data.put(value == null ? JSONObject.NULL : value);
    JSONArray leases = new JSONArray();
    for (long value : s.remainingMs) leases.put(value);
    leases.put(modeLive ? modeLeaseMs : 0);
    JSONObject packet = new JSONObject();
    try {
      packet.put("v", 13);
      packet.put("e", epoch);
      packet.put("t", wall);
      packet.put("d", data);
      packet.put("l", leases);
    } catch (Exception ignored) {}
    return packet;
  }
}
