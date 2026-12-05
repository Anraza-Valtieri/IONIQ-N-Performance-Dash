package com.grandeur5w.performance;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

/** OEM power/display hints only start monitoring; their extras never supply a mode. */
public final class AutoSportBootReceiver extends BroadcastReceiver {

  static final String OEM_POWER = "com.hkmc.intent.action.SYSTEM_POWERON",
    OEM_SCREEN = "com.mobis.intent.action.SCREEN_ON";
  private static long lastWake = -1;

  private static synchronized void wake(Context c, String action) {
    long now = SystemClock.elapsedRealtime();
    if (lastWake >= 0 && now >= lastWake && now - lastWake < 2000) return;
    if (AutoSportService.boot(c, action)) lastWake = now;
  }

  @Override
  public void onReceive(Context c, Intent i) {
    String a = i == null ? null : i.getAction();
    if (Intent.ACTION_BOOT_COMPLETED.equals(a)) {
      WakeCapture.on(c, true);
      AutoSportService.boot(c, a);
    } else if (
      Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)
    ) AutoSportService.boot(c, a);
    else if (OEM_POWER.equals(a) || OEM_SCREEN.equals(a)) wake(c, a);
  }
}
