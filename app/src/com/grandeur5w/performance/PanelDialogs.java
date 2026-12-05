package com.grandeur5w.performance;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

/** Dialogs own a separate Window; their EditText/list must also yield OEM panel keys. */
final class PanelDialogs extends AlertDialog.Builder {

  private final int BACKGROUND, ROW, BORDER, ACCENT, TEXT;

  private static int theme(Context context) {
    int theme = context
      .getResources()
      .getIdentifier(
        ThemePalette.load(context).style,
        "style",
        context.getPackageName()
      );
    return theme == 0 ? android.R.style.Theme_Holo_Dialog : theme;
  }

  PanelDialogs(Context context) {
    super(context, theme(context));
    ThemePalette t = ThemePalette.load(context);
    BACKGROUND = t.background;
    ROW = t.panel;
    BORDER = t.line;
    ACCENT = t.accent;
    TEXT = t.text;
  }

  private int dp(int value) {
    return Math.round(
      value * getContext().getResources().getDisplayMetrics().density
    );
  }

  private GradientDrawable surface(int color, int border) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(6));
    d.setStroke(dp(1), border);
    return d;
  }

  private Drawable rowSurface(int color, boolean focused) {
    if (focused) {
      GradientDrawable d = new GradientDrawable();
      d.setColor(color);
      d.setStroke(dp(1), ACCENT);
      return d;
    }
    LayerDrawable d = new LayerDrawable(new Drawable[] {
      new ColorDrawable(BORDER),
      new ColorDrawable(color),
    });
    d.setLayerInset(1, 0, 0, 0, dp(1));
    return d;
  }

  @Override
  public PanelDialogs setTitle(CharSequence title) {
    TextView v = new TextView(getContext());
    v.setText(title);
    v.setTextColor(ACCENT);
    v.setTextSize(20);
    v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    v.setPadding(dp(20), dp(14), dp(20), dp(12));
    v.setBackgroundColor(BACKGROUND);
    super.setCustomTitle(v);
    return this;
  }

  @Override
  public PanelDialogs setItems(
    CharSequence[] items,
    DialogInterface.OnClickListener listener
  ) {
    final CharSequence[] labels = items.clone();
    ArrayAdapter<CharSequence> rows = new ArrayAdapter<CharSequence>(
      getContext(),
      android.R.layout.simple_list_item_1,
      labels
    ) {
      @Override
      public View getView(int position, View reusable, ViewGroup parent) {
        TextView row = (TextView) super.getView(position, reusable, parent);
        row.setTextColor(TEXT);
        row.setTextSize(18);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(dp(48));
        row.setPadding(dp(20), dp(10), dp(20), dp(10));
        // Let large font settings wrap while keeping the standard 48dp touch target.
        ViewGroup.LayoutParams params = row.getLayoutParams();
        if (params != null) {
          params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
          row.setLayoutParams(params);
        }
        StateListDrawable states = new StateListDrawable();
        states.addState(
          new int[] { android.R.attr.state_pressed },
          rowSurface(BORDER, false)
        );
        states.addState(
          new int[] { android.R.attr.state_focused },
          rowSurface(ROW, true)
        );
        states.addState(new int[] {}, rowSurface(ROW, false));
        row.setBackground(states);
        return row;
      }
    };
    super.setAdapter(rows, listener);
    return this;
  }

  @Override
  public AlertDialog create() {
    AlertDialog dialog = super.create();
    if (dialog.getWindow() != null) dialog
      .getWindow()
      .setBackgroundDrawable(surface(BACKGROUND, BORDER));
    PanelKeyWindow.attach(dialog.getWindow());
    return dialog;
  }

  @Override
  public AlertDialog show() {
    AlertDialog dialog = create();
    dialog.show();
    return dialog;
  }
}
