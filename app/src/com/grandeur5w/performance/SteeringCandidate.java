package com.grandeur5w.performance;

/** Pure V039 DH19/PCAN SAS11 candidate; caller must gate exact profile and complete classic outer frame. */
public final class SteeringCandidate {

  public static final int FUNCTION = 0x53,
    LENGTH = 5;
  public final String field = "steering",
    unit = "deg",
    formula = "(float)(((short)LE16(payload[0..1])) * 0.1d)";
  public final String mappingStatus;
  public final int functionCode = FUNCTION,
    rawValue,
    signedRaw,
    speedRaw,
    statusRaw,
    trailingRaw;
  public final Double candidate;
  public final boolean boundaryValue,
    oemCacheWouldUpdate,
    physicalMappingVerified = false;

  private SteeringCandidate(byte[] p) {
    rawValue = ((p[1] & 255) << 8) | (p[0] & 255);
    signedRaw = (short) rawValue;
    candidate = Double.valueOf((float) (signedRaw * 0.1d));
    speedRaw = p[2] & 255;
    statusRaw = p[3] & 255;
    trailingRaw = p[4] & 255;
    // The selected OEM parser has no invalid-bit test. These signed endpoints are only probe policy boundaries.
    boundaryValue = rawValue == 0x7fff || rawValue == 0x8000;
    // OEM convert cache skips raw0; this probe reports direct arithmetic0 as a candidate, not a new OEM cache0.
    oemCacheWouldUpdate = rawValue != 0;
    mappingStatus =
      rawValue == 0
        ? "raw_zero_arithmetic_candidate_OEM_convert_cache_not_updated"
        : "OEM_parseSAS11_signed_tenth_degree_candidate";
  }

  public static SteeringCandidate decode(int function, byte[] payload) {
    return function == FUNCTION && payload != null && payload.length == LENGTH
      ? new SteeringCandidate(payload)
      : null;
  }
}
