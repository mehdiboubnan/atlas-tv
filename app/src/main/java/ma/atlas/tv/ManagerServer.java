package ma.atlas.tv;

import android.content.Context;
import fi.iki.elonen.NanoHTTPD;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Local, explicitly enabled, PIN-paired manager. Assets ship inside the APK. */
final class ManagerServer extends NanoHTTPD {
  private final Context context;
  private final ManagerLibrary library;
  private final ManagerAuth auth = new ManagerAuth();
  private final Set<String> hosts = new LinkedHashSet<>();
  private final String lanAddress;
  private final BoundedRunner runner = new BoundedRunner();

  ManagerServer(Context context, ManagerLibrary library, int port) throws IOException {
    super("0.0.0.0", port);
    this.context = context.getApplicationContext();
    this.library = library;
    hosts.add("127.0.0.1");
    hosts.add("localhost");
    String selected = null;
    Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
    while (interfaces.hasMoreElements()) {
      NetworkInterface network = interfaces.nextElement();
      String name = network.getName();
      if (!network.isUp()
          || network.isLoopback()
          || name.startsWith("tun")
          || name.startsWith("wg")
          || name.startsWith("tailscale")) continue;
      Enumeration<InetAddress> addresses = network.getInetAddresses();
      while (addresses.hasMoreElements()) {
        InetAddress address = addresses.nextElement();
        if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
          hosts.add(address.getHostAddress());
          if (address.isSiteLocalAddress() && selected == null) selected = address.getHostAddress();
        }
      }
    }
    lanAddress = selected == null ? "127.0.0.1" : selected;
    setAsyncRunner(runner);
  }

  String address() {
    return "http://" + lanAddress + ":" + getListeningPort();
  }

  String pairingCode() {
    return auth.code();
  }

  @Override
  public void stop() {
    auth.clear();
    super.stop();
  }

  @Override
  public Response serve(IHTTPSession session) {
    try {
      String authority = session.getHeaders().get("host");
      boolean validHost = false;
      for (String host : hosts)
        if ((host + ":" + getListeningPort()).equalsIgnoreCase(authority)) validHost = true;
      if (!validHost) return json(400, "Use the address shown on the TV.");
      String path = session.getUri();
      Method method = session.getMethod();
      if (method == Method.GET
          && (path.equals("/")
              || path.equals("/manager.css")
              || path.equals("/manager.js")
              || path.equals("/favicon.svg"))) return asset(path);
      if (!path.startsWith("/api/")) return json(404, "Page not found.");
      if (method != Method.GET && method != Method.POST) return json(405, "Use GET or POST.");
      if (method == Method.POST) {
        String origin = session.getHeaders().get("origin");
        // Missing Origin is supported only for deliberate native/test clients with our explicit
        // header.
        if ((origin != null && !origin.equals("http://" + authority))
            || !"manager".equals(session.getHeaders().get("x-atlas-client")))
          return json(403, "Open the manager directly using the TV’s address.");
      }
      String cookie = session.getCookies().read("atlas_session");
      if (path.equals("/api/pair") && method == Method.POST) {
        JSONObject body = body(session);
        String token = auth.pair(body.optString("code"), session.getRemoteIpAddress());
        Response response = ok(new JSONObject().put("paired", true));
        response.addHeader(
            "Set-Cookie",
            "atlas_session=" + token + "; HttpOnly; SameSite=Strict; Path=/; Max-Age=1800");
        return response;
      }
      if (!auth.valid(cookie)) return json(401, "Enter the pairing code shown on your TV.");
      if (path.equals("/api/state") && method == Method.GET) {
        List<String> values = session.getParameters().get("playlist");
        return ok(library.snapshot(values == null || values.isEmpty() ? null : values.get(0)));
      }
      if (path.equals("/api/imports") && method == Method.GET)
        return ok(new JSONObject().put("jobs", library.imports()));
      if (path.startsWith("/api/imports/")
          && (path.endsWith("/retry") || path.endsWith("/dismiss"))
          && method == Method.POST) {
        body(session);
        String[] parts = path.split("/");
        if (parts.length != 5) return json(404, "Unknown import action.");
        if (parts[4].equals("dismiss")) {
          library.dismissImport(parts[3]);
          return ok(new JSONObject().put("saved", true));
        }
        return accepted(library.retryImport(parts[3]));
      }
      if (path.equals("/api/logout") && method == Method.POST) {
        auth.logout(cookie);
        Response response = ok(new JSONObject().put("paired", false));
        response.addHeader(
            "Set-Cookie", "atlas_session=; HttpOnly; SameSite=Strict; Path=/; Max-Age=0");
        return response;
      }
      if (method != Method.POST) return json(405, "Use POST for this action.");
      JSONObject data = body(session);
      String operation, id = "";
      if (path.equals("/api/playlists")) operation = "add";
      else {
        String[] parts = path.split("/");
        if (parts.length < 4 || parts.length > 5 || !parts[2].equals("playlists"))
          return json(404, "Unknown action.");
        id = parts[3];
        operation = parts.length == 4 ? "edit" : parts[4];
        if (!Arrays.asList("edit", "activate", "refresh", "remove", "groups").contains(operation))
          return json(404, "Unknown action.");
      }
      if (Arrays.asList("add", "edit", "refresh").contains(operation))
        return accepted(library.enqueueImport(operation, id, data));
      library.action(operation, id, data).get(110, TimeUnit.SECONDS);
      return ok(new JSONObject().put("saved", true));
    } catch (ManagerLibrary.Failure error) {
      return json(error.status, error.getMessage());
    } catch (ExecutionException error) {
      Throwable cause = error.getCause();
      if (cause instanceof ManagerLibrary.Failure) {
        ManagerLibrary.Failure failure = (ManagerLibrary.Failure) cause;
        return json(failure.status, failure.getMessage());
      }
      return json(400, "Couldn’t save this change. Reload and try again.");
    } catch (TimeoutException error) {
      return json(
          503, "The update is taking longer than expected. Check the TV before trying again.");
    } catch (JSONException | CharacterCodingException error) {
      return json(400, "Enter valid UTF-8 JSON.");
    } catch (Exception error) {
      return json(500, "The manager couldn’t complete this request. Please try again.");
    }
  }

  private JSONObject body(IHTTPSession session) throws Exception {
    Map<String, String> headers = session.getHeaders();
    String length = headers.get("content-length"), type = headers.get("content-type");
    if (headers.containsKey("transfer-encoding"))
      throw new ManagerLibrary.Failure(400, "Chunked uploads are not supported.");
    if (length == null) throw new ManagerLibrary.Failure(411, "Request length is required.");
    if (!length.matches("[0-9]{1,7}"))
      throw new ManagerLibrary.Failure(400, "Invalid request length.");
    int size = Integer.parseInt(length);
    if (size > 524288) throw new ManagerLibrary.Failure(413, "This update is too large.");
    if (type == null
        || !type.toLowerCase(Locale.ROOT).matches("application/json(?:\\s*;\\s*charset=utf-8)?"))
      throw new ManagerLibrary.Failure(415, "Send JSON data.");
    byte[] bytes = new byte[size];
    int offset = 0;
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (offset < size) {
      if (System.nanoTime() > deadline) throw new ManagerLibrary.Failure(408, "Request timed out.");
      int count = session.getInputStream().read(bytes, offset, size - offset);
      if (count < 0) throw new ManagerLibrary.Failure(400, "Incomplete request.");
      offset += count;
    }
    String text =
        StandardCharsets.UTF_8
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString();
    return new JSONObject(text);
  }

  private Response asset(String path) throws IOException {
    String file = path.equals("/") ? "index.html" : path.substring(1);
    String type =
        file.endsWith(".css")
            ? "text/css"
            : file.endsWith(".js")
                ? "application/javascript"
                : file.endsWith(".svg") ? "image/svg+xml" : "text/html";
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (InputStream input = context.getAssets().open("manager/" + file)) {
      byte[] buffer = new byte[8192];
      int count;
      while ((count = input.read(buffer)) != -1) bytes.write(buffer, 0, count);
    }
    return headers(
        newFixedLengthResponse(
            Response.Status.OK,
            type + "; charset=utf-8",
            new String(bytes.toByteArray(), StandardCharsets.UTF_8)));
  }

  private Response accepted(JSONObject job) throws JSONException {
    return headers(
        newFixedLengthResponse(
            Response.Status.ACCEPTED,
            "application/json; charset=utf-8",
            new JSONObject().put("accepted", true).put("job", job).toString()));
  }

  private Response ok(JSONObject body) {
    return headers(
        newFixedLengthResponse(
            Response.Status.OK, "application/json; charset=utf-8", body.toString()));
  }

  private Response json(int status, String error) {
    JSONObject body = new JSONObject();
    try {
      body.put("error", error);
    } catch (JSONException ignored) {
    }
    Response.Status code = Response.Status.lookup(status);
    return headers(
        newFixedLengthResponse(
            code == null ? Response.Status.INTERNAL_ERROR : code,
            "application/json; charset=utf-8",
            body.toString()));
  }

  private Response headers(Response response) {
    response.closeConnection(true);
    response.addHeader("Cache-Control", "no-store");
    response.addHeader("X-Content-Type-Options", "nosniff");
    response.addHeader("Referrer-Policy", "no-referrer");
    response.addHeader(
        "Content-Security-Policy",
        "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; connect-src"
            + " 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'");
    return response;
  }

  private static final class BoundedRunner implements AsyncRunner {
    private final Set<ClientHandler> clients = new HashSet<>();
    private final Map<ClientHandler, ScheduledFuture<?>> deadlines = new HashMap<>();
    private final ThreadPoolExecutor executor =
        new ThreadPoolExecutor(
            4,
            4,
            0,
            TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8),
            r -> {
              Thread t = new Thread(r, "atlas-manager-http");
              t.setDaemon(true);
              return t;
            });
    private final ScheduledExecutorService clock =
        Executors.newSingleThreadScheduledExecutor(
            r -> {
              Thread t = new Thread(r, "atlas-manager-deadlines");
              t.setDaemon(true);
              return t;
            });
    private boolean stopped;

    public synchronized void exec(ClientHandler client) {
      if (stopped) {
        client.close();
        return;
      }
      clients.add(client);
      try {
        deadlines.put(client, clock.schedule(client::close, 120, TimeUnit.SECONDS));
        executor.execute(client);
      } catch (RejectedExecutionException rejected) {
        closed(client);
        client.close();
      }
    }

    public synchronized void closed(ClientHandler client) {
      clients.remove(client);
      ScheduledFuture<?> deadline = deadlines.remove(client);
      if (deadline != null) deadline.cancel(false);
    }

    public void closeAll() {
      List<ClientHandler> current;
      synchronized (this) {
        stopped = true;
        current = new ArrayList<>(clients);
        clients.clear();
        for (ScheduledFuture<?> future : deadlines.values()) future.cancel(false);
        deadlines.clear();
      }
      for (ClientHandler client : current) client.close();
      executor.shutdownNow();
      clock.shutdownNow();
    }
  }
}
