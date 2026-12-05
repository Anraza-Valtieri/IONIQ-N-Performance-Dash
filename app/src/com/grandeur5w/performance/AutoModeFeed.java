package com.grandeur5w.performance;

/** Exact-profile periodic gateway observations. System callbacks never publish here. */
final class AutoModeFeed {

  private static boolean active;
  private static boolean initial;
  private static long health = -1;
  private static long at = -1;
  private static long observedEnd = -1;
  private static long revision;
  private static int valid;
  private static int raw = -1;

  static synchronized void clear() {
    active = false;
    initial = false;
    health = -1;
    at = -1;
    observedEnd = -1;
    valid = 0;
    raw = -1;
    revision++;
  }

  static synchronized void contact(long now) {
    active = true;
    health = now;
  }

  static synchronized boolean hasSignal() {
    return at >= 0;
  }

  static synchronized void mode(int value, int rawValue, long now) {
    if (now < at) return;
    if (value != 0 && rawValue == 15) return;

    valid = value;
    raw = rawValue;
    at = now;
    observedEnd = now;
    initial = false;
    revision++;
  }

  static synchronized boolean initial(
    int value,
    int rawValue,
    long start,
    long end
  ) {
    if (
      !active ||
      at >= 0 ||
      value == 0 ||
      rawValue < 0 ||
      rawValue > 2 ||
      start < 0 ||
      end < start ||
      start < health ||
      end - health >= AutoSportPolicy.CONTACT_TTL_NS
    ) {
      return false;
    }

    valid = value;
    raw = rawValue;
    at = start;
    observedEnd = end;
    initial = true;
    revision++;
    return true;
  }

  static synchronized Observation read(long now) {
    boolean live =
      active &&
      health >= 0 &&
      now >= health &&
      now - health < GatewayModeGate.TTL_NS;
    long remainingHealthMs = live
      ? (GatewayModeGate.TTL_NS - (now - health)) / 1000000L
      : 0;

    return new Observation(
      live,
      valid,
      raw,
      at,
      observedEnd,
      revision,
      initial,
      remainingHealthMs
    );
  }

  static final class Observation {

    final boolean healthy;
    final boolean initial;
    final int valid;
    final int raw;
    final long at;
    final long observedEnd;
    final long revision;
    final long remainingHealthMs;

    Observation(
      boolean healthy,
      int valid,
      int raw,
      long at,
      long observedEnd,
      long revision,
      boolean initial,
      long remainingHealthMs
    ) {
      this.healthy = healthy;
      this.valid = valid;
      this.raw = raw;
      this.at = at;
      this.observedEnd = observedEnd;
      this.revision = revision;
      this.initial = initial;
      this.remainingHealthMs = remainingHealthMs;
    }
  }
}
