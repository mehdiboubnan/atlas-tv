package ma.atlas.tv;

import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.io.File;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class DemandCatalogueCacheTest {
  @Test
  public void reusesPrefetchAndReadsSavedTitlesAfterReopeningTheCache() throws Exception {
    File directory = directory();
    Repository.Source source = source("one-fetch");
    DemandCatalogueCache cache = new DemandCatalogueCache(directory);
    var prefetch = cache.prefetch(source, OnDemand.Section.MOVIES);
    assertEquals("original 1", cache.load(source, OnDemand.Section.MOVIES).get(0).name());
    prefetch.get(5, TimeUnit.SECONDS);

    DemandCatalogueCache reopened = new DemandCatalogueCache(directory);
    assertEquals("original 1", reopened.load(source, OnDemand.Section.MOVIES).get(0).name());
    assertEquals("original 1", reopened.load(source, OnDemand.Section.SHOWS).get(0).name());
    assertEquals("original 1", cache.load(source, OnDemand.Section.SHOWS).get(0).name());
    assertEquals("Fixture series", cache.load(source, OnDemand.Section.SHOWS).get(0).category());

    source.password = "edited";
    assertEquals("edited 1", reopened.load(source, OnDemand.Section.MOVIES).get(0).name());
  }

  @Test
  public void servesStaleTitlesWhileARefreshRunsAndKeepsThemIfRefreshFails() throws Exception {
    File directory = directory();
    Repository.Source source = source("refresh");
    DemandCatalogueCache cache = new DemandCatalogueCache(directory);
    assertEquals("original 1", cache.load(source, OnDemand.Section.MOVIES).get(0).name());
    ageMovieCache(directory);
    assertEquals("original 1", cache.load(source, OnDemand.Section.MOVIES).get(0).name());
    cache.prefetch(source, OnDemand.Section.MOVIES).get(5, TimeUnit.SECONDS);
    assertEquals("original 2", cache.load(source, OnDemand.Section.MOVIES).get(0).name());

    ageMovieCache(directory);
    try {
      cache.prefetch(source, OnDemand.Section.MOVIES).get(5, TimeUnit.SECONDS);
      fail("The fixture should fail the third request.");
    } catch (java.util.concurrent.ExecutionException expected) {
      assertTrue(expected.getCause() instanceof java.io.IOException);
    }
    assertEquals("original 2", cache.load(source, OnDemand.Section.MOVIES).get(0).name());
  }

  private static File directory() throws Exception {
    Context context = ApplicationProvider.getApplicationContext();
    return Files.createTempDirectory(context.getCacheDir().toPath(), "vod-cache-test-").toFile();
  }

  private static Repository.Source source(String scenario) {
    Repository.Source source = new Repository.Source();
    source.type = "xtream";
    source.endpoint = "http://10.0.2.2:8765/cache-fixture/" + scenario + "-" + UUID.randomUUID();
    source.username = "test-only";
    source.password = "original";
    return source;
  }

  private static void ageMovieCache(File directory) {
    File[] snapshots = directory.listFiles((dir, name) -> name.endsWith("-MOVIES.catalogue"));
    assertNotNull(snapshots);
    assertEquals(1, snapshots.length);
    assertTrue(
        snapshots[0].setLastModified(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(7)));
  }
}
