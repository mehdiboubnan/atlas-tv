package ma.atlas.tv;

import java.time.*;
import java.time.format.DateTimeFormatter;

public final class Programme {
  public final String channelId, title, description;
  public final long start, end;

  public Programme(String channelId, String title, String description, long start, long end) {
    this.channelId = channelId;
    this.title = title;
    this.description = description;
    this.start = start;
    this.end = end;
  }

  public static long parseTime(String raw) {
    String[] parts = raw.trim().split("\\s+");
    String digits = parts[0];
    if (digits.length() == 12) digits += "00";
    LocalDateTime local =
        LocalDateTime.parse(digits.substring(0, 14), DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
    return local
        .toInstant(parts.length > 1 ? ZoneOffset.of(parts[1]) : ZoneOffset.UTC)
        .toEpochMilli();
  }
}
