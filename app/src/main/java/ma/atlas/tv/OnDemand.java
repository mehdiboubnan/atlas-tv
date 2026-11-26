package ma.atlas.tv;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.FilterReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import org.json.*;

/** Reads Xtream's separate on-demand catalogues without touching the saved live library. */
final class OnDemand {
  enum Section {
    MOVIES("Movies", "film"),
    SHOWS("TV Shows", "series");
    final String label, icon;

    Section(String label, String icon) {
      this.label = label;
      this.icon = icon;
    }
  }

  record Title(
      String id,
      String name,
      String category,
      String artwork,
      String backdrop,
      String summary,
      String year,
      String rating,
      String extension) {
    String metadata() {
      List<String> parts = new ArrayList<>(3);
      for (String value : new String[] {year, category, displayRating(rating)})
        if (!value.isEmpty()) parts.add(value);
      return String.join("  ·  ", parts);
    }
  }

  record Episode(String id, String name, String season, String number, String extension) {
    String label() {
      return number.isEmpty() ? name : number + "  ·  " + name;
    }
  }

  private static final int MAX_TITLE_CATALOGUE_CHARS = 120_000_000;
  private static final Pattern YEAR = Pattern.compile("(18|19|20|21)[0-9]{2}");

  static final class CatalogueTooLargeException extends IOException {
    private static final long serialVersionUID = 1L;
  }

  static final String DEMO_ARTWORK = "atlas:demo-artwork";
  private static final String SAMPLE = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8";

  static boolean supported(Repository.Source source) {
    return source != null && ("xtream".equals(source.type) || "demo".equals(source.type));
  }

  static List<Title> titles(Repository.Source source, Section section) throws Exception {
    if ("demo".equals(source.type)) {
      return section == Section.MOVIES
          ? Collections.singletonList(
              new Title(
                  "1",
                  "Big Buck Bunny",
                  "Animation",
                  DEMO_ARTWORK,
                  DEMO_ARTWORK,
                  "A kind-hearted rabbit turns the tables on three woodland troublemakers.",
                  "2008",
                  "",
                  "m3u8"))
          : Collections.singletonList(
              new Title(
                  "1",
                  "Animation Showcase",
                  "Animation",
                  DEMO_ARTWORK,
                  DEMO_ARTWORK,
                  "A sample series for exploring seasons and episodes.",
                  "",
                  "",
                  "m3u8"));
    }

    List<Title> titles = new ArrayList<>();
    readTitles(source, section, titles::add);
    return titles;
  }

  interface TitleSink {
    void accept(Title title) throws IOException;
  }

  private interface RowSink {
    void accept(Map<String, String> row) throws IOException;
  }

  static void readTitles(Repository.Source source, Section section, TitleSink sink)
      throws IOException {
    boolean movies = section == Section.MOVIES;
    String action = movies ? "get_vod_streams" : "get_series";
    String idField = movies ? "stream_id" : "series_id";
    String imageField = movies ? "stream_icon" : "cover";
    Map<String, String> categories = new HashMap<>();
    try {
      readRows(
          source,
          movies ? "get_vod_categories" : "get_series_categories",
          5_000_000,
          Arrays.asList("category_id", "category_name"),
          row -> {
            String id = field(row, "category_id");
            if (!id.isEmpty()) categories.put(id, field(row, "category_name"));
          });
    } catch (InterruptedIOException interrupted) {
      if (Thread.currentThread().isInterrupted()) throw interrupted;
    } catch (IOException ignored) {
      // Some providers return titles without a category endpoint.
    }

    Set<String> seenIds = new HashSet<>();
    readRows(
        source,
        action,
        MAX_TITLE_CATALOGUE_CHARS,
        Arrays.asList(
            idField,
            imageField,
            "name",
            "category_id",
            "plot",
            "container_extension",
            "backdrop_path",
            "year",
            "releaseDate",
            "release_date",
            "rating"),
        row -> {
          String id = field(row, idField);
          String name = field(row, "name");
          if (id.isEmpty() || name.isEmpty() || !seenIds.add(id)) return;
          sink.accept(
              new Title(
                  id,
                  name,
                  categories.getOrDefault(field(row, "category_id"), ""),
                  field(row, imageField),
                  field(row, "backdrop_path"),
                  field(row, "plot"),
                  releaseYear(row),
                  field(row, "rating"),
                  field(row, "container_extension")));
        });
  }

  static List<Episode> episodes(Repository.Source source, Title title) throws Exception {
    if ("demo".equals(source.type))
      return Collections.singletonList(new Episode("1", "Big Buck Bunny", "1", "1", "m3u8"));

    JSONObject info =
        new JSONObject(
            Repository.getText(
                Repository.api(source, "get_series_info")
                    + "&series_id="
                    + Repository.encode(title.id()),
                20_000_000));
    Object episodes = info.opt("episodes");
    List<Episode> result = new ArrayList<>();
    if (episodes instanceof JSONObject seasons) {
      List<String> keys = new ArrayList<>();
      seasons.keys().forEachRemaining(keys::add);
      keys.sort(Comparator.comparingInt(OnDemand::number).thenComparing(Comparator.naturalOrder()));
      for (String key : keys) appendEpisodes(result, seasons.optJSONArray(key), key);
    } else if (episodes instanceof JSONArray all) {
      appendEpisodes(result, all, "1");
    }
    result.sort(
        Comparator.comparingInt((Episode e) -> number(e.season()))
            .thenComparing(Episode::season)
            .thenComparingInt(e -> number(e.number())));
    return result;
  }

