package com.grandeur5w.performance;

final class ModeLatch {

  private String label;
  private long eventAt = -1;
  private boolean supported;
  private long lastInputAt = -1;

  synchronized void generation(boolean value) {
    supported = value;
    if (!value) clear();
  }

  synchronized void accept(int valid, int raw, long at) {
    if (!supported || at < lastInputAt) return;
    lastInputAt = at;
    if (valid == 0) {
      clear();
      return;
    }
    if (raw == 15) return;
    label = raw == 0 ? "COMFORT" : raw == 1 ? "SPORT" : raw == 2 ? "ECO" : null;
    eventAt = label == null ? -1 : at;
  }

  synchronized void clear() {
    label = null;
    eventAt = -1;
  }

  synchronized String value(boolean live) {
    if (!live) clear();
    return supported && live ? label : null;
  }

  synchronized long eventAt() {
    return eventAt;
  }
}
