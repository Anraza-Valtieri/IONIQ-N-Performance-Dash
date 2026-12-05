package com.grandeur5w.performance;

/** Passive main-thread counters; one pending sampled bridge reply, no rendering timers. */
final class UiPerformance {

  static final long SAMPLE_NS = 1000000000L,
    ACK_TIMEOUT_MS = 2000L;
  private boolean active;
  private long windowStart,
    lastTick = -1,
    lastDraw = -1,
    nextId;
  private long tickCount, drawCount, maxTickGap, maxDrawGap, maxQueueLate, maxWork;
  private Sample pending;

  static final class Sample {

    final long id, at, windowNs, ticks, draws, maxTickGapNs, maxDrawGapNs, maxQueueLateNs, previousMaxWorkNs;
    final int epoch;
    long snapshotNs = -1,
      packNs = -1,
      serializeNs = -1,
      dispatchNs = -1,
      mainWorkNs = -1,
      submittedNs = -1;
    int payloadChars;
    boolean completed, windowFocus;

    Sample(
      long number,
      int e,
      long now,
      long span,
      long t,
      long d,
      long tg,
      long dg,
      long late,
      long work
    ) {
      id = number;
      epoch = e;
      at = now;
      windowNs = span;
      ticks = t;
      draws = d;
      maxTickGapNs = tg;
      maxDrawGapNs = dg;
      maxQueueLateNs = late;
      previousMaxWorkNs = work;
    }
  }

  void reset(long now) {
    stop();
    active = true;
    windowStart = now;
    lastTick = lastDraw = -1;
    clearWindow();
  }

  void stop() {
    active = false;
    if (pending != null) pending.completed = true;
    pending = null;
  }

  private void clearWindow() {
    tickCount = drawCount = maxTickGap = maxDrawGap = maxQueueLate = maxWork =
      0;
  }

  private static long span(long earlier, long later) {
    return earlier >= 0 && later >= earlier ? later - earlier : 0;
  }

  Sample begin(long now, long due, int epoch) {
    if (!active) return null;
    tickCount++;
    if (lastTick >= 0) maxTickGap = Math.max(maxTickGap, span(lastTick, now));
    lastTick = now;
    if (due >= 0 && now >= due) maxQueueLate = Math.max(
      maxQueueLate,
      now - due
    );
    if (
      pending != null || now < windowStart || now - windowStart < SAMPLE_NS
    ) return null;
    pending = new Sample(
      ++nextId,
      epoch,
      now,
      now - windowStart,
      tickCount,
      drawCount,
      maxTickGap,
      maxDrawGap,
      maxQueueLate,
      maxWork
    );
    windowStart = now;
    clearWindow();
    return pending;
  }

  void draw(long now) {
    if (!active) return;
    drawCount++;
    if (lastDraw >= 0) maxDrawGap = Math.max(maxDrawGap, span(lastDraw, now));
    lastDraw = now;
  }

  void end(long start, long end, Sample sample) {
    if (!active) return;
    long work = span(start, end);
    maxWork = Math.max(maxWork, work);
    if (sample != null && !sample.completed) sample.mainWorkNs = work;
  }

  boolean complete(Sample sample) {
    if (sample == null || sample.completed || pending != sample) return false;
    sample.completed = true;
    pending = null;
    return true;
  }

  static String script(String payload) {
    return (
      "(function(){var p=window.performance;function n(){return p&&p.now?p.now():Date.now();}var a=n();var g=window.GrandeurLive;var r=g&&g.render(" +
      payload +
      ");var ms=n()-a;return [r===true,ms,g&&g.profileFrame?g.profileFrame():null];})()"
    );
  }
}
