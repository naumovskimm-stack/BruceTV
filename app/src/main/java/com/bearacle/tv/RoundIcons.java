package com.bearacle.tv;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/** One round picture per app (design.md, "Quiet", part 7), made once off the main thread and kept until the app is updated. */
final class RoundIcons {
    static final int SIZE = 192;
    private static final Map<String, Bitmap> ready = new ConcurrentHashMap<>(); // by package; an old picture stays until the new one is made
    private static final Map<String, String> from = new ConcurrentHashMap<>();  // which install it came from; the folder of an app is a new one after every update
    private static final Set<String> busy = ConcurrentHashMap.newKeySet();
    private final Context c;
    private final File dir;
    private final Executor bg;
    private final Handler ui;
    private final Runnable repaint;

    RoundIcons(Context c, Executor bg, Handler ui, Runnable repaint) {
        this.c = c.getApplicationContext();
        this.bg = bg;
        this.ui = ui;
        this.repaint = repaint;
        dir = new File(c.getCacheDir(), "round");
    }

    Bitmap get(String pkg) { return ready.get(pkg); }

    private File file(MainActivity.App a) { // "-yt": made once more in 4.5, see draw()
        return new File(dir, a.pkg + "-" + Integer.toHexString(a.dir.hashCode()) + (a.pkg.equals(MainActivity.TIZENTUBE) ? "-yt" : "") + ".png");
    }

    /** The ones on Home: read right away, so they are there in the first picture. */
    void now(List<MainActivity.App> home) {
        for (MainActivity.App a : home) if (!a.dir.equals(from.get(a.pkg))) read(a);
    }

    private boolean read(MainActivity.App a) {
        File f = file(a);
        Bitmap b = f.exists() ? BitmapFactory.decodeFile(f.getPath()) : null;
        if (b == null) return false;
        ready.put(a.pkg, b);
        from.put(a.pkg, a.dir);
        return true;
    }

