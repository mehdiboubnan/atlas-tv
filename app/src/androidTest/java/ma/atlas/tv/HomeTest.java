package ma.atlas.tv;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.*;
import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class HomeTest {
  static void openLive(UiDevice device) {
    UiObject2 live = device.wait(Until.findObject(By.desc("Live TV")), 12000);
    assertNotNull(live);
    live.click();
    assertTrue(device.wait(Until.hasObject(By.desc("Channel browser")), 5000));
  }

  private final Context context = ApplicationProvider.getApplicationContext();
  private final UiDevice device =
      UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());

  @Test
  public void homeSwitchesPlaylistsAndPlaysMoviesAndEpisodes() throws Exception {
    InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
    Repository repo = new Repository(context);
    String previous = repo.activeId();
    Repository.Source m3u = new Repository.Source();
    m3u.label = "Live fixture";
    m3u.endpoint = "http://10.0.2.2:8765/news.m3u";
    Repository.Source xtream = new Repository.Source();
    xtream.type = "xtream";
    xtream.label = "On-demand fixture";
    xtream.endpoint = "http://10.0.2.2:8765";
    xtream.username = "atlas-test";
    xtream.password = "test-only";
    try {
      repo.importSource(m3u, false);
      repo.importSource(xtream);
      try (ActivityScenario<MainActivity> scenario =
          ActivityScenario.launch(
              new Intent(context, MainActivity.class)
                  .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK))) {
        assertTrue(device.wait(Until.hasObject(By.desc("Live TV").focused(true)), 12000));
        assertTrue(device.hasObject(By.desc("Current playlist: On-demand fixture")));
        device.takeScreenshot(new File(context.getExternalFilesDir(null), "atlas-home-check.png"));
        device.pressDPadRight();
        device.pressDPadRight();
        assertTrue(device.wait(Until.hasObject(By.desc("Movies").focused(true)), 3000));
        device.pressDPadCenter();
        assertTrue(device.wait(Until.hasObject(By.desc("Sample Film").focused(true)), 10000));
        assertTrue(device.hasObject(By.textContains("2025")));
        assertTrue(device.hasObject(By.textContains("7.5/10")));
        device.pressDPadRight();
        assertTrue(device.wait(Until.hasObject(By.desc("Next Film").focused(true)), 3000));
        assertBackdrop(scenario);
        device.takeScreenshot(
            new File(context.getExternalFilesDir(null), "atlas-movies-check.png"));
        device.pressDPadDown();
        assertTrue(device.wait(Until.hasObject(By.desc("Forest Film").focused(true)), 3000));
        device.pressDPadCenter();
        assertPlayback();
        device.pressBack();
        assertTrue(device.wait(Until.hasObject(By.desc("Forest Film").focused(true)), 4000));
        device.pressBack();

        assertTrue(device.wait(Until.hasObject(By.desc("Movies").focused(true)), 3000));
        device.pressDPadLeft();
        device.pressDPadCenter();
        assertTrue(device.wait(Until.hasObject(By.desc("Sample Show").focused(true)), 10000));
        assertBackdrop(scenario);
        device.takeScreenshot(new File(context.getExternalFilesDir(null), "atlas-shows-check.png"));
        device.pressDPadUp();
        assertTrue(device.wait(Until.hasObject(By.text("View episodes").focused(true)), 3000));
        device.pressDPadCenter();
        assertTrue(
            device.wait(
                Until.hasObject(By.textContains("First season premiere").focused(true)), 10000));
        assertBackdrop(scenario);
        device.takeScreenshot(
            new File(context.getExternalFilesDir(null), "atlas-episodes-check.png"));
        UiObject2 season = device.findObject(By.text("Season 1"));
        assertNotNull(season);
        season.click();
        device.wait(Until.findObject(By.text("Season 2")), 4000).click();
        device.wait(Until.findObject(By.textContains("Second season premiere")), 4000).click();
        assertPlayback();
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        device.pressBack();
        assertTrue(device.wait(Until.hasObject(By.textContains("Second season premiere")), 3000));
        device.pressBack();
        device.pressBack();
        assertTrue(device.wait(Until.hasObject(By.desc("TV Shows").focused(true)), 3000));
        device.pressDPadUp();
        assertTrue(device.wait(Until.hasObject(By.desc("Playlists").focused(true)), 3000));
        device.pressDPadCenter();
        device.wait(Until.findObject(By.textStartsWith("Live fixture  ·")), 4000).click();
        assertTrue(device.wait(Until.hasObject(By.desc("Current playlist: Live fixture")), 5000));
        device.findObject(By.desc("Movies")).click();
        assertTrue(
            device.wait(Until.hasObject(By.textContains("requires an Xtream playlist")), 3000));
        device.pressBack();
        device.findObject(By.desc("Add playlist")).click();
        assertTrue(device.wait(Until.hasObject(By.text("Add from computer")), 3000));
      }
    } finally {
      if (!previous.isEmpty()) repo.activate(previous);
      repo.remove(xtream.id);
      repo.remove(m3u.id);
    }
  }

  private void assertBackdrop(ActivityScenario<MainActivity> scenario) {
    AtomicReference<String> lastState = new AtomicReference<>("backdrop not attached");
    long deadline = SystemClock.elapsedRealtime() + 4000;
    do {
      scenario.onActivity(
          activity -> {
            ImageView image = backdropImage(activity.getWindow().getDecorView());
            if (image != null) {
              lastState.set(
                  image.getWidth()
                      + " by "
                      + image.getHeight()
                      + ", alpha "
                      + image.getAlpha()
                      + ", drawable "
                      + (image.getDrawable() != null));
              if (image.getDrawable() != null && image.getAlpha() > .95f && image.getHeight() > 0)
                lastState.set("ready");
            }
          });
      if ("ready".equals(lastState.get())) {
        SystemClock.sleep(175);
        return;
      }
      SystemClock.sleep(40);
    } while (SystemClock.elapsedRealtime() < deadline);
    fail("Expected artwork for the focused title: " + lastState.get());
  }

  private ImageView backdropImage(View view) {
    if (view instanceof DemandBackdrop backdrop) return backdrop;
    if (view instanceof ViewGroup group) {
      for (int i = 0; i < group.getChildCount(); i++) {
        ImageView found = backdropImage(group.getChildAt(i));
        if (found != null) return found;
      }
    }
    return null;
  }

  @Test
  public void loadsBothOnDemandCataloguesPastThePreviousSizeLimit() throws Exception {
    Repository.Source source = new Repository.Source();
    source.type = "xtream";
    source.endpoint = "http://10.0.2.2:8765/large-catalogue";
    for (OnDemand.Section section : OnDemand.Section.values()) {
      List<OnDemand.Title> titles = OnDemand.titles(source, section);
      assertEquals(2, titles.size());
      assertEquals("First title", titles.get(0).name());
      assertEquals("Last title", titles.get(1).name());
      assertEquals("Large fixture", titles.get(1).category());
    }
  }

  private void assertPlayback() {
    assertTrue(device.wait(Until.hasObject(By.desc("Full screen video")), 5000));
    assertTrue(device.wait(Until.hasObject(By.textContains("H.264")), 20000));
    assertTrue(device.hasObject(By.desc("Forward 30 seconds")));
  }
}
