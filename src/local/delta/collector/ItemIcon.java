package local.delta.collector;

import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.*;
import java.lang.ref.WeakReference;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Shared, demand-loaded market thumbnails for both the scrolling picker and ranking. */
final class ItemIcon extends ImageView {
    // MOLIGOD ItemGradeBadge in ARGB. Keep ungraded (0) separate from white (1).
    private static final int[] FILL = {0x09ffffff, 0x1fe2e8f0, 0x2e10b981, 0x2e0ea5e9,
            0x2ea855f7, 0x26facc15, 0x2ef43f5e};
    private static final int[] STROKE = {0xbf334155, 0x59e2e8f0, 0x736ee7b7, 0x737dd3fc,
            0x73d8b4fe, 0x73fde047, 0x73fda4af};
    // Approximate the website's inset shadow at the smaller Android icon size.
    private static final int[] EDGE = {0x1394a3b8, 0x2ee2e8f0, 0x4210b981, 0x450ea5e9,
            0x47a855f7, 0x3dfacc15, 0x47f43f5e};
    private static final String[] QUALITY = {"", "白色", "绿色", "蓝色", "紫色", "金色", "红色"};
    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> MEMORY = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override protected int sizeOf(String url, Bitmap b) { return b.getAllocationByteCount(); }
    };
    // Only accessed on the UI thread. Multiple rows can use the same market image.
    private static final Map<String, List<WeakReference<ItemIcon>>> pending = new HashMap<>();
    private static final LruCache<String, Long> failures = new LruCache<>(256);
    private static JSONObject catalog;
    private final Console desk;
    private String url;
    private boolean requested, retried;
    private final Runnable retry = () -> {
        if (isShown() && getLocalVisibleRect(new Rect())) {
            requested = false;
            invalidate();
        }
    };

    ItemIcon(Console desk) {
        super(desk.app);
        this.desk = desk;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setScaleType(ScaleType.FIT_CENTER);
        setClipToOutline(true);
    }

    private void frame(boolean isItem, int grade) {
        if (!isItem || grade < 0 || grade >= FILL.length) grade = 0;
        GradientDrawable background = desk.shape(desk.soft, 9);
        if (isItem) {
            background.setColors(new int[]{FILL[grade], EDGE[grade]});
            background.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            background.setGradientRadius(desk.d(23));
            background.setStroke(Math.max(1, desk.d(1)), STROKE[grade]);
        }
        setBackground(background);
        setImportantForAccessibility(grade == 0 ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription(grade == 0 ? null : QUALITY[grade] + "品质");
    }

    void bind(int dept, String name, String placeholder) {
        removeCallbacks(retry);
        retried = false;
        if (catalog == null) {
            try (InputStream in = getContext().getAssets().open("recipe_icons.json")) {
                catalog = new JSONObject(new String(ProfitPlan.bytes(in, 128 * 1024), StandardCharsets.UTF_8));
            } catch (Exception ignored) { catalog = new JSONObject(); }
        }
        JSONObject local = catalog.optJSONObject(name);
        ProfitPlan.Icon live = desk.snapshot == null ? null : desk.snapshot.icon(dept, name);
        if (live == null && desk.snapshot != null && local != null && local.has("marketName")) {
            live = desk.snapshot.icon(dept, local.optString("marketName"));
        }
        // Several outputs share an image URL. Never attach a grade to a cached bitmap.
        url = live != null && !live.url.isEmpty() ? live.url : local == null ? "" : local.optString("url", "");
        int grade = live != null ? live.grade : local == null ? 0 : local.optInt("grade", 0);
        frame(!name.isEmpty(), grade);
        Bitmap hit = MEMORY.get(url);
        requested = url.isEmpty() || hit != null;
        if (hit != null) {
            display(hit);
        } else {
            int p = desk.d(8);
            setPadding(p,p,p,p);
            setImageDrawable(desk.icon(placeholder, 20, desk.muted));
        }
    }

    private void display(Bitmap bitmap) {
        int p = desk.d(2);
        setPadding(p,p,p,p);
        setImageBitmap(bitmap);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!requested) {
            requested = true;
            request(url, getContext().getCacheDir());
        }
    }

    private void request(String key, File cache) {
        Long failed = failures.get(key);
        if (failed != null && SystemClock.elapsedRealtime() - failed < 4000) {
            retryOnce();
            return;
        }
        List<WeakReference<ItemIcon>> waiting = pending.get(key);
        if (waiting != null) {
            waiting.add(new WeakReference<>(this));
            return;
        }
        waiting = new ArrayList<>();
        waiting.add(new WeakReference<>(this));
        pending.put(key, waiting);
        WORKERS.execute(() -> {
            Bitmap hit = MEMORY.get(key);
            Bitmap result = hit == null ? thumbnail(key, cache) : hit;
            MAIN.post(() -> {
                if (result == null) failures.put(key, SystemClock.elapsedRealtime());
                else MEMORY.put(key, result);
                for (WeakReference<ItemIcon> ref : pending.remove(key)) {
                    ItemIcon icon = ref.get();
                    if (icon == null || !key.equals(icon.url)) continue;
                    if (result != null) icon.display(result);
                    else icon.retryOnce();
                }
            });
        });
    }

    private void retryOnce() {
        if (retried || !isAttachedToWindow()) return;
        retried = true;
        postDelayed(retry, 4200);
    }

    private static byte[] download(String url, int redirects) throws IOException {
        if (!url.startsWith("https://playerhub.df.qq.com/playerhub/60004/object/")
                && !url.startsWith("https://pic1.imgdb.cn/i/")
                && !url.startsWith("https://mooc-image.nosdn.127.net/")) throw new IOException("未知图源");
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(6500);
        connection.setReadTimeout(8000);
        connection.setInstanceFollowRedirects(false);
        try {
            int code = connection.getResponseCode();
            if (code >= 300 && code < 400 && redirects > 0) {
                String next = connection.getHeaderField("Location");
                if (next != null) return download(new URL(connection.getURL(), next).toString(), redirects - 1);
            }
            if (code != 200) throw new IOException("HTTP " + code);
            try (InputStream input = connection.getInputStream()) {
                return ProfitPlan.bytes(input, 2 * 1024 * 1024);
            }
        } finally { connection.disconnect(); }
    }

    private static Bitmap thumbnail(String key, File cache) {
        Bitmap saved = null;
        try {
            File file = new File(cache, "recipe-" + UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)) + ".png");
            if (file.isFile()) {
                saved = BitmapFactory.decodeFile(file.getPath());
                if (saved != null && System.currentTimeMillis() - file.lastModified() < 604800000L) return saved;
            }
            byte[] bytes = download(key, 2);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            int edge = Math.max(options.outHeight, options.outWidth);
            if (edge <= 0 || edge > 8192) return saved;
            options.inJustDecodeBounds = false;
            options.inSampleSize = Math.max(1, Integer.highestOneBit(edge / 128));
            Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            if (decoded == null) return saved;
            float scale = Math.min(1f, 128f / Math.max(decoded.getWidth(), decoded.getHeight()));
            saved = Bitmap.createScaledBitmap(decoded, Math.max(1, Math.round(decoded.getWidth()*scale)),
                    Math.max(1, Math.round(decoded.getHeight()*scale)), true);
            try (FileOutputStream out = new FileOutputStream(file)) {
                saved.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        } catch (Exception ignored) { /* Use the last cached thumbnail or the station symbol. */ }
        return saved;
    }
}
