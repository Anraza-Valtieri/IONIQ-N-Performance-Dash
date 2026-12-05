package com.grandeur5w.performance;

import android.content.Context;
import android.content.SharedPreferences;

/** One explicitly armed finite recording; power hints never supply a vehicle mode. */
final class WakeCapture {

  private static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("nperf_wake_capture", 0);
  }

  static void cancel(Context c) {
    prefs(c)
      .edit()
      .putBoolean("armed", false)
      .putBoolean("eligible", false)
      .commit();
  }

  static void arm(Context c) {
    prefs(c)
      .edit()
      .putBoolean("armed", true)
      .putBoolean("off", false)
      .putBoolean("eligible", false)
      .putLong("until", System.currentTimeMillis() + 1800000L)
      .commit();
  }

  static void off(Context c) {
    if (prefs(c).getBoolean("armed", false)) prefs(c)
      .edit()
      .putBoolean("off", true)
      .putBoolean("eligible", false)
      .commit();
  }

  static void on(Context c, boolean boot) {
    if (
      prefs(c).getBoolean("armed", false) &&
      (boot || prefs(c).getBoolean("off", false))
    ) prefs(c).edit().putBoolean("eligible", true).commit();
  }

  static synchronized void maybeStart(Context c, boolean screen) {
    SharedPreferences p = prefs(c);
    if (
      !screen ||
      !AutoSportService.enabled(c) ||
      !p.getBoolean("armed", false) ||
      !p.getBoolean("eligible", false)
    ) return;
    long left = p.getLong("until", 0) - System.currentTimeMillis();
    if (left <= 0 || left > 1800000L) {
      p.edit().putBoolean("armed", false).commit();
      return;
    }
    if (!ModeTrace.busy() && ModeTrace.start(c)) {
      p.edit().putBoolean("armed", false).commit();
      ModeTrace.event(
        "wake_capture_started",
        ModeTrace.info("one_shot", true, "mode_injected", false)
      );
    }
  }
}
