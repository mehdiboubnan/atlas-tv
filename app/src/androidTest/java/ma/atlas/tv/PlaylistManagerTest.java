package ma.atlas.tv;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class PlaylistManagerTest {
  private Context context;
  private UiDevice device;
  private String cookie;

  @Before
  public void prepare() {
    context = ApplicationProvider.getApplicationContext();
    device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
  }

  private Repository isolated() {
    File directory = new File(context.getCacheDir(), "store-test-" + UUID.randomUUID());
    assertTrue(directory.mkdirs());
    return new Repository(
        new ContextWrapper(context) {
          @Override
          public Context getApplicationContext() {
            return this;
          }

          @Override
          public File getFilesDir() {
            return directory;
          }
        });
  }

  private void legacy(Repository repository, String name, JSONObject value) throws Exception {
    java.lang.reflect.Method writer =
        Repository.class.getDeclaredMethod("writeSecret", String.class, String.class);
    writer.setAccessible(true);
    writer.invoke(repository, name, value.toString());
  }

  @Test
  public void legacyCatalogueMigratesWithPreferences() throws Exception {
    Repository repo = isolated();
    JSONObject source =
        new JSONObject()
            .put("type", "m3u")
            .put("label", "Legacy library")
            .put("endpoint", "https://fixture.example/playlist?token=private-fixture");
    JSONObject channel =
        new JSONObject()
            .put("id", "legacy-one")
            .put("name", "Legacy One")
            .put("group", "Cinema")
            .put("url", "https://fixture.example/live.m3u8");
    legacy(
        repo,
        "catalogue",
        new JSONObject()
            .put("source", source)
            .put("channels", new JSONArray().put(channel))
            .put("updated", 1234));
    legacy(
        repo,
        "library",
        new JSONObject()
            .put("favourites", new JSONArray().put("legacy-one"))
            .put("recent", new JSONArray().put("legacy-one"))
            .put("groupOrder", new JSONArray().put("Cinema"))
            .put("hidden", new JSONArray().put("Cinema"))
            .put("aliases", new JSONObject().put("Cinema", "Films")));
    Repository.Catalogue migrated = repo.cached();
    assertEquals("Legacy library", migrated.source.label);
    assertEquals(1, migrated.channels.size());
    assertEquals(1, repo.playlists().size());
    assertEquals(migrated.source.id, repo.activeId());
    assertTrue(repo.state().favourites.contains("legacy-one"));
    assertTrue(repo.state().recent.contains("legacy-one"));
    assertTrue(repo.state().hidden.contains("Cinema"));
    assertEquals("Films", repo.state().label("Cinema"));
    assertEquals(Collections.singletonList("Cinema"), repo.state().groupOrder);
    assertEquals(
        "private-fixture",
        URI.create(repo.source(repo.activeId()).endpoint).getQuery().split("=")[1]);
  }

  private Repository.Source source(String label, String path) {
    Repository.Source source = new Repository.Source();
    source.label = label;
    source.endpoint = "http://10.0.2.2:8765/" + path;
    return source;
  }

  @Test
  public void playlistsIsolatePreferencesAndInvalidateCachedGenerations() throws Exception {
    Repository repo = isolated();
    Repository.Catalogue first = repo.importSource(source("First", "playlist.m3u"));
    LibraryState state = new LibraryState();
    state.favourites.add(first.channels.get(0).id);
    state.watched(first.channels.get(0).id);
    state.aliases.put("Cinema", "Films");
    repo.saveState(first.source.id, state);
    Repository.Catalogue second = repo.importSource(source("Second", "news.m3u"), false);
    assertEquals(first.source.id, repo.activeId());
    assertEquals(2, repo.playlists().size());
    assertTrue(repo.state(second.source.id).favourites.isEmpty());
    repo.activate(second.source.id);
    LibraryState news = repo.state();
    news.hidden.add("World");
    repo.saveState(news);
    repo.activate(first.source.id);
    assertEquals("Films", repo.state().label("Cinema"));
    assertTrue(repo.state().favourites.contains(first.channels.get(0).id));
    assertFalse(repo.state().hidden.contains("World"));
    assertEquals(3, repo.cached().channels.size());
    // A separate Repository object must invalidate an already decoded catalogue after refresh.
    java.lang.reflect.Field field = Repository.class.getDeclaredField("context");
    field.setAccessible(true);
    Repository other = new Repository((Context) field.get(repo));
    Repository.Source refreshed = other.source(first.source.id);
    refreshed.endpoint = "http://10.0.2.2:8765/paging.m3u";
    other.importSource(refreshed, false);
    assertEquals(42, repo.cached(first.source.id).channels.size());
    assertEquals("Films", repo.state().label("Cinema"));
    repo.remove(second.source.id);
    assertEquals(first.source.id, repo.activeId());
    repo.remove(first.source.id);
    assertTrue(repo.playlists().isEmpty());
    assertEquals("", repo.activeId());
    assertNull(repo.cached());
  }

  private void demo() throws Exception {
    Repository repo = new Repository(context);
    Repository.Source source = new Repository.Source();
    source.type = "demo";
    repo.importSource(source);
    repo.saveState("demo", new LibraryState());
    launch(true);
  }

  private void launch(boolean demo) {
    context.startActivity(
        new Intent(context, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("demo", demo));
    HomeTest.openLive(device);
    assertTrue(device.wait(Until.hasObject(By.desc("Playlists")), 10000));
  }

  private void moveDialog() {
    device.findObject(By.desc("Cinema group")).longClick();
    assertTrue(device.wait(Until.hasObject(By.text("Move multiple groups…")), 3000));
    device.findObject(By.text("Move multiple groups…")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Culture")), 3000));
    device.findObject(By.text("Culture")).click();
    device.findObject(By.text("Move selected (2)")).click();
    assertTrue(device.wait(Until.hasObject(By.textContains("2 selected")), 3000));
    device.takeScreenshot(new File(context.getExternalFilesDir(null), "atlas-multiple-groups.png"));
    device.pressDPadLeft();
  }

  @Test
  public void nativeMultipleGroupsMoveTogetherAndCancelRestoresOrder() throws Exception {
    demo();
    assertTrue(device.wait(Until.hasObject(By.desc("Cinema group")), 10000));
    moveDialog();
    device.pressDPadDown();
    device.pressDPadCenter();
    assertTrue(device.wait(Until.gone(By.textContains("ORGANISING GROUPS")), 3000));
    Repository repo = new Repository(context);
    List<String> expected = Arrays.asList("Documentaries", "Cinema", "Culture", "Music");
    assertEquals(expected, repo.state().groups(repo.cached().channels));
    moveDialog();
    device.pressDPadUp();
    device.pressBack();
    assertTrue(device.wait(Until.gone(By.textContains("ORGANISING GROUPS")), 3000));
    assertEquals(expected, repo.state().groups(repo.cached().channels));
  }

  @Test
  public void nativePlaylistPickerSwitchesWithoutReplacingSources() throws Exception {
    demo();
    Repository repo = new Repository(context);
    Repository.Catalogue added = repo.importSource(source("Picker News", "news.m3u"), false);
    device.findObject(By.desc("Playlists")).click();
    assertTrue(device.wait(Until.hasObject(By.textStartsWith("Picker News")), 3000));
    device.takeScreenshot(new File(context.getExternalFilesDir(null), "atlas-playlists.png"));
    device.findObject(By.textStartsWith("Picker News")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Picker News")), 5000));
    assertEquals(added.source.id, repo.activeId());
    assertTrue(repo.playlists().stream().anyMatch(p -> p.source.id.equals("demo")));
    repo.activate("demo");
    repo.remove(added.source.id);
  }

  private static class Reply {
    int status;
    String text, cookie;

    JSONObject json() throws Exception {
      return new JSONObject(text);
    }
  }

  private Reply request(String path, JSONObject body) throws Exception {
    return request(path, body, null);
  }

  private Reply request(String path, JSONObject body, String origin) throws Exception {
    HttpURLConnection connection =
        (HttpURLConnection) new URL("http://127.0.0.1:8097" + path).openConnection();
    connection.setConnectTimeout(3000);
    connection.setReadTimeout(30000);
    if (cookie != null) connection.setRequestProperty("Cookie", cookie);
    if (origin != null) connection.setRequestProperty("Origin", origin);
    if (body != null) {
      connection.setRequestMethod("POST");
      connection.setDoOutput(true);
      connection.setRequestProperty("X-Atlas-Client", "manager");
      connection.setRequestProperty("Content-Type", "application/json");
      byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
      connection.setFixedLengthStreamingMode(bytes.length);
      try (OutputStream stream = connection.getOutputStream()) {
        stream.write(bytes);
      }
    }
    Reply reply = new Reply();
    reply.status = connection.getResponseCode();
    reply.cookie = connection.getHeaderField("Set-Cookie");
    InputStream stream =
        reply.status >= 400 ? connection.getErrorStream() : connection.getInputStream();
    try (InputStream input = stream;
        ByteArrayOutputStream output = new ByteArrayOutputStream()) {
      byte[] buffer = new byte[4096];
      int count;
      while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
      reply.text = output.toString("UTF-8");
    } finally {
      connection.disconnect();
    }
    return reply;
  }

  private Reply importAndWait(String path, JSONObject body) throws Exception {
    Reply accepted = request(path, body);
    assertEquals(202, accepted.status);
    awaitJob(accepted.json().getJSONObject("job").getString("id"));
    return accepted;
  }

  private JSONObject awaitJob(String id) throws Exception {
    long end = android.os.SystemClock.elapsedRealtime() + 30000;
    while (android.os.SystemClock.elapsedRealtime() < end) {
      JSONArray jobs = request("/api/imports", null).json().getJSONArray("jobs");
      for (int i = 0; i < jobs.length(); i++) {
        JSONObject job = jobs.getJSONObject(i);
        if (!job.getString("id").equals(id)) continue;
        assertNotEquals(job.optString("error"), "failed", job.getString("status"));
        if (job.getString("status").equals("succeeded")) return job;
      }
      Thread.sleep(100);
    }
    throw new AssertionError("Import did not finish");
  }

  @Test
  public void backgroundImportsLeaveTheManagerUsableAfterBrowserDisconnects() throws Exception {
    demo();
    String pin = manager();
    Reply paired = request("/api/pair", new JSONObject().put("code", pin));
    cookie = paired.cookie.split(";")[0];
    long start = android.os.SystemClock.elapsedRealtime();
    Reply first =
        request(
            "/api/playlists",
            new JSONObject()
                .put("name", "Slow queued fixture")
                .put("endpoint", "http://10.0.2.2:8765/slow.m3u?delay=5")
                .put("type", "m3u"));
    assertEquals(202, first.status);
    assertTrue(
        "Download should not hold the HTTP request",
        android.os.SystemClock.elapsedRealtime() - start < 1800);
    Reply second =
        request(
            "/api/playlists",
            new JSONObject()
                .put("name", "Second queued fixture")
                .put("endpoint", "http://10.0.2.2:8765/news.m3u")
                .put("type", "m3u"));
    assertEquals(202, second.status);
    assertEquals(
        409,
        request(
                "/api/imports/" + first.json().getJSONObject("job").getString("id") + "/dismiss",
                new JSONObject())
            .status);
    assertEquals("demo", request("/api/state", null).json().getString("activeId"));
    JSONObject playlist = request("/api/state", null).json().getJSONObject("playlist");
    JSONObject change =
        new JSONObject()
            .put("revision", playlist.getString("revision"))
            .put(
                "order",
                new JSONArray().put("Culture").put("Cinema").put("Documentaries").put("Music"))
            .put("hidden", new JSONArray())
            .put("aliases", new JSONObject());
    assertEquals(200, request("/api/playlists/demo/groups", change).status);
    assertEquals(200, request("/api/logout", new JSONObject()).status);
    assertEquals(401, request("/api/imports", null).status);
    paired = request("/api/pair", new JSONObject().put("code", pin));
    cookie = paired.cookie.split(";")[0];
    awaitJob(first.json().getJSONObject("job").getString("id"));
    awaitJob(second.json().getJSONObject("job").getString("id"));
    Repository repo = new Repository(context);
    assertEquals("demo", repo.activeId());
    assertEquals("Culture", repo.state().groupOrder.get(0));
    repo.remove(first.json().getJSONObject("job").getString("playlistId"));
    repo.remove(second.json().getJSONObject("job").getString("playlistId"));
  }

  @Test
  public void failedImportCanBeRetriedWithoutSendingCredentialsBack() throws Exception {
    demo();
    String pin = manager();
    Reply pair = request("/api/pair", new JSONObject().put("code", pin));
    cookie = pair.cookie.split(";")[0];
    Reply accepted =
        request(
            "/api/playlists",
            new JSONObject()
                .put("name", "Retry fixture")
                .put("type", "m3u")
                .put("endpoint", "http://10.0.2.2:8765/flaky.m3u?case=" + UUID.randomUUID()));
    assertEquals(202, accepted.status);
    String id = accepted.json().getJSONObject("job").getString("id");
    JSONObject failed = null;
    long end = android.os.SystemClock.elapsedRealtime() + 10000;
    while (failed == null && android.os.SystemClock.elapsedRealtime() < end) {
      Reply status = request("/api/imports", null);
      assertFalse(status.text.contains("10.0.2.2"));
      JSONArray jobs = status.json().getJSONArray("jobs");
      for (int i = 0; i < jobs.length(); i++)
        if (jobs.getJSONObject(i).getString("id").equals(id)
            && jobs.getJSONObject(i).getString("status").equals("failed"))
          failed = jobs.getJSONObject(i);
      Thread.sleep(100);
    }
    assertNotNull("Provider error should become a failed job", failed);
    Reply retry = request("/api/imports/" + id + "/retry", new JSONObject());
    assertEquals(202, retry.status);
    JSONObject finished = awaitJob(retry.json().getJSONObject("job").getString("id"));
    assertEquals(1, finished.getInt("channels"));
    assertEquals(200, request("/api/imports/" + id + "/dismiss", new JSONObject()).status);
    assertFalse(request("/api/imports", null).text.contains(id));
    new Repository(context).remove(finished.getString("playlistId"));
  }

  @Test
  public void interruptedImportsRecoverFromEncryptedQueue() throws Exception {
    Repository repo = isolated();
    Repository.Source source = source("Recovered fixture", "news.m3u");
    repo.saveImportJobs(
        new JSONArray()
            .put(
                new JSONObject()
                    .put("id", UUID.randomUUID().toString())
                    .put("source", source.json())
                    .put("operation", "add")
                    .put("status", "running")
                    .put("activate", false)));
    PlaylistImports queue = new PlaylistImports(repo);
    try {
      long end = android.os.SystemClock.elapsedRealtime() + 10000;
      while (!queue.snapshot().getJSONObject(0).getString("status").equals("succeeded")
          && android.os.SystemClock.elapsedRealtime() < end) Thread.sleep(100);
      assertEquals("succeeded", queue.snapshot().getJSONObject(0).getString("status"));
      assertEquals(2, repo.cached(source.id).channels.size());
      assertFalse(queue.snapshot().toString().contains("10.0.2.2"));
    } finally {
      java.lang.reflect.Field worker = PlaylistImports.class.getDeclaredField("worker");
      worker.setAccessible(true);
      ((java.util.concurrent.ExecutorService) worker.get(queue)).shutdownNow();
    }
  }

  private String manager() {
    device.findObject(By.desc("Playlists")).click();
    device.wait(Until.findObject(By.text("Add playlist")), 3000).click();
    assertTrue(device.wait(Until.hasObject(By.text("Enter on TV")), 3000));
    device.findObject(By.text("Add from computer")).click();
    UiObject2 code = device.wait(Until.findObject(By.desc("Pairing code")), 3000);
    assertNotNull(code);
    device.takeScreenshot(new File(context.getExternalFilesDir(null), "atlas-manager.png"));
    String pin = code.getText();
    device.findObject(By.text("Keep sharing")).click();
    return pin;
  }

  @Test
  public void embeddedManagerPairsAndEditsTheLiveLibrary() throws Exception {
    demo();
    String pin = manager();
    assertEquals(401, request("/api/state", null).status);
    assertEquals(401, request("/api/pair", new JSONObject().put("code", "invalid")).status);
    Reply paired = request("/api/pair", new JSONObject().put("code", pin));
    assertEquals(200, paired.status);
    cookie = paired.cookie.split(";")[0];
    assertEquals(403, request("/api/logout", new JSONObject(), "http://elsewhere.example").status);
    Reply initial = request("/api/state", null);
    assertEquals(200, initial.status);
    assertEquals("demo", initial.json().getString("activeId"));
    assertFalse(initial.text.contains("test-streams.mux.dev"));
    assertEquals(
        202,
        importAndWait(
                "/api/playlists",
                new JSONObject()
                    .put("name", "Manager News")
                    .put("type", "m3u")
                    .put("endpoint", "http://10.0.2.2:8765/news.m3u"))
            .status);
    JSONArray playlists = request("/api/state", null).json().getJSONArray("playlists");
    String id = "";
    for (int i = 0; i < playlists.length(); i++)
      if (playlists.getJSONObject(i).getString("name").equals("Manager News"))
        id = playlists.getJSONObject(i).getString("id");
    assertFalse(id.isEmpty());
    String path = "/api/playlists/" + id;
    JSONObject snapshot = request("/api/state?playlist=" + id, null).json();
    assertEquals("demo", snapshot.getString("activeId"));
    JSONObject playlist = snapshot.getJSONObject("playlist");
    JSONObject patch =
        new JSONObject()
            .put("revision", playlist.getString("revision"))
            .put("order", new JSONArray().put("World").put("News"))
            .put("hidden", new JSONArray().put("News"))
            .put("aliases", new JSONObject().put("World", "World Wide"));
    assertEquals(200, request(path + "/groups", patch).status);
    assertEquals(409, request(path + "/groups", patch).status);
    assertEquals(200, request(path + "/activate", new JSONObject()).status);
    assertTrue(device.wait(Until.hasObject(By.text("Manager News")), 5000));
    assertTrue(device.wait(Until.hasObject(By.desc("World Wide group")), 3000));
    assertNull(device.findObject(By.desc("News group")));
    assertEquals(
        202,
        importAndWait(path, new JSONObject().put("name", "Renamed News").put("type", "m3u"))
            .status);
    assertTrue(device.wait(Until.hasObject(By.text("Renamed News")), 5000));
    assertEquals(202, importAndWait(path + "/refresh", new JSONObject()).status);
    Repository repo = new Repository(context);
    assertEquals("World Wide", repo.state().label("World"));
    assertEquals("http://10.0.2.2:8765/news.m3u", repo.source(id).endpoint);
    assertEquals(200, request(path + "/remove", new JSONObject()).status);
    assertTrue(device.wait(Until.hasObject(By.desc("Cinema group")), 5000));
    assertEquals(200, request("/api/logout", new JSONObject()).status);
    assertEquals(401, request("/api/state", null).status);
    manager();
    UiObject2 playlistsButton = device.wait(Until.findObject(By.desc("Playlists")), 3000);
    assertNotNull(playlistsButton);
    playlistsButton.click();
    assertTrue(device.wait(Until.hasObject(By.text("Playlist options")), 3000));
    device.findObject(By.text("Playlist options")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Manage from computer")), 3000));
    device.findObject(By.text("Manage from computer")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Stop sharing")), 3000));
    device.findObject(By.text("Stop sharing")).click();
    assertTrue(device.wait(Until.gone(By.text("Stop sharing")), 3000));
    try {
      request("/api/state", null);
      fail("Stopped manager should refuse connections");
    } catch (IOException expected) {
    }
  }
}
