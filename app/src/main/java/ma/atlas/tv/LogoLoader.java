package ma.atlas.tv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Bounded, in-memory channel artwork cache. A stale request cannot repaint a recycled row. */
final class LogoLoader {
  private final ExecutorService workers = Executors.newFixedThreadPool(2);
  private final Handler main = new Handler(Looper.getMainLooper());
  private final LruCache<String, Bitmap> cache =
      new LruCache<String, Bitmap>(16 * 1024 * 1024) {
        @Override
        protected int sizeOf(String k, Bitmap value) {
          return value.getByteCount();
        }
      };
  private final Set<String> failed = ConcurrentHashMap.newKeySet();

  void bind(ImageView view, String url) {
    bind(view, url, 128);
  }

  void bind(ImageView view, String url, int maxSize) {
    bind(view, url, maxSize, null);
  }

  void bind(ImageView view, String url, int maxSize, Consumer<Boolean> complete) {
    view.setTag(url);
    if (OnDemand.DEMO_ARTWORK.equals(url)) {
      view.setImageResource(R.drawable.atlas_bunny);
      if (complete != null) complete.accept(true);
      return;
    }
    String key = maxSize + ":" + url;
    view.setImageDrawable(null);
    if (!PlaylistParser.isHttp(url) || failed.contains(url)) {
      if (complete != null) complete.accept(false);
      return;
    }
    Bitmap cached = cache.get(key);
    if (cached != null) {
      view.setImageBitmap(cached);
      if (complete != null) complete.accept(true);
      return;
    }
    workers.execute(
        () -> {
          if (!url.equals(view.getTag())) return;
          Bitmap bitmap = null;
          try (InputStream in = Repository.open(url);
              ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
              if (out.size() + n > 3_000_000) throw new IOException("Artwork too large");
              out.write(buf, 0, n);
            }
            byte[] bytes = out.toByteArray();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            int sample = 1;
            while (options.outWidth / sample > maxSize || options.outHeight / sample > maxSize)
              sample *= 2;
            options.inSampleSize = sample;
            options.inJustDecodeBounds = false;
            bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
          } catch (Exception ignored) {
          }
          final Bitmap result = bitmap;
          if (result != null) cache.put(key, result);
          else if (failed.size() < 2000) failed.add(url);
          main.post(
              () -> {
                if (url.equals(view.getTag())) {
                  view.setImageBitmap(result);
                  if (complete != null) complete.accept(result != null);
                }
              });
        });
  }

  void close() {
    workers.shutdownNow();
    main.removeCallbacksAndMessages(null);
    cache.evictAll();
  }
}
