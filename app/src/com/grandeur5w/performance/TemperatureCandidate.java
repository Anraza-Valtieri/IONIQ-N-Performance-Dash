package com.grandeur5w.performance;

/** Pure conditional V039 PCAN/DH19 temperature mapping. Never a confirmed physical reading.
 * Caller must enforce captured profile/feature gates and validated classic ALL_C outer
 * 0B/8E/01/8BC7. Record payload excludes its function/length; no prefix byte is invented.
 */
public final class TemperatureCandidate {

  public static final int TRANSMISSION_FUNCTION = 0x5e;
  public static final int COOLANT_FUNCTION = 0x73;
  public static final int ENGINE_OIL_FUNCTION = 0x26;
  public final int functionCode, rawValue, rawSigned, payloadOffset;
  public final String field, formula;
  public final double convertedC;
  public final boolean boundaryValue,
    physicalMappingVerified = false;
  public final String validity = "unverified";

  /** All 0..255 arithmetic is retained for analysis. This does not assert a valid sensor value. */
  private TemperatureCandidate(
    int function,
    int raw,
    int offset,
    String name,
    double scale,
    double bias,
    String expression
  ) {
    functionCode = function;
    rawValue = raw;
    rawSigned = (byte) raw;
    payloadOffset = offset;
    field = name;
    convertedC = raw * scale + bias;
    formula = expression;
    boundaryValue = raw == 0 || raw == 255;
  }

  public static TemperatureCandidate decode(int function, byte[] payload) {
    if (payload == null || payload.length != 8) return null;
    if (function == TRANSMISSION_FUNCTION) return new TemperatureCandidate(
      function,
      payload[4] & 255,
      4,
      "transmission_temperature",
      1.0,
      -40.0,
      "raw_unsigned - 40"
    );
    if (function == COOLANT_FUNCTION) return new TemperatureCandidate(
      function,
      payload[1] & 255,
      1,
      "coolant_temperature",
      0.75,
      -48.0,
      "raw_unsigned * 0.75 - 48"
    );
    if (function == ENGINE_OIL_FUNCTION) return new TemperatureCandidate(
      function,
      payload[4] & 255,
      4,
      "engine_oil_temperature",
      0.75,
      -40.0,
      "raw_unsigned * 0.75 - 40"
    );
    return null;
  }
}
