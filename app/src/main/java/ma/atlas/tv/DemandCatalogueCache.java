package ma.atlas.tv;

import android.content.Context;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.*;

/** App-private, bounded snapshots of parsed titles. A refresh commits only a complete catalogue. */
final class DemandCatalogueCache {
  private static final int VERSION = 1;
  private static final int IO_BUFFER = 64 * 1024;
  private static final int MAX_FIELD_BYTES = 1024 * 1024;
  private static final int MAX_SNAPSHOT_BYTES = 192 * 1024 * 1024;
  private static final long MAX_CACHE_BYTES = 256L * 1024 * 1024;
  private static final long FRESH_FOR_MS = TimeUnit.HOURS.toMillis(6);
  private static DemandCatalogueCache shared;

  private final File directory;
  private final ExecutorService downloads = Executors.newFixedThreadPool(2);
  private final Map<File, CompletableFuture<Void>> inFlight = new HashMap<>();

  static synchronized DemandCatalogueCache shared(Context context) {
    if (shared == null)
      shared = new DemandCatalogueCache(new File(context.getCacheDir(), "on-demand-v1"));
    return shared;
  }

  DemandCatalogueCache(File directory) {
    this.directory = directory;
  }

  List<OnDemand.Title> load(Repository.Source source, OnDemand.Section section) throws Exception {
    if (!"xtream".equals(source.type)) return OnDemand.titles(source, section);
    File file = snapshotFile(source, section);
    long observed = file.lastModified();
    List<OnDemand.Title> saved = read(file);
    if (saved != null) {
      if (!fresh(file)) refresh(file, source, section, -1);
      return saved;
    }
    try {
      refresh(file, source, section, observed).get();
    } catch (ExecutionException error) {
      Throwable cause = error.getCause();
      if (cause instanceof CacheUnavailableException) return OnDemand.titles(source, section);
      if (cause instanceof Exception failure) throw failure;
      if (cause instanceof Error failure) throw failure;
      throw error;
    }
    List<OnDemand.Title> downloaded = read(file);
    return downloaded != null ? downloaded : OnDemand.titles(source, section);
  }

  CompletableFuture<Void> prefetch(Repository.Source source, OnDemand.Section section) {
    if (!"xtream".equals(source.type)) return CompletableFuture.completedFuture(null);
    File file = snapshotFile(source, section);
    return fresh(file)
        ? CompletableFuture.completedFuture(null)
        : refresh(file, source, section, -1);
  }

  private static boolean fresh(File file) {
    long modified = file.lastModified();
    long age = System.currentTimeMillis() - modified;
    return modified > 0 && age >= 0 && age < FRESH_FOR_MS;
  }

  private synchronized CompletableFuture<Void> refresh(
      File file, Repository.Source source, OnDemand.Section section, long invalidModified) {
    CompletableFuture<Void> pending = inFlight.get(file);
    if (pending != null) return pending;
    CompletableFuture<Void> result = new CompletableFuture<>();
    inFlight.put(file, result);
    downloads.execute(
        () -> {
          Throwable failure = null;
          try {
            if (!fresh(file) || file.lastModified() == invalidModified)
              write(file, source, section);
          } catch (Throwable error) {
            failure = error;
          } finally {
            synchronized (this) {
              inFlight.remove(file);
            }
            if (failure == null) result.complete(null);
            else result.completeExceptionally(failure);
          }
        });
    return result;
  }

  private List<OnDemand.Title> read(File file) throws InterruptedIOException {
    if (!file.isFile() || file.length() > MAX_SNAPSHOT_BYTES) return null;
    try (DataInputStream input =
        new DataInputStream(new BufferedInputStream(new FileInputStream(file), IO_BUFFER))) {
      if (input.readInt() != VERSION) return null;
      List<OnDemand.Title> titles = new ArrayList<>();
      Map<String, String> categories = new HashMap<>();
      while (input.readBoolean()) {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        String id = readText(input), name = readText(input);
        if (id.isEmpty() || name.isEmpty()) return null;
        titles.add(
            new OnDemand.Title(
                id,
                name,
                categories.computeIfAbsent(readText(input), category -> category),
                readText(input),
                readText(input),
                readText(input),
                readText(input),
                readText(input),
                readText(input)));
      }
      return input.read() == -1 ? titles : null;
    } catch (InterruptedIOException interrupted) {
      throw interrupted;
    } catch (IOException ignored) {
      return null;
    }
  }

