package com.grandeur5w.performance;

/** Process-local own Activity lifecycle, not a claim about the OEM compositor. */
final class UiForeground {

  private static Object owner;
  private static boolean resumed, focused;

  static synchronized void resume(Object token, boolean hasFocus) {
    if (token == null) return;
    owner = token;
    resumed = true;
    focused = hasFocus;
  }

  static synchronized void focus(Object token, boolean value) {
    if (owner == token && token != null) focused = value;
  }

  static synchronized void pause(Object token) {
    if (owner == token && token != null) {
      resumed = false;
      focused = false;
    }
  }

  static synchronized void destroy(Object token) {
    if (owner == token && token != null) {
      owner = null;
      resumed = false;
      focused = false;
    }
  }

  static synchronized boolean focused() {
    return owner != null && resumed && focused;
  }
}
