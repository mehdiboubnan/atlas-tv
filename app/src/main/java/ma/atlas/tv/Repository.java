package ma.atlas.tv;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Xml;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import java.util.zip.GZIPInputStream;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;
import org.xmlpull.v1.XmlPullParser;

public final class Repository {
  private final Context context;
  private static final String KEY = "atlas.catalogue.v1";
  private static final Object STORE_LOCK = new Object();
  private final LinkedHashMap<String, CacheEntry> memory = new LinkedHashMap<>(4, .75f, true);

  private static final class CacheEntry {
    final String generation;
    final Catalogue catalogue;

    CacheEntry(String generation, Catalogue catalogue) {
      this.generation = generation;
      this.catalogue = catalogue;
    }
  }

  private void remember(String id, String generation, Catalogue catalogue) {
    memory.put(id, new CacheEntry(generation, catalogue));
    while (memory.size() > 3) memory.remove(memory.keySet().iterator().next());
  }

  public Repository(Context context) {
    this.context = context.getApplicationContext();
  }

  public static final class Source {
    public String id = UUID.randomUUID().toString(),
        type = "m3u",
        label = "My television",
        endpoint = "",
        username = "",
        password = "",
        epg = "";

    JSONObject json() throws JSONException {
      return new JSONObject()
          .put("id", id)
          .put("type", type)
          .put("label", label)
          .put("endpoint", endpoint)
          .put("username", username)
          .put("password", password)
          .put("epg", epg);
    }

    static Source from(JSONObject j) {
      Source s = new Source();
      s.id = j.optString("id", s.id);
      s.type = j.optString("type", "m3u");
      s.label = j.optString("label", "My television");
      s.endpoint = j.optString("endpoint");
      s.username = j.optString("username");
      s.password = j.optString("password");
      s.epg = j.optString("epg");
      return s;
    }
  }

  public static final class Catalogue {
    public final Source source;
    public final List<Channel> channels;
    public final long updated;
    final Map<String, List<Channel>> channelsByGroup = new LinkedHashMap<>();

    Catalogue(Source source, List<Channel> channels, long updated) {
      this.source = source;
      this.channels = channels;
      this.updated = updated;
      for (Channel channel : channels)
        channelsByGroup.computeIfAbsent(channel.group, key -> new ArrayList<>()).add(channel);
    }
  }

  public static final class Playlist {
    public final Source source;
    public final int count;
    public final long updated;

    Playlist(JSONObject j) throws JSONException {
      source = Source.from(j.getJSONObject("source"));
      count = j.optInt("count");
      updated = j.optLong("updated");
    }
  }

  private String checkedId(String id) throws IOException {
    if (id == null || !id.matches("[A-Za-z0-9-]{1,64}"))
      throw new IOException("Invalid playlist identifier.");
    return id;
  }

  private Catalogue decodeCatalogue(String raw) throws Exception {
    JSONObject j = new JSONObject(raw);
    Source s = Source.from(j.getJSONObject("source"));
    if ("demo".equals(s.type)) return new Catalogue(s, demo().channels, j.optLong("updated"));
    List<Channel> channels = new ArrayList<>();
    JSONArray list = j.getJSONArray("channels");
    for (int i = 0; i < list.length(); i++) {
      JSONObject c = list.getJSONObject(i);
      Map<String, String> headers = new LinkedHashMap<>();
      JSONObject h = c.optJSONObject("headers");
      if (h != null)
        for (Iterator<String> k = h.keys(); k.hasNext(); ) {
          String key = k.next();
          headers.put(key, h.getString(key));
        }
      channels.add(
          new Channel(
              c.getString("id"),
              c.getString("name"),
              c.getString("group"),
              c.getString("url"),
              c.optString("epgId"),
              c.optString("logo"),
              headers));
    }
    return new Catalogue(s, channels, j.optLong("updated"));
  }

  private JSONObject index() throws Exception {
    // Call under STORE_LOCK. Keep the legacy files as an encrypted migration backup.
    String existing = readSecret("playlists");
    if (existing != null) return new JSONObject(existing);
    JSONObject index = new JSONObject().put("active", "").put("items", new JSONArray());
    String legacy = readSecret("catalogue");
    if (legacy != null) {
      Catalogue catalogue = decodeCatalogue(legacy);
      if ("demo".equals(catalogue.source.type)) catalogue.source.id = "demo";
      String cache = "catalogue-" + checkedId(catalogue.source.id) + "-" + UUID.randomUUID();
      writeSecret(cache, catalogueJson(catalogue).toString());
      String state = readSecret("library");
      if (state != null) writeSecret("library-" + catalogue.source.id, state);
      index.getJSONArray("items").put(metadata(catalogue, cache));
      index.put("active", catalogue.source.id);
    }
    writeSecret("playlists", index.toString());
    return index;
  }

