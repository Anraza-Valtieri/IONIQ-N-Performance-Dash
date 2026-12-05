package com.grandeur5w.performance;

import android.content.Context;
import java.util.Map;

/** The same observed LPI/VCRM profile as the dashboard; not a generic Hyundai decoder. */
final class CanProfile {

  static boolean matches(Context context, Map<String, Object> conf) {
    try {
      Map<?, ?> gen = (Map<?, ?>) conf.get("derived_gen3can");
      if (
        !"derived".equals(gen.get("status")) ||
        !Integer.valueOf(0).equals(gen.get("value"))
      ) return false;
      Map<?, ?> features = (Map<?, ?>) conf.get("oem_features");
      if (!feature(features, "com.hkmc.software.vcrm", true)) return false;
      for (String key : new String[] {
        "com.hkmc.hardware.hev",
        "com.hkmc.hardware.phev",
        "com.hkmc.hardware.ev",
        "com.hkmc.hardware.ev2",
        "com.hkmc.software.can_support.only_support_mm_can",
      })
        if (!feature(features, key, false)) return false;
      for (String key : OemFeatureReadPlan.fixedFeatureKeys())
        if (
          key.contains("can_type.") &&
          context.getPackageManager().hasSystemFeature(key)
        ) return false;
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  private static boolean feature(
    Map<?, ?> values,
    String key,
    boolean expected
  ) {
    Object entry = values.get(key);
    return (
      entry instanceof Map &&
      Boolean.TRUE.equals(((Map<?, ?>) entry).get("ok")) &&
      Boolean.valueOf(expected).equals(((Map<?, ?>) entry).get("value"))
    );
  }
}
