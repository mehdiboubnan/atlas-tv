package ma.atlas.tv;

import java.security.*;
import java.util.*;
import java.util.function.LongSupplier;

/** Ephemeral TV pairing. Nothing is written to disk or placed in a URL. */
final class ManagerAuth {
  private final String code;
  private final SecureRandom random = new SecureRandom();
  private final LongSupplier clock;
  private final Map<String, Long> sessions = new LinkedHashMap<>();
  private final Map<String, Attempts> attempts = new HashMap<>();
  private static final long LIFETIME = 30 * 60 * 1000L;

  private static final class Attempts {
    int count;
    long since;

    Attempts(long now) {
      since = now;
    }
  }

  ManagerAuth() {
    this(() -> System.nanoTime() / 1_000_000L);
  }

  ManagerAuth(LongSupplier clock) {
    this.clock = clock;
    code = String.format(Locale.US, "%06d", random.nextInt(1_000_000));
  }

  String code() {
    return code;
  }

  synchronized String pair(String candidate, String address) throws ManagerLibrary.Failure {
    long now = clock.getAsLong();
    Attempts record = attempts.get(address);
    if (record == null || now - record.since >= 60_000) {
      record = new Attempts(now);
      if (attempts.size() > 128) attempts.clear();
      attempts.put(address, record);
    }
    if (record.count >= 5)
      throw new ManagerLibrary.Failure(429, "Too many attempts. Wait a minute and try again.");
    record.count++;
    if (candidate == null
        || !MessageDigest.isEqual(
            code.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
            candidate.getBytes(java.nio.charset.StandardCharsets.US_ASCII)))
      throw new ManagerLibrary.Failure(401, "That code doesn’t match. Check the code on your TV.");
    attempts.remove(address);
    prune(now);
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    StringBuilder token = new StringBuilder();
    for (byte b : bytes) token.append(String.format(Locale.US, "%02x", b & 255));
    if (sessions.size() >= 8) sessions.remove(sessions.keySet().iterator().next());
    sessions.put(token.toString(), now + LIFETIME);
    return token.toString();
  }

  synchronized boolean valid(String token) {
    long now = clock.getAsLong();
    prune(now);
    if (token == null || !sessions.containsKey(token)) return false;
    sessions.put(token, now + LIFETIME);
    return true;
  }

  synchronized void logout(String token) {
    sessions.remove(token);
  }

  synchronized void clear() {
    sessions.clear();
    attempts.clear();
  }

  private void prune(long now) {
    sessions.values().removeIf(expires -> expires <= now);
  }
}
