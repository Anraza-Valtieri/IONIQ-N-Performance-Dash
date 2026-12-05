package com.grandeur5w.performance;

import android.os.Parcel;
import org.json.JSONObject;

/** Exact V039 DriveMode Parcelable layout; candidates stay distinct from verified vehicle modes. */
final class DriveModeData {

  final int asd, isAsd, valid, current, type, rev, type2;
  final byte[][] arrays;

  DriveModeData(int a, int b, int v, int c, int t, byte[][] x, int r, int t2) {
    asd = a;
    isAsd = b;
    valid = v;
    current = c;
    type = t;
    arrays = x;
    rev = r;
    type2 = t2;
  }

  static DriveModeData read(Parcel p) {
    int present = p.readInt();
    if (present == 0) {
      if (p.dataAvail() != 0) throw new IllegalArgumentException(
        "null DriveMode trailing"
      );
      return null;
    }
    if (present != 1 || p.dataAvail() != 88) throw new IllegalArgumentException(
      "DriveMode presence/size"
    );
    int a = p.readByte() & 255,
      b = p.readByte() & 255,
      v = p.readByte() & 255,
      c = p.readByte() & 255,
      t = p.readByte() & 255;
    byte[][] arrays = new byte[3][];
    for (int i = 0; i < 3; i++) {
      int n = p.readInt();
      if (n != 16) throw new IllegalArgumentException("DriveMode array length");
      arrays[i] = new byte[16];
      for (int k = 0; k < 16; k += 4) {
        int word = p.readInt();
        for (int j = 0; j < 4; j++) arrays[i][k + j] = (byte) (word >>>
          (j * 8));
      }
    }
    int r = p.readByte() & 255,
      t2 = p.readByte() & 255;
    if (p.dataAvail() != 0) throw new IllegalArgumentException(
      "DriveMode trailing"
    );
    return new DriveModeData(a, b, v, c, t, arrays, r, t2);
  }

  static String label(int raw, Integer generation) {
    if (generation == null || generation < 0) return null;
    String[] names =
      generation > 0
        ? new String[] {
            null,
            "COMFORT",
            "ECO",
            "SPORT",
            "SPORT_PLUS",
            "SMART",
            "INDIVIDUAL",
          }
        : new String[] {
            "COMFORT",
            "SPORT",
            "ECO",
            "SPORT_PLUS",
            "INDIVIDUAL",
            "SMART",
          };
    return raw >= 0 && raw < names.length ? names[raw] : null;
  }

  static String bcmLabel(int raw) {
    switch (raw) {
      case 0:
        return "DEFAULT";
      case 1:
        return "NORMAL";
      case 2:
        return "SPORT";
      case 3:
        return "ECO";
      case 4:
        return "SNOW";
      default:
        return null;
    }
  }

  private static void put(JSONObject j, String k, Object v) {
    try {
      j.put(k, v == null ? JSONObject.NULL : v);
    } catch (Exception ignored) {}
  }

  JSONObject json(Integer generation) {
    JSONObject j = new JSONObject();
    put(j, "ASD_raw", asd);
    put(j, "isASD_raw", isAsd);
    put(j, "isValid_raw", valid);
    put(j, "current_mode_raw", current);
    put(j, "drive_mode_type_raw", type);
    put(j, "rev_indication_raw", rev);
    put(j, "drive_mode2_type_raw", type2);
    String[] keys = { "device_on_hex", "individual_feedback_hex", "fault_hex" };
    for (int i = 0; i < 3; i++) put(j, keys[i], ModeBytes.hex(arrays[i]));
    put(j, "candb_generation", generation);
    put(j, "legacy_label_candidate", label(current, 0));
    put(j, "newer_label_candidate", label(current, 1));
    put(
      j,
      "mode_label_candidate",
      valid == 0 ? null : label(current, generation)
    );
    put(j, "consumer_valid_nonzero", valid != 0);
    put(j, "reset_or_unset_candidate", current == 15 || type == 15);
    put(j, "physical_mapping_verified", false);
    put(j, "upstream_sample_time_known", false);
    return j;
  }

  static JSONObject raw(byte[] p, Integer generation) {
    JSONObject j = new JSONObject();
    put(j, "raw_hex", p == null ? null : ModeBytes.hex(p));
    put(j, "length", p == null ? -1 : p.length);
    boolean complete = p != null && p.length >= 16;
    put(j, "decode_complete", complete);
    put(j, "physical_mapping_verified", false);
    put(j, "upstream_sample_time_known", false);
    if (complete) {
      int current = p[2] & 255,
        valid = p[1] & 255;
      put(j, "ASD_raw", p[0] & 255);
      put(j, "isValid_raw", valid);
      put(j, "current_mode_raw", current);
      put(j, "drive_mode_type_raw", p[3] & 255);
      put(j, "candb_generation", generation);
      put(
        j,
        "mode_label_candidate",
        valid == 0 ? null : label(current, generation)
      );
      put(j, "legacy_label_candidate", label(current, 0));
      put(j, "newer_label_candidate", label(current, 1));
      put(j, "consumer_valid_nonzero", valid != 0);
      put(j, "reset_or_unset_candidate", current == 15 || (p[3] & 255) == 15);
      put(j, "rev_indication_raw", p.length > 16 ? p[16] & 255 : null);
      put(j, "drive_mode2_type_raw", p.length > 17 ? p[17] & 255 : null);
    }
    return j;
  }
}
