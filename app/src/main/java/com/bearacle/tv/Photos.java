package com.bearacle.tv;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** The "Time of day" photos: the hand-picked list that ships in the app (assets/photos.json), the files saved on the TV, and their quiet download. */
class Photos {
    static final int KEEP = 40, AHEAD = 4, MAX_BYTES = 8 << 20;
    static final String AGENT = "BruceTV"; // all the photo servers learn about us
    static long startDelay = 4_000, pause = 5_000, minute = 60_000; // ms; shorter only in the check on the PC

    static class Photo { String id, title, by, license, licenseUrl, source, page, image; int part; }

    private final List<List<Photo>> parts = new ArrayList<>();
    final File dir;
    private android.content.SharedPreferences prefs; // for the one that was kept while browsing
    // Its own single thread, so a slow photo server never holds up the rest of the launcher.
    static String test; // only for testing over adb: this photo, see MainActivity.testDay()
    private final ScheduledExecutorService net = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "photos");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        return t;
    });
    final Set<String> gone = Collections.synchronizedSet(new HashSet<>()); // the server no longer has it: skipped until the app restarts
    private boolean busy;
    private long notBefore = System.nanoTime();
    private int refused;
    private String sour; // the photo that failed last: tried after the others, so it cannot hold them up

    /** An empty list, for the paintings. */
    Photos(File dir) { this.dir = dir; }

    Photos(String json, File dir, android.content.SharedPreferences prefs) throws Exception {
        this(dir);
        this.prefs = prefs;
        for (int p = 0; p < 4; p++) parts.add(new ArrayList<>());
        JSONArray a = new JSONArray(json);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Photo p = new Photo();
            p.id = o.getString("id");
            p.part = Arrays.asList(DayPart.NAMES).indexOf(o.getString("part"));
            p.title = o.getString("title");
            p.by = o.getString("by");
            p.license = o.getString("license");
            p.licenseUrl = o.getString("licenseUrl");
            p.source = o.getString("source");
            p.page = o.getString("page");
            p.image = o.getString("image");
            parts.get(p.part).add(p);
        }
        for (int p = 0; p < 4; p++) Collections.shuffle(parts.get(p), new Random(20 + p)); // always the same order, so all are shown before one repeats
    }

    /** The photo planned for this part of this day. */
    Photo of(DayPart d) {
        if (test != null) for (List<Photo> l : parts) for (Photo p : l) if (p.id.equals(test)) return p;
        List<Photo> l = parts.get(d.part);
        return l.get((int) Math.floorMod(d.day, (long) l.size()));
    }

    File file(Photo p) { return new File(dir, p.id + ".jpg"); }

    /** The one that was kept while browsing: for one part of one day, the plan of the others stays. Null when there is none. */
    private Photo kept(DayPart d) {
        if (test != null || prefs.getLong("sunSlot", -1) != d.slot()) return null;
        String id = prefs.getString("sunPhoto", "");
        for (Photo p : parts.get(d.part)) if (p.id.equals(id) && file(p).exists()) return p;
        return null;
    }

    /** OK while browsing: this one until the next part of the day (slot = this one). */
    void keep(Photo p, long slot) {
        if (MainActivity.testing()) test = p.id; // a test stores nothing
        else prefs.edit().putLong("sunSlot", slot).putString("sunPhoto", p.id).apply();
    }

    /** The pictures to browse through, always in the same order. */
    List<? extends Photo> ring(int part) { return parts.get(part); }

    /** The kept photo, else the planned one if it is saved, else the newest saved one for this part, else null (the drawn valley steps in). */
    Photo best(DayPart d) {
        Photo best = kept(d);
        if (best != null) return best;
        best = of(d);
        if (file(best).exists()) return best;
        best = null;
        long newest = 0;
        for (Photo p : parts.get(d.part)) {
            long t = file(p).lastModified(); // 0 = not there
            if (t > newest && t > BROWSED) { newest = t; best = p; } // not one that only browsing fetched: Home stays as it was
        }
        return best;
    }

    /** Now and the next four, and the one that was kept. */
    List<Photo> wanted(DayPart d) {
        List<Photo> l = new ArrayList<>();
        for (int i = 0; i <= AHEAD; i++) l.add(of(d.plus(i)));
        Photo k = kept(d);
        if (k != null) l.add(k);
        return l;
    }

    /** Save what is missing for now and the next four parts, one after another. saved runs after each one. Cheap to call often: it does nothing while a round runs or a server asked for rest. */
    void fetch(DayPart d, Runnable saved) { fetch(wanted(d), startDelay, saved); }

    synchronized void fetch(List<Photo> want, long delay, Runnable saved) {
        if (busy || near != null || System.nanoTime() - notBefore < 0) return;
        boolean missing = false;
        for (Photo p : want) missing |= missing(p);
        if (!missing) return;
        busy = true;
        net.schedule(() -> run(want, saved), delay, TimeUnit.MILLISECONDS);
    }

    private boolean missing(Photo p) { return !gone.contains(p.id) && !file(p).exists(); }

    private void run(List<Photo> want, Runnable saved) {
        long rest = 0;
        want.sort((a, b) -> Boolean.compare(a.id.equals(sour), b.id.equals(sour)));
        try {
            boolean first = true;
            for (Photo p : want) {
                if (!missing(p)) continue;
                if (!first) Thread.sleep(pause);
                if (near != null) break; // browsing goes first
                first = false;
                sour = p.id;
                try { save(p, get(p.image), false); }
                catch (Gone e) { gone.add(p.id); continue; }
                refused = 0;
                sour = null;
                prune(want);
                saved.run();
            }
        } catch (UnknownHostException | ConnectException | NoRouteToHostException e) {
            rest = minute; // no network, for example just after the TV woke up
        } catch (Refused e) {
            rest = asked(e);
        } catch (Exception e) {
            rest = longer();
        }
        synchronized (this) {
            busy = false;
            notBefore = System.nanoTime() + rest * 1_000_000;
        }
    }

    /** The server wants to be left alone: how long, in ms. That also holds for browsing. */
    private synchronized long asked(Refused e) {
        long rest = Math.max(longer(), Math.min(e.after, 6 * 3600) * minute / 60);
        asked = notBefore = System.nanoTime() + rest * 1_000_000;
        return rest;
    }

    // ---------- browsing, see QuietBrowse ----------

    static final long BROWSED = 1_000_000_000_000L; // a photo that browsing fetched gets a date before this (2001): the first to go, and never a stand-in on Home
    private static final ExecutorService NEAR = Executors.newSingleThreadExecutor(r -> { // not the quiet one, which can be busy with a slow file
        Thread t = new Thread(r, "photos near");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        return t;
    });
    private volatile List<Photo> near; // what browsing wants, the most wanted first; null = nobody is browsing
    private volatile Set<String> hold = Collections.emptySet(); // never cleaned up now
    private Runnable news;
    private boolean running;
    private final Set<String> bad = new HashSet<>(); // did not come while browsing this time
    private long asked = System.nanoTime(), offline = System.nanoTime(); // until then nothing is fetched

    /** Fetches these one after another without pauses, always the first missing one; news runs after each. want = null: browsing has ended. */
    synchronized void browse(List<Photo> want, Set<String> hold, Runnable news) {
        if (near == null) bad.clear();
        near = want;
        this.hold = hold;
        this.news = news;
        if (running || first() == null) return;
        running = true;
        NEAR.execute(this::near);
    }

    boolean ready(Photo p) { return !given(p) && file(p).exists(); }

    /** It will not come now: no network, the server does not have it or wants rest, or it was given up. */
    synchronized boolean hopeless(Photo p) { return gone.contains(p.id) || given(p) || resting(); }

    synchronized void giveUp(Photo p) { bad.add(p.id); }

    private synchronized boolean given(Photo p) { return bad.contains(p.id); }

    private boolean resting() {
        long t = System.nanoTime();
        return t - asked < 0 || t - offline < 0;
    }

    private synchronized Photo first() {
        if (near != null && !resting()) for (Photo p : near) if (missing(p) && !given(p)) return p;
        return null;
    }

    /** Something else is wanted more by now. */
    private synchronized boolean late(Photo p) {
        return near == null || near.get(0) != p && missing(near.get(0)) && !given(near.get(0));
    }

    private void near() {
        while (true) {
            Photo p;
            synchronized (this) {
                p = first();
                if (p == null) { running = false; return; }
            }
            long begun = System.nanoTime();
            try {
                byte[] b = get(p.image, 10_000, () -> late(p));
                if (missing(p)) save(p, b, true);
                Log.i("BrucePhoto", p.id + " in " + (System.nanoTime() - begun) / 1_000_000 + " ms");
                synchronized (this) { refused = 0; }
                prune(Collections.emptyList());
            } catch (Late e) {
                Log.i("BrucePhoto", p.id + " can wait");
                continue;
            } catch (Gone e) {
                gone.add(p.id);
            } catch (Refused e) {
                asked(e);
            } catch (UnknownHostException | SocketException | SocketTimeoutException e) {
                Log.i("BrucePhoto", p.id + " no network: " + e.getClass().getSimpleName());
                synchronized (this) { offline = System.nanoTime() + minute / 6 * 1_000_000; } // no network
            } catch (Exception e) {
                giveUp(p);
            }
            Runnable r = news;
            if (r != null) r.run();
        }
    }

    /** 1, 2, 4 ... up to 60 minutes. */
    private synchronized long longer() { return Math.min(60, 1L << Math.min(6, refused++)) * minute; }

    private void save(Photo p, byte[] data, boolean browsed) throws IOException {
        dir.mkdirs();
        File tmp = new File(dir, browsed ? "near.tmp" : "new.tmp");
        Files.write(tmp.toPath(), data);
        if (browsed) tmp.setLastModified(System.currentTimeMillis() / 10); // around 1975, in the order they came
        Files.move(tmp.toPath(), file(p).toPath(), StandardCopyOption.REPLACE_EXISTING); // never a half-written photo
    }

    /** Over 40 files: the oldest go, but none that is wanted now or next. */
    synchronized void prune(List<Photo> want) {
        File[] fs = dir.listFiles((d, n) -> n.endsWith(".jpg"));
        if (fs == null || fs.length <= KEEP) return;
        Set<String> stay = new HashSet<>();
        for (String id : hold) stay.add(id + ".jpg");
        for (Photo p : want) stay.add(p.id + ".jpg");
        long[] age = new long[fs.length];
        Integer[] order = new Integer[fs.length];
        for (int i = 0; i < fs.length; i++) { age[i] = fs[i].lastModified(); order[i] = i; }
        Arrays.sort(order, (x, y) -> Long.compare(age[x], age[y]));
        int left = fs.length;
        for (int i : order) if (left > KEEP && !stay.contains(fs[i].getName()) && fs[i].delete()) left--;
    }

    static class Gone extends IOException { }

    static class Late extends IOException { }

    static class Refused extends IOException {
        final long after; // seconds the server asked for, 0 if it did not say
        Refused(int code, long after) { super("HTTP " + code); this.after = after; }
    }

    static byte[] get(String url) throws IOException { return get(url, 60_000, () -> false); }

    /** stop is asked again and again on the way. */
    static byte[] get(String url, int patience, BooleanSupplier stop) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8_000);
        c.setReadTimeout(patience);
        c.setRequestProperty("User-Agent", AGENT);
        try {
            int code = c.getResponseCode();
            if (code == 404 || code == 410) throw new Gone();
            if (code != 200) {
                long after = 0;
                try { after = Long.parseLong(c.getHeaderField("Retry-After")); } catch (NumberFormatException e) { /* a date or nothing */ }
                throw new Refused(code, after);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) {
                    if (stop.getAsBoolean()) throw new Late();
                    out.write(buf, 0, n);
                    if (out.size() > MAX_BYTES) throw new IOException("too big");
                }
            }
            byte[] b = out.toByteArray();
            if (b.length < 20_000 || (b[0] & 0xFF) != 0xFF || (b[1] & 0xFF) != 0xD8) throw new IOException("not a photo");
            return b;
        } finally { c.disconnect(); }
    }
}
