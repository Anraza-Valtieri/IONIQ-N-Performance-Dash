package com.grandeur5w.performance;

/** Main-thread-only backpressure state. No Android, clock reads, I/O or JS eval. */
final class LatestUiBridge {

  enum Ack {
    CURRENT,
    OBSOLETE,
    LATE,
    UNKNOWN,
  }

  static final class Request {

    final long id, view, document, generation, epoch, capturedNs, submittedNs;
    final String payload;
    final boolean clear;

    private Request(
      long id,
      long view,
      long doc,
      long generation,
      long epoch,
      long captured,
      long submitted,
      String payload,
      boolean clear
    ) {
      this.id = id;
      this.view = view;
      document = doc;
      this.generation = generation;
      this.epoch = epoch;
      capturedNs = captured;
      submittedNs = submitted;
      this.payload = payload;
      this.clear = clear;
    }
  }

  private static final class Frame {

    final long capturedNs;
    final String payload;
    final boolean clear;

    Frame(long captured, String text, boolean isClear) {
      capturedNs = captured;
      payload = text;
      clear = isClear;
    }
  }

  private final long maximumPreparedAgeNs, timeoutNs;
  private long view,
    document,
    generation,
    epoch,
    nextId,
    lastOfferedNs = -1;
  private boolean active, timedOut;
  private Frame latest;
  private Request flight;
  private long replacements, droppedOld;

  LatestUiBridge(long maximumPreparedAgeNs, long timeoutNs) {
    if (
      maximumPreparedAgeNs <= 0 || timeoutNs <= 0
    ) throw new IllegalArgumentException();
    this.maximumPreparedAgeNs = maximumPreparedAgeNs;
    this.timeoutNs = timeoutNs;
  }

  /** Call only after constructing a genuinely new WebView; old one is destroyed. */
  void replaceDestroyedWebView(long newView) {
    if (newView <= view) throw new IllegalArgumentException(
      "WebView identity must advance"
    );
    view = newView;
    document = 0;
    generation++;
    active = false;
    latest = null;
    flight = null;
    timedOut = false;
    lastOfferedNs = -1;
  }

  /** Navigation on the same WebView never frees an outstanding physical eval. */
  void documentReady(long newDocument, long newEpoch) {
    if (
      view <= 0 || newDocument <= document
    ) throw new IllegalArgumentException("Document identity must advance");
    document = newDocument;
    resume(newEpoch);
  }

  /** Session/connection restart changes acceptance, not the physical eval slot. */
  void resume(long newEpoch) {
    if (
      view <= 0 || document <= 0 || newEpoch < 0
    ) throw new IllegalArgumentException();
    epoch = newEpoch;
    generation++;
    active = true;
    latest = null;
    lastOfferedNs = -1;
  }

  /** Route clear through this same queue; do not issue an extra native eval. */
  void pauseWithClear(long newEpoch, long capturedNs, String clearPayload) {
    if (
      newEpoch < 0 || capturedNs < 0 || clearPayload == null
    ) throw new IllegalArgumentException();
    epoch = newEpoch;
    generation++;
    active = false;
    lastOfferedNs = -1;
    latest =
      view > 0 && document > 0
        ? new Frame(capturedNs, clearPayload, true)
        : null;
  }

  long generationToken() {
    return generation;
  }

  void suspend() {
    generation++;
    active = false;
    latest = null;
    lastOfferedNs = -1;
  }

  boolean offer(
    long offeredGeneration,
    long offeredEpoch,
    long capturedNs,
    String payload
  ) {
    if (
      !active ||
      offeredGeneration != generation ||
      offeredEpoch != epoch ||
      capturedNs < 0 ||
      payload == null
    ) return false;
    if (capturedNs < lastOfferedNs) {
      droppedOld++;
      return false;
    }
    lastOfferedNs = capturedNs;
    if (latest != null) replacements++;
    latest = new Frame(capturedNs, payload, false);
    return true;
  }

  Request take(long now) {
    observeTimeout(now);
    if (
      flight != null || latest == null || (!active && !latest.clear)
    ) return null;
    Frame frame = latest;
    latest = null;
    if (
      now < frame.capturedNs ||
      (!frame.clear && now - frame.capturedNs > maximumPreparedAgeNs)
    ) {
      droppedOld++;
      return null;
    }
    flight = new Request(
      ++nextId,
      view,
      document,
      generation,
      epoch,
      frame.capturedNs,
      now,
      frame.payload,
      frame.clear
    );
    return flight;
  }

  boolean observeTimeout(long now) {
    if (
      flight != null &&
      (now < flight.submittedNs || now - flight.submittedNs >= timeoutNs)
    ) timedOut = true;
    return timedOut;
  }

  /** Every physical response releases its own slot, even across epoch changes.
   * A late/obsolete response cannot validate current state or revive a frame.
   * A late response may permit a fresh latest-only request after actual ACK.
   */
  Ack acknowledge(Request request, long now) {
    if (request == null || flight != request) return Ack.UNKNOWN;
    boolean late = observeTimeout(now);
    flight = null;
    timedOut = false;
    if (late) return Ack.LATE;
    return request.view == view &&
      request.document == document &&
      request.generation == generation &&
      request.epoch == epoch &&
      (active || request.clear)
      ? Ack.CURRENT
      : Ack.OBSOLETE;
  }

  /** documentHash is the locally generated UUID fragment, never external input. */
  static String documentScript(String documentHash, String expression) {
    return (
      "(function(){if(window.location.hash!=='" +
      documentHash +
      "')return null;return " +
      expression +
      ";})()"
    );
  }

  static long nextTickNs(
    long tickStart,
    long previousDue,
    long end,
    long period
  ) {
    if (period <= 0 || end < tickStart) throw new IllegalArgumentException();
    long due = previousDue < 0 ? tickStart + period : previousDue + period;
    if (due <= end) due += ((end - due) / period + 1) * period;
    return due;
  }

  boolean hasInFlight() {
    return flight != null;
  }

  boolean blockedByTimeout() {
    return flight != null && timedOut;
  }

  long replacedFrames() {
    return replacements;
  }

  long droppedOldFrames() {
    return droppedOld;
  }
}
