package ma.atlas.tv;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Channel {
  public final String id, name, group, url, epgId, logo;
  public final Map<String, String> headers;

  public Channel(
      String id,
      String name,
      String group,
      String url,
      String epgId,
      String logo,
      Map<String, String> headers) {
    this.id = id;
    this.name = name;
    this.group = group;
    this.url = url;
    this.epgId = epgId;
    this.logo = logo;
    this.headers = Collections.unmodifiableMap(new LinkedHashMap<>(headers));
  }

  public static String stableId(String key) {
    try {
      byte[] b = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
      StringBuilder out = new StringBuilder();
      for (int i = 0; i < 12; i++) out.append(String.format(java.util.Locale.ROOT, "%02x", b[i]));
      return out.toString();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
