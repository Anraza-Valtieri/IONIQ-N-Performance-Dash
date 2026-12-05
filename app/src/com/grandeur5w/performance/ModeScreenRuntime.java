package com.grandeur5w.performance;

import android.content.Context;
import android.content.SharedPreferences;
import java.lang.ref.WeakReference;

/** Own Activity lifecycle only. No global task inspection or audio/vehicle command. */
final class ModeScreenRuntime {

  static final Object LOCK = new Object();
  private static WeakReference<PerformanceActivity> owner =
    new WeakReference<PerformanceActivity>(null);
  private static boolean resumed;
  private static int transition; // 0 idle, 1 open requested, 2 close requested
  private static String transitionId;
  static ScreenTogglePolicy policy;

  static void initialize(Context context) {
    synchronized (LOCK) {
      if (policy != null) return;
      final SharedPreferences prefs = context.getSharedPreferences(
        "nperf_mode_screen",
        0
      );
      policy = new ScreenTogglePolicy(
        new ScreenTogglePolicy.Store() {
          public String read() {
            return prefs.getString("requests", "");
          }

          public boolean write(String journal) {
            return prefs.edit().putString("requests", journal).commit();
          }
        }
      );
    }
  }

  static int visibility() {
    synchronized (LOCK) {
      return transition != 0 ? 2 : resumed && owner.get() != null ? 1 : 0;
    }
  }

  static PerformanceActivity foreground() {
    synchronized (LOCK) {
      PerformanceActivity a = owner.get();
      return resumed && a != null && !a.isFinishing() ? a : null;
    }
  }

  static boolean transitioning() {
    synchronized (LOCK) {
      return transition != 0;
    }
  }

  static void transition(String id, int kind) {
    synchronized (LOCK) {
      transitionId = id;
      transition = kind;
    }
  }

  static void record(String event, String id, int status) {
    android.util.Log.i(
      "GrandeurModeScreen",
      "MODE_SCREEN event=" +
        event +
        " id=" +
        (id == null
          ? "none"
          : ScreenTogglePolicy.validId(id)
            ? id
            : "invalid") +
        " elapsed=" +
        android.os.SystemClock.elapsedRealtime() +
        " status=" +
        status +
        " visibility=" +
        visibility()
    );
  }

  static void abortTransition(String id) {
    synchronized (LOCK) {
      if (id.equals(transitionId)) {
        transition = 0;
        transitionId = null;
        if (policy != null) policy.failTransition(id);
        record("transition_failed", id, ScreenTogglePolicy.FAILED);
      }
    }
  }

  static void cancelTransitions() {
    synchronized (LOCK) {
      String id = transitionId;
      if (policy != null) {
        policy.cancel();
        if (id != null) policy.failTransition(id);
      }
      transition = 0;
      transitionId = null;
      if (id != null) record("cancelled", id, ScreenTogglePolicy.FAILED);
    }
  }

  static void resume(PerformanceActivity a) {
    synchronized (LOCK) {
      owner = new WeakReference<PerformanceActivity>(a);
      resumed = true;
      if (transition == 1) {
        String id = transitionId;
        transition = 0;
        transitionId = null;
        record("resumed", id, ScreenTogglePolicy.OPEN_REQUESTED);
      }
    }
  }

  static void pause(PerformanceActivity a) {
    synchronized (LOCK) {
      if (owner.get() != a) return;
      resumed = false;
      if (transition == 2) {
        String id = transitionId;
        if (policy != null) policy.finish(id, ScreenTogglePolicy.HIDDEN);
        transition = 0;
        transitionId = null;
        record("hidden", id, ScreenTogglePolicy.HIDDEN);
      }
    }
  }

  static void destroy(PerformanceActivity a) {
    synchronized (LOCK) {
      if (owner.get() != a) return;
      pause(a);
      owner.clear();
    }
  }
}
