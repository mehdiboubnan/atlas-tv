package ma.atlas.tv;

import static org.junit.Assert.*;

import java.io.*;
import java.util.*;
import org.junit.Test;

public class LibraryTest {
  private Channel channel(String id, String group) {
    return new Channel(id, id, group, "https://example.test/" + id, "", "", Collections.emptyMap());
  }

  @Test
  public void parsesQuotedCommasBomAndStreamHeaders() throws Exception {
    String text =
        "\uFEFF#EXTM3U x-tvg-url=\"guide.xml\"\n"
            + "#EXTINF:-1 tvg-id=\"one\" group-title=\"News, France\",One, HD\n"
            + "#EXTVLCOPT:http-user-agent=Atlas Test\n"
            + "live.ts|Referer=https%3A%2F%2Fexample.test%2F\n";
    PlaylistParser.Result result =
        PlaylistParser.parse(new StringReader(text), "https://example.test/list.m3u");
    Channel c = result.channels.get(0);
    assertEquals("One, HD", c.name);
    assertEquals("News, France", c.group);
    assertEquals("https://example.test/live.ts", c.url);
    assertEquals("Atlas Test", c.headers.get("User-Agent"));
    assertEquals("https://example.test/", c.headers.get("Referer"));
    assertEquals("https://example.test/guide.xml", result.epgUrl);
  }

  @Test
  public void preservesQualityVariantsSharingEpgId() throws Exception {
    String m =
        "#EXTM3U\n"
            + "#EXTINF:-1 tvg-id=\"one\" group-title=\"News\",One HD\n"
            + "https://example.test/hd\n"
            + "#EXTINF:-1 tvg-id=\"one\" group-title=\"News\",One UHD\n"
            + "https://example.test/uhd\n";
    List<Channel> channels =
        PlaylistParser.parse(new StringReader(m), "https://example.test").channels;
    assertEquals(2, channels.size());
    assertNotEquals(channels.get(0).id, channels.get(1).id);
  }

  @Test
  public void deduplicatesRepeatedEntryAndIgnoresNonHttp() throws Exception {
    String m =
        "#EXTINF:-1,One\n"
            + "https://example.test/one\n"
            + "#EXTINF:-1,One\n"
            + "https://example.test/one\n"
            + "#EXTINF:-1,Invalid\n"
            + "file:///etc/passwd\n";
    assertEquals(
        1, PlaylistParser.parse(new StringReader(m), "https://example.test").channels.size());
  }

  @Test(expected = IOException.class)
  public void rejectsHtmlInsteadOfSilentlyEmptyLibrary() throws Exception {
    PlaylistParser.parse(new StringReader("<html>Bad login</html>"), "https://example.test");
  }

  @Test(expected = IOException.class)
  public void rejectsHlsSegmentsAsChannelCatalogue() throws Exception {
    PlaylistParser.parse(
        new StringReader("#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10,\nsegment.ts\n"),
        "https://example.test/live.m3u8");
  }

  @Test
  public void manualOrderSurvivesProviderChanges() {
    LibraryState state = new LibraryState();
    List<Channel> first = Arrays.asList(channel("a", "News"), channel("b", "Cinema"));
    assertTrue(state.moveGroup("Cinema", -1, first));
    List<Channel> refreshed =
        Arrays.asList(channel("a", "News"), channel("c", "Music"), channel("b", "Cinema"));
    assertEquals(Arrays.asList("Cinema", "News", "Music"), state.groups(refreshed));
    assertFalse(state.moveGroup("Cinema", -1, refreshed));
  }

  @Test
  public void recentOrderIsUniqueAndBounded() {
    LibraryState s = new LibraryState();
    for (int i = 0; i < 100; i++) s.watched("c" + i);
    s.watched("c90");
    assertEquals(80, s.recent.size());
    assertEquals("c90", s.recent.get(0));
    assertEquals(1, Collections.frequency(s.recent, "c90"));
  }

  @Test
  public void favouritesAndRecentAreFilteredIndependently() {
    LibraryState s = new LibraryState();
    List<Channel> channels = Arrays.asList(channel("a", "News"), channel("b", "Cinema"));
    s.toggleFavourite("a");
    s.watched("b");
    assertEquals("a", s.filter(channels, LibraryState.FAVOURITES, "").get(0).id);
    assertEquals("b", s.filter(channels, LibraryState.RECENT, "").get(0).id);
    assertTrue(s.filter(channels, LibraryState.ALL, "missing").isEmpty());
  }

  @Test
  public void xmltvOffsetsAndDstAreRespected() {
    assertEquals(
        Programme.parseTime("20261025103000 +0200"), Programme.parseTime("20261025083000 +0000"));
    assertEquals(
        3600000,
        Programme.parseTime("20261025103000 +0100") - Programme.parseTime("20261025103000 +0200"));
  }

  @Test
  public void nonAdjacentSelectionsMoveAsAnOrderedBlock() {
    LibraryState state = new LibraryState();
    List<Channel> channels =
        Arrays.asList(
            channel("a", "A"),
            channel("b", "B"),
            channel("c", "C"),
            channel("d", "D"),
            channel("e", "E"));
    Set<String> selected = new HashSet<>(Arrays.asList("D", "B"));
    state.collectGroups(selected, channels);
    assertEquals(Arrays.asList("A", "B", "D", "C", "E"), state.groups(channels));
    assertTrue(state.moveGroups(selected, 1, channels));
    assertEquals(Arrays.asList("A", "C", "B", "D", "E"), state.groups(channels));
    assertTrue(state.moveGroups(selected, -1, channels));
    assertEquals(Arrays.asList("A", "B", "D", "C", "E"), state.groups(channels));
  }

  @Test
  public void bulkMovesKeepTheirOrderAndStopAtBounds() {
    LibraryState state = new LibraryState();
    List<Channel> channels = Arrays.asList(channel("a", "A"), channel("b", "B"), channel("c", "C"));
    Set<String> selected = new HashSet<>(Arrays.asList("A", "B"));
    assertFalse(state.moveGroups(selected, -1, channels));
    assertEquals(Arrays.asList("A", "B", "C"), state.groups(channels));
    assertTrue(state.moveGroups(selected, 1, channels));
    assertEquals(Arrays.asList("C", "A", "B"), state.groups(channels));
    assertFalse(state.moveGroups(selected, 1, channels));
  }

  @Test
  public void groupBlockSkipsHiddenNeighbours() {
    LibraryState state = new LibraryState();
    List<Channel> channels =
        Arrays.asList(
            channel("a", "A"), channel("h", "Hidden"), channel("b", "B"), channel("c", "C"));
    state.hidden.add("Hidden");
    assertTrue(state.moveGroups(Collections.singleton("A"), 1, channels));
    assertEquals(Arrays.asList("Hidden", "B", "A", "C"), state.groups(channels));
  }

  @Test
  public void moveBeforePreservesSelectionOrderAndRejectsAnInternalTarget() {
    LibraryState state = new LibraryState();
    List<Channel> channels =
        Arrays.asList(channel("a", "A"), channel("b", "B"), channel("c", "C"), channel("d", "D"));
    Set<String> selected = new HashSet<>(Arrays.asList("D", "B"));
    assertFalse(state.moveGroupsBefore(selected, "B", channels));
    assertTrue(state.moveGroupsBefore(selected, "A", channels));
    assertEquals(Arrays.asList("B", "D", "A", "C"), state.groups(channels));
    assertTrue(state.moveGroupsBefore(selected, null, channels));
    assertEquals(Arrays.asList("A", "C", "B", "D"), state.groups(channels));
  }
}
