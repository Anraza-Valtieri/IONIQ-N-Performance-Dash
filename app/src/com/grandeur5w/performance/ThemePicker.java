package com.grandeur5w.performance;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.InputStream;

/** Five bundled previews; no network, vehicle request or WebView recreation. */
final class ThemePicker {

  private static int dp(Context c, int n) {
    return Math.round(n * c.getResources().getDisplayMetrics().density);
  }

  static void show(final Activity activity, final Runnable applied) {
    final ThemePalette selected = ThemePalette.load(activity);
    PanelDialogs builder = new PanelDialogs(activity);
    Context c = builder.getContext();
    ScrollView scroll = new ScrollView(c);
    LinearLayout grid = new LinearLayout(c);
    grid.setOrientation(LinearLayout.VERTICAL);
    grid.setPadding(dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
    scroll.addView(grid);
    final AlertDialog[] owner = new AlertDialog[1];
    for (int row = 0; row < 2; row++) {
      LinearLayout line = new LinearLayout(c);
      grid.addView(line, new LinearLayout.LayoutParams(-1, -2));
      for (int col = 0; col < 3; col++) {
        int index = row * 3 + col;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4));
        if (index >= ThemePalette.ALL.length) {
          line.addView(new View(c), lp);
          continue;
        }
        final ThemePalette theme = ThemePalette.ALL[index];
        boolean active = selected.id.equals(theme.id);
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(selected.panel);
        bg.setCornerRadius(dp(c, 4));
        bg.setStroke(
          dp(c, active ? 2 : 1),
          active ? selected.accent : selected.line
        );
        card.setBackground(bg);
        ImageView image = new ImageView(c);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setContentDescription(theme.name + " 미리보기");
        try {
          InputStream in = activity
            .getAssets()
            .open("theme-previews/" + theme.id + ".png");
          try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 4;
            Bitmap bitmap = BitmapFactory.decodeStream(in, null, options);
            image.setImageBitmap(bitmap);
          } finally {
            in.close();
          }
        } catch (java.io.IOException ignored) {}
        card.addView(image, new LinearLayout.LayoutParams(-1, dp(c, 92)));
        TextView title = new TextView(c);
        title.setText((active ? "✓ " : "") + theme.name);
        title.setTextSize(18);
        title.setTextColor(active ? selected.accent : selected.text);
        title.setGravity(android.view.Gravity.CENTER);
        title.setMinHeight(dp(c, 36));
        card.addView(title);
        card.setFocusable(true);
        card.setClickable(true);
        card.setContentDescription(
          theme.name + (active ? ", 선택됨" : ", 적용")
        );
        card.setOnClickListener(
          new View.OnClickListener() {
            public void onClick(View v) {
              if (!ThemePalette.save(activity, theme.id)) {
                Toast.makeText(
                  activity,
                  "테마 저장 실패 · 다시 선택해 주세요",
                  Toast.LENGTH_SHORT
                ).show();
                return;
              }
              owner[0].dismiss();
              applied.run();
            }
          }
        );
        line.addView(card, lp);
      }
    }
    owner[0] = builder
      .setTitle("테마 선택")
      .setView(scroll)
      .setNegativeButton("닫기", null)
      .create();
    owner[0].show();
    int width = Math.min(
      dp(c, 840),
      (int) (c.getResources().getDisplayMetrics().widthPixels * .92f)
    );
    owner[0].getWindow().setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
  }
}