  private JSONObject entry(JSONObject index, String id) throws Exception {
    checkedId(id);
    JSONArray items = index.getJSONArray("items");
    for (int i = 0; i < items.length(); i++)
      if (id.equals(items.getJSONObject(i).getJSONObject("source").optString("id")))
        return items.getJSONObject(i);
    throw new IOException("This playlist is no longer available.");
  }

  public List<Playlist> playlists() throws Exception {
    synchronized (STORE_LOCK) {
      List<Playlist> result = new ArrayList<>();
      JSONArray items = index().getJSONArray("items");
      for (int i = 0; i < items.length(); i++) result.add(new Playlist(items.getJSONObject(i)));
      return result;
    }
  }

  public String activeId() throws Exception {
    synchronized (STORE_LOCK) {
      return index().optString("active");
    }
  }

  public Source source(String id) throws Exception {
    synchronized (STORE_LOCK) {
      return Source.from(entry(index(), id).getJSONObject("source"));
    }
  }

  public Catalogue cached() throws Exception {
    synchronized (STORE_LOCK) {
      String id = index().optString("active");
      return id.isEmpty() ? null : cached(id);
    }
  }

  public Catalogue cached(String id) throws Exception {
    synchronized (STORE_LOCK) {
      JSONObject item = entry(index(), id);
      String generation = item.getString("cache");
      CacheEntry existing = memory.get(id);
      if (existing != null && existing.generation.equals(generation)) return existing.catalogue;
      String raw = readSecret(generation);
      if (raw == null)
        throw new IOException("Saved channels are unavailable. Refresh this playlist.");
      Catalogue catalogue = decodeCatalogue(raw);
      remember(id, generation, catalogue);
      return catalogue;
    }
  }

  public void activate(String id) throws Exception {
    synchronized (STORE_LOCK) {
      JSONObject index = index();
      entry(index, id);
      index.put("active", id);
      writeSecret("playlists", index.toString());
    }
  }

  public void remove(String id) throws Exception {
    synchronized (STORE_LOCK) {
      JSONObject index = index(), old = entry(index, id);
      JSONArray remaining = new JSONArray();
      JSONArray items = index.getJSONArray("items");
      for (int i = 0; i < items.length(); i++)
        if (!id.equals(items.getJSONObject(i).getJSONObject("source").optString("id")))
          remaining.put(items.getJSONObject(i));
      index.put("items", remaining);
      if (id.equals(index.optString("active")))
        index.put(
            "active",
            remaining.length() == 0
                ? ""
                : remaining.getJSONObject(0).getJSONObject("source").getString("id"));
      writeSecret("playlists", index.toString());
      memory.remove(id);
      new AtomicFile(new File(context.getFilesDir(), old.getString("cache") + ".enc")).delete();
      new AtomicFile(new File(context.getFilesDir(), "library-" + checkedId(id) + ".enc")).delete();
    }
  }

  public Catalogue importSource(Source source) throws Exception {
    return importSource(source, true);
  }