  private void write(File file, Repository.Source source, OnDemand.Section section)
      throws IOException {
    File temp;
    try {
      Files.createDirectories(directory.toPath());
      temp = File.createTempFile("catalogue-", ".part", directory);
    } catch (IOException error) {
      throw new CacheUnavailableException(error);
    }
    try {
      try (DataOutputStream output = openOutput(temp)) {
        try {
          output.writeInt(VERSION);
        } catch (IOException error) {
          throw new CacheUnavailableException(error);
        }
        OnDemand.readTitles(
            source,
            section,
            title -> {
              try {
                output.writeBoolean(true);
                writeText(output, title.id());
                writeText(output, title.name());
                writeText(output, title.category());
                writeText(output, title.artwork());
                writeText(output, title.backdrop());
                writeText(output, title.summary());
                writeText(output, title.year());
                writeText(output, title.rating());
                writeText(output, title.extension());
                if (output.size() > MAX_SNAPSHOT_BYTES) throw new IOException();
              } catch (IOException error) {
                throw new CacheUnavailableException(error);
              }
            });
        try {
          output.writeBoolean(false);
          output.flush();
        } catch (IOException error) {
          throw new CacheUnavailableException(error);
        }
      }
      try {
        synchronized (this) {
          Files.move(
              temp.toPath(),
              file.toPath(),
              StandardCopyOption.ATOMIC_MOVE,
              StandardCopyOption.REPLACE_EXISTING);
          trim(file);
        }
      } catch (IOException error) {
        throw new CacheUnavailableException(error);
      }
    } finally {
      temp.delete();
    }
  }

  private static DataOutputStream openOutput(File file) throws CacheUnavailableException {
    try {
      return new DataOutputStream(new BufferedOutputStream(new FileOutputStream(file), IO_BUFFER));
    } catch (IOException error) {
      throw new CacheUnavailableException(error);
    }
  }

  private void trim(File keep) {
    File[] files = directory.listFiles((dir, name) -> name.endsWith(".catalogue"));
    if (files == null) return;
    long size = 0;
    for (File file : files) size += file.length();
    if (size <= MAX_CACHE_BYTES) return;
    Arrays.sort(files, Comparator.comparingLong(File::lastModified));
    for (File file : files) {
      if (file.equals(keep)) continue;
      long bytes = file.length();
      if (file.delete()) size -= bytes;
      if (size <= MAX_CACHE_BYTES) break;
    }
  }

  private File snapshotFile(Repository.Source source, OnDemand.Section section) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      ByteBuffer length = ByteBuffer.allocate(Integer.BYTES);
      for (String value :
          new String[] {source.id, source.endpoint, source.username, source.password}) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(length.putInt(0, bytes.length).array());
        digest.update(bytes);
      }
      String key = Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest());
      return new File(directory, key + "-" + section.name() + ".catalogue");
    } catch (NoSuchAlgorithmException impossible) {
      throw new AssertionError(impossible);
    }
  }

  private static void writeText(DataOutputStream output, String value) throws IOException {
    byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
    if (bytes.length > MAX_FIELD_BYTES) throw new IOException();
    output.writeInt(bytes.length);
    output.write(bytes);
  }

  private static String readText(DataInputStream input) throws IOException {
    int length = input.readInt();
    if (length == 0) return "";
    if (length < 0 || length > MAX_FIELD_BYTES) throw new IOException();
    byte[] bytes = new byte[length];
    input.readFully(bytes);
    return new String(bytes, StandardCharsets.UTF_8);
  }

  private static final class CacheUnavailableException extends IOException {
    private static final long serialVersionUID = 1L;

    CacheUnavailableException(IOException cause) {
      super(cause);
    }
  }
}
