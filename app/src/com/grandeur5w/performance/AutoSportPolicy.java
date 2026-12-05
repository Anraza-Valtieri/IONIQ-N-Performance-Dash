package com.grandeur5w.performance;

/** In-memory SPORT episodes only. No persisted mode, no timers interpreted as vehicle input. */
final class AutoSportPolicy {

  static final long CONTACT_TTL_NS = 2000000000L,
    REVERSE_SETTLE_NS = 750000000L,
    RETRY_DELAY_NS = 1000000000L;
  static final int MAX_LAUNCH_ATTEMPTS = 3;
  private boolean enabled, connected, pending, refreshNeeded;
  private int mode = -1;
  private long launchTicket,
    retryAt = -1;
  private int attempts;
  private Boolean reverse;
  private long offAt = -1,
    lastReverseAt = -1,
    healthAt = -1,
    lastModeAt = -1,
    nextTicket,
    reserved;

  synchronized void enabled(boolean value) {
    enabled = value;
    if (!value) {
      pending = false;
      refreshNeeded = false;
      reserved = 0;
      launchTicket = 0;
      retryAt = -1;
      attempts = 0;
    }
  }

  synchronized void lost() {
    connected = false;
    mode = -1;
    pending = false;
    refreshNeeded = false;
    reserved = 0;
    reverse = null;
    offAt = -1;
    lastReverseAt = -1;
    healthAt = -1;
    lastModeAt = -1;
    launchTicket = 0;
    retryAt = -1;
    attempts = 0;
  }

  synchronized void contact(long at) {
    connected = true;
    healthAt = at;
  }

  synchronized boolean healthy(long now) {
    return (
      connected &&
      healthAt >= 0 &&
      now >= healthAt &&
      now - healthAt < CONTACT_TTL_NS
    );
  }

  synchronized void mode(
    int valid,
    int raw,
    long at,
    boolean duringRegistration
  ) {
    if (!connected || at < lastModeAt) return;
    lastModeAt = at;
    if (valid == 0 || (raw != 0 && raw != 1 && raw != 2 && raw != 15)) {
      mode = -1;
      pending = false;
      refreshNeeded = false;
      reserved = 0;
      launchTicket = 0;
      retryAt = -1;
      attempts = 0;
      return;
    }
    if (raw == 15) return;
    if (raw != mode) {
      mode = raw;
      pending = enabled && raw == 1 && !duringRegistration;
      refreshNeeded = pending && reverse == null;
      reserved = 0;
      launchTicket = 0;
      retryAt = -1;
      attempts = 0;
    }
  }

  synchronized boolean takeReverseRefresh() {
    if (!pending || !refreshNeeded) return false;
    refreshNeeded = false;
    reverse = null;
    offAt = -1;
    reserved = 0;
    return true;
  }

  synchronized void reverse(boolean value, long at) {
    if (at < lastReverseAt) return;
    lastReverseAt = at;
    if (reverse == null || reverse.booleanValue() != value) {
      reverse = value;
      offAt = value ? -1 : at;
    }
    if (value) reserved = 0;
    if (pending) refreshNeeded = false;
  }

  private boolean ready(long now) {
    return (
      attempts < MAX_LAUNCH_ATTEMPTS &&
      (retryAt < 0 || now >= retryAt) &&
      enabled &&
      healthy(now) &&
      mode == 1 &&
      pending &&
      !refreshNeeded &&
      Boolean.FALSE.equals(reverse) &&
      offAt >= 0 &&
      now >= offAt &&
      now - offAt >= REVERSE_SETTLE_NS
    );
  }

  synchronized long reserve(long now) {
    if (reserved != 0 || !ready(now)) return 0;
    reserved = ++nextTicket;
    return reserved;
  }

  synchronized boolean approve(long ticket, long now) {
    if (ticket == 0 || ticket != reserved) return false;
    reserved = 0;
    if (!ready(now)) return false;
    pending = false;
    launchTicket = ticket;
    attempts++;
    return true;
  }

  synchronized void succeeded(long ticket) {
    if (launchTicket == ticket) launchTicket = 0;
  }

  synchronized boolean failed(long ticket, long now) {
    if (ticket == 0 || ticket != launchTicket) return false;
    launchTicket = 0;
    if (
      attempts >= MAX_LAUNCH_ATTEMPTS ||
      !enabled ||
      !healthy(now) ||
      mode != 1 ||
      refreshNeeded ||
      !Boolean.FALSE.equals(reverse) ||
      offAt < 0 ||
      now < offAt ||
      now - offAt < REVERSE_SETTLE_NS
    ) return false;
    pending = true;
    retryAt = now + RETRY_DELAY_NS;
    return true;
  }

  synchronized int attempts() {
    return attempts;
  }

  synchronized long[] traceState() {
    return new long[] {
      enabled ? 1 : 0,
      connected ? 1 : 0,
      pending ? 1 : 0,
      refreshNeeded ? 1 : 0,
      mode,
      reverse == null ? -1 : reverse ? 1 : 0,
      offAt,
      lastReverseAt,
      healthAt,
      lastModeAt,
      reserved,
      launchTicket,
      attempts,
      retryAt,
    };
  }

  synchronized void release(long ticket) {
    if (reserved == ticket) reserved = 0;
  }

  synchronized String status(long now) {
    if (!enabled) return "자동 표시 꺼짐";
    if (!healthy(now)) return "차량 모드 연결 확인 중";
    if (pending && reverse == null) return "후진 상태 확인 중";
    if (pending && Boolean.TRUE.equals(reverse)) return "후진 해제 대기";
    if (pending) return "SPORT 화면 준비 중";
    return "SPORT 모드 감시 중";
  }
}
