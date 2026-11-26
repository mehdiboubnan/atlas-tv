package ma.atlas.tv;

import static org.junit.Assert.*;

import android.content.*;
import android.view.*;
import android.widget.TextView;
import androidx.test.core.app.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.*;
import java.io.File;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class NativeNavigationTest {
  private View find(View view, String description) {
    if (description.equals(view.getContentDescription())) return view;
    if (view instanceof ViewGroup)
      for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
        View match = find(((ViewGroup) view).getChildAt(i), description);
        if (match != null) return match;
      }
    return null;
  }

  private void focus(ActivityScenario<MainActivity> scenario, String description) {
    InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
    scenario.onActivity(
        activity -> {
          View view = find(activity.getWindow().getDecorView(), description);
          assertNotNull(view);
          assertTrue(view.requestFocus());
        });
    UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).waitForIdle();
  }

  private void redraw(View view) {
    view.invalidate();
    if (view instanceof ViewGroup)
      for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++)
        redraw(((ViewGroup) view).getChildAt(i));
  }

  private void capture(
      ActivityScenario<MainActivity> scenario, UiDevice device, Context context, String name) {
    // Repaint the complete activity before reading its compositor frame behind a native dialog.
    scenario.onActivity(
        activity -> {
          View decor = activity.getWindow().getDecorView();
          decor.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
          redraw(decor);
        });
    device.waitForIdle();
    device.takeScreenshot(new File(context.getExternalFilesDir(null), name + ".png"));
    scenario.onActivity(
        activity -> activity.getWindow().getDecorView().setLayerType(View.LAYER_TYPE_NONE, null));
  }

  @Test
  public void compactToolbarHasLabelsAndRemotePathsToFocusedMenus() throws Exception {
    Context context = ApplicationProvider.getApplicationContext();
    UiDevice device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
    Intent intent =
        new Intent(context, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("demo", true);
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(intent)) {
      HomeTest.openLive(device);
      assertTrue(device.wait(Until.hasObject(By.desc("All channels group")), 10000));
      assertTrue(device.hasObject(By.desc("Current playlist: Demo library")));
      assertFalse(device.hasObject(By.text("Library")));
      focus(scenario, "All channels group");
      device.pressDPadUp();
      assertTrue(device.wait(Until.hasObject(By.desc("Search").focused(true)), 3000));
      assertTrue(device.hasObject(By.textContains("OK  Search")));
      capture(scenario, device, context, "atlas-toolbar");
      device.pressDPadCenter();
      assertTrue(device.wait(Until.hasObject(By.text("Search All channels")), 3000));
      device.pressDPadCenter();
      assertTrue(device.wait(Until.hasObject(By.text("System keyboard")), 3000));
      device.pressDPadCenter();
      device.pressDPadRight();
      device.pressDPadCenter();
      assertTrue(device.wait(Until.hasObject(By.desc("Find a channel").text("qw")), 3000));
      device.pressBack();
      assertTrue(device.wait(Until.hasObject(By.clazz("android.widget.EditText").text("Find a channel")), 3000));
      device.pressDPadCenter();
      assertTrue(device.wait(Until.hasObject(By.text("System keyboard")), 3000));
      device.pressDPadCenter();
      device.findObject(By.text("Done")).click();
      assertTrue(device.wait(Until.hasObject(By.clazz("android.widget.EditText").text("q")), 3000));
      device.pressBack();
      assertTrue(device.wait(Until.hasObject(By.desc("Channel browser")), 3000));
      focus(scenario, "Search");
      device.pressDPadRight();
      assertTrue(device.wait(Until.hasObject(By.desc("Playlists").focused(true)), 3000));
      assertTrue(device.hasObject(By.textContains("OK  Playlists")));
      device.pressDPadDown();
      assertTrue(device.wait(Until.hasObject(By.desc("All channels group").focused(true)), 3000));
      device.pressDPadUp();
      device.pressDPadRight();
      device.pressDPadCenter();
      assertTrue(device.wait(Until.hasObject(By.text("Your playlists")), 3000));
      assertTrue(device.hasObject(By.text("Add playlist")));
      device.findObject(By.text("Playlist options")).click();
      assertTrue(device.wait(Until.hasObject(By.text("Edit current playlist")), 3000));
      assertTrue(device.hasObject(By.text("Manage from computer")));
      assertFalse(device.hasObject(By.text("Clear viewing history")));
      capture(scenario, device, context, "atlas-playlist-options");
      device.pressBack();
      focus(scenario, "Playlists");
      device.pressDPadRight();
      assertTrue(device.wait(Until.hasObject(By.desc("Settings").focused(true)), 3000));
      device.pressDPadCenter();
      assertTrue(device.wait(Until.hasObject(By.text("Show hidden groups")), 3000));
      assertTrue(device.hasObject(By.text("Clear viewing history")));
      assertFalse(device.hasObject(By.text("Edit current playlist")));
      capture(scenario, device, context, "atlas-settings");
      device.pressBack();
      focus(scenario, "Settings");
      device.pressDPadDown();
      assertTrue(device.wait(Until.hasObject(By.desc("All channels group").focused(true)), 3000));
      scenario.onActivity(
          activity -> {
            for (String label : new String[] {"Search", "Playlists", "Settings"}) {
              View button = find(activity.getWindow().getDecorView(), label);
              int minimum = Math.round(48 * context.getResources().getDisplayMetrics().density);
              assertTrue(button.getWidth() >= minimum && button.getHeight() >= minimum);
              View face = ((ViewGroup) button).getChildAt(0);
              assertEquals(
                  Math.round(32 * context.getResources().getDisplayMetrics().density),
                  face.getWidth());
              int[] buttonLocation = new int[2], groupLocation = new int[2];
              button.getLocationOnScreen(buttonLocation);
              find(activity.getWindow().getDecorView(), "All channels group")
                  .getLocationOnScreen(groupLocation);
              assertTrue(
                  "Actions belong in the header",
                  buttonLocation[1] + button.getHeight() <= groupLocation[1]);
              assertTrue(
                  "Actions belong at the right",
                  buttonLocation[0] > activity.getResources().getDisplayMetrics().widthPixels / 2);
            }
          });
    }
  }

  @Test
  public void longPlaylistTitleRetainsItsFullAccessibleName() throws Exception {
    Context context = ApplicationProvider.getApplicationContext();
    UiDevice device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
    Repository repo = new Repository(context);
    String previous = repo.activeId();
    Repository.Source source = new Repository.Source();
    source.label =
        "International television — cinema, documentaries, news, sport and music from"
            + " around the world";
    source.endpoint = "http://10.0.2.2:8765/news.m3u";
    Repository.Catalogue catalogue = repo.importSource(source);
    try (ActivityScenario<MainActivity> scenario =
        ActivityScenario.launch(
            new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK))) {
      HomeTest.openLive(device);
      String description = "Current playlist: " + source.label;
      assertTrue(device.wait(Until.hasObject(By.desc(description)), 10000));
      scenario.onActivity(
          activity -> {
            TextView title = (TextView) find(activity.getWindow().getDecorView(), description);
            assertEquals(source.label, title.getText().toString());
            assertEquals(1, title.getLineCount());
            assertTrue(title.getLayout().getEllipsisCount(0) > 0);
            assertTrue(
                title.getRight()
                    < find(activity.getWindow().getDecorView(), "Channel browser").getWidth());
          });
      focus(scenario, "Playlists");
      capture(scenario, device, context, "atlas-long-playlist");
    } finally {
      if (previous != null && !previous.isEmpty()) repo.activate(previous);
      repo.remove(catalogue.source.id);
    }
  }
}
