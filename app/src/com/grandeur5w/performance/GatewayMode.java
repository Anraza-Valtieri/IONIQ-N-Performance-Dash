package com.grandeur5w.performance;

/** Validated on this V039 LPI vehicle. MICOM function numbers are not CAN IDs. */
final class GatewayMode {

  final int bits, raw;

  private GatewayMode(int value) {
    bits = value;
    raw = value == 0 ? 0 : value == 1 ? 1 : value == 3 ? 2 : -1;
  }

  boolean valid() {
    return raw >= 0;
  }

  static GatewayMode decode(int function, byte[] payload) {
    return function == 0x7b && payload != null && payload.length == 6
      ? new GatewayMode(payload[0] & 3)
      : null;
  }

  static boolean frame(HscanFrameDecoder.Frame f) {
    return (
      f.sender == 0x0b &&
      f.receiver == 0x8e &&
      f.type == 1 &&
      f.function == 0x8bc7 &&
      !f.canFdHypothesis &&
      f.completeBatch
    );
  }
}
