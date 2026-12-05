package com.grandeur5w.performance;

final class ModeBytes {

  static final int MAX_RAW_BYTES = 256;

  static boolean validArrayLayout(int n, int bytes) {
    return n == -1 ? bytes == 0 : n >= 0 && n <= 256 && bytes == ((n + 3) & ~3);
  }

  static String hex(byte[] a) {
    StringBuilder b = new StringBuilder();
    for (byte x : a)
      b.append(String.format(java.util.Locale.US, "%02x", x & 255));
    return b.toString();
  }
}
