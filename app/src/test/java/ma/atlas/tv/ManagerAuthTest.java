package ma.atlas.tv;

import static org.junit.Assert.*;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

public class ManagerAuthTest {
  @Test
  public void pairedSessionExpiresAndStopRevokesAccess() throws Exception {
    AtomicLong time = new AtomicLong(1);
    ManagerAuth auth = new ManagerAuth(time::get);
    String token = auth.pair(auth.code(), "client");
    assertTrue(auth.valid(token));
    assertFalse(auth.valid("wrong"));
    time.addAndGet(31 * 60 * 1000L);
    assertFalse(auth.valid(token));
    String next = auth.pair(auth.code(), "client");
    auth.clear();
    assertFalse(auth.valid(next));
  }

  @Test
  public void guessingIsRateLimitedAndRecoversAfterOneMinute() throws Exception {
    AtomicLong time = new AtomicLong(1);
    ManagerAuth auth = new ManagerAuth(time::get);
    String wrong = auth.code().equals("000000") ? "111111" : "000000";
    for (int i = 0; i < 5; i++) {
      try {
        auth.pair(wrong, "client");
        fail();
      } catch (ManagerLibrary.Failure error) {
        assertEquals(401, error.status);
      }
    }
    try {
      auth.pair(auth.code(), "client");
      fail();
    } catch (ManagerLibrary.Failure error) {
      assertEquals(429, error.status);
    }
    time.addAndGet(60001);
    assertTrue(auth.valid(auth.pair(auth.code(), "client")));
  }

  @Test
  public void logoutOnlyRevokesItsOwnSession() throws Exception {
    ManagerAuth auth = new ManagerAuth();
    String a = auth.pair(auth.code(), "a"), b = auth.pair(auth.code(), "b");
    assertNotEquals(a, b);
    auth.logout(a);
    assertFalse(auth.valid(a));
    assertTrue(auth.valid(b));
  }
}
