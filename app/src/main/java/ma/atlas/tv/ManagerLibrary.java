package ma.atlas.tv;

import android.os.Handler;
import java.io.IOException;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/**
 * Bridges HTTP workers to the TV's UI owner; group mutations are serialized with remote actions.
 */
final class ManagerLibrary {
  interface Host {
    String currentId();

    LibraryState currentState();

    boolean isBusy();

    void busy(boolean value);

    void display(Repository.Catalogue catalogue);

    void groupsChanged();
  }

  static final class Failure extends Exception {
    final int status;

    Failure(int status, String message) {
      super(message);
      this.status = status;
    }
  }

  private final Repository repo;
  private final Handler main;
  private final ExecutorService io;
  private final Host host;
  private final PlaylistImports imports;

  ManagerLibrary(
      Repository repo, Handler main, ExecutorService io, Host host, PlaylistImports imports) {
    this.repo = repo;
    this.main = main;
    this.io = io;
    this.host = host;
    this.imports = imports;
  }

  JSONObject snapshot(String selected) throws Exception {
    String active = repo.activeId();
    List<Repository.Playlist> playlists = repo.playlists();
    JSONArray list = new JSONArray();
    for (Repository.Playlist p : playlists) {
      list.put(
          new JSONObject()
              .put("id", p.source.id)
              .put("name", p.source.label)
              .put("type", p.source.type)
              .put("channels", p.count)
              .put("updated", p.updated)
              .put("active", p.source.id.equals(active)));
    }
    String id = selected == null || selected.isEmpty() ? active : selected;
    JSONObject result = new JSONObject().put("activeId", active).put("playlists", list);
    if (id.isEmpty()) return result.put("playlist", JSONObject.NULL);
    Repository.Catalogue catalogue;
    try {
      catalogue = repo.cached(id);
    } catch (IOException error) {
      throw new Failure(404, "This playlist is no longer available. Refresh the list.");
    }
    LibraryState state = repo.state(id);
    Map<String, Integer> counts = new LinkedHashMap<>();
    for (Channel channel : catalogue.channels)
      counts.put(channel.group, counts.getOrDefault(channel.group, 0) + 1);
    JSONArray groups = new JSONArray();
    for (String group : state.groups(catalogue.channels))
      groups.put(
          new JSONObject()
              .put("id", group)
              .put("name", state.label(group))
              .put("channels", counts.getOrDefault(group, 0))
              .put("visible", !state.hidden.contains(group)));
    Repository.Source source = catalogue.source;
    // Never return stored credentials or credential-bearing playlist/guide URLs to the browser.
    JSONObject details =
        new JSONObject()
            .put("id", id)
            .put("name", source.label)
            .put("type", source.type)
            .put("channels", catalogue.channels.size())
            .put("updated", catalogue.updated)
            .put("host", providerHost(source.endpoint))
            .put("guideConfigured", !source.epg.isEmpty())
            .put("groups", groups)
            .put("revision", revision(state, catalogue.channels));
    return result.put("playlist", details);
  }

  static String revision(LibraryState state, List<Channel> channels) {
    return Channel.stableId(
        state.groups(channels).toString()
            + "|"
            + new TreeMap<>(state.aliases)
            + "|"
            + new TreeSet<>(state.hidden));
  }

  private String providerHost(String endpoint) {
    try {
      URI uri = URI.create(endpoint);
      return uri.getHost() == null
          ? ""
          : uri.getHost() + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
    } catch (Exception ignored) {
      return "";
    }
  }

  CompletableFuture<Void> action(String operation, String id, JSONObject body) {
    CompletableFuture<Void> response = new CompletableFuture<>();
    Repository.Catalogue cached = null;
    try {
      if (operation.equals("activate") || operation.equals("groups")) cached = repo.cached(id);
    } catch (Exception error) {
      response.completeExceptionally(new Failure(404, "This playlist is no longer available."));
      return response;
    }
    Repository.Catalogue target = cached;
    main.post(
        () -> {
          if (host.isBusy()) {
            response.completeExceptionally(
                new Failure(
                    409, "Finish the current update or group move on the TV, then try again."));
            return;
          }
          try {
            switch (operation) {
              case "activate":
                repo.activate(id);
                host.display(target);
                response.complete(null);
                return;
              case "groups":
                LibraryState live =
                    id.equals(host.currentId()) ? host.currentState() : repo.state(id);
                LibraryState state = new LibraryState();
                state.favourites.addAll(live.favourites);
                state.recent.addAll(live.recent);
                state.groupOrder.addAll(live.groupOrder);
                state.hidden.addAll(live.hidden);
                state.aliases.putAll(live.aliases);
                if (!body.optString("revision").equals(revision(state, target.channels)))
                  throw new Failure(409, "Groups changed on the TV. Reload them before saving.");
                applyGroups(state, target.channels, body);
                repo.saveState(id, state);
                if (id.equals(host.currentId())) {
                  live.groupOrder.clear();
                  live.groupOrder.addAll(state.groupOrder);
                  live.hidden.clear();
                  live.hidden.addAll(state.hidden);
                  live.aliases.clear();
                  live.aliases.putAll(state.aliases);
                  host.groupsChanged();
                }
                response.complete(null);
                return;
              case "remove":
                if (imports.pending(id))
                  throw new Failure(
                      409, "Wait for this playlist’s import to finish before removing it.");
                boolean wasCurrent = id.equals(host.currentId());
                repo.remove(id);
                if (!wasCurrent) {
                  response.complete(null);
                  return;
                }
                host.busy(true);
                host.display(null);
                io.execute(
                    () -> {
                      try {
                        Repository.Catalogue next = repo.cached();
                        main.post(
                            () -> {
                              host.busy(false);
                              host.display(next);
                              response.complete(null);
                            });
                      } catch (Exception error) {
                        main.post(
                            () -> {
                              host.busy(false);
                              response.completeExceptionally(
                                  new Failure(500, "Couldn’t open the next playlist."));
                            });
                      }
                    });
                return;
              default:
                throw new Failure(404, "Unknown manager action.");
            }
          } catch (Exception error) {
            response.completeExceptionally(
                error instanceof Failure ? error : new Failure(400, safeError(error)));
          }
        });
    return response;
  }

