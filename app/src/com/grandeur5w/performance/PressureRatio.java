package com.grandeur5w.performance;

/** User-defined pressure ratio, never an actual pedal-position percentage. */
public final class PressureRatio {

  public static final double DEFAULT_REFERENCE_BAR = 164d;

  private PressureRatio() {}

  private static boolean finite(double value) {
    return !Double.isNaN(value) && !Double.isInfinite(value);
  }

  public static boolean validReference(Double value) {
    return value != null && finite(value) && value >= .1d && value <= 409.4d;
  }

  public static Double parseReference(String text) {
    if (text == null) return null;
    String value = text.trim();
    if (
      value.length() > 16 ||
      !value.matches("(?:[0-9]+(?:\\.[0-9]+)?|\\.[0-9]+)")
    ) return null;
    try {
      Double result = Double.valueOf(value);
      return validReference(result) ? result : null;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  public static Double percent(Double pressureBar, Double referenceBar) {
    if (
      !validReference(referenceBar) ||
      pressureBar == null ||
      !finite(pressureBar) ||
      pressureBar < 0 ||
      pressureBar > 409.401d
    ) return null;
    return (pressureBar / referenceBar) * 100d;
  }
}
