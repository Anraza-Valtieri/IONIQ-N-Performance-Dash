package com.grandeur5w.performance;

import android.content.*;
import android.content.pm.*;
import android.os.*;
import java.util.UUID;

/** Foreground-only small state query, separate from the 20 Hz vehicle/render path. */
final class ActiveSoundLink {

  static final String PACKAGE = "com.grandeur5w.activesound";
  static final String PERMISSION = PACKAGE + ".permission.CONTROL_POWER";
  static final ComponentName ENDPOINT = new ComponentName(
    PACKAGE,
    PACKAGE + ".PerformancePowerService"
  );

  interface Listener {
    void changed(String state, boolean enabled, String message);
  }

  private final Context context;
  private final Listener listener;
  private final Handler main = new Handler(Looper.getMainLooper());
  private Messenger remote;
  private boolean active, bound, on, preparing, known;
  private int peerUid = -1;
  private long received, queryAt, pendingAt;
  private String query,
    pending,
    lastState = "",
    lastMessage = "";
  private boolean lastEnabled;
  private final Messenger receiver = new Messenger(
    new Handler(Looper.getMainLooper()) {
      public void handleMessage(Message m) {
        if (!active || m.what != 3) return;
        Bundle b = m.getData();
        String token = b.getString("token");
        long now = SystemClock.elapsedRealtime(),
          observed = b.getLong("observed", -1);
        if (
          b.getInt("version", -1) != 1 ||
          token == null ||
          observed < 0 ||
          observed > now ||
          now - observed > 2000
        ) return;
        boolean command = token.equals(pending),
          response = token.equals(query);
        if (!command && !response) return;
        if (command) {
          pending = null;
          query = null;
        } else query = null;
        received = now;
        known = true;
        on = b.getBoolean("on");
        preparing = b.getBoolean("preparing");
        String message = b.getString("message");
        emitState(message == null ? "" : message);
        if (command) {
          String outcome = b.getString("outcome");
          if (
            "ERROR".equals(outcome) ||
            "BLOCKED".equals(outcome) ||
            "EXPIRED".equals(outcome)
          ) android.widget.Toast.makeText(
            context,
            message == null ? "사운드 앱에서 상태를 확인하세요" : message,
            android.widget.Toast.LENGTH_LONG
          ).show();
        }
      }
    }
  );
  private final Messenger incoming = new Messenger(
    new Binder() {
      // Android 4.4 queries the descriptor while constructing Messenger.
      // Keep the local owner null so every call still passes the UID guard.
      {
        attachInterface(null, "android.os.IMessenger");
      }

      @Override
      protected boolean onTransact(
        int code,
        Parcel data,
        Parcel reply,
        int flags
      ) throws RemoteException {
        if (Binder.getCallingUid() != peerUid) throw new SecurityException(
          "Studio UID required"
        );
        return receiver.getBinder().transact(code, data, reply, flags);
      }
    }
  );
  private final ServiceConnection connection = new ServiceConnection() {
    public void onServiceConnected(ComponentName name, IBinder binder) {
      if (!active || !ENDPOINT.equals(name)) return;
      remote = new Messenger(binder);
      query = null;
      main.removeCallbacks(tick);
      main.post(tick);
    }

    public void onServiceDisconnected(ComponentName name) {
      remote = null;
      query = null;
      pending = null;
      known = false;
      emit("unavailable", false, "연결 대기");
    }
  };

  ActiveSoundLink(Context c, Listener l) {
    context = c;
    listener = l;
  }

  private boolean signedStudio() throws PackageManager.NameNotFoundException {
    PackageManager pm = context.getPackageManager();
    ApplicationInfo app = pm.getApplicationInfo(
      PACKAGE,
      PackageManager.GET_META_DATA
    );
    peerUid = app.uid;
    return (
      app.enabled &&
      pm.checkSignatures(context.getPackageName(), PACKAGE) ==
        PackageManager.SIGNATURE_MATCH
    );
  }

