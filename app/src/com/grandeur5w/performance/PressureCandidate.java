package com.grandeur5w.performance;

/** Observed V039 six-byte TPMS tail. FL/RR nominal order remains provisional. */
public final class PressureCandidate {

  public final int[] slots;
  public final int header0, header1;

  private PressureCandidate(byte[] p) {
    header0 = p[0] & 255;
    header1 = p[1] & 255;
    slots = new int[4];
    for (int i = 0; i < 4; i++) slots[i] = p[i + 2] & 255;
  }

  public static PressureCandidate decode(int function, byte[] payload) {
    return function == 0x66 && payload != null && payload.length == 6
      ? new PressureCandidate(payload)
      : null;
  }
}
