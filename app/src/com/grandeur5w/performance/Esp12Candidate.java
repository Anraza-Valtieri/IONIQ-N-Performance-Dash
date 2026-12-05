package com.grandeur5w.performance;

/** Own passive ESP12 decoder. Public reference units; physical calibration and flag polarity pending. */
public final class Esp12Candidate {

  public static final int FUNCTION = 0x30,
    LENGTH = 8;
  public static final double STANDARD_GRAVITY = 9.80665d;
  public final int longitudinalRaw, lateralRaw, pressureRaw;
  public final int longitudinalStatus, longitudinalDiag, lateralStatus, lateralDiag, pressureStatus, pressureDiag;
  public final int lastByteLow, lastByteHigh;
  public final double longitudinalMps2, lateralMps2, longitudinalG, lateralG, pressureBar;
  public final boolean longitudinalBoundary, lateralBoundary, pressureBoundary;
  public final boolean physicalCalibrationVerified = false,
    flagPolarityVerified = false;

  private Esp12Candidate(byte[] p) {
    lateralRaw = (p[0] & 255) | ((p[1] & 7) << 8);
    longitudinalRaw = ((p[1] & 255) >>> 5) | ((p[2] & 255) << 3);
    pressureRaw = ((p[4] & 63) << 6) | (((p[3] & 255) >>> 2) & 63);
    lateralStatus = (p[1] >>> 3) & 1;
    lateralDiag = (p[1] >>> 4) & 1;
    longitudinalStatus = p[3] & 1;
    longitudinalDiag = (p[3] >>> 1) & 1;
    pressureStatus = (p[4] >>> 6) & 1;
    pressureDiag = (p[4] >>> 7) & 1;
    lastByteLow = p[7] & 15;
    lastByteHigh = (p[7] >>> 4) & 15;
    // No fitted scale, offset subtraction, gravity removal, or sign reversal.
    longitudinalMps2 = (longitudinalRaw - 1023) * .01d;
    lateralMps2 = (lateralRaw - 1023) * .01d;
    longitudinalG = longitudinalMps2 / STANDARD_GRAVITY;
    lateralG = lateralMps2 / STANDARD_GRAVITY;
    pressureBar = pressureRaw * .1d;
    longitudinalBoundary = longitudinalRaw == 0 || longitudinalRaw == 2047;
    lateralBoundary = lateralRaw == 0 || lateralRaw == 2047;
    pressureBoundary = pressureRaw == 4095;
  }

  public int longitudinalFlags() {
    return longitudinalStatus | (longitudinalDiag << 1);
  }

  public int lateralFlags() {
    return lateralStatus | (lateralDiag << 1);
  }

  public int pressureFlags() {
    return pressureStatus | (pressureDiag << 1);
  }

  public static Esp12Candidate decode(int function, byte[] payload) {
    return function == FUNCTION && payload != null && payload.length == LENGTH
      ? new Esp12Candidate(payload)
      : null;
  }
}
