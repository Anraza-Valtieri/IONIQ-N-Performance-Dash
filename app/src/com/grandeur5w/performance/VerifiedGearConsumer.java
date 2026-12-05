package com.grandeur5w.performance;

/** Restrict routing to the actual V039 outer framing and the observed 5E/5F table. */
public final class VerifiedGearConsumer implements HscanFrameDecoder.Sink {

  private final LiveModel model;
  private long shadowAt = -1;
  public long matchingFrames, selectorRecords, currentRecords, thermalRecords, thermalBoundaryRecords, voltageRecords, intakeRecords, pressureRecords, pedalRecords, steeringRecords, esp12Records;

  public VerifiedGearConsumer(LiveModel value) {
    model = value;
  }

  public void onFrame(HscanFrameDecoder.Frame f) {
    if (
      f.sender != 0x0b ||
      f.receiver != 0x8e ||
      f.type != 1 ||
      f.function != 0x8bc7 ||
      f.canFdHypothesis ||
      !f.completeBatch
    ) return;
    model.stream(f.completedArrivalNs);
    matchingFrames++;
    for (HscanFrameDecoder.Record r : f.records) {
      // Most MICOM records do not feed this screen. Check their public
      // function before allocating a private payload copy for decoders.
      switch (r.micomFunction) {
        case 0x30:
        case 0x66:
        case 0x53:
        case 0x73:
        case 0x07:
        case 0x23:
        case 0x26:
        case 0x5e:
        case 0x5f:
          break;
        default:
          continue;
      }
      byte[] payload = r.payloadBytes();
      Esp12Candidate esp12 = Esp12Candidate.decode(r.micomFunction, payload);
      if (esp12 != null) {
        model.chassis(esp12, f.completedArrivalNs);
        esp12Records++;
      }
      PressureCandidate pressure = PressureCandidate.decode(
        r.micomFunction,
        payload
      );
      if (pressure != null) {
        model.pressure(pressure, f.completedArrivalNs);
        pressureRecords++;
      }
      SteeringCandidate steering = SteeringCandidate.decode(
        r.micomFunction,
        payload
      );
      if (steering != null) {
        model.steering(steering, f.completedArrivalNs);
        steeringRecords++;
      }
      PedalThrottleCandidate pedal = PedalThrottleCandidate.decode(
        r.micomFunction,
        payload
      );
      if (pedal != null) {
        model.pedal(pedal, f.completedArrivalNs);
        pedalRecords++;
      }
      if (r.length != 8) continue;
      if (
        ModeTrace.collecting() &&
        (shadowAt < 0 || f.completedArrivalNs - shadowAt >= 250000000L)
      ) {
        ThrottleShadow shadow = ThrottleShadow.decode(r.micomFunction, payload);
        if (shadow != null) {
          shadowAt = f.completedArrivalNs;
          ModeTrace.event(
            "throttle_shadow",
            ModeTrace.info(
              "arrival_ns",
              f.completedArrivalNs,
              "function",
              r.micomFunction,
              "payload_hex",
              ModeBytes.hex(payload),
              "raw5",
              shadow.raw,
              "pedal_raw6",
              shadow.pedalRaw,
              "candidate_percent",
              (double) shadow.candidate,
              "in_nominal_0_100",
              shadow.candidate >= 0 && shadow.candidate <= 100,
              "actual_throttle_verified",
              false,
              "invalid_flags_known",
              false
            )
          );
        }
      }
      IntakeVoltageCandidate auxiliary = IntakeVoltageCandidate.decode(
        r.micomFunction,
        payload
      );
      if (auxiliary != null) {
        model.auxiliary(auxiliary, f.completedArrivalNs);
        if (auxiliary.functionCode == 7) voltageRecords++;
        else intakeRecords++;
      }
      TemperatureCandidate temperature = TemperatureCandidate.decode(
        r.micomFunction,
        payload
      );
      if (temperature != null) {
        model.thermal(temperature, f.completedArrivalNs);
        thermalRecords++;
        if (temperature.boundaryValue) thermalBoundaryRecords++;
      }
      if (r.micomFunction == 0x5e) {
        model.selector(payload[1] & 15, f.completedArrivalNs);
        selectorRecords++;
      } else if (r.micomFunction == 0x5f) {
        model.current(payload[1] & 15, f.completedArrivalNs);
        currentRecords++;
      }
    }
  }
}
