package com.grandeur5w.performance;

/** User-selected initial display only. Never seeds AutoModeFeed or launch policy. */
final class InitialDisplayMode {

  private boolean allowed = true,
    hadHealthy;

  boolean observe(boolean healthy, long observedAt) {
    if (observedAt >= 0) allowed = false;
    if (!healthy && hadHealthy) allowed = false;
    if (healthy) hadHealthy = true;
    return allowed;
  }
}
