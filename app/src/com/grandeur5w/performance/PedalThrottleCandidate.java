package com.grandeur5w.performance;

/** Own pure PCAN EMS12 extraction. Outer/profile/length gating belongs to the caller. */
public final class PedalThrottleCandidate {

  public static final int PEDAL_FUNCTION = 0x73;
  public final String field = "pedal",
    unit = "%",
    formula = "(float)(raw_unsigned8 * 0.3906d)",
    mappingStatus = "V039_PCAN_PV_AV_CAN_formula_candidate";
  public final int functionCode,
    rawValue,
    rawOffset = 6;
  public final Double candidate;
  public final boolean boundaryValue,
    physicalMappingVerified = false;
  public final String validity =
    "OEM_selected_parser_has_no_explicit_sentinel_or_flag_gate";

  private PedalThrottleCandidate(byte[] payload) {
    functionCode = PEDAL_FUNCTION;
    rawValue = payload[rawOffset] & 255;
    candidate = Double.valueOf((float) (rawValue * 0.3906d));
    // Zero is a legitimate released-pedal candidate. Upper boundary meaning is not established.
    boundaryValue = rawValue == 255;
  }

  public static PedalThrottleCandidate decode(int function, byte[] payload) {
    if (
      function != PEDAL_FUNCTION || payload == null || payload.length != 8
    ) return null;
    return new PedalThrottleCandidate(payload);
  }
}
