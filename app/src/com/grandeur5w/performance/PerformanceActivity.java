package com.grandeur5w.performance;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.InputType;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.ValueCallback;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import org.json.JSONArray;
import org.json.JSONObject;

public final class PerformanceActivity extends Activity {

  private ActiveSoundLink soundLink;
  private final BackgroundExit backgroundExit = new BackgroundExit();
  private final String uiSession = java.util.UUID.randomUUID().toString();
  private static final String PAGE = "file:///android_asset/dashboard.html";
  private static final long UI_PERIOD_NS = 50000000L;
  private final String dashboardHash =
    "#nperf-" + java.util.UUID.randomUUID().toString();
  private final String dashboardUrl = PAGE + dashboardHash;
  private final LatestUiBridge bridge = new LatestUiBridge(
    250000000L,
    2000000000L
  );
  private final UiPayload.Encoder payloadEncoder = new UiPayload.Encoder();
  private long documentIdentity, bridgeSubmissions, bridgeBusyTicks;
  private final Handler main = new Handler();
  private WebView screen;
  private FrameLayout viewport;
  private LiveClient client;
  private final UiPerformance uiPerf = new UiPerformance();
  private long nextUiDueNs = -1;
  private Runnable perfTimeout;
  private final ViewTreeObserver.OnDrawListener drawObserver =
    new ViewTreeObserver.OnDrawListener() {
      public void onDraw() {
        if (visible && !destroyed) uiPerf.draw(
          SystemClock.elapsedRealtimeNanos()
        );
      }
    };
  private final Rect visibleFrame = new Rect();
  private final int[] viewportOrigin = new int[2];
  private final ViewTreeObserver.OnGlobalLayoutListener viewportLayout =
    new ViewTreeObserver.OnGlobalLayoutListener() {
      public void onGlobalLayout() {
        fitViewport();
      }
    };
  private final Runnable viewportCheck = new Runnable() {
    public void run() {
      fitViewport();
    }
  };
  private DisplayPreferences displayPreferences;
  private Double brakeReferenceBar;
  private boolean requestThrottleStart;
  private long throttleReadyDeadline;
  private AlertDialog throttleDialog;
  private TextView throttleText;
  private boolean requestUsePage;
  private boolean visible, loaded, destroyed, waitingLease, exportPending, exporting;
  private int epoch;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    PanelKeyWindow.attach(getWindow());
    requestUsePage =
      getIntent() != null &&
      AutoSportService.AUTO.equals(getIntent().getAction());
    requestWindowFeature(Window.FEATURE_NO_TITLE);
    displayPreferences = new DisplayPreferences(
      getSharedPreferences("nperf_display", MODE_PRIVATE)
    );
    brakeReferenceBar = displayPreferences.brakeReference();
    WakeCapture.cancel(this);
    AutoSportService.ui(this, true);
    enterFullscreen();
    handleTraceIntent(getIntent());
    screen = new WebView(this);
    bridge.replaceDestroyedWebView(1);
    screen.setVisibility(View.INVISIBLE);
    screen.setBackgroundColor(0xff091016);
    screen.getSettings().setTextZoom(100);
    screen.getSettings().setJavaScriptEnabled(true);
    screen.getSettings().setBlockNetworkLoads(true);
    screen.getSettings().setAllowFileAccess(false);
    screen.getSettings().setAllowContentAccess(false);
    screen.getSettings().setAllowFileAccessFromFileURLs(false);
    screen.getSettings().setAllowUniversalAccessFromFileURLs(false);
    screen.getSettings().setJavaScriptCanOpenWindowsAutomatically(false);
    screen.getSettings().setSupportMultipleWindows(false);
    screen.setWebViewClient(
      new WebViewClient() {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
          if (visible) {
            if (
              "nperf://settings".equals(url) || "nperf://settings/".equals(url)
            ) settings();
            else if (
              "nperf://back".equals(url) || "nperf://back/".equals(url)
            ) onBackPressed();
            else if (
              "nperf://sound-power".equals(url) ||
              "nperf://sound-power/".equals(url)
            ) {
              if (soundLink != null) soundLink.toggle();
            } else if (
              "nperf://sound-settings".equals(url) ||
              "nperf://sound-settings/".equals(url)
            ) {
              if (soundLink != null) soundLink.openStudio();
            } else if (
              "nperf://brake-reference".equals(url) ||
              "nperf://brake-reference/".equals(url)
            ) brakeReferenceDialog();
          }
          return true;
        }

        @Override
        public void onPageStarted(
          WebView view,
          String url,
          android.graphics.Bitmap icon
        ) {
          loaded = false;
          bridge.suspend();
          stopUiPerformance();
          if (screen != null) screen.setVisibility(View.INVISIBLE);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
          if (destroyed || loaded || !dashboardUrl.equals(url)) return;
          loaded = true;
          applySelectedTheme();
          if (soundLink != null) soundLink.refresh();
          epoch++;
          bridge.documentReady(++documentIdentity, epoch);
          if (visible) resetUiPerformance();
        }
      }
    );
    viewport = new FrameLayout(this);
    viewport.setBackgroundColor(0xff091016);
    viewport.addView(
      screen,
      new FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
      )
    );
    setContentView(viewport);
    viewport.getViewTreeObserver().addOnGlobalLayoutListener(viewportLayout);
    viewport.getViewTreeObserver().addOnDrawListener(drawObserver);
    viewport.post(viewportCheck);
    screen.loadUrl(dashboardUrl);
    soundLink = new ActiveSoundLink(
      this,
      new ActiveSoundLink.Listener() {
        public void changed(String state, boolean enabled, String message) {
          if (
            !destroyed && visible && loaded && screen != null
          ) screen.evaluateJavascript(
            "window.NSound&&window.NSound.state(" +
              JSONObject.quote(state) +
              "," +
              enabled +
              "," +
              JSONObject.quote(message) +
              ");",
            null
          );
        }
      }
    );
  }

  private void enterFullscreen() {
    // Fill the display; the N logo uses the existing Activity back action.
    getWindow().clearFlags(
      WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN |
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS |
        WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS |
        WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
    );
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
    getWindow()
      .getDecorView()
      .setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN);
    if (viewport != null) viewport.post(viewportCheck);
  }

  private void fitViewport() {
    if (destroyed || viewport == null || screen == null) return;
    viewport.getWindowVisibleDisplayFrame(visibleFrame);
    viewport.getLocationOnScreen(viewportOrigin);
    ViewportBounds.Insets safe = ViewportBounds.intersection(
      viewportOrigin[0],
      viewportOrigin[1],
      viewport.getWidth(),
      viewport.getHeight(),
      visibleFrame.left,
      visibleFrame.top,
      visibleFrame.right,
      visibleFrame.bottom
    );
    if (safe == null) return;
    FrameLayout.LayoutParams params =
      (FrameLayout.LayoutParams) screen.getLayoutParams();
    if (
      params.leftMargin == safe.left &&
      params.topMargin == safe.top &&
      params.rightMargin == safe.right &&
      params.bottomMargin == safe.bottom
    ) return;
    params.setMargins(safe.left, safe.top, safe.right, safe.bottom);
    screen.setLayoutParams(params);
    uiDiagnostic("viewport_adjusted");
  }

  @Override
  public void onWindowFocusChanged(boolean hasFocus) {
    super.onWindowFocusChanged(hasFocus);
    UiForeground.focus(this, hasFocus);
    if (hasFocus) enterFullscreen();
    uiDiagnostic(hasFocus ? "ui_focused" : "ui_focus_lost");
  }

  private void uiDiagnostic(final String type) {
    final JSONObject data = new JSONObject();
    try {
      Intent intent = getIntent();
      String request =
        intent == null ? null : intent.getStringExtra(AutoSportService.REQUEST);
      data.put("pid", ModeTrace.pid());
      data.put("observed_ns", SystemClock.elapsedRealtimeNanos());
      data.put("UI_visible", visible);
      data.put("ui_session", uiSession);
      data.put("version", "1.0.36");
      if (viewport != null) {
        data.put("viewport_x", viewportOrigin[0]);
        data.put("viewport_y", viewportOrigin[1]);
        data.put("viewport_width", viewport.getWidth());
        data.put("viewport_height", viewport.getHeight());
        data.put("visible_frame_left", visibleFrame.left);
        data.put("visible_frame_top", visibleFrame.top);
        data.put("visible_frame_right", visibleFrame.right);
        data.put("visible_frame_bottom", visibleFrame.bottom);
        if (
          screen != null &&
          screen.getLayoutParams() instanceof FrameLayout.LayoutParams
        ) {
          FrameLayout.LayoutParams p =
            (FrameLayout.LayoutParams) screen.getLayoutParams();
          data.put("content_left_margin", p.leftMargin);
          data.put("content_top_margin", p.topMargin);
          data.put("content_right_margin", p.rightMargin);
          data.put("content_bottom_margin", p.bottomMargin);
        }
      }
      data.put("action", intent == null ? JSONObject.NULL : intent.getAction());
      data.put(
        "request_id",
        request == null
          ? JSONObject.NULL
          : request.substring(0, Math.min(96, request.length()))
      );
    } catch (Exception ignored) {}
    new Thread(
      new Runnable() {
        public void run() {
          AutoSportLog.event(PerformanceActivity.this, type, data);
        }
      },
      "sport-ui-log"
    ).start();
  }

  private void begin() {
    if (!visible || exporting || exportPending) return;
    if (screen != null) screen.setVisibility(View.INVISIBLE);
    resetUiPerformance();
    if (client != null) client.stop();
    client = new LiveClient(this);
    client.setBrakeReference(brakeReferenceBar);
    epoch++;
    if (loaded) bridge.resume(epoch);
    try {
      waitingLease = !client.start();
    } catch (RuntimeException e) {
      waitingLease = false;
      client.model.phase("연결 시작 실패");
    }
  }

  private void handleTraceIntent(Intent intent) {
    if (intent != null && intent.getBooleanExtra("wake_capture_arm", false)) {
      intent.removeExtra("wake_capture_arm");
      WakeCapture.arm(this);
    }
    if (
      intent != null && intent.getBooleanExtra(ModeTrace.START_EXTRA, false)
    ) {
      intent.removeExtra(ModeTrace.START_EXTRA);
      startModeTrace();
    }
    if (
      intent != null && intent.getBooleanExtra(ThrottleTrace.START_EXTRA, false)
    ) {
      intent.removeExtra(ThrottleTrace.START_EXTRA);
      if (ThrottleTrace.busy()) showThrottleDialog();
      else {
        requestThrottleStart = true;
        throttleReadyDeadline =
          SystemClock.elapsedRealtimeNanos() + 15000000000L;
      }
    }
  }

  private void startModeTrace() {
    if (ModeTrace.busy() || ThrottleTrace.busy()) return;
    AutoSportService.setEnabled(this, true);
    if (ModeTrace.start(this)) android.widget.Toast.makeText(
      this,
      "120초 모드 추적 시작 · SPORT 자동 표시 켜짐",
      android.widget.Toast.LENGTH_LONG
    ).show();
    AutoSportService.start(this, AutoSportService.CHECK);
  }

  private void beginThrottleProbe() {
    if (ModeTrace.busy()) {
      android.widget.Toast.makeText(
        this,
        "모드 추적 종료 후 스로틀 시험을 시작하세요",
        android.widget.Toast.LENGTH_LONG
      ).show();
      return;
    }
    if (!ThrottleTrace.busy()) {
      if (client == null || !client.throttleReady()) {
        android.widget.Toast.makeText(
          this,
          "차량 수신 준비 후 다시 시작하세요",
          android.widget.Toast.LENGTH_LONG
        ).show();
        return;
      }
      if (!client.startThrottleTrace()) {
        android.widget.Toast.makeText(
          this,
          "스로틀 기록 시작 상태를 확인하세요",
          android.widget.Toast.LENGTH_LONG
        ).show();
        return;
      }
    }
    showThrottleDialog();
  }

  private Button throttleMarker(String label, final String marker) {
    Button b = new Button(this);
    b.setText(label);
    b.setTextSize(13);
    b.setOnClickListener(
      new View.OnClickListener() {
        public void onClick(View v) {
          ThrottleTrace.marker(marker);
          refreshThrottleDialog();
        }
      }
    );
    return b;
  }

  private void refreshThrottleDialog() {
    if (throttleText == null) return;
    ThrottleTrace.ViewState state = ThrottleTrace.view();
    boolean collecting = ThrottleTrace.collecting(),
      stale =
        collecting && (state.lastRawAgeMs < 0 || state.lastRawAgeMs >= 1500);
    String raw =
        stale || state.latestRaw == null
          ? "—"
          : String.valueOf(state.latestRaw),
      pedal =
        stale || state.latestPedalRaw == null
          ? "—"
          : String.valueOf(state.latestPedalRaw);
    String candidate =
      stale || state.latestCandidate == null
        ? "—"
        : Float.toString(state.latestCandidate);
    throttleText.setText(
      state.status +
        "\n경과 " +
        state.elapsedSeconds +
        "초 · 남은 " +
        state.remainingSeconds +
        "초\n원시 후보: " +
        raw +
        " · 페달 원시: " +
        pedal +
        "\n후보 환산: " +
        candidate +
        " %\n기록 " +
        state.records +
        "건 · 누락 " +
        state.drops +
        "건\n" +
        (collecting
          ? "마지막 후보 도착: " +
            (state.lastRawAgeMs < 0 ? "—" : state.lastRawAgeMs + " ms 전")
          : "기록 종료 후에는 최종 수신값을 표시합니다")
    );
  }

  private final Runnable throttleDialogTick = new Runnable() {
    public void run() {
      if (
        destroyed ||
        !visible ||
        throttleDialog == null ||
        !throttleDialog.isShowing()
      ) return;
      refreshThrottleDialog();
      main.postDelayed(this, 250);
    }
  };

  private void showThrottleDialog() {
    if (destroyed) return;
    if (throttleDialog != null && throttleDialog.isShowing()) {
      refreshThrottleDialog();
      return;
    }
    LinearLayout panel = new LinearLayout(this);
    panel.setOrientation(LinearLayout.VERTICAL);
    int padding = (int) (12 * getResources().getDisplayMetrics().density);
    panel.setPadding(padding, padding, padding, padding);
    TextView explanation = new TextView(this);
    explanation.setTextSize(15);
    explanation.setText(
      "검증 전 후보 · 실제 스로틀 확정값 아님\nN 앱을 전면에 둔 채 P단 정차에서 관찰하세요.\n아래 버튼은 실제 조작 후 표식을 남깁니다."
    );
    panel.addView(explanation);
    throttleText = new TextView(this);
    throttleText.setTextSize(16);
    panel.addView(throttleText);
    LinearLayout actions = new LinearLayout(this);
    actions.setOrientation(LinearLayout.HORIZONTAL);
    panel.addView(actions);
    actions.addView(
      throttleMarker("공회전", "IDLE"),
      new LinearLayout.LayoutParams(
        0,
        LinearLayout.LayoutParams.WRAP_CONTENT,
        1
      )
    );
    actions.addView(
      throttleMarker("가볍게 밟음", "PEDAL_LIGHT"),
      new LinearLayout.LayoutParams(
        0,
        LinearLayout.LayoutParams.WRAP_CONTENT,
        1
      )
    );
    actions.addView(
      throttleMarker("페달 놓음", "PEDAL_RELEASE"),
      new LinearLayout.LayoutParams(
        0,
        LinearLayout.LayoutParams.WRAP_CONTENT,
        1
      )
    );
    LinearLayout loads = new LinearLayout(this);
    loads.setOrientation(LinearLayout.HORIZONTAL);
    panel.addView(loads);
    loads.addView(
      throttleMarker("에어컨 켜짐", "AC_ON"),
      new LinearLayout.LayoutParams(
        0,
        LinearLayout.LayoutParams.WRAP_CONTENT,
        1
      )
    );
    loads.addView(
      throttleMarker("에어컨 꺼짐", "AC_OFF"),
      new LinearLayout.LayoutParams(
        0,
        LinearLayout.LayoutParams.WRAP_CONTENT,
        1
      )
    );
    ScrollView scroll = new ScrollView(this);
    scroll.addView(panel);
    throttleDialog = new PanelDialogs(this)
      .setTitle("스로틀 후보 · 120초 시험")
      .setView(scroll)
      .setPositiveButton("닫기", null)
      .setNegativeButton(
        "기록 중지",
        new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int which) {
            ThrottleTrace.stop("user_stop");
          }
        }
      )
      .create();
    final AlertDialog owned = throttleDialog;
    owned.setOnDismissListener(
      new DialogInterface.OnDismissListener() {
        public void onDismiss(DialogInterface d) {
          if (throttleDialog == owned) {
            main.removeCallbacks(throttleDialogTick);
            throttleText = null;
            throttleDialog = null;
          }
        }
      }
    );
    owned.show();
    refreshThrottleDialog();
    main.removeCallbacks(throttleDialogTick);
    main.postDelayed(throttleDialogTick, 250);
  }

  private void traceMenu() {
    new PanelDialogs(this)
      .setTitle(ModeTrace.status())
      .setItems(
        new String[] {
          "120초 통합 추적 시작 (SPORT 자동 표시 켜짐)",
          "계기판 ECO 기록",
          "계기판 COMFORT 기록",
          "계기판 SPORT 기록",
          "표시 불일치 기록",
          "추적 중지",
          "다음 재시동 120초 추적 예약",
        },
        new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int which) {
            if (which == 6) {
              WakeCapture.arm(PerformanceActivity.this);
              android.widget.Toast.makeText(
                PerformanceActivity.this,
                "다음 화면 꺼짐·복귀/부팅의 120초 추적 예약 (30분 이내)",
                android.widget.Toast.LENGTH_LONG
              ).show();
            } else if (which == 0) startModeTrace();
            else if (which == 5) ModeTrace.stop();
            else ModeTrace.marker(
              which == 1
                ? "ECO"
                : which == 2
                  ? "COMFORT"
                  : which == 3
                    ? "SPORT"
                    : "MISMATCH"
            );
          }
        }
      )
      .setNegativeButton("닫기", null)
      .show();
  }

  private void applySelectedTheme() {
    ThemePalette t = ThemePalette.load(this);
    if (screen != null) {
      screen.setBackgroundColor(t.background);
      if (loaded) screen.evaluateJavascript(
        "window.NTheme&&window.NTheme.apply(" + JSONObject.quote(t.id) + ");",
        null
      );
    }
    if (viewport != null) viewport.setBackgroundColor(t.background);
  }

  private void themePicker() {
    ThemePicker.show(
      this,
      new Runnable() {
        public void run() {
          applySelectedTheme();
          settings();
        }
      }
    );
  }

  private void settings() {
    new PanelDialogs(this)
      .setTitle("N 퍼포먼스 대시 설정")
      .setItems(
        new String[] {
          "테마 · " + ThemePalette.load(this).name,
          "다시 연결",
          "연결 정보",
          "브레이크 100% 기준",
          "SPORT 자동 표시: " +
            (AutoSportService.enabled(this) ? "켜짐" : "꺼짐"),
          "진단 로그 내보내기",
          "앱 닫기",
        },
        new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int which) {
            if (which == 0) themePicker();
            else if (which == 1) begin();
            else if (which == 2) {
              LiveModel.Snapshot s =
                client == null
                  ? null
                  : client.model.snapshot(SystemClock.elapsedRealtimeNanos());
              new PanelDialogs(PerformanceActivity.this)
                .setTitle("연결 정보")
                .setMessage(
                  (s == null ? "연결 대기" : s.status) +
                    "\nV039 · 3.0 LPI\n초기 표시: COMFORT · 실제 모드 수신 후 갱신\n자동 모드: ECO·COMFORT D1~D6 / SPORT S1~S6\n수동 모드: 수신한 1~6단\n냉각수: 별도 수신 경로와 값 대조 확인\n변속기·엔진오일: 단위·유효성 추가 확인 중\n공통 상단: 배터리 전압\n타이어 공기압\n타이어 네 바퀴 위치 사용자 실차 확인 완료\n스티어링 휠: 주행 모드 연동 표시\nRPM 게이지 상한: 6,500\n변속 표시: 4,500 주의 / 6,000 빨강 / 6,200 점멸\nTHROTTLE: 가속페달 조작량\n조향각\n조향 표시: 왼쪽− / 오른쪽+, 영점 보정 없음\n종·횡G·브레이크 압력 참고값\n차량 그림 후미등: 압력 1 bar 이상 연동 표시\n공개규격 환산·검증 중, 경사 성분·영점 보정 없음\nSPORT 자동 표시: " +
                    (AutoSportService.enabled(PerformanceActivity.this)
                      ? "켜짐"
                      : "꺼짐") +
                    "\n" +
                    AutoSportService.status() +
                    "\n앱 버전: 1.0.36"
                )
                .setPositiveButton("확인", null)
                .show();
            } else if (which == 3) brakeReferenceDialog();
            else if (which == 4) {
              AutoSportService.setEnabled(
                PerformanceActivity.this,
                !AutoSportService.enabled(PerformanceActivity.this)
              );
              AutoSportService.ui(PerformanceActivity.this, true);
            } else if (which == 5) {
              if (ModeTrace.busy() || ThrottleTrace.busy()) {
                new PanelDialogs(PerformanceActivity.this)
                  .setMessage(
                    "추적 종료 후 내보내세요. 종료 시 추적 로그는 자동 복사됩니다."
                  )
                  .setPositiveButton("확인", null)
                  .show();
              } else {
                exportPending = true;
                waitingLease = false;
                if (client != null) client.stop();
              }
            } else if (which == 6) finish();
          }
        }
      )
      .setNegativeButton("닫기", null)
      .show();
  }

  private boolean saveBrakeReference(Double value) {
    if (!displayPreferences.saveBrakeReference(value)) return false;
    brakeReferenceBar = value;
    if (client != null) client.setBrakeReference(value);
    return true;
  }

  private void brakeReferenceDialog() {
    final PanelDialogs themedBuilder = new PanelDialogs(this);
    final EditText input = new EditText(themedBuilder.getContext());
    input.setSingleLine(true);
    input.setInputType(
      InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
    );
    if (brakeReferenceBar != null) input.setText(
      Double.toString(brakeReferenceBar)
    );
    input.setSelectAllOnFocus(true);
    input.setHint("164 bar");
    final AlertDialog dialog = themedBuilder
      .setTitle("브레이크 100% 기준 (bar)")
      .setMessage(
        "압력비율 = 현재 압력 ÷ 기준 압력 × 100\n표시용 기준이며 실제 페달 위치·차량 최대 압력이 아닙니다.\n설정 범위: 0.1~409.4 bar"
      )
      .setView(input)
      .setPositiveButton("저장", null)
      .setNegativeButton("취소", null)
      .setNeutralButton("기준 해제", null)
      .create();
    dialog.setOnShowListener(
      new DialogInterface.OnShowListener() {
        public void onShow(DialogInterface shown) {
          dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(
            new View.OnClickListener() {
              public void onClick(View v) {
                Double value = PressureRatio.parseReference(
                  input.getText().toString()
                );
                if (value == null) {
                  input.setError("0.1~409.4 사이의 bar를 입력하세요");
                  return;
                }
                if (!saveBrakeReference(value)) {
                  input.setError("기준 저장 실패 · 다시 시도하세요");
                  return;
                }
                dialog.dismiss();
              }
            }
          );
          dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(
            new View.OnClickListener() {
              public void onClick(View v) {
                if (!saveBrakeReference(null)) {
                  input.setError("기준 저장 실패 · 다시 시도하세요");
                  return;
                }
                dialog.dismiss();
              }
            }
          );
        }
      }
    );
    dialog.show();
  }

  private void export() {
    if (!LiveClient.beginExport()) {
      exportPending = true;
      return;
    }
    exportPending = false;
    exporting = true;
    new Thread(
      new Runnable() {
        public void run() {
          String message;
          try {
            File target = LiveLog.export(PerformanceActivity.this);
            message = "복사·해시 확인 완료\n" + target.getAbsolutePath();
          } catch (Exception e) {
            message = "진단 내보내기 실패\n" + e.getClass().getSimpleName();
          }
          LiveClient.endExport();
          final String result = message;
          main.post(
            new Runnable() {
              public void run() {
                exporting = false;
                if (destroyed) return;
                if (visible) {
                  new PanelDialogs(PerformanceActivity.this)
                    .setTitle("진단 로그")
                    .setMessage(result)
                    .setPositiveButton("확인", null)
                    .show();
                  begin();
                }
              }
            }
          );
        }
      },
      "performance-own-log-export"
    ).start();
  }

  private void resetUiPerformance() {
    if (perfTimeout != null) {
      main.removeCallbacks(perfTimeout);
      perfTimeout = null;
    }
    uiPerf.reset(SystemClock.elapsedRealtimeNanos());
    nextUiDueNs = -1;
  }

  private void stopUiPerformance() {
    if (perfTimeout != null) {
      main.removeCallbacks(perfTimeout);
      perfTimeout = null;
    }
    uiPerf.stop();
    nextUiDueNs = -1;
  }

  private void finishUiSample(
    final UiPerformance.Sample sample,
    String reply,
    String reason
  ) {
    long arrived = SystemClock.elapsedRealtimeNanos();
    if (!uiPerf.complete(sample)) return;
    if (perfTimeout != null) {
      main.removeCallbacks(perfTimeout);
      perfTimeout = null;
    }
    if (destroyed || !visible || sample.epoch != epoch) return;
    boolean replied = "reply".equals(reason) || "late_reply".equals(reason);
    String state = reason;
    Object accepted = JSONObject.NULL,
      jsMs = JSONObject.NULL,
      frameDelay = JSONObject.NULL,
      frameId = JSONObject.NULL,
      modeLabel = JSONObject.NULL,
      modeEvent = JSONObject.NULL,
      modeReplyAge = JSONObject.NULL;
    if (replied) try {
      JSONArray value = new JSONArray(reply);
      accepted = value.getBoolean(0);
      double ms = value.getDouble(1);
      if (!Double.isNaN(ms) && !Double.isInfinite(ms) && ms >= 0) jsMs = ms;
      else state = "invalid_reply";
      JSONObject probe = value.optJSONObject(2);
      if (probe != null) {
        double delay = probe.optDouble("callback_delay_ms", -1);
        long id = probe.optLong("id", -1);
        if (
          !Double.isNaN(delay) &&
          !Double.isInfinite(delay) &&
          delay >= 0 &&
          id >= 0
        ) {
          frameDelay = delay;
          frameId = id;
        }
        String label = probe.optString("mode", "");
        if (
          "ECO".equals(label) ||
          "COMFORT".equals(label) ||
          "SPORT".equals(label)
        ) modeLabel = label;
        double event = probe.optDouble("mode_event_elapsed_ms", -1);
        if (!Double.isNaN(event) && !Double.isInfinite(event) && event >= 0) {
          modeEvent = event;
          double age = arrived / 1000000.0 - event;
          if (age >= 0) modeReplyAge = age;
        }
      }
    } catch (Exception error) {
      state = "invalid_reply";
    }
    if ("late_reply".equals(reason)) state = "late_reply";
    final JSONObject info = new JSONObject();
    try {
      info.put("version", "1.0.36");
      info.put("ui_session", uiSession);
      info.put("epoch", sample.epoch);
      info.put("sample_id", sample.id);
      info.put("observed_ns", sample.at);
      info.put("UI_visible", visible);
      info.put("window_focus_at_submit", sample.windowFocus);
      info.put("window_focus_at_reply", hasWindowFocus());
      info.put("window_ms", sample.windowNs / 1000000.0);
      info.put("ui_ticks", sample.ticks);
      info.put("native_draw_callbacks", sample.draws);
      info.put("max_tick_gap_ms", sample.maxTickGapNs / 1000000.0);
      info.put("max_draw_callback_gap_ms", sample.maxDrawGapNs / 1000000.0);
      info.put("max_main_queue_late_ms", sample.maxQueueLateNs / 1000000.0);
      info.put(
        "max_main_work_ms",
        Math.max(sample.previousMaxWorkNs, Math.max(0, sample.mainWorkNs)) /
          1000000.0
      );
      info.put(
        "sample_main_work_ms",
        sample.mainWorkNs < 0 ? JSONObject.NULL : sample.mainWorkNs / 1000000.0
      );
      info.put(
        "snapshot_including_lock_ms",
        sample.snapshotNs < 0 ? JSONObject.NULL : sample.snapshotNs / 1000000.0
      );
      info.put(
        "display_pack_including_lock_ms",
        sample.packNs < 0 ? JSONObject.NULL : sample.packNs / 1000000.0
      );
      info.put(
        "json_serialize_ms",
        sample.serializeNs < 0
          ? JSONObject.NULL
          : sample.serializeNs / 1000000.0
      );
      info.put(
        "evaluate_call_ms",
        sample.dispatchNs < 0 ? JSONObject.NULL : sample.dispatchNs / 1000000.0
      );
      info.put(
        "reply_observed",
        replied
          ? Boolean.TRUE
          : "reply_timeout".equals(reason)
            ? Boolean.FALSE
            : JSONObject.NULL
      );
      info.put(
        "reply_wait_ms",
        sample.submittedNs < 0 || arrived < sample.submittedNs
          ? JSONObject.NULL
          : (arrived - sample.submittedNs) / 1000000.0
      );
      info.put("js_update_ms_excludes_paint", jsMs);
      info.put("js_frame_callback_delay_ms", frameDelay);
      info.put("js_frame_probe_id", frameId);
      info.put("js_frame_callback_is_paint_measurement", false);
      info.put("js_drive_mode_label", modeLabel);
      info.put("js_mode_event_elapsed_ms", modeEvent);
      info.put("mode_event_to_reply_ms", modeReplyAge);
      info.put("mode_event_to_reply_is_event_age", true);
      info.put("render_accepted", accepted);
      info.put("payload_chars", sample.payloadChars);
      info.put("result", state);
      info.put("UI_schedule", "fixed_start_skip_missed");
      info.put("bridge_submissions", bridgeSubmissions);
      info.put("bridge_busy_ticks", bridgeBusyTicks);
      info.put("bridge_replaced_frames", bridge.replacedFrames());
      info.put("bridge_dropped_old_frames", bridge.droppedOldFrames());
      info.put("bridge_in_flight", bridge.hasInFlight());
      info.put("bridge_timeout_blocked", bridge.blockedByTimeout());
    } catch (Exception ignored) {}
    new Thread(
      new Runnable() {
        public void run() {
          AutoSportLog.event(PerformanceActivity.this, "ui_performance", info);
        }
      },
      "ui-performance-log"
    ).start();
  }

  private boolean replyAccepted(String value, boolean sampled) {
    if (!sampled) return "true".equals(value);
    try {
      return new JSONArray(value).getBoolean(0);
    } catch (Exception ignored) {
      return false;
    }
  }

  /** All data and clear evaluations share one physical pending slot. */
  private boolean dispatchBridge(final UiPerformance.Sample sample) {
    if (destroyed || screen == null) return false;
    final LatestUiBridge.Request request = bridge.take(
      SystemClock.elapsedRealtimeNanos()
    );
    if (request == null) return false;
    final boolean sampled = sample != null && !request.clear;
    String body = request.clear
      ? "window.GrandeurLive?(window.GrandeurLive.clear(),true):false"
      : sampled
        ? UiPerformance.script(request.payload)
        : "window.GrandeurLive&&window.GrandeurLive.render(" +
          request.payload +
          ")";
    final boolean traced = ModeTrace.collecting();
    if (traced) {
      ModeTrace.submit(uiSession, request, visible, hasWindowFocus());
      body = ModeTrace.script(body);
    }
    // The fragment is generated locally and fences a retired WebView/document.
    String script = LatestUiBridge.documentScript(dashboardHash, body);
    long submitted = SystemClock.elapsedRealtimeNanos();
    if (sampled) {
      sample.submittedNs = submitted;
      sample.windowFocus = hasWindowFocus();
    }
    bridgeSubmissions++;
    try {
      screen.evaluateJavascript(
        script,
        new ValueCallback<String>() {
          public void onReceiveValue(String value) {
            LatestUiBridge.Ack ack = bridge.acknowledge(
              request,
              SystemClock.elapsedRealtimeNanos()
            );
            if (traced) value = ModeTrace.reply(
              uiSession,
              request,
              value,
              ack.name(),
              visible,
              hasWindowFocus()
            );
            if (
              !destroyed &&
              visible &&
              ack == LatestUiBridge.Ack.CURRENT &&
              !request.clear &&
              replyAccepted(value, sampled) &&
              screen != null
            ) screen.setVisibility(View.VISIBLE);
            if (sampled && ack != LatestUiBridge.Ack.UNKNOWN) finishUiSample(
              sample,
              value,
              ack == LatestUiBridge.Ack.LATE ? "late_reply" : "reply"
            );
          }
        }
      );
      if (sampled) {
        sample.dispatchNs = SystemClock.elapsedRealtimeNanos() - submitted;
        if (!sample.completed) {
          perfTimeout = new Runnable() {
            public void run() {
              bridge.observeTimeout(SystemClock.elapsedRealtimeNanos());
              finishUiSample(sample, null, "reply_timeout");
            }
          };
          main.postDelayed(perfTimeout, UiPerformance.ACK_TIMEOUT_MS);
        }
      }
    } catch (RuntimeException failure) {
      // Do not assume a throwing dispatch left the renderer queue empty.
      bridge.observeTimeout(submitted + 2000000000L);
      if (sampled) finishUiSample(sample, null, "dispatch_failure");
      uiDiagnostic("ui_bridge_dispatch_failure");
    }
    return true;
  }

  private final Runnable update = new Runnable() {
    public void run() {
      if (!visible || destroyed) return;
      long tickStart = SystemClock.elapsedRealtimeNanos();
      bridge.observeTimeout(tickStart);
      if (requestThrottleStart) {
        if (client != null && client.throttleReady()) {
          requestThrottleStart = false;
          beginThrottleProbe();
        } else if (tickStart >= throttleReadyDeadline) {
          requestThrottleStart = false;
          android.widget.Toast.makeText(
            PerformanceActivity.this,
            "차량 수신 준비를 확인한 뒤 다시 시작하세요",
            android.widget.Toast.LENGTH_LONG
          ).show();
        }
      }
      final UiPerformance.Sample sample =
        loaded && screen != null
          ? uiPerf.begin(tickStart, nextUiDueNs, epoch)
          : null;
      boolean dispatched = false;
      if (exportPending && !LiveClient.workerActive()) export();
      else if (
        waitingLease &&
        !LiveClient.workerActive() &&
        !exporting &&
        !exportPending
      ) {
        waitingLease = false;
        if (client != null) client.start();
      }
      if (loaded && screen != null) {
        requestUsePage = false; // Exactly one page; no additional JS call is needed.
        long ticket = bridge.generationToken(),
          capturedNs = SystemClock.elapsedRealtimeNanos(),
          wall = System.currentTimeMillis();
        LiveModel.Snapshot snapshot =
          client == null
            ? new LiveModel().snapshot(capturedNs)
            : client.model.snapshot(capturedNs);
        long snapshotEnd =
          sample == null ? 0 : SystemClock.elapsedRealtimeNanos();
        UiPayload.ModeState mode = client == null ? null : client.uiMode();
        long packEnd = sample == null ? 0 : SystemClock.elapsedRealtimeNanos();
        String payload = payloadEncoder.encode(
          snapshot,
          brakeReferenceBar,
          mode,
          epoch,
          wall
        );
        if (sample != null) {
          long encoded = SystemClock.elapsedRealtimeNanos();
          sample.snapshotNs = snapshotEnd - capturedNs;
          sample.packNs = packEnd - snapshotEnd;
          sample.serializeNs = encoded - packEnd;
          sample.payloadChars = payload.length();
          sample.windowFocus = hasWindowFocus();
        }
        bridge.offer(ticket, epoch, capturedNs, payload);
        dispatched = dispatchBridge(sample);
        if (!dispatched) bridgeBusyTicks++;
      }
      long end = SystemClock.elapsedRealtimeNanos();
      uiPerf.end(tickStart, end, sample);
      if (sample != null && !dispatched) finishUiSample(
        sample,
        null,
        "bridge_busy"
      );
      long due = LatestUiBridge.nextTickNs(
        tickStart,
        nextUiDueNs,
        end,
        UI_PERIOD_NS
      );
      nextUiDueNs = due;
      main.postDelayed(this, Math.max(1L, (due - end + 999999L) / 1000000L));
    }
  };

  @Override
  protected void onResume() {
    super.onResume();
    enterFullscreen();
    visible = true;
    ModeScreenRuntime.resume(this);
    if (soundLink != null) soundLink.resume();
    if (throttleDialog != null && throttleDialog.isShowing()) main.post(
      throttleDialogTick
    );
    UiForeground.resume(this, hasWindowFocus());
    resetUiPerformance();
    uiDiagnostic("ui_resumed");
    AutoSportService.ui(this, true);
    if (screen != null) screen.onResume();
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    if (!exporting && !exportPending) begin();
    main.removeCallbacks(update);
    main.post(update);
  }

  @Override
  protected void onPause() {
    if (soundLink != null) soundLink.pause();
    requestThrottleStart = false;
    if (client != null) ThrottleTrace.stop(client, "activity_hidden");
    main.removeCallbacks(throttleDialogTick);
    visible = false;
    ModeScreenRuntime.pause(this);
    UiForeground.pause(this);
    stopUiPerformance();
    uiDiagnostic("ui_paused");
    AutoSportService.ui(this, false);
    waitingLease = false;
    main.removeCallbacks(update);
    if (client != null) client.stop();
    bridge.pauseWithClear(epoch, SystemClock.elapsedRealtimeNanos(), "");
    if (screen != null) {
      screen.setVisibility(View.INVISIBLE);
      if (loaded) dispatchBridge(null);
      screen.onPause();
    }
    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    super.onPause();
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    handleTraceIntent(intent);
    uiDiagnostic("ui_new_intent");
    if (
      intent != null && AutoSportService.AUTO.equals(intent.getAction())
    ) requestUsePage = true;
  }

  private final BackgroundExit.Host exitHost = new BackgroundExit.Host() {
    public boolean visible() {
      return !destroyed && PerformanceActivity.this.visible;
    }

    public boolean prepare() {
      return AutoSportService.start(
        PerformanceActivity.this,
        AutoSportService.HIDDEN
      );
    }

    public boolean checkpoint(final Runnable done) {
      return ModeTrace.checkpoint(
        new Runnable() {
          public void run() {
            main.post(done);
          }
        }
      );
    }

    public void hide() {
      boolean moved = moveTaskToBack(true);
      event(moved ? "task_moved_to_back" : "task_move_failed");
      if (!moved) failed();
    }

    public void finish() {
      PerformanceActivity.this.finish();
    }

    public void failed() {
      android.widget.Toast.makeText(
        PerformanceActivity.this,
        "화면 이동 준비 확인 필요 · 잠시 뒤 다시 누르세요",
        android.widget.Toast.LENGTH_LONG
      ).show();
    }

    public void event(String why) {
      ModeTrace.event(
        "background_exit",
        ModeTrace.info(
          "reason",
          why,
          "pid",
          ModeTrace.pid(),
          "ui_session",
          uiSession,
          "enabled",
          AutoSportService.enabled(PerformanceActivity.this)
        )
      );
    }
  };

  @Override
  public void onBackPressed() {
    backgroundExit.leave(
      exitHost,
      AutoSportService.enabled(this) || ModeTrace.busy(),
      ModeTrace.collecting()
    );
    main.postDelayed(
      new Runnable() {
        public void run() {
          backgroundExit.timeout(exitHost);
        }
      },
      5000
    );
  }

  @Override
  protected void onDestroy() {
    if (soundLink != null) soundLink.pause();
    main.removeCallbacks(throttleDialogTick);
    if (throttleDialog != null) throttleDialog.dismiss();
    backgroundExit.destroy();
    destroyed = true;
    visible = false;
    ModeScreenRuntime.destroy(this);
    UiForeground.destroy(this);
    bridge.suspend();
    stopUiPerformance();
    main.removeCallbacks(update);
    if (viewport != null) {
      viewport.removeCallbacks(viewportCheck);
      ViewTreeObserver observer = viewport.getViewTreeObserver();
      if (observer.isAlive()) {
        observer.removeOnGlobalLayoutListener(viewportLayout);
        observer.removeOnDrawListener(drawObserver);
      }
    }
    if (client != null) client.stop();
    if (screen != null) {
      screen.stopLoading();
      screen.loadUrl("about:blank");
      screen.destroy();
      screen = null;
    }
    viewport = null;
    super.onDestroy();
  }
}
