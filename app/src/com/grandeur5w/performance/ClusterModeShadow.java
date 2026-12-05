package com.grandeur5w.performance;

/** Diagnostic observations only. No enum mapping, model mutation or launch input. */
final class ClusterModeShadow {

  private final String reader = java.util.UUID.randomUUID().toString();
  private long observations;

  static boolean matches(int function, byte[] payload) {
    return (
      payload != null &&
      ((function == 0x12 && payload.length == 8) ||
        (function == 0x7b && payload.length == 6))
    );
  }

  static int modeBits(int function, byte[] payload) {
    return function == 0x12 ? payload[2] & 3 : (payload[5] >>> 4) & 7;
  }

  void observe(
    HscanFrameDecoder.Frame frame,
    HscanFrameDecoder.Record record,
    byte[] payload
  ) {
    if (
      !ModeTrace.collecting() || !matches(record.micomFunction, payload)
    ) return;
    ModeTrace.event(
      "cluster_mode_shadow",
      ModeTrace.info(
        "reader_id",
        reader,
        "observation_index",
        ++observations,
        "arrival_ns",
        frame.completedArrivalNs,
        "first_byte_arrival_ns",
        frame.firstByteArrivalNs,
        "processed_ns",
        android.os.SystemClock.elapsedRealtimeNanos(),
        "stream_offset",
        frame.streamOffset,
        "record_index",
        record.index,
        "sender",
        frame.sender,
        "receiver",
        frame.receiver,
        "type",
        frame.type,
        "outer_function",
        frame.function,
        "function",
        record.micomFunction,
        "payload_hex",
        ModeBytes.hex(payload),
        "candidate_bits",
        modeBits(record.micomFunction, payload),
        "candidate_kind",
        record.micomFunction == 0x12
          ? "clu13_driving_mode_swi"
          : "cgw_cp5_eco_drive_inf",
        "candidate_active_eco_bit",
        record.micomFunction == 0x12 ? (payload[4] >>> 7) & 1 : null,
        "candidate_flex_steer_bit",
        record.micomFunction == 0x12 ? (payload[2] >>> 7) & 1 : null,
        "candidate_alive_counter",
        record.micomFunction == 0x12 ? (payload[7] >>> 4) & 15 : null,
        "record_policy",
        "every_matching_record_no_same_value_sampling",
        "scope",
        "shared_foreground_and_background_reader",
        "static_table_candidate",
        record.micomFunction == 0x12
          ? "CLU13_0x50c_runtime_table_unconfirmed"
          : "CGW_CP5_0x578_runtime_table_unconfirmed",
        "vehicle_mode_mapping_verified",
        false,
        "CAN_freshness_verified",
        false,
        "used_for_UI_or_auto_launch",
        false
      )
    );
  }
}
