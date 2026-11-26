package ma.atlas.tv;

import static org.junit.Assert.*;

import androidx.media3.common.Format;
import org.junit.Test;

public class StreamInfoTest {
  @Test
  public void decoderDetailsPreserveFractionalFrameRateAndAudioFormat() {
    Format video =
        new Format.Builder()
            .setWidth(3840)
            .setHeight(2160)
            .setFrameRate(23.976f)
            .setSampleMimeType("video/hevc")
            .setAverageBitrate(12000000)
            .build();
    Format audio =
        new Format.Builder()
            .setSampleMimeType("audio/eac3")
            .setChannelCount(6)
            .setSampleRate(48000)
            .setLanguage("fr")
            .build();
    String value = StreamInfo.describe(video, audio);
    assertTrue(value.contains("3840 × 2160"));
    assertTrue(value.contains("23.976 fps"));
    assertTrue(value.contains("HEVC"));
    assertTrue(value.contains("12 Mb/s"));
    assertTrue(value.contains("Dolby Digital Plus · 5.1 · 48 kHz · FR"));
  }

  @Test
  public void unknownMeasurementsAreNotInvented() {
    assertEquals("", StreamInfo.describe(null, null));
    assertEquals(
        "FPS unavailable   ·   H.264",
        StreamInfo.describe(new Format.Builder().setSampleMimeType("video/avc").build(), null));
  }
}
