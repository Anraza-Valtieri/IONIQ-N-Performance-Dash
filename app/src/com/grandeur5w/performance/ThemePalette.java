package com.grandeur5w.performance;

import android.content.Context;

final class ThemePalette {

  final String id, name, style;
  final int background, panel, line, text, muted, accent;

  ThemePalette(
    String i,
    String n,
    String s,
    int b,
    int p,
    int l,
    int t,
    int m,
    int a
  ) {
    id = i;
    name = n;
    style = s;
    background = b;
    panel = p;
    line = l;
    text = t;
    muted = m;
    accent = a;
  }

  static final ThemePalette[] ALL = {
    new ThemePalette(
      "original",
      "N 오리지널",
      "NPanel_original",
      0xff091016,
      0xff101f29,
      0xff29404d,
      0xffeaf3f8,
      0xff95afbf,
      0xffa5d9ed
    ),
    new ThemePalette(
      "arctic",
      "아크틱 화이트",
      "NPanel_arctic",
      0xffebeff2,
      0xffffffff,
      0xffd0d8df,
      0xff1e2a35,
      0xff5f7080,
      0xff397b9b
    ),
    new ThemePalette(
      "pure-black",
      "블랙 퓨어",
      "NPanel_pure_black",
      0xff000000,
      0xff000000,
      0xff20282e,
      0xfff4f4f4,
      0xff999999,
      0xffeeeeee
    ),
    new ThemePalette(
      "black-ice",
      "N 블랙 아이스",
      "NPanel_black_ice",
      0xff000000,
      0xff000000,
      0xff20282e,
      0xfff1f6fc,
      0xff9ba9bb,
      0xffaacae6
    ),
    new ThemePalette(
      "carbon",
      "N 카본",
      "NPanel_carbon",
      0xff0c0c0e,
      0xff111113,
      0xff30282b,
      0xfffff7f7,
      0xffb8aaad,
      0xffff1828
    ),
  };

  static ThemePalette find(String id) {
    for (ThemePalette t : ALL) if (t.id.equals(id)) return t;
    return ALL[0];
  }

  static boolean known(String id) {
    for (ThemePalette t : ALL) if (t.id.equals(id)) return true;
    return false;
  }

  static ThemePalette load(Context c) {
    try {
      return find(
        c
          .getSharedPreferences("nperf_display", 0)
          .getString("theme_id", "original")
      );
    } catch (RuntimeException e) {
      return ALL[0];
    }
  }

  static boolean save(Context c, String id) {
    if (!known(id)) return false;
    android.content.SharedPreferences p = c.getSharedPreferences(
      "nperf_display",
      0
    );
    String old = load(c).id;
    try {
      if (p.edit().putString("theme_id", id).commit()) return true;
    } catch (RuntimeException ignored) {}
    // commit may update the in-memory map even when the disk write fails.
    try {
      p.edit().putString("theme_id", old).commit();
    } catch (RuntimeException ignored) {}
    return false;
  }
}