  static String movieUrl(Repository.Source source, Title title) {
    return url(source, "movie", title.id(), title.extension());
  }

  static String episodeUrl(Repository.Source source, Episode episode) {
    return url(source, "series", episode.id(), episode.extension());
  }

  private static String releaseYear(Map<String, String> row) {
    for (String key : new String[] {"year", "releaseDate", "release_date"}) {
      String date = field(row, key);
      if (date.length() >= 4) {
        String year = date.substring(0, 4);
        if (YEAR.matcher(year).matches()) return year;
      }
    }
    return "";
  }

  private static String displayRating(String text) {
    try {
      double score = Double.parseDouble(text);
      if (score > 0.0 && score <= 10.0) return String.format(Locale.ROOT, "%.1f/10", score);
    } catch (NumberFormatException ignored) {
      // The provider did not supply a numeric rating.
    }
    return "";
  }

  private static String field(Map<String, String> row, String key) {
    return row.getOrDefault(key, "");
  }

  private static void readRows(
      Repository.Source source, String action, int limit, List<String> fields, RowSink accept)
      throws IOException {
    try (JsonReader json =
        new JsonReader(
            new FilterReader(
                new InputStreamReader(
                    Repository.open(Repository.api(source, action)), StandardCharsets.UTF_8)) {
              private int received;

              @Override
              public int read(char[] data, int offset, int length) throws IOException {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                int count = super.read(data, offset, length);
                if (count > 0) received += count;
                if (received > limit) throw new CatalogueTooLargeException();
                return count;
              }
            })) {
      if (json.peek() == JsonToken.NULL) return;
      if (json.peek() == JsonToken.BEGIN_OBJECT) {
        json.beginObject();
        if (!json.hasNext()) return;
        throw new IOException("Provider did not return a catalogue.");
      }
      if (json.peek() != JsonToken.BEGIN_ARRAY)
        throw new IOException("Provider did not return a catalogue.");
      json.beginArray();
      while (json.hasNext()) {
        if (json.peek() != JsonToken.BEGIN_OBJECT) {
          json.skipValue();
          continue;
        }
        Map<String, String> row = new HashMap<>();
        json.beginObject();
        while (json.hasNext()) {
          String key = json.nextName();
          JsonToken token = json.peek();
          if (fields.contains(key) && (token == JsonToken.STRING || token == JsonToken.NUMBER)) {
            row.put(key, json.nextString().trim());
          } else if (fields.contains(key)
              && "backdrop_path".equals(key)
              && token == JsonToken.BEGIN_ARRAY) {
            json.beginArray();
            while (json.hasNext()) {
              if (json.peek() == JsonToken.STRING && !row.containsKey(key)) {
                String url = json.nextString().trim();
                if (PlaylistParser.isHttp(url)) row.put(key, url);
              } else {
                json.skipValue();
              }
            }
            json.endArray();
          } else {
            json.skipValue();
          }
        }
        json.endObject();
        accept.accept(row);
      }
      json.endArray();
    }
  }

  private static void appendEpisodes(List<Episode> result, JSONArray rows, String defaultSeason) {
    if (rows == null) return;
    for (int i = 0; i < rows.length(); i++) {
      JSONObject row = rows.optJSONObject(i);
      if (row == null || value(row, "id").isEmpty()) continue;
      String season = value(row, "season");
      String episode = value(row, "episode_num");
      String title = value(row, "title");
      result.add(
          new Episode(
              value(row, "id"),
              title.isEmpty() ? "Episode " + (episode.isEmpty() ? i + 1 : episode) : title,
              season.isEmpty() ? defaultSeason : season,
              episode,
              value(row, "container_extension")));
    }
  }

  private static String value(JSONObject row, String key) {
    return row.isNull(key) ? "" : row.optString(key).trim();
  }

  private static int number(String text) {
    try {
      return Integer.parseInt(text);
    } catch (NumberFormatException ignored) {
      return Integer.MAX_VALUE;
    }
  }

  static String seasonLabel(String season) {
    return "0".equals(season) ? "Specials" : "Season " + season;
  }

  private static String url(Repository.Source source, String path, String id, String extension) {
    if ("demo".equals(source.type)) return SAMPLE;
    String suffix = extension.matches("[a-zA-Z0-9]{1,8}") ? extension : "mp4";
    return source.endpoint.replaceAll("/+$", "")
        + "/"
        + path
        + "/"
        + Repository.encode(source.username)
        + "/"
        + Repository.encode(source.password)
        + "/"
        + Repository.encode(id)
        + "."
        + suffix;
  }
}
