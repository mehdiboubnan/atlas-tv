package ma.atlas.tv;

import java.util.*;

/** Device-local preferences survive catalogue refreshes and provider reordering. */
public final class LibraryState {
  public static final String ALL = "@all", FAVOURITES = "@favourites", RECENT = "@recent";
  public final Set<String> favourites = new LinkedHashSet<>();
  public final List<String> recent = new ArrayList<>(), groupOrder = new ArrayList<>();
  public final Map<String, String> aliases = new HashMap<>();
  public final Set<String> hidden = new HashSet<>();

  public List<String> groups(List<Channel> channels) {
    Set<String> present = new LinkedHashSet<>();
    for (Channel c : channels) present.add(c.group);
    return groups(present);
  }

  List<String> groups(Set<String> present) {
    Set<String> remaining = new LinkedHashSet<>(present);
    List<String> out = new ArrayList<>();
    for (String g : groupOrder) if (remaining.remove(g)) out.add(g);
    out.addAll(remaining);
    return out;
  }

  public List<Channel> filter(List<Channel> channels, String group, String query) {
    String q = query.trim().toLowerCase(Locale.ROOT);
    List<Channel> out = new ArrayList<>();
    Map<String, Integer> rank = new HashMap<>();
    if (RECENT.equals(group)) for (int i = 0; i < recent.size(); i++) rank.put(recent.get(i), i);
    for (Channel c : channels)
      if ((ALL.equals(group)
              || FAVOURITES.equals(group) && favourites.contains(c.id)
              || rank.containsKey(c.id)
              || c.group.equals(group))
          && (q.isEmpty() || c.name.toLowerCase(Locale.ROOT).contains(q))) out.add(c);
    if (RECENT.equals(group))
      out.sort(Comparator.comparingInt(c -> rank.getOrDefault(c.id, Integer.MAX_VALUE)));
    return out;
  }

  public void watched(String id) {
    recent.remove(id);
    recent.add(0, id);
    while (recent.size() > 80) recent.remove(recent.size() - 1);
  }

  public boolean toggleFavourite(String id) {
    if (favourites.remove(id)) return false;
    favourites.add(id);
    return true;
  }

  public boolean moveGroup(String group, int delta, List<Channel> channels) {
    return moveGroups(Collections.singleton(group), delta, channels);
  }

  /** Collect non-adjacent selections into one block, retaining their provider/display order. */
  public void collectGroups(Set<String> selected, List<Channel> channels) {
    List<String> ordered = groups(channels), block = new ArrayList<>(), rest = new ArrayList<>();
    int first = -1;
    for (int i = 0; i < ordered.size(); i++) {
      String group = ordered.get(i);
      if (selected.contains(group)) {
        if (first < 0) first = i;
        block.add(group);
      } else rest.add(group);
    }
    if (block.isEmpty()) return;
    rest.addAll(Math.min(first, rest.size()), block);
    groupOrder.clear();
    groupOrder.addAll(rest);
  }

  public boolean moveGroups(Set<String> selected, int delta, List<Channel> channels) {
    List<String> original = groups(channels);
    collectGroups(selected, channels);
    List<String> ordered = groups(channels), block = new ArrayList<>();
    for (String group : ordered) if (selected.contains(group)) block.add(group);
    if (block.isEmpty()) return false;
    int first = ordered.indexOf(block.get(0)), last = first + block.size() - 1;
    int neighbour = delta < 0 ? first - 1 : last + 1;
    while (neighbour >= 0 && neighbour < ordered.size() && hidden.contains(ordered.get(neighbour)))
      neighbour += delta < 0 ? -1 : 1;
    if (neighbour < 0 || neighbour >= ordered.size()) return !original.equals(ordered);
    String anchor = ordered.get(neighbour);
    ordered.removeAll(block);
    int at = ordered.indexOf(anchor) + (delta > 0 ? 1 : 0);
    ordered.addAll(at, block);
    groupOrder.clear();
    groupOrder.addAll(ordered);
    return true;
  }

  public boolean moveGroupsBefore(Set<String> selected, String anchor, List<Channel> channels) {
    List<String> ordered = groups(channels), block = new ArrayList<>();
    if (anchor != null && selected.contains(anchor)) return false;
    for (String group : ordered) if (selected.contains(group)) block.add(group);
    if (block.isEmpty()) return false;
    List<String> before = new ArrayList<>(ordered);
    ordered.removeAll(block);
    int at = anchor == null ? ordered.size() : ordered.indexOf(anchor);
    if (at < 0) return false;
    ordered.addAll(at, block);
    groupOrder.clear();
    groupOrder.addAll(ordered);
    return !before.equals(ordered);
  }

  public String label(String group) {
    return aliases.getOrDefault(group, group);
  }
}
