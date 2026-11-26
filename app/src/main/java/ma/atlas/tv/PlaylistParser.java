package ma.atlas.tv;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;

/** Streaming extended-M3U parser; never fetches a channel while importing a catalogue. */
public final class PlaylistParser {
  private static final Pattern ATTRIBUTE =
      Pattern.compile("([\\w-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s,]+))");

  public static final class Result {
    public final List<Channel> channels;
    public final String epgUrl;

    Result(List<Channel> channels, String epgUrl) {
      this.channels = channels;
      this.epgUrl = epgUrl;
    }
  }

  public static Result parse(Reader input, String baseUrl) throws IOException {
    BufferedReader reader = new BufferedReader(input);
    List<Channel> channels = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    String name = null, group = "Ungrouped", epgId = "", logo = "", epgUrl = "", line;
    Map<String, String> headers = new LinkedHashMap<>();
    while ((line = reader.readLine()) != null) {
      line = line.replace("\uFEFF", "").trim();
      if (line.startsWith("#EXT-X-")) {
        throw new IOException(
            "This is a single HLS stream. Enter your provider's channel playlist instead.");
      }
      if (line.startsWith("#EXTM3U")) {
        Map<String, String> a = attributes(line);
        String epg = a.getOrDefault("url-tvg", a.getOrDefault("x-tvg-url", ""));
        if (!epg.isEmpty()) epgUrl = resolve(baseUrl, epg.split(",")[0]);
      } else if (line.startsWith("#EXTINF:")) {
        Map<String, String> a = attributes(line);
        int comma = lastUnquotedComma(line);
        name =
            comma >= 0 ? line.substring(comma + 1).trim() : a.getOrDefault("tvg-name", "Channel");
        if (name.isEmpty()) name = a.getOrDefault("tvg-name", "Channel");
        group = a.getOrDefault("group-title", "Ungrouped");
        if (group.trim().isEmpty()) group = "Ungrouped";
        epgId = a.getOrDefault("tvg-id", "");
        logo = resolve(baseUrl, a.getOrDefault("tvg-logo", ""));
        headers = new LinkedHashMap<>();
      } else if (line.startsWith("#EXTGRP:")) {
        group = line.substring(8).trim();
      } else if (line.startsWith("#EXTVLCOPT:http-user-agent=")) {
        headers.put("User-Agent", line.substring(line.indexOf('=') + 1));
      } else if (line.startsWith("#EXTVLCOPT:http-referrer=")) {
        headers.put("Referer", line.substring(line.indexOf('=') + 1));
      } else if (!line.isEmpty() && !line.startsWith("#")) {
        String[] parts = line.split("\\|", 2);
        String url = resolve(baseUrl, parts[0]);
        if (parts.length > 1)
          for (String h : parts[1].split("&")) {
            String[] kv = h.split("=", 2);
            if (kv.length == 2) headers.put(decode(kv[0]), decode(kv[1]));
          }
        if (isHttp(url)) {
          String title = name == null ? "Channel " + (channels.size() + 1) : name;
          String id = Channel.stableId(group + "|" + epgId + "|" + url);
          if (seen.add(id)) channels.add(new Channel(id, title, group, url, epgId, logo, headers));
        }
        name = null;
        group = "Ungrouped";
        epgId = "";
        logo = "";
        headers = new LinkedHashMap<>();
      }
      if (channels.size() > 100000) throw new IOException("Playlist exceeds 100,000 channels.");
    }
    if (channels.isEmpty())
      throw new IOException(
          "No playable HTTP channels found. Use a channel playlist, not a single stream manifest.");
    return new Result(channels, epgUrl);
  }

  private static int lastUnquotedComma(String s) {
    char quote = 0;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if ((c == '\"' || c == '\'') && (quote == 0 || quote == c)) quote = quote == 0 ? c : 0;
      else if (c == ',' && quote == 0) return i;
    }
    return -1;
  }

  public static Map<String, String> attributes(String s) {
    Map<String, String> out = new HashMap<>();
    Matcher m = ATTRIBUTE.matcher(s);
    while (m.find())
      out.put(
          m.group(1).toLowerCase(Locale.ROOT),
          m.group(2) != null ? m.group(2) : m.group(3) != null ? m.group(3) : m.group(4));
    return out;
  }

  public static boolean isHttp(String s) {
    try {
      URI u = URI.create(s);
      return ("http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme()))
          && u.getHost() != null;
    } catch (Exception e) {
      return false;
    }
  }

  public static String resolve(String base, String value) {
    if (value == null || value.isEmpty()) return "";
    try {
      return URI.create(base).resolve(value).toString();
    } catch (Exception e) {
      return value;
    }
  }

  private static String decode(String s) {
    try {
      return URLDecoder.decode(s, "UTF-8");
    } catch (java.io.UnsupportedEncodingException e) {
      throw new IllegalStateException(e);
    }
  }
}