  public Catalogue importSource(Source source, boolean activate) throws Exception {
    Source s = Source.from(source.json());
    if ("demo".equals(s.type)) s.id = "demo";
    checkedId(s.id);

    if ("demo".equals(s.type)) {
      Catalogue demo = demo();
      save(demo, activate);
      return demo;
    }
    if (!PlaylistParser.isHttp(s.endpoint))
      throw new IOException("Enter a valid http:// or https:// address.");
    List<Channel> channels;
    if ("xtream".equals(s.type)) {
      String base = s.endpoint.replaceAll("/+$", "");
      JSONObject auth = new JSONObject(getText(api(s, ""), 2_000_000));
      JSONObject user = auth.optJSONObject("user_info");
      if (user == null
          || user.optInt("auth", 0) != 1
          || !"Active".equalsIgnoreCase(user.optString("status", "Active")))
        throw new IOException("Provider rejected the login or the subscription is inactive.");
      Map<String, String> groups = new LinkedHashMap<>();
      JSONArray categories = new JSONArray(getText(api(s, "get_live_categories"), 5_000_000));
      for (int i = 0; i < categories.length(); i++) {
        JSONObject g = categories.optJSONObject(i);
        if (g != null)
          groups.put(g.optString("category_id"), g.optString("category_name", "Ungrouped"));
      }
      JSONArray streams = new JSONArray(getText(api(s, "get_live_streams"), 50_000_000));
      channels = new ArrayList<>();
      for (int i = 0; i < streams.length(); i++) {
        JSONObject c = streams.optJSONObject(i);
        if (c == null) continue;
        String id = c.optString("stream_id");
        if (id.isEmpty()) continue;
        String group = groups.getOrDefault(c.optString("category_id"), "Ungrouped");
        String url =
            base
                + "/live/"
                + encode(s.username)
                + "/"
                + encode(s.password)
                + "/"
                + encode(id)
                + ".ts";
        channels.add(
            new Channel(
                Channel.stableId(base + "|" + s.username + "|" + id),
                c.optString("name", "Channel " + id),
                group,
                url,
                c.optString("epg_channel_id"),
                c.optString("stream_icon"),
                Collections.emptyMap()));
      }
      if (s.epg.trim().isEmpty())
        s.epg =
            base + "/xmltv.php?username=" + encode(s.username) + "&password=" + encode(s.password);
    } else {
      try (InputStream input = open(s.endpoint)) {
        PlaylistParser.Result result =
            PlaylistParser.parse(new InputStreamReader(input, StandardCharsets.UTF_8), s.endpoint);
        channels = result.channels;
        if (s.epg.trim().isEmpty()) s.epg = result.epgUrl;
      }
    }
    if (channels.isEmpty() && !"xtream".equals(s.type))
      throw new IOException("This source returned no live channels.");
    Catalogue result = new Catalogue(s, channels, System.currentTimeMillis());
    save(result, activate);
    return result;
  }

  static String api(Source s, String action) {
    return s.endpoint.replaceAll("/+$", "")
        + "/player_api.php?username="
        + encode(s.username)
        + "&password="
        + encode(s.password)
        + (action.isEmpty() ? "" : "&action=" + action);
  }

  public static String encode(String s) {
    try {
      return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    } catch (Exception e) {
      throw new IllegalArgumentException(e);
    }
  }

  public static InputStream open(String address) throws IOException {
    if (!PlaylistParser.isHttp(address))
      throw new IOException("Unsupported address. Use HTTP or HTTPS.");
    HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
    c.setConnectTimeout(12000);
    c.setReadTimeout(20000);
    c.setRequestProperty("User-Agent", "AtlasTV/0.1");
    c.setRequestProperty("Accept-Encoding", "gzip");
    try {
      int code = c.getResponseCode();
      if (code < 200 || code >= 300) throw new IOException("Server returned HTTP " + code + ".");
      InputStream raw = c.getInputStream();
      if ("gzip".equalsIgnoreCase(c.getContentEncoding())) raw = new GZIPInputStream(raw);
      PushbackInputStream peek = new PushbackInputStream(raw, 2);
      byte[] magic = new byte[2];
      int n = peek.read(magic);
      if (n > 0) peek.unread(magic, 0, n);
      InputStream decoded =
          n == 2 && (magic[0] & 255) == 31 && (magic[1] & 255) == 139
              ? new GZIPInputStream(peek)
              : peek;
      return new FilterInputStream(decoded) {
        @Override
        public void close() throws IOException {
          try {
            super.close();
          } finally {
            c.disconnect();
          }
        }
      };
    } catch (IOException e) {
      c.disconnect();
      throw e;
    }
  }

