package com.grandeur5w.performance;

/** EMS12 byte5 candidate only; never enters the product model or UI. */
final class ThrottleShadow {

  final int raw, pedalRaw;
  final float candidate;

  private ThrottleShadow(byte[] p) {
    raw = p[5] & 255;
    pedalRaw = p[6] & 255;
    candidate = (float) (raw * .4694836d - 15.0234742d);
  }

  static ThrottleShadow decode(int f, byte[] p) {
    return f == 0x73 && p != null && p.length == 8
      ? new ThrottleShadow(p)
      : null;
  }
}