  void resume() {
    if (active) return;
    active = true;
    known = false;
    lastState = "";
    emit("unavailable", false, "연결 중");
    try {
      PackageManager pm = context.getPackageManager();
      ApplicationInfo app = pm.getApplicationInfo(
        PACKAGE,
        PackageManager.GET_META_DATA
      );
      if (!signedStudio()) throw new SecurityException("다른 서명의 앱");
      if (
        app.metaData == null ||
        app.metaData.getInt(PACKAGE + ".PERFORMANCE_LINK_VERSION", 0) != 1
      ) {
        emit("unavailable", false, "스튜디오 업데이트 필요");
        return;
      }
      ServiceInfo s = pm.getServiceInfo(ENDPOINT, 0);
      if (
        !s.enabled ||
        !s.exported ||
        !PERMISSION.equals(s.permission) ||
        pm.checkPermission(PERMISSION, context.getPackageName()) !=
          PackageManager.PERMISSION_GRANTED
      ) throw new SecurityException("연결 권한 확인 필요");
      bound = context.bindService(
        new Intent().setComponent(ENDPOINT),
        connection,
        Context.BIND_AUTO_CREATE
      );
      if (!bound) emit("unavailable", false, "연결 실패");
    } catch (PackageManager.NameNotFoundException absent) {
      emit("unavailable", false, "스튜디오 설치 필요");
    } catch (RuntimeException e) {
      emit("unavailable", false, "연결 확인 필요");
    }
    main.removeCallbacks(tick);
    main.post(tick);
  }

  void pause() {
    active = false;
    main.removeCallbacks(tick);
    remote = null;
    query = null;
    pending = null;
    known = false;
    if (bound) {
      try {
        context.unbindService(connection);
      } catch (RuntimeException ignored) {}
      bound = false;
    }
  }

  void refresh() {
    String state = lastState,
      message = lastMessage;
    boolean enabled = lastEnabled;
    lastState = "";
    if (state.length() > 0) emit(state, enabled, message);
    else emit("unavailable", false, "연결 대기");
  }

  private void emit(String state, boolean enabled, String message) {
    if (
      !state.equals(lastState) ||
      enabled != lastEnabled ||
      !message.equals(lastMessage)
    ) {
      lastState = state;
      lastEnabled = enabled;
      lastMessage = message;
      listener.changed(state, enabled, message);
    }
  }

  private void emitState(String message) {
    emit(
      pending != null ? "pending" : preparing ? "preparing" : on ? "on" : "off",
      pending == null && known,
      message
    );
  }

  private final Runnable tick = new Runnable() {
    public void run() {
      if (!active) return;
      long now = SystemClock.elapsedRealtime();
      if (pending != null && now - pendingAt >= 10000) {
        pending = null;
        known = false;
        query = null;
        emit("unavailable", false, "응답 확인 필요");
      }
      if (known && now - received > 2500) {
        known = false;
        emit("unavailable", false, "연결 대기");
      }
      if (remote != null && (query == null || now - queryAt >= 2000)) {
        query = UUID.randomUUID().toString();
        queryAt = now;
        send(1, query, now, false);
      }
      main.postDelayed(this, 500);
    }
  };

  private boolean send(int what, String token, long issued, boolean desired) {
    if (remote == null) return false;
    try {
      Message m = Message.obtain(null, what);
      m.replyTo = incoming;
      Bundle b = new Bundle();
      b.putInt("version", 1);
      b.putString("token", token);
      b.putLong("issued", issued);
      if (what == 2) b.putBoolean("on", desired);
      m.setData(b);
      remote.send(m);
      return true;
    } catch (RemoteException e) {
      remote = null;
      known = false;
      emit("unavailable", false, "연결 대기");
      return false;
    }
  }

  void toggle() {
    if (
      !active ||
      !known ||
      pending != null ||
      remote == null ||
      SystemClock.elapsedRealtime() - received > 2500
    ) return;
    pending = UUID.randomUUID().toString();
    pendingAt = SystemClock.elapsedRealtime();
    if (!send(2, pending, pendingAt, !(on || preparing))) {
      pending = null;
      return;
    }
    emitState("");
  }

  void openStudio() {
    try {
      if (!signedStudio()) throw new SecurityException();
      Intent i = new Intent(Intent.ACTION_MAIN)
        .addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(new ComponentName(PACKAGE, PACKAGE + ".StudioActivity"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      context.startActivity(i);
    } catch (Exception unavailable) {
      android.widget.Toast.makeText(
        context,
        "N 액티브 사운드 스튜디오 설치를 확인하세요",
        android.widget.Toast.LENGTH_LONG
      ).show();
    }
  }
}
