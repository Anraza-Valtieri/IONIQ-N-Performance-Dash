package com.grandeur5w.performance;

/** Only a fresh post-display-off callback can survive a display wake. */
final class WakeModeWindow {

  private volatile long last = -1;
  private volatile boolean sleeping;

  void off() {
    last = -1;
    sleeping = true;
  }

  void callback(long at) {
    last = at;
  }

  boolean fresh(long now) {
    long at = last;
    return at >= 0 && now >= at && now - at < 1500000000L;
  }

  boolean on(long now) {
    sleeping = false;
    return fresh(now);
  }

  boolean sleeping() {
    return sleeping;
  }

  void clear() {
    last = -1;
  }
}