  public static String getText(String url, int max) throws IOException {
    try (InputStream in = open(url);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) != -1) {
        if (out.size() + n > max) throw new IOException("Source is too large.");
        out.write(buf, 0, n);
      }
      return out.toString("UTF-8");
    }
  }

  public Map<String, List<Programme>> guide(Catalogue catalogue) throws Exception {
    if ("demo".equals(catalogue.source.type)) return demoGuide(catalogue.channels);
    Map<String, List<Programme>> out = new HashMap<>();
    if (catalogue.source.epg.trim().isEmpty()) return out;
    Set<String> wanted = new HashSet<>();
    for (Channel c : catalogue.channels) if (!c.epgId.trim().isEmpty()) wanted.add(c.epgId);
    long now = System.currentTimeMillis();
    try (InputStream in = open(catalogue.source.epg)) {
      XmlPullParser p = Xml.newPullParser();
      p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
      p.setInput(in, null);
      String channel = "", title = "", desc = "";
      long start = 0, end = 0;
      boolean keep = false;
      int event;
      while ((event = p.next()) != XmlPullParser.END_DOCUMENT) {
        if (Thread.currentThread().isInterrupted())
          throw new IOException("Guide update cancelled.");
        if (event == XmlPullParser.START_TAG) {
          String tag = p.getName();
          if ("programme".equals(tag)) {
            channel = p.getAttributeValue(null, "channel");
            title = "";
            desc = "";
            keep = false;
            try {
              start = Programme.parseTime(p.getAttributeValue(null, "start"));
              end = Programme.parseTime(p.getAttributeValue(null, "stop"));
              keep =
                  wanted.contains(channel)
                      && end > now - 2 * 3600000L
                      && start < now + 36 * 3600000L
                      && end > start;
            } catch (Exception ignored) {
            }
          } else if (keep && "title".equals(tag)) {
            String value = p.nextText();
            if (title.isEmpty()) title = value;
          } else if (keep && "desc".equals(tag)) {
            String value = p.nextText();
            if (desc.isEmpty()) desc = value;
          }
        } else if (event == XmlPullParser.END_TAG && "programme".equals(p.getName()) && keep) {
          out.computeIfAbsent(channel, k -> new ArrayList<>())
              .add(new Programme(channel, title, desc, start, end));
          keep = false;
        }
      }
    }
    for (List<Programme> list : out.values()) list.sort(Comparator.comparingLong(p -> p.start));
    return out;
  }

  private JSONObject catalogueJson(Catalogue c) throws Exception {
    JSONArray array = new JSONArray();
    for (Channel ch : c.channels)
      array.put(
          new JSONObject()
              .put("id", ch.id)
              .put("name", ch.name)
              .put("group", ch.group)
              .put("url", ch.url)
              .put("epgId", ch.epgId)
              .put("logo", ch.logo)
              .put("headers", new JSONObject(ch.headers)));
    return new JSONObject()
        .put("source", c.source.json())
        .put("channels", array)
        .put("updated", c.updated);
  }

  private JSONObject metadata(Catalogue c, String cache) throws Exception {
    return new JSONObject()
        .put("source", c.source.json())
        .put("count", c.channels.size())
        .put("updated", c.updated)
        .put("cache", cache);
  }

  private void save(Catalogue c, boolean activate) throws Exception {
    synchronized (STORE_LOCK) {
      JSONObject index = index();
      JSONArray old = index.getJSONArray("items"), items = new JSONArray();
      String previous = null;
      String cache = "catalogue-" + checkedId(c.source.id) + "-" + UUID.randomUUID();
      boolean replaced = false;
      for (int i = 0; i < old.length(); i++) {
        JSONObject item = old.getJSONObject(i);
        if (c.source.id.equals(item.getJSONObject("source").getString("id"))) {
          previous = item.optString("cache");
          items.put(metadata(c, cache));
          replaced = true;
        } else items.put(item);
      }
      if (!replaced) items.put(metadata(c, cache));
      writeSecret(cache, catalogueJson(c).toString());
      try {
        index.put("items", items);
        if (activate || index.optString("active").isEmpty()) index.put("active", c.source.id);
        writeSecret("playlists", index.toString());
      } catch (Exception error) {
        new AtomicFile(new File(context.getFilesDir(), cache + ".enc")).delete();
        throw error;
      }
      remember(c.source.id, cache, c);
      if (previous != null && !previous.isEmpty())
        new AtomicFile(new File(context.getFilesDir(), previous + ".enc")).delete();
    }
  }

  public LibraryState state() {
    try {
      return state(activeId());
    } catch (Exception ignored) {
      return new LibraryState();
    }
  }

  public LibraryState state(String id) {
    synchronized (STORE_LOCK) {
      LibraryState state = new LibraryState();
      try {
        if (id == null || id.isEmpty()) return state;
        entry(index(), id);
        String raw = readSecret("library-" + checkedId(id));
        if (raw == null) return state;
        JSONObject j = new JSONObject(raw);
        readList(j.optJSONArray("favourites"), state.favourites);
        readList(j.optJSONArray("recent"), state.recent);
        readList(j.optJSONArray("groupOrder"), state.groupOrder);
        readList(j.optJSONArray("hidden"), state.hidden);
        JSONObject aliases = j.optJSONObject("aliases");
        if (aliases != null)
          for (Iterator<String> it = aliases.keys(); it.hasNext(); ) {
            String key = it.next();
            state.aliases.put(key, aliases.optString(key));
          }
      } catch (Exception ignored) {
      }
      return state;
    }
  }

  private void readList(JSONArray a, Collection<String> destination) {
    if (a != null) for (int i = 0; i < a.length(); i++) destination.add(a.optString(i));
  }

  public void saveState(LibraryState state) throws Exception {
    saveState(activeId(), state);
  }

  public void saveState(String id, LibraryState state) throws Exception {
    synchronized (STORE_LOCK) {
      entry(index(), id);
      writeSecret(
          "library-" + checkedId(id),
          new JSONObject()
              .put("favourites", new JSONArray(state.favourites))
              .put("recent", new JSONArray(state.recent))
              .put("groupOrder", new JSONArray(state.groupOrder))
              .put("hidden", new JSONArray(state.hidden))
              .put("aliases", new JSONObject(state.aliases))
              .toString());
    }
  }

  void forgetCatalogueCache() {
    synchronized (STORE_LOCK) {
      memory.clear();
    }
  }

  JSONArray importJobs() throws Exception {
    synchronized (STORE_LOCK) {
      String raw = readSecret("import-jobs");
      return raw == null ? new JSONArray() : new JSONArray(raw);
    }
  }

  void saveImportJobs(JSONArray jobs) throws Exception {
    synchronized (STORE_LOCK) {
      writeSecret("import-jobs", jobs.toString());
    }
  }

  private SecretKey key() throws Exception {
    KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
    ks.load(null);
    if (!ks.containsAlias(KEY)) {
      KeyGenerator gen =
          KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
      gen.init(
          new KeyGenParameterSpec.Builder(
                  KEY, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
              .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
              .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
              .build());
      return gen.generateKey();
    }
    return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY, null)).getSecretKey();
  }

  private synchronized void writeSecret(String name, String value) throws Exception {
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.ENCRYPT_MODE, key());
    byte[] iv = cipher.getIV(), body = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
    AtomicFile file = new AtomicFile(new File(context.getFilesDir(), name + ".enc"));
    FileOutputStream stream = null;
    try {
      stream = file.startWrite();
      stream.write(iv.length);
      stream.write(iv);
      stream.write(body);
      file.finishWrite(stream);
    } catch (Exception e) {
      if (stream != null) file.failWrite(stream);
      throw e;
    }
  }

  private synchronized String readSecret(String name) throws Exception {
    AtomicFile file = new AtomicFile(new File(context.getFilesDir(), name + ".enc"));
    if (!file.getBaseFile().exists()) return null;
    byte[] data = file.readFully();
    int n = data[0] & 255;
    if (n != 12 || data.length < n + 17)
      throw new IOException("Local library could not be read. Reconnect your source.");
    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(
        Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Arrays.copyOfRange(data, 1, n + 1)));
    return new String(cipher.doFinal(data, n + 1, data.length - n - 1), StandardCharsets.UTF_8);
  }

  public Catalogue demo() {
    Source s = new Source();
    s.type = "demo";
    s.id = "demo";
    s.label = "Demo library";
    List<Channel> list = new ArrayList<>();
    String[] groups = {"Cinema", "Documentaries", "Culture", "Music"};
    String[] names = {
      "Bunny Cinema",
      "Sintel Stories",
      "Elephants Dream",
      "Animation Studio",
      "Nature Journal",
      "Wild Horizons",
      "Ocean Stories",
      "Earth After Dark",
      "The Culture Edit",
      "Design Stories",
      "Around the World",
      "The Weekend",
      "Jazz Sessions",
      "Acoustic Room",
      "Night Music",
      "Classical Stage"
    };

    for (int i = 0; i < names.length; i++)
      list.add(
          new Channel(
              "demo-" + i,
              names[i],
              groups[i / 4],
              "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
              "demo-" + i,
              "",
              Collections.emptyMap()));
    return new Catalogue(s, list, System.currentTimeMillis());
  }

  private Map<String, List<Programme>> demoGuide(List<Channel> channels) {
    Map<String, List<Programme>> map = new HashMap<>();
    long start = System.currentTimeMillis() / 3600000 * 3600000;
    for (Channel c : channels) {
      List<Programme> list = new ArrayList<>();
      for (int i = -1; i < 4; i++)
        list.add(
            new Programme(
                c.id,
                i == 0
                    ? "A little room for discovery"
                    : i == 1 ? "Stories worth staying for" : "The evening collection",
                "Sample programme information. Add your own playlist and XMLTV guide to see the"
                    + " real schedule for your channels.",
                start + i * 3600000L,
                start + (i + 1) * 3600000L));
      map.put(c.id, list);
    }
    return map;
  }
}
