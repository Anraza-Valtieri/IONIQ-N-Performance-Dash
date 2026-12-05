package com.grandeur5w.performance;

import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import java.security.MessageDigest;

/** Bound, explicit, signature protected; every transaction authenticates exact MODE UID. */
public final class ModeScreenService extends Service {

  public static final String DESCRIPTOR = "com.grandeur5w.performance.mode.v1";
  private static final String ADAPTER = "com.grandeur5w.modecontrol";
  private static final String CERT =
    "7a8677aa3891c5145605c1a2031a03d3364cec1ef2dbe0a18f352792ef699b79";
  private final Handler main = new Handler();
  private long generation;
  private boolean destroyed;
  private final Binder endpoint = new Binder() {
    {
      attachInterface(null, DESCRIPTOR);
    }

    @Override
    protected boolean onTransact(
      int code,
      Parcel data,
      Parcel reply,
      int flags
    ) throws RemoteException {
      authenticate(Binder.getCallingUid());
      if (code == IBinder.INTERFACE_TRANSACTION) {
        if (reply != null) reply.writeString(DESCRIPTOR);
        return true;
      }
      if (reply == null || flags != 0) return false;
      if (code != 1 && code != 2) return false;
      data.enforceInterface(DESCRIPTOR);
      int status = ScreenTogglePolicy.INVALID;
      String id = "";
      try {
        int version = data.readInt();
        id = data.readString();
        final long issued = code == 2 ? data.readLong() : 0;
        if (version == 1 && data.dataAvail() == 0) {
          synchronized (ModeScreenRuntime.LOCK) {
            if (code == 1) status = ModeScreenRuntime.policy.query(id);
            else if (!destroyed) {
              status = ModeScreenRuntime.policy.accept(
                id,
                issued,
                SystemClock.elapsedRealtime(),
                ModeScreenRuntime.transitioning()
              );
              if (status == ScreenTogglePolicy.QUEUED) {
                final String request = id;
                final long token = generation;
                if (
                  !main.post(
                    new Runnable() {
                      public void run() {
                        execute(request, issued, token);
                      }
                    }
                  )
                ) {
                  ModeScreenRuntime.policy.finish(
                    id,
                    ScreenTogglePolicy.FAILED
                  );
                  status = ScreenTogglePolicy.FAILED;
                }
              }
            } else status = ScreenTogglePolicy.FAILED;
          }
        }
      } catch (RuntimeException malformed) {
        status = ScreenTogglePolicy.INVALID;
      }
      if (code == 2) ModeScreenRuntime.record("request", id, status);
      reply.writeNoException();
      reply.writeInt(1);
      reply.writeInt(status);
      reply.writeInt(ModeScreenRuntime.visibility());
      reply.writeString(id == null ? "" : id);
      return true;
    }
  };

  private void authenticate(int uid) {
    try {
      PackageInfo info = getPackageManager().getPackageInfo(
        ADAPTER,
        PackageManager.GET_SIGNATURES
      );
      String[] names = getPackageManager().getPackagesForUid(uid);
      if (
        info.applicationInfo == null ||
        info.applicationInfo.uid != uid ||
        !info.applicationInfo.enabled ||
        info.versionCode < 4 ||
        names == null ||
        names.length != 1 ||
        !ADAPTER.equals(names[0]) ||
        info.signatures == null ||
        info.signatures.length != 1
      ) throw new SecurityException();
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(
        info.signatures[0].toByteArray()
      );
      StringBuilder text = new StringBuilder();
      for (byte b : digest) {
        int n = b & 255;
        if (n < 16) text.append('0');
        text.append(Integer.toHexString(n));
      }
      if (!CERT.equals(text.toString())) throw new SecurityException();
    } catch (Exception rejected) {
      throw new SecurityException("Exact signed MODE adapter UID required");
    }
  }

  @Override
  public void onCreate() {
    super.onCreate();
    ModeScreenRuntime.initialize(this);
  }

  @Override
  public IBinder onBind(Intent intent) {
    if (
      intent == null ||
      !new ComponentName(this, ModeScreenService.class).equals(
        intent.getComponent()
      )
    ) return null;
    return endpoint;
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    return START_NOT_STICKY;
  }

  @Override
  public boolean onUnbind(Intent intent) {
    synchronized (ModeScreenRuntime.LOCK) {
      generation++;
      ModeScreenRuntime.cancelTransitions();
    }
    return false;
  }

  @Override
  public void onDestroy() {
    synchronized (ModeScreenRuntime.LOCK) {
      destroyed = true;
      generation++;
      ModeScreenRuntime.cancelTransitions();
    }
    main.removeCallbacksAndMessages(null);
    super.onDestroy();
  }

  private void execute(final String id, long issued, long token) {
    synchronized (ModeScreenRuntime.LOCK) {
      if (
        destroyed ||
        token != generation ||
        !ModeScreenRuntime.policy.pending(id)
      ) return;
      if (!ScreenTogglePolicy.fresh(issued, SystemClock.elapsedRealtime())) {
        ModeScreenRuntime.policy.finish(id, ScreenTogglePolicy.STALE);
        return;
      }
      PerformanceActivity activity = ModeScreenRuntime.foreground();
      try {
        if (activity != null) {
          ModeScreenRuntime.transition(id, 2);
          AutoSportService.dismissForMode();
          activity.onBackPressed();
        } else {
          ModeScreenRuntime.transition(id, 1);
          startActivity(
            new Intent()
              .setComponent(new ComponentName(this, PerformanceActivity.class))
              .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK |
                  Intent.FLAG_ACTIVITY_CLEAR_TOP |
                  Intent.FLAG_ACTIVITY_SINGLE_TOP
              )
          );
          ModeScreenRuntime.policy.finish(
            id,
            ScreenTogglePolicy.OPEN_REQUESTED
          );
          ModeScreenRuntime.record(
            "open_requested",
            id,
            ScreenTogglePolicy.OPEN_REQUESTED
          );
        }
        main.postDelayed(
          new Runnable() {
            public void run() {
              ModeScreenRuntime.abortTransition(id);
            }
          },
          5500
        );
      } catch (RuntimeException failure) {
        ModeScreenRuntime.abortTransition(id);
        ModeScreenRuntime.policy.finish(id, ScreenTogglePolicy.FAILED);
      }
    }
  }
}
