package com.panunqlx.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ImageLoader {
    private static ImageLoader instance;

    private final Context appContext;
    private final LruCache<String, Bitmap> cache;
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static synchronized ImageLoader get(Context context) {
        if (instance == null) {
            instance = new ImageLoader(context.getApplicationContext());
        }
        return instance;
    }

    private ImageLoader(Context appContext) {
        this.appContext = appContext;
        int maxKb = (int) (Runtime.getRuntime().maxMemory() / 1024L);
        int cacheKb = Math.max(4096, Math.min(24576, maxKb / 8));
        this.cache = new LruCache<String, Bitmap>(cacheKb) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount() / 1024;
            }
        };
    }

    public void load(String rawUrl, ImageView view) {
        String url = Constants.sanitizeImageUrl(rawUrl);
        view.setTag(url);
        Bitmap hit = cache.get(url);
        if (hit != null && !hit.isRecycled()) {
            view.setImageBitmap(hit);
            return;
        }
        // Subtle placeholder while loading
        view.setImageDrawable(null);
        view.setBackgroundColor(appContext.getColor(R.color.surface_soft));

        executor.execute(() -> {
            Bitmap bmp = decodeSync(url);
            if (bmp == null && !Constants.PRESET_URLS[0].equals(url)) {
                bmp = decodeSync(Constants.PRESET_URLS[0]);
            }
            if (bmp != null) {
                cache.put(url, bmp);
                final Bitmap ready = bmp;
                mainHandler.post(() -> {
                    if (url.equals(view.getTag())) {
                        view.setImageBitmap(ready);
                    }
                });
            }
        });
    }

    private Bitmap decodeSync(String url) {
        try {
            if (url.startsWith("/images/")) {
                String assetPath = url.substring(1); // "images/swift-car.jpg"
                try (InputStream is = appContext.getAssets().open(assetPath)) {
                    return decodeSampled(is, 900, 900);
                }
            }
            if (url.startsWith("data:image/")) {
                int comma = url.indexOf(',');
                if (comma > 0) {
                    byte[] bytes = Base64.decode(url.substring(comma + 1), Base64.DEFAULT);
                    return decodeSampledBytes(bytes, 900, 900);
                }
            }
            if (url.startsWith("https://")) {
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(12000);
                conn.setReadTimeout(12000);
                conn.setInstanceFollowRedirects(true);
                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    byte[] bytes = readAll(conn.getInputStream());
                    conn.disconnect();
                    return decodeSampledBytes(bytes, 900, 900);
                }
                conn.disconnect();
            }
        } catch (Exception ignored) {}
        return null;
    }

    public static String compressUriToDataUrl(Context context, Uri uri) throws Exception {
        byte[] raw;
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new Exception("Unable to read selected image.");
            raw = readAll(is);
        }
        Bitmap original = decodeSampledBytes(raw, 1080, 1080);
        if (original == null) throw new Exception("Unsupported image format.");

        int[] maxWidths = {860, 720, 580, 460};
        int[] qualities = {78, 65, 52, 42};
        for (int i = 0; i < maxWidths.length; i++) {
            Bitmap scaled = scaleDown(original, maxWidths[i]);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, qualities[i], baos);
            String b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
            String dataUrl = "data:image/jpeg;base64," + b64;
            if (scaled != original) scaled.recycle();
            if (dataUrl.length() <= 340_000) {
                if (!original.isRecycled()) original.recycle();
                return dataUrl;
            }
        }
        if (!original.isRecycled()) original.recycle();
        throw new Exception("Photo is too large. Please choose a smaller image.");
    }

    private static Bitmap scaleDown(Bitmap src, int maxW) {
        if (src.getWidth() <= maxW) return src;
        float ratio = (float) maxW / src.getWidth();
        int h = Math.max(1, Math.round(src.getHeight() * ratio));
        return Bitmap.createScaledBitmap(src, maxW, h, true);
    }

    private static Bitmap decodeSampled(InputStream is, int reqW, int reqH) throws Exception {
        return decodeSampledBytes(readAll(is), reqW, reqH);
    }

    private static Bitmap decodeSampledBytes(byte[] bytes, int reqW, int reqH) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        int sample = 1;
        while ((bounds.outWidth / sample) > reqW * 2 || (bounds.outHeight / sample) > reqH * 2) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }

    private static byte[] readAll(InputStream is) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