  JSONArray imports() throws JSONException {
    return imports.snapshot();
  }

  void dismissImport(String id) throws Exception {
    imports.dismiss(id);
  }

  JSONObject retryImport(String id) throws Exception {
    return imports.retry(id);
  }

  JSONObject enqueueImport(String operation, String id, JSONObject body) throws Exception {
    Repository.Source source;
    try {
      source = operation.equals("add") ? new Repository.Source() : repo.source(id);
    } catch (IOException error) {
      throw new Failure(404, "This playlist is no longer available.");
    }
    if (!operation.equals("refresh")) source = mergeSource(source, body, operation.equals("edit"));
    return imports.submit(operation, source, body.optBoolean("activate", false));
  }

  private Repository.Source mergeSource(Repository.Source saved, JSONObject body, boolean editing)
      throws Exception {
    String previousType = saved.type;
    String type = body.optString("type", saved.type);
    if (!Arrays.asList("m3u", "xtream", "demo").contains(type))
      throw new Failure(400, "Choose M3U or Xtream.");
    if (type.equals("demo") || previousType.equals("demo"))
      throw new Failure(
          400, "Add a new playlist to connect a provider. The demo can be refreshed or removed.");
    saved.type = type;
    String label = body.optString("name", saved.label).trim();
    if (label.isEmpty() || label.length() > 120)
      throw new Failure(400, "Enter a playlist name of 1–120 characters.");
    saved.label = label;
    boolean changed = !type.equals(previousType);
    String endpoint = body.optString("endpoint").trim();
    if (!editing || changed || !endpoint.isEmpty()) saved.endpoint = endpoint;
    if (!PlaylistParser.isHttp(saved.endpoint) || saved.endpoint.length() > 8192)
      throw new Failure(400, "Enter a valid HTTP or HTTPS playlist/server URL.");
    String username = body.optString("username").trim(), password = body.optString("password");
    if (!editing || changed || !username.isEmpty()) saved.username = username;
    if (!editing || changed || !password.isEmpty()) saved.password = password;
    if (saved.username.length() > 4096 || saved.password.length() > 4096)
      throw new Failure(400, "Login details are too long.");
    if (type.equals("xtream") && (saved.username.isEmpty() || saved.password.isEmpty()))
      throw new Failure(400, "Enter the provider username and password.");
    String guide = body.optString("epg").trim();
    if (body.optBoolean("automaticGuide", false) || changed) saved.epg = "";
    else if (!guide.isEmpty()) saved.epg = guide;
    if (!saved.epg.isEmpty() && (!PlaylistParser.isHttp(saved.epg) || saved.epg.length() > 8192))
      throw new Failure(400, "Enter a valid XMLTV guide URL.");
    return saved;
  }

  static void applyGroups(LibraryState state, List<Channel> channels, JSONObject body)
      throws Exception {
    Set<String> valid = new LinkedHashSet<>(state.groups(channels));
    JSONArray order = body.optJSONArray("order"), hidden = body.optJSONArray("hidden");
    JSONObject aliases = body.optJSONObject("aliases");
    if (order == null || hidden == null || aliases == null)
      throw new Failure(400, "The group update is incomplete.");
    List<String> nextOrder = new ArrayList<>();
    Set<String> seen = new HashSet<>(), nextHidden = new HashSet<>();
    Map<String, String> nextAliases = new HashMap<>();
    for (int i = 0; i < order.length(); i++) {
      String group = order.getString(i);
      if (!valid.contains(group) || !seen.add(group))
        throw new Failure(400, "The group list changed. Reload it before saving.");
      nextOrder.add(group);
    }
    if (!seen.equals(valid))
      throw new Failure(400, "Include every group once when saving its order.");
    for (int i = 0; i < hidden.length(); i++) {
      String group = hidden.getString(i);
      if (!valid.contains(group)) throw new Failure(400, "Unknown hidden group.");
      nextHidden.add(group);
    }
    for (Iterator<String> it = aliases.keys(); it.hasNext(); ) {
      String group = it.next(), name = aliases.getString(group).trim();
      if (!valid.contains(group) || name.isEmpty() || name.length() > 120)
        throw new Failure(400, "Group names must contain 1–120 characters.");
      if (!name.equals(group)) nextAliases.put(group, name);
    }
    state.groupOrder.clear();
    state.groupOrder.addAll(nextOrder);
    state.hidden.clear();
    state.hidden.addAll(nextHidden);
    state.aliases.clear();
    state.aliases.putAll(nextAliases);
  }

  static String safeError(Exception error) {
    if (error instanceof java.net.UnknownHostException)
      return "The provider address could not be resolved. Check the address, DNS and VPN.";
    if (error instanceof java.net.SocketTimeoutException)
      return "The provider took too long to respond. Check the connection and try again.";
    if (error instanceof javax.net.ssl.SSLException)
      return "The provider’s secure connection could not be verified.";
    String message = error.getMessage();
    if (error instanceof IOException
        && message != null
        && message.length() < 240
        && !message.contains("://")
        && !message.contains("username=")
        && !message.contains("password=")) return message;
    return "Couldn’t update this playlist. Check the address, login details and connection.";
  }
}
