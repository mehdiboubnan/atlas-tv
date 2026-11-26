package ma.atlas.tv;

import java.util.Arrays;

/** Estimates source cadence from presentation timestamps when the manifest omits a frame rate. */
final class FrameRateTracker {
  private final long[] intervals = new long[48];
  private long previous = Long.MIN_VALUE, published = Long.MIN_VALUE;
  private int count, position;

  float sample(long timestampUs) {
    if (previous == Long.MIN_VALUE) {
      previous = timestampUs;
      published = timestampUs;
      return 0;
    }
    long delta = timestampUs - previous;
    previous = timestampUs;
    if (delta <= 0 || delta > 1_000_000) {
      count = 0;
      position = 0;
      published = timestampUs;
      return 0;
    }
    intervals[position] = delta;
    position = (position + 1) % intervals.length;
    count = Math.min(count + 1, intervals.length);
    if (count < 12 || timestampUs - published < 1_000_000) return 0;
    published = timestampUs;
    long[] sorted = Arrays.copyOf(intervals, count);
    Arrays.sort(sorted);
    // Dropped frames produce multiples of the frame interval; use a low percentile, not wall time.
    float fps = 1_000_000f / sorted[count / 10];
    return fps >= 1 && fps <= 240 ? fps : 0;
  }
}