    /** Makes what is missing, in this order. */
    void make(Collection<MainActivity.App> apps) {
        for (MainActivity.App a : apps) {
            if (a.dir.equals(from.get(a.pkg)) || !busy.add(a.pkg)) continue;
            bg.execute(() -> {
                try {
                    if (read(a)) return;
                    Bitmap b = draw(c.getPackageManager(), a);
                    ready.put(a.pkg, b);
                    from.put(a.pkg, a.dir);
                    dir.mkdirs();
                    File f = file(a), part = new File(dir, f.getName() + ".part");
                    try (FileOutputStream o = new FileOutputStream(part)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
                    part.renameTo(f);
                } catch (Exception | OutOfMemoryError e) { // keeps the disc with its letter; tried again when the apps change
                    android.util.Log.w("BruceTV", "No round picture for " + a.pkg, e);
                } finally {
                    busy.remove(a.pkg);
                    ui.removeCallbacks(repaint);
                    ui.post(repaint);
                }
            });
        }
        Set<String> keep = new HashSet<>();
        for (MainActivity.App a : apps) keep.add(file(a).getName());
        bg.execute(() -> { // pictures of apps that were updated or are gone
            File[] all = dir.listFiles();
            if (all != null) for (File f : all) if (!keep.contains(f.getName())) f.delete();
        });
    }

    // ---------- making one ----------

    static Bitmap draw(PackageManager pm, MainActivity.App a) throws Exception {
        ActivityInfo ai = a.info;
        if (a.pkg.equals(MainActivity.TIZENTUBE)) try { // looks like the stock YouTube, also when that app is switched off
            List<android.content.pm.ResolveInfo> yt = pm.queryIntentActivities(new android.content.Intent(android.content.Intent.ACTION_MAIN)
                    .addCategory(android.content.Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage(MainActivity.YOUTUBE), PackageManager.MATCH_DISABLED_COMPONENTS);
            if (!yt.isEmpty()) ai = yt.get(0).activityInfo;
        } catch (Exception e) { /* its own icon */ }
        Resources r = pm.getResourcesForApplication(ai.applicationInfo);
        Drawable icon = load(r, ai.getIconResource());
        if (icon instanceof AdaptiveIconDrawable) return adaptive((AdaptiveIconDrawable) icon);
        if (icon != null && ratio(icon) < 1.3f && ratio(icon) > .77f) return plain(icon);
        Drawable banner = load(r, ai.getBannerResource());
        if (banner == null) banner = load(r, ai.getLogoResource());
        if (banner == null) banner = icon;
        if (banner == null) return plain(ai.loadIcon(pm));
        return ratio(banner) < 1.3f && ratio(banner) > .77f ? plain(banner) : banner(banner);
    }

    private static Drawable load(Resources r, int id) {
        try { return id == 0 ? null : r.getDrawableForDensity(id, 640, null); } catch (Exception e) { return null; }
    }

    private static float ratio(Drawable d) { return d.getIntrinsicWidth() > 0 && d.getIntrinsicHeight() > 0 ? d.getIntrinsicWidth() / (float) d.getIntrinsicHeight() : 1; }

    private static Bitmap image(Drawable d, int w, int h) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        d.mutate().setFilterBitmap(true);
        d.setBounds(0, 0, w, h);
        d.draw(new Canvas(b));
        return b;
    }

    /** Cuts a square picture to a circle with a soft edge. */
    private static Bitmap circle(Bitmap square) {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setShader(new BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        new Canvas(b).drawCircle(SIZE / 2f, SIZE / 2f, SIZE / 2f, p);
        return b;
    }

    private static Bitmap adaptive(AdaptiveIconDrawable d) {
        Bitmap b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        int out = SIZE / 4; // the layers are 108 for a shown part of 72
        for (Drawable l : new Drawable[]{d.getBackground(), d.getForeground()}) {
            if (l == null) continue;
            l.setBounds(-out, -out, SIZE + out, SIZE + out);
            l.draw(c);
        }
        return circle(b);
    }

    private static Bitmap plain(Drawable d) {
        Bitmap b = image(d, SIZE, SIZE);
        int k = Math.round(SIZE * .04f), z = SIZE - 1 - k;
        if (solid(b, k, k) && solid(b, z, k) && solid(b, k, z) && solid(b, z, z)) return circle(b);
        return onDisc(b);
    }

    private static boolean solid(Bitmap b, int x, int y) { return Color.alpha(b.getPixel(x, y)) > 250; }

    /** A picture with see-through corners, on a disc in the color of its outside. */
    private static Bitmap onDisc(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        long[] s = new long[4];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) if (Color.alpha(px[y * w + x]) > 250) { sum(s, px[y * w + x]); break; }
            for (int x = w - 1; x >= 0; x--) if (Color.alpha(px[y * w + x]) > 250) { sum(s, px[y * w + x]); break; }
        }
        for (int x = 0; x < w; x++) {
            for (int y = 0; y < h; y++) if (Color.alpha(px[y * w + x]) > 250) { sum(s, px[y * w + x]); break; }
            for (int y = h - 1; y >= 0; y--) if (Color.alpha(px[y * w + x]) > 250) { sum(s, px[y * w + x]); break; }
        }
        int disc = s[3] == 0 ? 0xFFF2F2F2 : average(s);
        if (vanishes(px, disc)) disc = 0xFFF2F2F2;
        if (vanishes(px, disc)) disc = 0xFF2A2D33; // a white picture
        float k = SIZE * .68f / Math.max(w, h);
        return onDisc(b, disc, disc, w * k, h * k);
    }

    private static Bitmap onDisc(Bitmap b, int left, int right, float w, float h) {
        Bitmap out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setShader(new LinearGradient(0, 0, SIZE, 0, left, right, Shader.TileMode.CLAMP));
        c.drawCircle(SIZE / 2f, SIZE / 2f, SIZE / 2f, p);
        p.setShader(null);
        c.drawBitmap(b, null, new RectF((SIZE - w) / 2, (SIZE - h) / 2, (SIZE + w) / 2, (SIZE + h) / 2), p);
        return out;
    }

    private static void sum(long[] s, int c) {
        s[0] += Color.red(c);
        s[1] += Color.green(c);
        s[2] += Color.blue(c);
        s[3]++;
    }

    private static int average(long[] s) { return s[3] == 0 ? 0 : Color.rgb((int) (s[0] / s[3]), (int) (s[1] / s[3]), (int) (s[2] / s[3])); }

