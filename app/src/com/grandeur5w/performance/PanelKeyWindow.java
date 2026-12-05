package com.grandeur5w.performance;

import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/** V039 panel shortcuts must remain unhandled by this app's WebView/dialog views. */
final class PanelKeyWindow implements Window.Callback {

  private final Window.Callback next;

  private PanelKeyWindow(Window.Callback next) {
    this.next = next;
  }

  static void attach(Window window) {
    if (window == null) return;
    Window.Callback callback = window.getCallback();
    if (
      callback != null && !(callback instanceof PanelKeyWindow)
    ) window.setCallback(new PanelKeyWindow(callback));
  }

  // Exact extended KeyEvent values from this V039 framework, not standard API19 constants.
  static String shortcut(int code) {
    switch (code) {
      case 251:
        return "MEDIA";
      case 252:
        return "RADIO";
      case 253:
        return "DMB";
      case 254:
        return "MODE_MEDIA";
      case 255:
        return "NAVI";
      case 256:
        return "FM";
      case 257:
        return "AM";
      case 260:
        return "MAP";
      case 261:
        return "DEST";
      case 262:
        return "PHONE";
      case 267:
        return "SETUP";
      case 271:
        return "APPS";
      case 272:
        return "HOME";
      case 273:
        return "MYMENU";
      case 279:
        return "CUSTOM";
      default:
        return null;
    }
  }

  private boolean yieldToSystem(KeyEvent event, String path) {
    String name = event == null ? null : shortcut(event.getKeyCode());
    if (name == null) return false;
    if (ModeTrace.collecting() && event.getRepeatCount() <= 1) ModeTrace.event(
      "panel_key_yield",
      ModeTrace.info(
        "shortcut",
        name,
        "key_code",
        event.getKeyCode(),
        "action",
        event.getAction(),
        "flags",
        event.getFlags(),
        "device_id",
        event.getDeviceId(),
        "repeat_count",
        event.getRepeatCount(),
        "window_path",
        path,
        "app_handled",
        false
      )
    );
    return true;
  }

  @Override
  public boolean dispatchKeyEvent(KeyEvent event) {
    // False reaches OEM handleFallbackEvent(event,isViewHandled=false).
    // Never synthesize a key, shortcut broadcast or replacement app launch.
    if (yieldToSystem(event, "dispatchKeyEvent")) return false;
    return next.dispatchKeyEvent(event);
  }

  @Override
  public boolean dispatchKeyShortcutEvent(KeyEvent event) {
    if (yieldToSystem(event, "dispatchKeyShortcutEvent")) return false;
    return next.dispatchKeyShortcutEvent(event);
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent e) {
    return next.dispatchTouchEvent(e);
  }

  @Override
  public boolean dispatchTrackballEvent(MotionEvent e) {
    return next.dispatchTrackballEvent(e);
  }

  @Override
  public boolean dispatchGenericMotionEvent(MotionEvent e) {
    return next.dispatchGenericMotionEvent(e);
  }

  @Override
  public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent e) {
    return next.dispatchPopulateAccessibilityEvent(e);
  }

  @Override
  public View onCreatePanelView(int f) {
    return next.onCreatePanelView(f);
  }

  @Override
  public boolean onCreatePanelMenu(int f, Menu m) {
    return next.onCreatePanelMenu(f, m);
  }

  @Override
  public boolean onPreparePanel(int f, View v, Menu m) {
    return next.onPreparePanel(f, v, m);
  }

  @Override
  public boolean onMenuOpened(int f, Menu m) {
    return next.onMenuOpened(f, m);
  }

  @Override
  public boolean onMenuItemSelected(int f, MenuItem m) {
    return next.onMenuItemSelected(f, m);
  }

  @Override
  public void onWindowAttributesChanged(WindowManager.LayoutParams p) {
    next.onWindowAttributesChanged(p);
  }

  @Override
  public void onContentChanged() {
    next.onContentChanged();
  }

  @Override
  public void onWindowFocusChanged(boolean f) {
    next.onWindowFocusChanged(f);
  }

  @Override
  public void onAttachedToWindow() {
    next.onAttachedToWindow();
  }

  @Override
  public void onDetachedFromWindow() {
    next.onDetachedFromWindow();
  }

  @Override
  public void onPanelClosed(int f, Menu m) {
    next.onPanelClosed(f, m);
  }

  @Override
  public boolean onSearchRequested() {
    return next.onSearchRequested();
  }

  @Override
  public ActionMode onWindowStartingActionMode(ActionMode.Callback c) {
    return next.onWindowStartingActionMode(c);
  }

  @Override
  public void onActionModeStarted(ActionMode m) {
    next.onActionModeStarted(m);
  }

  @Override
  public void onActionModeFinished(ActionMode m) {
    next.onActionModeFinished(m);
  }
}
