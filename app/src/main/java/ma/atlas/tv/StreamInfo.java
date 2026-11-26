package ma.atlas.tv;

import androidx.media3.common.Format;
import java.util.*;

/** Describes the selected decoder inputs, without inventing missing stream measurements. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
final class StreamInfo {
  static String describe(Format video, Format audio) {
    return describe(video, audio, 0);
  }

  static String describe(Format video, Format audio, float estimatedFps) {
    List<String> parts = new ArrayList<>();
    if (video != null) {
      if (video.width > 0 && video.height > 0) parts.add(video.width + " × " + video.height);
      if (video.frameRate > 0 && Float.isFinite(video.frameRate))
        parts.add(number(video.frameRate) + " fps");
      else if (estimatedFps > 0)
        parts.add("≈" + String.format(Locale.ROOT, "%.1f", estimatedFps) + " fps");
      else parts.add("FPS unavailable");
      parts.add(codec(video.sampleMimeType));
      if (video.bitrate > 0) parts.add(number(video.bitrate / 1_000_000f) + " Mb/s");
      if (video.colorInfo != null) {
        if (video.colorInfo.colorTransfer == 6) parts.add("HDR10");
        else if (video.colorInfo.colorTransfer == 7) parts.add("HLG");
      }
    }
    if (audio != null) {
      List<String> sound = new ArrayList<>();
      sound.add(codec(audio.sampleMimeType));
      if (audio.channelCount > 0)
        sound.add(
            audio.channelCount == 1
                ? "Mono"
                : audio.channelCount == 2
                    ? "Stereo"
                    : audio.channelCount == 6
                        ? "5.1"
                        : audio.channelCount == 8 ? "7.1" : audio.channelCount + " channels");
      if (audio.sampleRate > 0) sound.add(number(audio.sampleRate / 1000f) + " kHz");
      if (audio.language != null && !audio.language.equals("und"))
        sound.add(audio.language.toUpperCase(Locale.ROOT));
      sound.removeIf(String::isEmpty);
      parts.add(String.join(" · ", sound));
    }
    parts.removeIf(String::isEmpty);
    return String.join("   ·   ", parts);
  }

  private static String number(float value) {
    return String.format(Locale.ROOT, "%.3f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
  }

  private static String codec(String mime) {
    if (mime == null) return "";
    switch (mime) {
      case "video/avc":
        return "H.264";
      case "video/hevc":
        return "HEVC";
      case "video/av01":
        return "AV1";
      case "video/x-vnd.on2.vp9":
        return "VP9";
      case "video/dolby-vision":
        return "Dolby Vision";
      case "video/mpeg2":
        return "MPEG-2";
      case "audio/mp4a-latm":
        return "AAC";
      case "audio/ac3":
        return "Dolby Digital";
      case "audio/eac3":
        return "Dolby Digital Plus";
      case "audio/eac3-joc":
        return "Dolby Atmos";
      case "audio/vnd.dts":
        return "DTS";
      case "audio/vnd.dts.hd":
        return "DTS-HD";
      case "audio/true-hd":
        return "Dolby TrueHD";
      case "audio/opus":
        return "Opus";
      case "audio/flac":
        return "FLAC";
      case "audio/mpeg":
        return "MP3";
      default:
        return mime.substring(mime.indexOf('/') + 1).toUpperCase(Locale.ROOT);
    }
  }
}
