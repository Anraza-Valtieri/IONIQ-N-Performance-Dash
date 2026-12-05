package com.grandeur5w.performance;

/** Screen-coordinate intersection; already-inset roots receive zero extra margins. */
final class ViewportBounds {

  static final class Insets {

    final int left, top, right, bottom;

    Insets(int l, int t, int r, int b) {
      left = l;
      top = t;
      right = r;
      bottom = b;
    }
  }

  static Insets intersection(
    int x,
    int y,
    int width,
    int height,
    int frameLeft,
    int frameTop,
    int frameRight,
    int frameBottom
  ) {
    if (
      width <= 0 ||
      height <= 0 ||
      frameRight <= frameLeft ||
      frameBottom <= frameTop
    ) return null;
    long rootRight = (long) x + width,
      rootBottom = (long) y + height;
    long left = Math.max((long) x, frameLeft),
      top = Math.max((long) y, frameTop);
    long right = Math.min(rootRight, frameRight),
      bottom = Math.min(rootBottom, frameBottom);
    if (right <= left || bottom <= top) return null;
    return new Insets(
      (int) (left - x),
      (int) (top - y),
      (int) (rootRight - right),
      (int) (rootBottom - bottom)
    );
  }
}
