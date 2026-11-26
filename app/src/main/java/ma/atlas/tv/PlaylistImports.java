package ma.atlas.tv;

import android.content.Context;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Application-owned, encrypted import queue. Browser requests never own the download lifetime. */
final class PlaylistImports {
  private static PlaylistImports shared;

  static synchronized PlaylistImports get(Context context) {
    if (shared == null) shared = new PlaylistImports(new Repository(context));
    return shared;
  }

  private final Repository repo;
  private final List<Job> jobs = new ArrayList<>();
  private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
  private final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread thread = new Thread(r, "atlas-playlist-imports");
            thread.setDaemon(true);
            return thread;
          });

  static final class Job {
    String id = UUID.randomUUID().toString(), operation, status = "queued", error = "";
    Repository.Source source;
    boolean activate;
    long submitted = System.currentTimeMillis(), finished;
    int count;

    boolean pending() {
      return status.equals("queued") || status.equals("running");
    }

    JSONObject publicJson() throws JSONException {
      return new JSONObject()
          .put("id", id)
          .put("playlistId", source.id)
          .put("name", source.label)
          .put("operation", operation)
          .put("status", status)
          .put("error", error)
          .put("channels", count)
          .put("submitted", submitted)
          .put("finished", finished);
    }

    JSONObject storedJson() throws JSONException {
      return publicJson().put("source", source.json()).put("activate", activate);
    }
  }

  PlaylistImports(Repository repo) {
    this.repo = repo;
    try {
      JSONArray saved = repo.importJobs();
      for (int i = 0; i < saved.length(); i++) {
        JSONObject value = saved.getJSONObject(i);
        Job job = new Job();
        job.id = value.getString("id");
        job.source = Repository.Source.from(value.getJSONObject("source"));
        job.operation = value.getString("operation");
        job.status = value.getString("status");
        job.error = value.optString("error");
        job.activate = value.optBoolean("activate");
        job.submitted = value.optLong("submitted");
        job.finished = value.optLong("finished");
        job.count = value.optInt("channels");
        if (job.pending()) job.status = "queued";
        jobs.add(job);
      }
    } catch (Exception ignored) {
    }
    // Recover incomplete jobs after Android killed the process. Imports commit only complete
    // catalogues.
    for (Job job : jobs) if (job.pending()) worker.execute(() -> run(job));
  }

  void listen(Runnable listener) {
    listeners.add(listener);
  }

  void unlisten(Runnable listener) {
    listeners.remove(listener);
  }

  synchronized boolean pending(String playlistId) {
    for (Job job : jobs) if (job.pending() && job.source.id.equals(playlistId)) return true;
    return false;
  }

  synchronized JSONArray snapshot() throws JSONException {
    JSONArray result = new JSONArray();
    for (int i = jobs.size() - 1; i >= 0; i--) result.put(jobs.get(i).publicJson());
    return result;
  }

  synchronized JSONObject submit(String operation, Repository.Source source, boolean activate)
      throws Exception {
    if (jobs.stream().filter(Job::pending).count() >= 10)
      throw new ManagerLibrary.Failure(
          429, "Ten imports are already queued. Wait for one to finish.");
    Repository.Source request = Repository.Source.from(source.json());
    if (request.type.equals("demo")) request.id = "demo";
    if (pending(request.id))
      throw new ManagerLibrary.Failure(409, "This playlist already has an import in progress.");
    Job job = new Job();
    job.source = request;
    job.operation = operation;
    job.activate = activate;
    while (jobs.stream().filter(j -> !j.pending()).count() >= 12) {
      Job oldest = jobs.stream().filter(j -> !j.pending()).findFirst().get();
      jobs.remove(oldest);
    }
    jobs.add(job);
    try {
      persist();
    } catch (Exception error) {
      jobs.remove(job);
      throw error;
    }
    JSONObject accepted = job.publicJson();
    worker.execute(() -> run(job));
    return accepted;
  }

  synchronized JSONObject retry(String id) throws Exception {
    for (Job job : jobs)
      if (job.id.equals(id)) {
        if (!job.status.equals("failed"))
          throw new ManagerLibrary.Failure(409, "Only failed imports can be retried.");
        if (!job.operation.equals("add")) repo.source(job.source.id);
        return submit(job.operation, job.source, job.activate);
      }
    throw new ManagerLibrary.Failure(404, "This import is no longer available.");
  }

  synchronized void dismiss(String id) throws Exception {
    for (int i = 0; i < jobs.size(); i++) {
      Job job = jobs.get(i);
      if (!job.id.equals(id)) continue;
      if (job.pending())
        throw new ManagerLibrary.Failure(
            409, "Wait for this import to finish before dismissing it.");
      jobs.remove(i);
      try {
        persist();
      } catch (Exception error) {
        jobs.add(i, job);
        throw error;
      }
      return;
    }
    throw new ManagerLibrary.Failure(404, "This import is no longer available.");
  }

  private void persist() throws Exception {
    JSONArray saved = new JSONArray();
    for (Job job : jobs) saved.put(job.storedJson());
    repo.saveImportJobs(saved);
  }

  private void run(Job job) {
    try {
      synchronized (this) {
        job.status = "running";
        persist();
      }
      Repository.Catalogue catalogue = repo.importSource(job.source, job.activate);
      synchronized (this) {
        job.count = catalogue.channels.size();
        job.status = "succeeded";
        job.source.endpoint = "";
        job.source.username = "";
        job.source.password = "";
        job.source.epg = "";
      }
    } catch (Exception error) {
      synchronized (this) {
        job.status = "failed";
        job.error = ManagerLibrary.safeError(error);
      }
    } finally {
      repo.forgetCatalogueCache();
      synchronized (this) {
        job.finished = System.currentTimeMillis();
        try {
          persist();
        } catch (Exception ignored) {
          /* The catalogue itself is already atomic. */
        }
      }
      for (Runnable listener : listeners) listener.run();
    }
  }
}
