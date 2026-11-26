package ma.atlas.tv;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.*;
import java.io.File;
import java.nio.file.Files;
import org.junit.*;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class TvSmokeTest {
  private UiDevice device;
  private Context context;

  @Before
  public void launch() throws Exception {
    device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
    context = ApplicationProvider.getApplicationContext();
    Repository repo = new Repository(context);
    LibraryState demoState = repo.state("demo");
    demoState.recent.clear();
    if (repo.playlists().stream().anyMatch(p -> p.source.id.equals("demo")))
      repo.saveState("demo", demoState);
    Intent intent =
        new Intent(context, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("demo", true);
    context.startActivity(intent);
    HomeTest.openLive(device);
    assertTrue(device.wait(Until.hasObject(By.desc("Cinema group")), 15000));
  }

  @Test
  public void connectM3uThroughLibrary() throws Exception {
    device.findObject(By.desc("Playlists")).click();
    device.wait(Until.findObject(By.text("Add playlist")), 3000).click();
    assertTrue(device.wait(Until.hasObject(By.text("Add from computer")), 3000));
    device.findObject(By.text("Enter on TV")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Connect your television")), 3000));
    device.pressBack();
    device.findObject(By.desc("Playlists")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Playlist options")), 3000));
    device.findObject(By.text("Playlist options")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Edit current playlist")), 3000));
    device.findObject(By.text("Edit current playlist")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Connect your television")), 3000));
    device.takeScreenshot(new File(context.getExternalFilesDir(null), "atlas-source.png"));
    java.util.List<UiObject2> fields = device.findObjects(By.clazz("android.widget.EditText"));
    assertEquals(3, fields.size());
    fields.get(0).setText("Fixture library");
    fields.get(1).setText("http://10.0.2.2:8765/playlist.m3u");
    device.findObject(By.text("Connect")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Fixture library")), 10000));
    assertTrue(device.wait(Until.hasObject(By.desc("Test Channel 1")), 3000));
    assertEquals(3, new Repository(context).cached().channels.size());
  }

  @Test
  public void remoteBrowsingFavouritesReorderAndPersistence() throws Exception {
    UiObject2 group = device.findObject(By.desc("Cinema group"));
    group.click();
    assertTrue(device.wait(Until.hasObject(By.desc("Bunny Cinema")), 5000));
    device.findObject(By.desc("Bunny Cinema")).longClick();
    assertTrue(device.wait(Until.hasObject(By.text("Add to Favourites")), 3000));
    device.findObject(By.text("Add to Favourites")).click();
    device.findObject(By.desc("Favourites group")).click();
    assertTrue(device.wait(Until.hasObject(By.desc("Bunny Cinema, favourite")), 3000));
    device.findObject(By.desc("Cinema group")).longClick();
    assertTrue(device.wait(Until.hasObject(By.text("Reorder groups")), 3000));
    device.findObject(By.text("Reorder groups")).click();
    assertTrue(
        device.wait(
            Until.hasObject(By.textContains("ORGANISING GROUPS")),
            3000)); /* Touch-based longClick leaves Android in touch mode. The first arrow restores D-pad focus. */
    device.pressDPadLeft();
    device.pressDPadDown();
    device.waitForIdle();
    device.pressDPadCenter();
    assertTrue(
        "Reorder should close after OK",
        device.wait(Until.gone(By.textContains("ORGANISING GROUPS")), 3000));
    Repository repo = new Repository(context);
    assertTrue(repo.state().favourites.contains("demo-0"));
    assertEquals("Documentaries", repo.state().groups(repo.demo().channels).get(0));
    for (File file : context.getFilesDir().listFiles())
      if (file.getName().endsWith(".enc")) {
        String encrypted =
            new String(
                Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.ISO_8859_1);
        assertFalse(encrypted.contains("test-streams.mux.dev"));
        assertFalse(encrypted.contains("Bunny Cinema"));
      }
    device.takeScreenshot(new File(context.getExternalFilesDir(null), "atlas-favourites.png"));

    device.findObject(By.desc("Cinema group")).longClick();
    assertTrue(device.wait(Until.hasObject(By.text("Reorder groups")), 3000));
    device.findObject(By.text("Reorder groups")).click();
    assertTrue(device.wait(Until.hasObject(By.textContains("ORGANISING GROUPS")), 3000));
    device.pressDPadLeft();
    device.pressDPadUp();
    device.pressBack();
    assertTrue(device.wait(Until.gone(By.textContains("ORGANISING GROUPS")), 3000));
    assertEquals("Documentaries", repo.state().groups(repo.demo().channels).get(0));
  }

  @Test
  public void previewFullscreenPlaybackAndRecentHistory() throws Exception {
    device.findObject(By.desc("Cinema group")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Bunny Cinema")), 3000));
    device.findObject(By.text("Bunny Cinema")).click();
    assertTrue(device.wait(Until.hasObject(By.descStartsWith("Channel preview")), 3000));
    assertTrue(device.hasObject(By.desc("Channel browser")));
    device.findObject(By.text("Bunny Cinema")).click();
    assertTrue(device.wait(Until.gone(By.desc("Channel browser")), 3000));
    Repository repo = new Repository(context);
    long deadline = android.os.SystemClock.elapsedRealtime() + 30000;
    while (!repo.state().recent.contains("demo-0")
        && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(250);
    assertTrue(
        "HLS video should play for five seconds and enter history",
        repo.state().recent.contains("demo-0"));
    device.pressBack();
    assertTrue(device.wait(Until.hasObject(By.desc("Channel browser")), 3000));
    device.takeScreenshot(new File(context.getExternalFilesDir(null), "atlas-live.png"));
    device.findObject(By.desc("Recently watched group")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Bunny Cinema")), 3000));
  }

  @Test
  public void channelKeysPageFocusedListsAndStillZapFullscreen() throws Exception {
    Repository.Source source = new Repository.Source();
    source.endpoint = "http://10.0.2.2:8765/paging.m3u";
    assertEquals(42, new Repository(context).importSource(source).channels.size());
    Intent cached =
        new Intent(context, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(cached)) {
      HomeTest.openLive(device);
      assertTrue(device.wait(Until.hasObject(By.desc("Paging Channel 01")), 10000));
      focusRow(scenario, "Paging Channel 01");
      holdListArrow(scenario, KeyEvent.KEYCODE_DPAD_UP, 1, 1, "Paging Channel %02d");
      holdListArrow(scenario, KeyEvent.KEYCODE_DPAD_DOWN, 1, 42, "Paging Channel %02d");
      holdListArrow(scenario, KeyEvent.KEYCODE_DPAD_UP, 42, 1, "Paging Channel %02d");
      assertTrue(device.hasObject(By.text("PAGING CHANNEL 01")));
      assertTrue(device.hasObject(By.text("Programme guide unavailable")));
      assertFalse(device.hasObject(By.descStartsWith("Channel preview")));
      device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_UP);
      assertFocused("Paging Channel 01");
      device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_DOWN);
      UiObject2 focused = device.wait(Until.findObject(By.focused(true)), 3000);
      assertNotNull(focused);
      String pageChannel = focused.getContentDescription();
      assertTrue(pageChannel.startsWith("Paging Channel "));
      assertNotEquals("Paging Channel 01", pageChannel);
      assertNotEquals("Paging Channel 02", pageChannel);
      device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_UP);
      assertFocused("Paging Channel 01");
      for (int i = 0; i < 12; i++) device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_DOWN);
      assertFocused("Paging Channel 42");
      device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_DOWN);
      assertFocused("Paging Channel 42");

      focusRow(scenario, "Paging Group 01 group");
      holdListArrow(scenario, KeyEvent.KEYCODE_DPAD_DOWN, 1, 42, "Paging Group %02d group");
      assertTrue(device.wait(Until.hasObject(By.desc("Paging Channel 42")), 3000));
      holdListArrow(scenario, KeyEvent.KEYCODE_DPAD_UP, 42, 1, "Paging Group %02d group");
      assertTrue(device.wait(Until.hasObject(By.desc("Paging Channel 01")), 3000));
      device.pressDPadUp();
      device.pressDPadUp();
      device.pressDPadUp();
      assertFocused("All channels group");
      device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_UP);
      assertFocused("All channels group");
      device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_DOWN);
      focused = device.wait(Until.findObject(By.focused(true)), 3000);
      assertNotNull(focused);
      String pageGroup = focused.getContentDescription();
      assertTrue(pageGroup.startsWith("Paging Group "));
      assertNotEquals("Paging Group 01 group", pageGroup);
      device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_UP);
      assertFocused("All channels group");
      for (int i = 0; i < 12; i++) device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_DOWN);
      assertFocused("Paging Group 42 group");
      assertTrue(device.wait(Until.hasObject(By.desc("Paging Channel 42")), 3000));
      assertNull(device.findObject(By.desc("Paging Channel 01")));
      device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_DOWN);
      assertFocused("Paging Group 42 group");
      for (int i = 0; i < 12; i++) device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_UP);
      assertFocused("All channels group");

      // Browsing back to All channels resets that list to its first page.
      focusRow(scenario, "Paging Channel 01");
      for (int i = 0; i < 12; i++) device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_DOWN);
      assertFocused("Paging Channel 42");
      device.pressDPadCenter();
      assertTrue(device.wait(Until.hasObject(By.descStartsWith("Channel preview")), 3000));
      device.pressDPadUp();
      assertFocused("Paging Channel 41");
      assertTrue(device.hasObject(By.text("PAGING CHANNEL 41")));
      assertTrue(device.hasObject(By.descStartsWith("Channel preview")));
      device.pressDPadDown();
      assertFocused("Paging Channel 42");
      assertTrue(device.hasObject(By.descStartsWith("Channel preview")));
      device.pressDPadCenter();
      assertTrue(device.wait(Until.gone(By.desc("Channel browser")), 3000));
      device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_UP);
      device.pressBack();
      assertFocused("Paging Channel 41");
      device.pressDPadCenter();
      device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_DOWN);
      device.pressBack();
      assertFocused("Paging Channel 42");
    }
  }

  @Test
  public void fullscreenBarFavouritesTracksAndReveal() throws Exception {
    device.findObject(By.desc("Cinema group")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Bunny Cinema")), 3000));
    device.findObject(By.text("Bunny Cinema")).click();
    assertTrue(device.wait(Until.hasObject(By.descStartsWith("Channel preview")), 3000));
    device.findObject(By.text("Bunny Cinema")).click();
    assertTrue(device.wait(Until.hasObject(By.desc("Back to channel list")), 3000));
    Repository repo = new Repository(context);
    boolean wasFavourite = repo.state().favourites.contains("demo-0");
    device
        .findObject(By.desc(wasFavourite ? "Remove from Favourites" : "Add to Favourites"))
        .click();
    assertTrue(
        device.wait(
            Until.hasObject(By.desc(wasFavourite ? "Add to Favourites" : "Remove from Favourites")),
            3000));
    assertEquals(!wasFavourite, repo.state().favourites.contains("demo-0"));
    device
        .findObject(By.desc(wasFavourite ? "Add to Favourites" : "Remove from Favourites"))
        .click();
    assertTrue(
        device.wait(
            Until.hasObject(By.desc(wasFavourite ? "Remove from Favourites" : "Add to Favourites")),
            3000));
    assertEquals(wasFavourite, repo.state().favourites.contains("demo-0"));
    device.findObject(By.desc("Next channel")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Sintel Stories")), 3000));
    device.findObject(By.desc("Previous channel")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Bunny Cinema")), 3000));
    assertTrue(device.wait(Until.hasObject(By.desc("Audio language").enabled(true)), 15000));
    device.findObject(By.desc("Audio language")).click();
    assertTrue(device.wait(Until.hasObject(By.text("Audio language")), 3000));
    device.takeScreenshot(new File(context.getExternalFilesDir(null), "atlas-audio.png"));
    device.pressBack();
    assertTrue(device.wait(Until.hasObject(By.desc("Pause")), 3000));
    device.findObject(By.desc("Pause")).click();
    assertTrue(device.wait(Until.hasObject(By.desc("Play")), 3000));
    Thread.sleep(5500);
    assertTrue(
        "Controls stay available while paused", device.hasObject(By.desc("Back to channel list")));
    device.findObject(By.desc("Play")).click();
    assertTrue(device.wait(Until.gone(By.desc("Back to channel list")), 10000));
    device.pressDPadCenter();
    if (!device.wait(Until.hasObject(By.desc("Pause")), 3000)) {
      device.takeScreenshot(new File(context.getExternalFilesDir(null), "reveal-failure.png"));
      device.dumpWindowHierarchy(new File(context.getExternalFilesDir(null), "reveal-failure.xml"));
      fail(
          "First OK did not reveal playing controls; foreground=" + device.getCurrentPackageName());
    }
    device.takeScreenshot(new File(context.getExternalFilesDir(null), "atlas-fullscreen.png"));
    device.pressDPadCenter();
    assertTrue(
        "First OK reveals; second OK activates Play/Pause",
        device.wait(Until.hasObject(By.desc("Play")), 3000));
    device.findObject(By.desc("Back to channel list")).click();
    assertTrue(device.wait(Until.hasObject(By.desc("Channel browser")), 3000));
  }

  private void holdListArrow(
      ActivityScenario<MainActivity> scenario, int key, int from, int to, String rowFormat) {
    int step = key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1;
    long downTime = android.os.SystemClock.uptimeMillis();
    int repeats = Math.abs(to - from);
    // Groups continue above the first provider group into Recently watched and Favourites.
    if (step > 0 || rowFormat.startsWith("Paging Channel")) repeats += 4;
    for (int repeat = 0; repeat < repeats; repeat++) {
      int expected = Math.max(1, Math.min(42, from + step * (repeat + 1)));
      int count = repeat;
      scenario.onActivity(
          activity -> {
            activity.dispatchKeyEvent(
                new KeyEvent(
                    downTime,
                    android.os.SystemClock.uptimeMillis(),
                    KeyEvent.ACTION_DOWN,
                    key,
                    count));
            assertEquals(
                String.format(java.util.Locale.ROOT, rowFormat, expected),
                activity.getCurrentFocus().getContentDescription());
          });
    }
    scenario.onActivity(
        activity -> activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key)));
  }

  private void assertFocused(String description) {
    boolean focused = device.wait(Until.hasObject(By.focused(true).desc(description)), 3000);
    if (!focused) {
      device.takeScreenshot(
          new File(context.getExternalFilesDir(null), "paging-focus-failure.png"));
      try {
        device.dumpWindowHierarchy(
            new File(context.getExternalFilesDir(null), "paging-focus-failure.xml"));
      } catch (Exception ignored) {
      }
      UiObject2 actual = device.findObject(By.focused(true));
      fail(
          "Expected remote focus on "
              + description
              + "; actual="
              + (actual == null
                  ? "none"
                  : actual.getContentDescription() + " / " + actual.getText()));
    }
  }

  private void focusRow(ActivityScenario<MainActivity> scenario, String description) {
    InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
    InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    scenario.onActivity(
        activity -> {
          View row = findDescription(activity.getWindow().getDecorView(), description);
          assertNotNull("Missing visible row " + description, row);
          assertTrue(row.requestFocus());
        });
    assertFocused(description);
  }

  private View findDescription(View view, String description) {
    if (description.equals(view.getContentDescription())) return view;
    if (view instanceof ViewGroup) {
      ViewGroup children = (ViewGroup) view;
      for (int i = 0; i < children.getChildCount(); i++) {
        View found = findDescription(children.getChildAt(i), description);
        if (found != null) return found;
      }
    }
    return null;
  }

  @Test
  public void providerImportAndXmltvOverHttp() throws Exception {
    Repository repo = new Repository(context);
    Repository.Source m3u = new Repository.Source();
    m3u.endpoint = "http://10.0.2.2:8765/playlist.m3u";
    Repository.Catalogue c = repo.importSource(m3u);
    assertEquals(3, c.channels.size());
    assertEquals("Cinema", c.channels.get(0).group);
    assertFalse(repo.guide(c).isEmpty());
    Repository.Source xc = new Repository.Source();
    xc.type = "xtream";
    xc.endpoint = "http://10.0.2.2:8765";
    xc.username = "atlas-test";
    xc.password = "test-only";
    Repository.Catalogue x = repo.importSource(xc);
    assertEquals(2, x.channels.size());
    assertEquals("Cinema", x.channels.get(0).group);
    assertEquals(2, repo.cached().channels.size());
  }
}
