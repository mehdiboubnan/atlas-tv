package ma.atlas.tv;

import static org.junit.Assert.*;

import org.junit.Test;

public class FrameRateTrackerTest {
  @Test
  public void cadenceUsesSourceTimestampsAndToleratesDroppedFrames() {
    FrameRateTracker tracker = new FrameRateTracker();
    long time = 0;
    float measured = 0;
    for (int i = 0; i < 90; i++) {
      time += i % 9 == 0 ? 66666 : 33333;
      float fps = tracker.sample(time);
      if (fps > 0) measured = fps;
    }
    assertEquals(30, measured, .1);
  }

  @Test
  public void fractionalFilmCadenceRemainsFractional() {
    FrameRateTracker tracker = new FrameRateTracker();
    float measured = 0;
    for (int i = 0; i < 90; i++) {
      float fps = tracker.sample(Math.round(i * 1_000_000d / 23.976));
      if (fps > 0) measured = fps;
    }
    assertEquals(23.976, measured, .01);
  }

  @Test
  public void seeksAndDuplicateTimestampsDoNotInventCadence() {
    FrameRateTracker tracker = new FrameRateTracker();
    assertEquals(0, tracker.sample(0), 0);
    for (int i = 0; i < 5; i++) assertEquals(0, tracker.sample(0), 0);
    assertEquals(0, tracker.sample(10_000_000), 0);
  }
}
