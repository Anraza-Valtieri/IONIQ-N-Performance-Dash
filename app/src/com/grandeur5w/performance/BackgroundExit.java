package com.grandeur5w.performance;

/** Main-thread handoff. A monitored back never finishes the Activity/task. */
final class BackgroundExit {

  interface Host {
    boolean visible();
    boolean prepare();
    boolean checkpoint(Runnable done);
    void hide();
    void finish();
    void failed();
    void event(String reason);
  }

  private long token;
  private boolean pending;

  void leave(final Host h, boolean keepAlive, boolean tracing) {
    if (pending) return;
    if (!keepAlive) {
      h.finish();
      return;
    }
    if (!h.prepare()) {
      h.event("service_start_failed");
      h.failed();
      return;
    }
    if (!tracing) {
      if (h.visible()) h.hide();
      return;
    }
    final long ticket = ++token;
    pending = true;
    h.event("checkpoint_requested");
    if (
      !h.checkpoint(
        new Runnable() {
          public void run() {
            if (!pending || ticket != token) return;
            pending = false;
            if (h.visible()) {
              h.event("checkpoint_completed");
              h.hide();
            } else h.event("already_hidden");
          }
        }
      )
    ) {
      pending = false;
      token++;
      h.event("checkpoint_unavailable");
      h.failed();
    }
  }

  void timeout(Host h) {
    if (pending) {
      pending = false;
      token++;
      h.event("checkpoint_timeout");
      h.failed();
    }
  }

  void destroy() {
    pending = false;
    token++;
  }
}
