package ma.atlas.tv;

import static org.junit.Assert.*;

import android.content.*;
import android.view.*;
import android.widget.TextView;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.test.core.app.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.*;
import java.io.File;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class NativeRefinementsTest {
  private Object value(MainActivity activity, String field) {
    try {
      java.lang.reflect.Field member = MainActivity.class.getDeclaredField(field);
      member.setAccessible(true);
      return member.get(activity);
    } catch (Exception error) {
      throw new AssertionError(error);
    }
  }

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
          View row = find(activity.getWindow().getDecorView(), description);
          assertNotNull(row);
          assertTrue(row.requestFocus());
        });
  }

  @Test
  public void groupFocusShowsChannelsAndFullNameWithoutChangingPlayback() throws Exception {
    Context context = ApplicationProvider.getApplicationContext();
    UiDevice device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
    Repository.Source source = new Repository.Source();
    source.label = "Group browsing fixture";
    source.endpoint = "http://10.0.2.2:8765/long.m3u";
    new Repository(context).importSource(source);
    Intent intent =
        new Intent(context, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(intent)) {
      HomeTest.openLive(device);
      assertTrue(device.wait(Until.hasObject(By.desc("Long Group Channel")), 10000));
      focus(scenario, "Long Group Channel");
      Thread.sleep(600);
      scenario.onActivity(activity -> assertNull(value(activity, "player")));
      assertFalse(device.hasObject(By.descStartsWith("Channel preview")));
      device.pressDPadCenter();
      assertTrue(device.wait(Until.hasObject(By.descStartsWith("Channel preview")), 3000));
      long end = android.os.SystemClock.elapsedRealtime() + 35000;
      boolean[] ready = {false};
      while (!ready[0] && android.os.SystemClock.elapsedRealtime() < end) {
        scenario.onActivity(
            activity -> {
              ExoPlayer player = (ExoPlayer) value(activity, "player");
              ready[0] = player != null && player.isPlaying() && player.getVideoFormat() != null;
            });
        Thread.sleep(200);
      }
      assertTrue("Sample stream should decode in preview", ready[0]);
      ExoPlayer[] previewPlayer = {null};
      Object[] previewChannel = {null};
      scenario.onActivity(
          activity -> {
            previewPlayer[0] = (ExoPlayer) value(activity, "player");
            previewChannel[0] = value(activity, "playingId");
          });
      device.pressDPadDown();
      assertTrue(device.wait(Until.hasObject(By.desc("News Channel").focused(true)), 3000));
      assertTrue(device.hasObject(By.text("NEWS CHANNEL")));
      assertTrue(device.hasObject(By.descStartsWith("Channel preview")));
      scenario.onActivity(
          activity -> {
            assertSame(previewPlayer[0], value(activity, "player"));
            assertEquals(previewChannel[0], value(activity, "playingId"));
            assertTrue(previewPlayer[0].getPlayWhenReady());
            assertEquals(1f, previewPlayer[0].getVolume(), 0f);
          });
      device.pressDPadUp();
      assertTrue(device.wait(Until.hasObject(By.desc("Long Group Channel").focused(true)), 3000));
      device.pressDPadCenter();
      assertTrue(device.wait(Until.gone(By.desc("Channel browser")), 3000));
      device.pressKeyCode(KeyEvent.KEYCODE_INFO);
      UiObject2 details = device.wait(Until.findObject(By.desc("Stream details")), 3000);
      assertNotNull(details);
      assertTrue(details.getText().contains("×"));
      assertTrue(details.getText().contains("H.264"));
      assertTrue(
          "Frame rate should be reported or estimated from the decoded stream",
          device.wait(Until.hasObject(By.textContains("fps")), 5000));
      device.takeScreenshot(
          new File(context.getExternalFilesDir(null), "atlas-stream-details.png"));
      device.pressBack();
      assertTrue(device.wait(Until.hasObject(By.desc("Channel browser")), 3000));
      Object[] original = {null, null};
      scenario.onActivity(
          activity -> {
            original[0] = value(activity, "player");
            original[1] = value(activity, "playingId");
          });
      String longName =
          "International cinema and documentaries with news, sport and music from around the world";
      focus(scenario, "News group");
      assertTrue(device.wait(Until.hasObject(By.desc("News Channel")), 3000));
      assertNull(device.findObject(By.desc("Long Group Channel")));
      Thread.sleep(600);
      scenario.onActivity(
          activity -> {
            assertSame(original[0], value(activity, "player"));
            assertEquals(original[1], value(activity, "playingId"));
          });
      focus(scenario, longName + " group");
      assertTrue(device.wait(Until.hasObject(By.desc("Long Group Channel")), 3000));
      assertFalse(device.hasObject(By.desc("Group name preview")));
      scenario.onActivity(
          activity -> {
            TextView hint = (TextView) value(activity, "footer");
            assertEquals(1, hint.getLineCount());
            assertEquals(0, hint.getLayout().getEllipsisCount(0));
          });
      device.takeScreenshot(new File(context.getExternalFilesDir(null), "atlas-group-preview.png"));
      device.pressKeyCode(KeyEvent.KEYCODE_INFO);
      assertTrue(device.wait(Until.hasObject(By.text("Group name")), 3000));
      assertTrue(device.hasObject(By.text(longName)));
      device.pressBack();
      focus(scenario, "News group");
      device.pressDPadCenter();
      assertTrue(device.wait(Until.hasObject(By.desc("News Channel").focused(true)), 3000));
      assertTrue(device.hasObject(By.text("NEWS CHANNEL")));
      assertTrue(device.hasObject(By.descStartsWith("Channel preview")));
      focus(scenario, "Search");
      assertTrue(device.wait(Until.hasObject(By.desc("Search").focused(true)), 3000));
      assertTrue(device.hasObject(By.descStartsWith("Channel preview")));
      scenario.onActivity(
          activity -> {
            ExoPlayer player = (ExoPlayer) value(activity, "player");
            assertSame(original[0], player);
            assertEquals(original[1], value(activity, "playingId"));
            assertTrue(player.getPlayWhenReady());
            assertEquals(1f, player.getVolume(), 0f);
          });
      focus(scenario, "News Channel");
      device.pressDPadCenter();
      assertTrue(device.hasObject(By.desc("Channel browser")));
      scenario.onActivity(activity -> assertNotEquals(original[1], value(activity, "playingId")));
    } finally {
      new Repository(context).remove(source.id);
    }
  }
}
