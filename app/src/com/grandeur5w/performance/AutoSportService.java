package com.grandeur5w.performance;

import android.app.*;
import android.content.*;
import android.os.*;
import org.json.JSONObject;

/** API19 foreground owner; STOP/START_STICKY/boot/watchdog never replay a stored SPORT mode. */
public final class AutoSportService
  extends Service
  implements AutoSportMonitor.Host
{

  static final String REQUEST = "auto_request";
  static final String AUTO = "com.grandeur5w.performance.AUTO_SPORT",
    VISIBLE = "ui_visible",
    HIDDEN = "ui_hidden",
    CHECK = "check",
    OFF = "off";
  private static final int NOTIFICATION = 1043,
    WATCHDOG = 1044;
  private static volatile String latest = "감시 준비 중";
  private static AutoSportService live;

  /** Main-thread explicit screen close cancels only the current SPORT episode. */
  static void dismissForMode() {
    if (live != null && live.monitor != null) live.monitor.cancelPending();
  }

  private final Handler main = new Handler();
  private AutoSportMonitor monitor;
  private volatile boolean enabled,
    uiVisible,
    screenOn = true,
    destroyed;
  private String reason = "start";

  static boolean enabled(Context c) {
    return c.getSharedPreferences("nperf_auto", 0).getBoolean("enabled", true);
  }

  static void setEnabled(Context c, boolean value) {
    c.getSharedPreferences("nperf_auto", 0)
      .edit()
      .putBoolean("enabled", value)
      .commit();
  }

  static String status() {
    return latest;
  }

  static void ui(Context c, boolean shown) {
    if (shown) {
      if (
        !c.getSharedPreferences("nperf_auto", 0).contains("enabled")
      ) setEnabled(c, true);
      start(c, VISIBLE);
    } else start(c, HIDDEN);
  }

  static boolean start(Context c, String action) {
    try {
      return (
        c.startService(
          new Intent(c, AutoSportService.class).setAction(action)
        ) != null
      );
    } catch (RuntimeException ignored) {
      latest = "감시 서비스 시작 확인 필요";
      return false;
    }
  }

  static boolean boot(Context c, String action) {
    return enabled(c) && start(c, action);
  }

  @Override
  public IBinder onBind(Intent i) {
    return null;
  }

  @Override
  public boolean enabled() {
    return enabled;
  }

  @Override
  public boolean screenOn() {
    return screenOn;
  }

  @Override
  public boolean shouldRun() {
    return !destroyed && (enabled || uiVisible);
  }

  @Override
  public void status(String text) {
    latest = text;
  }

  private PendingIntent alarmIntent() {
    return PendingIntent.getService(
      this,
      WATCHDOG,
      new Intent(this, AutoSportService.class).setAction(CHECK),
      PendingIntent.FLAG_UPDATE_CURRENT
    );
  }

  private void alarm(boolean schedule) {
    AlarmManager a = (AlarmManager) getSystemService(ALARM_SERVICE);
    if (a == null) return;
    if (schedule) a.set(
      AlarmManager.ELAPSED_REALTIME,
      SystemClock.elapsedRealtime() + 60000,
      alarmIntent()
    );
    else a.cancel(alarmIntent());
  }

  private Notification notification() {
    PendingIntent open = PendingIntent.getActivity(
      this,
      0,
      new Intent(this, PerformanceActivity.class),
      PendingIntent.FLAG_UPDATE_CURRENT
    );
    PendingIntent off = PendingIntent.getService(
      this,
      1,
      new Intent(this, AutoSportService.class).setAction(OFF),
      PendingIntent.FLAG_UPDATE_CURRENT
    );
    Notification.Builder n = new Notification.Builder(this)
      .setSmallIcon(android.R.drawable.ic_menu_compass)
      .setContentTitle("N 퍼포먼스 대시")
      .setContentText(
        enabled ? "SPORT 모드 자동 표시 켜짐" : "차량 모드 표시 연결 중"
      )
      .setOngoing(true)
      .setContentIntent(open);
    if (enabled) n.addAction(
      android.R.drawable.ic_menu_close_clear_cancel,
      "자동 표시 끄기",
      off
    );
    return n.build();
  }

  private final BroadcastReceiver screen = new BroadcastReceiver() {
    public void onReceive(Context c, Intent i) {
      String a = i.getAction();
      if (
        Intent.ACTION_SCREEN_OFF.equals(a) || Intent.ACTION_SHUTDOWN.equals(a)
      ) {
        setDisplay(false);
      } else if (
        Intent.ACTION_SCREEN_ON.equals(a) ||
        Intent.ACTION_USER_PRESENT.equals(a)
      ) {
        setDisplay(true);
        ensureMonitor();
      }
    }
  };

  @Override
  public void onCreate() {
    super.onCreate();
    live = this;
    PowerManager p = (PowerManager) getSystemService(POWER_SERVICE);
    screenOn = p == null || p.isScreenOn();
    IntentFilter f = new IntentFilter();
    f.addAction(Intent.ACTION_SCREEN_ON);
    f.addAction(Intent.ACTION_SCREEN_OFF);
    f.addAction(Intent.ACTION_USER_PRESENT);
    f.addAction(Intent.ACTION_SHUTDOWN);
    registerReceiver(screen, f);
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int id) {
    reason = intent == null ? "sticky_restart" : intent.getAction();
    if (reason == null) reason = "start";
    if (VISIBLE.equals(reason)) uiVisible = true;
    else if (HIDDEN.equals(reason)) uiVisible = false;
    else if (OFF.equals(reason)) setEnabled(this, false);
    enabled = enabled(this);
    updatePower();
    logStart();
    if (!enabled && monitor != null) monitor.cancelPending();
    if (!enabled && !uiVisible) {
      endMonitor();
      alarm(false);
      stopForeground(true);
      stopSelf();
      return START_NOT_STICKY;
    }
    startForeground(NOTIFICATION, notification());
    WakeCapture.maybeStart(this, screenOn);
    alarm(true);
    ensureMonitor();
    main.removeCallbacks(tick);
    main.post(tick);
    return START_STICKY;
  }

  private void logStart() {
    final String action = reason;
    final boolean auto = enabled,
      shown = uiVisible,
      power = screenOn;
    final long at = SystemClock.elapsedRealtimeNanos();
    new Thread(
      new Runnable() {
        public void run() {
          JSONObject j = new JSONObject();
          try {
            j.put("pid", ModeTrace.pid());
            j.put("action", action);
            j.put("enabled", auto);
            j.put("UI_visible", shown);
            j.put("screen_on", power);
            j.put("observed_ns", at);
            j.put("version", "1.0.36");
          } catch (Exception ignored) {}
          AutoSportLog.event(AutoSportService.this, "service_start", j);
        }
      },
      "sport-service-log"
    ).start();
  }

  private void updatePower() {
    PowerManager p = (PowerManager) getSystemService(POWER_SERVICE);
    boolean current = p == null || p.isScreenOn();
    if (screenOn != current) setDisplay(current);
  }

  private void setDisplay(boolean on) {
    if (screenOn == on) return;
    screenOn = on;
    if (on) WakeCapture.on(this, false);
    else WakeCapture.off(this);
    if (monitor != null) monitor.display(on);
  }

  private void endMonitor() {
    if (monitor != null) {
      monitor.stop();
      monitor = null;
    }
    AutoModeFeed.clear();
  }

  private void ensureMonitor() {
    if (!shouldRun() || (monitor != null && monitor.terminal())) return;
    if (monitor != null && !AutoSportMonitor.workerActive()) {
      monitor.stop();
      monitor = null;
    }
    if (monitor == null && !AutoSportMonitor.workerActive()) {
      AutoSportMonitor next = new AutoSportMonitor(this, this);
      if (!screenOn) next.display(false);
      if (next.start()) monitor = next;
    }
  }

  private final Runnable tick = new Runnable() {
    public void run() {
      if (destroyed) return;
      updatePower();
      WakeCapture.maybeStart(AutoSportService.this, screenOn);
      if (monitor != null) monitor.checkHealth(
        SystemClock.elapsedRealtimeNanos()
      );
      ensureMonitor();
      if (ModeTrace.collecting()) ModeTrace.event(
        "trace_service_heartbeat",
        ModeTrace.info(
          "enabled",
          enabled,
          "screen_on",
          screenOn,
          "ui_visible",
          uiVisible,
          "ui_focused",
          UiForeground.focused(),
          "monitor_present",
          monitor != null,
          "worker_active",
          AutoSportMonitor.workerActive(),
          "status",
          latest
        )
      );
      main.postDelayed(this, 1000);
    }
  };

  @Override
  public void launch(
    final AutoSportMonitor owner,
    final AutoSportPolicy policy,
    final long ticket
  ) {
    main.post(
      new Runnable() {
        public void run() {
          if (ModeTrace.collecting()) ModeTrace.event(
            "auto_main_recheck",
            ModeTrace.info(
              "ticket",
              ticket,
              "destroyed",
              destroyed,
              "same_owner",
              monitor == owner,
              "should_run",
              shouldRun(),
              "enabled",
              enabled,
              "focused",
              UiForeground.focused()
            )
          );
          if (
            destroyed ||
            monitor != owner ||
            !screenOn ||
            !shouldRun() ||
            !enabled
          ) {
            ModeTrace.event(
              "auto_main_rejected",
              ModeTrace.info(
                "ticket",
                ticket,
                "reason",
                "owner_or_enabled_or_power"
              )
            );
            policy.release(ticket);
            return;
          }
          final boolean alreadyFocused = UiForeground.focused();
          final String requestId = alreadyFocused
            ? null
            : java.util.UUID.randomUUID().toString();
          // Check the latest mode/reverse after any UUID allocation, immediately
          // before consuming the episode and deciding whether an Activity is needed.
          if (!owner.approve(ticket, SystemClock.elapsedRealtimeNanos())) {
            ModeTrace.event(
              "auto_main_rejected",
              ModeTrace.info(
                "ticket",
                ticket,
                "reason",
                "latest_policy_or_gateway_not_ready"
              )
            );
            return;
          }
          ModeTrace.event(
            "auto_approved",
            ModeTrace.info(
              "ticket",
              ticket,
              "already_focused",
              alreadyFocused,
              "request_id",
              requestId
            )
          );
          final String launchReason = reason;
          boolean retry = false;
          String result = alreadyFocused
            ? "already_focused"
            : "activity_request_accepted";
          try {
            if (!alreadyFocused) {
              Intent open = new Intent(
                AutoSportService.this,
                PerformanceActivity.class
              )
                .setAction(AUTO)
                .putExtra(REQUEST, requestId)
                .addFlags(
                  Intent.FLAG_ACTIVITY_NEW_TASK |
                    Intent.FLAG_ACTIVITY_CLEAR_TOP |
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                );
              startActivity(open);
            }
            policy.succeeded(ticket);
          } catch (RuntimeException error) {
            result = error.getClass().getSimpleName();
            retry = policy.failed(ticket, SystemClock.elapsedRealtimeNanos());
          }
          final String outcome = result;
          final boolean retryScheduled = retry;
          final int attempt = policy.attempts();
          new Thread(
            new Runnable() {
              public void run() {
                JSONObject j = new JSONObject();
                try {
                  j.put("result", outcome);
                  j.put("reason", launchReason);
                  j.put(
                    "request_id",
                    requestId == null ? JSONObject.NULL : requestId
                  );
                  j.put("ticket", ticket);
                  j.put("attempt", attempt);
                  j.put("retry_scheduled", retryScheduled);
                  j.put("activity_visible_confirmed", alreadyFocused);
                  j.put(
                    "visibility_scope",
                    alreadyFocused
                      ? "own_resumed_window_focus"
                      : "activity_request_only"
                  );
                } catch (Exception ignored) {}
                AutoSportLog.event(AutoSportService.this, "auto_launch", j);
              }
            },
            "sport-launch-log"
          ).start();
        }
      }
    );
  }

  @Override
  public void onTaskRemoved(Intent root) {
    AutoSportLog.event(
      this,
      "service_task_removed",
      ModeTrace.info("pid", ModeTrace.pid())
    );
    if (enabled) alarm(true);
    super.onTaskRemoved(root);
  }

  @Override
  public void onDestroy() {
    if (live == this) live = null;
    AutoSportLog.event(
      this,
      "service_destroyed",
      ModeTrace.info("pid", ModeTrace.pid(), "enabled", enabled)
    );
    destroyed = true;
    main.removeCallbacks(tick);
    endMonitor();
    try {
      unregisterReceiver(screen);
    } catch (RuntimeException ignored) {}
    if (!enabled) alarm(false);
    stopForeground(true);
    super.onDestroy();
  }
}
