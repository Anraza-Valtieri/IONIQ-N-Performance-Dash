package com.grandeur5w.performance;

import android.content.SharedPreferences;

/** Only this app's display setting. Never Android system or vehicle settings. */
final class DisplayPreferences {

  private static final String KEY = "brake_reference_bar";
  private final SharedPreferences preferences;

  DisplayPreferences(SharedPreferences value) {
    preferences = value;
  }

  Double brakeReference() {
    try {
      return PressureRatio.parseReference(
        preferences.getString(
          KEY,
          Double.toString(PressureRatio.DEFAULT_REFERENCE_BAR)
        )
      );
    } catch (RuntimeException e) {
      return null;
    }
  }

  boolean saveBrakeReference(Double value) {
    if (value != null && !PressureRatio.validReference(value)) return false;
    try {
      return preferences
        .edit()
        .putString(KEY, value == null ? "" : Double.toString(value))
        .commit();
    } catch (RuntimeException e) {
      return false;
    }
  }
}
