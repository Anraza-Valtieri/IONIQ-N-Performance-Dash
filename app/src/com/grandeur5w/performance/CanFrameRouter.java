package com.grandeur5w.performance;

/** One strict diagnostic observer per shared connection; never duplicates raw shadows per subscriber. */
final class CanFrameRouter implements HscanFrameDecoder.Sink {

  interface Sink {
    void frame(HscanFrameDecoder.Frame value);
  }

  private final Sink sink;
  private final ClusterModeShadow shadow = new ClusterModeShadow();

  CanFrameRouter(Sink value) {
    sink = value;
  }

  public void onFrame(HscanFrameDecoder.Frame frame) {
    sink.frame(frame);
    if (
      GatewayMode.frame(frame) && ModeTrace.collecting()
    ) for (HscanFrameDecoder.Record r : frame.records)
      if (r.micomFunction == 0x12 || r.micomFunction == 0x7b) shadow.observe(
        frame,
        r,
        r.payloadBytes()
      );
  }
}
