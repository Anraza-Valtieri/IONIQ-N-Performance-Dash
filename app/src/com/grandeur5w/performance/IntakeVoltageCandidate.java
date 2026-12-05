package com.grandeur5w.performance;

/** Pure V039 PCAN/DH19 candidate extraction; caller gates exact profile/outer/classic record. */
public final class IntakeVoltageCandidate {

  public static final int VOLTAGE_FUNCTION = 0x07,
    INTAKE_FUNCTION = 0x23;
  public final String field, unit, formula, mappingStatus;
  public final int functionCode, rawValue, rawOffset, stateBit, invalidBit, errorBit, socRaw;
  public final Double candidate;
  public final boolean boundaryValue,
    physicalMappingVerified = false;
  public final String validity = "unknown";

  private IntakeVoltageCandidate(int fn, byte[] payload) {
    functionCode = fn;
    if (fn == VOLTAGE_FUNCTION) {
      field = "voltage";
      rawOffset = 3;
      rawValue = ((payload[4] & 0x3f) << 8) | (payload[3] & 255);
      candidate = Double.valueOf((float) (rawValue * 0.001d) + 6.0f);
      unit = "V";
      formula = "((float)(raw14 * 0.001)) + 6.0f";
      mappingStatus = "OEM_parseBAT11_formula_candidate";
      stateBit = (payload[5] >>> 7) & 1;
      invalidBit = (payload[6] >>> 7) & 1;
      errorBit = (payload[7] >>> 7) & 1;
      socRaw = payload[2] & 255;
      // Selection has no explicit raw sentinel rejection; boundaries remain hypotheses.
      boundaryValue = rawValue == 0 || rawValue == 0x3fff;
    } else {
      field = "intake";
      rawOffset = 2;
      rawValue = payload[2] & 255;
      candidate = null;
      unit = null;
      formula = null;
      mappingStatus =
        "EMS15_raw_only_byte2_reference_slot_not_V039_IAT_mapping";
      stateBit = invalidBit = errorBit = socRaw = -1;
      boundaryValue = rawValue == 0 || rawValue == 255;
    }
  }

  public static IntakeVoltageCandidate decode(int function, byte[] payload) {
    if (
      payload == null ||
      payload.length != 8 ||
      (function != VOLTAGE_FUNCTION && function != INTAKE_FUNCTION)
    ) return null;
    return new IntakeVoltageCandidate(function, payload);
  }
}
