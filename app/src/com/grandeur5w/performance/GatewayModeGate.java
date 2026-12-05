package com.grandeur5w.performance;

/** Pure connection/order/freshness fence. The caller serializes it with policy changes. */
final class GatewayModeGate {

  static final long TTL_NS = 1500000000L;
  private long connection = -1,
    at = -1,
    offset = -1,
    cutoff;
  private int index = -1;

  boolean accept(
    long owner,
    long arrival,
    long position,
    int record,
    long now
  ) {
    if (
      owner < 0 ||
      arrival < cutoff ||
      arrival > now ||
      now - arrival >= TTL_NS ||
      owner < connection
    ) return false;
    if (
      owner == connection &&
      (arrival < at ||
        position < offset ||
        (position == offset && record <= index))
    ) return false;
    connection = owner;
    at = arrival;
    offset = position;
    index = record;
    return true;
  }

  boolean fresh(long now) {
    return at >= 0 && now >= at && now - at < TTL_NS;
  }

  boolean expired(long now) {
    return at >= 0 && !fresh(now);
  }

  boolean lost(long owner) {
    if (owner < connection) return false;
    connection = owner;
    at = -1;
    offset = -1;
    index = -1;
    return true;
  }

  void reset(long now) {
    cutoff = now;
    at = -1;
    offset = -1;
    index = -1;
  }
}