    private static int apart(int a, int b) { return Math.max(Math.abs(Color.red(a) - Color.red(b)), Math.max(Math.abs(Color.green(a) - Color.green(b)), Math.abs(Color.blue(a) - Color.blue(b)))); }

    private static boolean vanishes(int[] px, int disc) {
        int all = 0, seen = 0;
        for (int c : px) if (Color.alpha(c) > 128) { all++; if (apart(c, disc) > 40) seen++; }
        return seen < all * .08f;
    }

    /** An app with only a wide banner: its left part when that is a sign on its own, else all of it, never squeezed. */
    static Bitmap banner(Drawable d) {
        int w = 480, h = Math.max(1, Math.round(w / ratio(d)));
        Bitmap b = image(d, w, h);
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int clear = 0;
        for (int c : px) if (Color.alpha(c) < 128) clear++;
        if (clear > px.length / 5) return onDisc(b); // no background of its own
        int in = Math.max(1, h / 60);
        long[] l = new long[4], r = new long[4];
        for (int y = in; y < h - in; y++) { sum(l, px[y * w + in]); sum(r, px[y * w + w - 1 - in]); }
        int left = average(l), right = average(r), near = 0, n = 0;
        for (int x = in; x < w - in; x++) for (int y : new int[]{in, h - 1 - in}) { n++; if (apart(px[y * w + x], between(left, right, x / (float) w)) < 40) near++; }
        for (int y = in; y < h - in; y++) for (int x : new int[]{in, w - 1 - in}) { n++; if (apart(px[y * w + x], x == in ? left : right) < 40) near++; }
        if (near < n * .8f) return circle(Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (w - h) / 2, 0, h, h), SIZE, SIZE, true)); // a picture up to its edges

        int[] top = new int[w], low = new int[w]; // per column: the first and last line that is not background
        for (int x = 0; x < w; x++) {
            top[x] = h;
            low[x] = -1;
            int back = between(left, right, x / (float) w);
            for (int y = 0; y < h; y++) {
                int far = apart(px[y * w + x], back);
                if (far > 48) { top[x] = Math.min(top[x], y); low[x] = y; }
                px[y * w + x] = px[y * w + x] & 0xFFFFFF | Math.max(0, Math.min(255, (far - 14) * 6)) << 24; // lifts the picture off its background
            }
        }
        int a = 0, z = w - 1;
        while (a < w && low[a] < 0) a++;
        while (z > a && low[z] < 0) z--;
        if (a >= z) return onDisc(b);
        int end = z, gap = 0;
        for (int x = a; x <= z; x++) {
            gap = low[x] < 0 ? gap + 1 : 0;
            if (gap >= h * .06f) { end = x - gap; break; }
        }
        int[] sign = box(top, low, a, end), rest = end < z ? box(top, low, end + 1, z) : null, all = box(top, low, a, z);
        float ratio = (end - a + 1) / (float) (sign[1] - sign[0] + 1);
        boolean alone = ratio >= .7f && ratio <= 1.4f && (rest == null || sign[1] - sign[0] > 1.2f * (rest[1] - rest[0])); // not just the first letter of a name
        int from = a, to = alone ? end : z;
        int[] y = alone ? sign : all;
        int bw = to - from + 1, bh = y[1] - y[0] + 1;
        Bitmap cut = Bitmap.createBitmap(px, y[0] * w + from, w, bw, bh, Bitmap.Config.ARGB_8888);
        float k = alone ? SIZE * .62f / Math.max(bw, bh) : Math.min(SIZE * .84f / bw, SIZE * .6f / bh);
        return onDisc(cut, left, right, bw * k, bh * k);
    }

    private static int[] box(int[] top, int[] low, int a, int z) {
        int[] r = {Integer.MAX_VALUE, -1};
        for (int x = a; x <= z; x++) { r[0] = Math.min(r[0], top[x]); r[1] = Math.max(r[1], low[x]); }
        return r;
    }

    private static int between(int a, int b, float t) {
        return Color.rgb(Math.round(Quiet.mix(Color.red(a), Color.red(b), t)), Math.round(Quiet.mix(Color.green(a), Color.green(b), t)), Math.round(Quiet.mix(Color.blue(a), Color.blue(b), t)));
    }
}
