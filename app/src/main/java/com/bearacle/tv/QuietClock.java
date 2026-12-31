package com.bearacle.tv;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.util.AttributeSet;
import android.view.View;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Date;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The clock and the date line. Every photo of the app has its own place for the clock, and a mask of what stands
 * in front of it (assets/clock, design.md "Quiet", part 3). The digits are drawn on a layer of their own and the mask
 * takes away what is behind a tree or a mountain; the photo itself is never drawn a second time.
 * While a weather scene is chosen the digits are made of that weather (assets/wxclock, design.md "Weather clock"): ready
 * pictures, joined off the main thread into one finished picture for every minute.
 * A painting (Art) has digits of its own in one sheet, in front of everything, and is never without them.
 */
public class QuietClock extends View {
    /** Where the clock and the date are, in pixels of a 1920 wide screen. */
    static final class Place {
        String id;        // of the photo; null = the normal place, nothing in front
        float x = 960, y = 190, size = 220, dateX = 960, dateY = 141, dateSize = 34;
        String hold = ""; // which side stays put when the time gets wider: l, r, or the middle
        RectF mask;
        boolean ground;   // weather clock: the photo has ground for a heap of snow
        Art.Painting art; // a painting: it has its own digits; x is their left edge
    }

    /** Where the clock is on one photo: the thin one, and the one made of the weather. There size is the height of the digits and x the held point itself. */
    static final class Spot {
        final Place thin, wx;
        Spot(Place thin, Place wx) { this.thin = thin; this.wx = wx; }
        boolean same(Spot s) { return s != null && s.thin == thin && s.wx == wx; }
    }

    static final Place NORMAL = new Place(), NORMAL_WX = new Place();
    static final Spot HOME = new Spot(NORMAL, NORMAL_WX);
    static {
        NORMAL_WX.y = 196;
        NORMAL_WX.size = 170;
        NORMAL_WX.dateY = 142;
    }
    private static JSONObject all;
    private static final java.util.Map<String, Place> known = new java.util.HashMap<>();

    /** The place for this photo, or null when there is none. */
    static synchronized Place place(Context c, String id) {
        if (known.containsKey(id)) return known.get(id);
        try {
            if (all == null) all = new JSONObject(new String(read(c, "clock/clock.json"), "UTF-8"));
            JSONObject o = all.optJSONObject(id == null ? "" : id);
            if (o == null) return null;
            Place p = new Place();
            JSONObject m = o.getJSONObject("mask");
            p.id = id;
            p.x = (float) o.getDouble("x");
            p.y = (float) o.getDouble("y");
            p.size = (float) o.getDouble("size");
            p.hold = o.optString("hold");
            p.dateX = (float) o.getDouble("dateX");
            p.dateY = (float) o.getDouble("dateY");
            p.dateSize = (float) o.getDouble("dateSize");
            p.mask = new RectF(m.getInt("x"), m.getInt("y"), m.getInt("x") + m.getInt("w"), m.getInt("y") + m.getInt("h"));
            known.put(id, p);
            return p;
        } catch (Exception e) {
            android.util.Log.w("BruceTV", "No clock place for " + id, e);
            return null;
        }
    }

    private static final java.util.Map<String, Place> knownWx = new java.util.HashMap<>();

    /** The place of the weather clock on this photo, or null when there is none. */
    static synchronized Place placeWx(Context c, String id) {
        if (id == null || knownWx.containsKey(id)) return knownWx.get(id);
        try {
            JSONObject o = new JSONObject(new String(read(c, "wxclock/places.json"), "UTF-8")).optJSONObject(id); // four times a day: not worth keeping
            if (o == null) return null;
            Place p = new Place();
            JSONObject m = o.getJSONObject("mask");
            p.id = id;
            p.x = (float) o.getDouble("x");
            p.y = (float) o.getDouble("y");
            p.size = (float) o.getDouble("height");
            p.hold = o.optString("hold");
            p.dateX = (float) o.getDouble("dateX");
            p.dateY = (float) o.getDouble("dateY");
            p.dateSize = (float) o.getDouble("dateSize");
            p.ground = o.optBoolean("ground");
            p.mask = new RectF(m.getInt("x"), m.getInt("y"), m.getInt("x") + m.getInt("w"), m.getInt("y") + m.getInt("h"));
            knownWx.put(id, p);
            return p;
        } catch (Exception e) {
            android.util.Log.w("BruceTV", "No weather clock place for " + id, e);
            return null;
        }
    }

    private static byte[] read(Context c, String name) throws java.io.IOException {
        try (InputStream in = c.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            return out.toByteArray();
        }
    }

    // ---------- the digits ----------

    private static Paint digits(float px) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.LINEAR_TEXT_FLAG);
        p.setTypeface(Quiet.font(300));
        p.setFontFeatureSettings("tnum");
        p.setTextSize(px);
        return p;
    }

    private static float wide(Paint p, String s) {
        float w = -p.getTextSize() / 58 * (s.length() - 1);
        for (int i = 0; i < s.length(); i++) w += p.measureText(s, i, i + 1);
        return w;
    }

    /** Left edge of this time at this place. x is the middle of a narrow time, 0:00. */
    private static float left(Place p, float x, Paint ink, String time) {
        float w = wide(ink, time), narrow = wide(ink, "0:00");
        return p.hold.equals("l") ? x - narrow / 2 : p.hold.equals("r") ? x + narrow / 2 - w : x - w / 2;
    }

    /** Whether the clock and the date stay clear of the app row (its left, top and right edge at its widest) and of the top buttons (from this x on). Always with the widest time and a long date. */
    static boolean fits(Place p, float u, float ts, float[] row, float buttons) {
        Paint ink = digits(p.size);
        float l = left(p, p.x, ink, "00:00"), r = l + wide(ink, "00:00"), b = p.y + .73f * p.size;
        return free(p, l, p.y, r, b, u, ts, row, buttons);
    }

    /** The same for the weather clock: its widest time is 20:00. */
    static boolean fitsWx(Place p, float u, float ts, float[] row, float buttons) {
        float l = leftWx(p, "20:00"), r = l + wideWx(p, "20:00"), h = p.size;
        return free(p, l - .22f * h, p.y - .13f * h, r + .22f * h, p.y + 1.23f * h, u, ts, row, buttons);
    }

    private static boolean free(Place p, float l, float t, float r, float b, float u, float ts, float[] row, float buttons) {
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.LINEAR_TEXT_FLAG);
        ink.setFontFeatureSettings("tnum");
        ink.setTypeface(android.graphics.Typeface.DEFAULT);
        ink.setTextSize(p.dateSize * ts / u);
        float half = (ink.measureText("Wednesday, Sep 30|Thunderstorm -10°C") + (48 + 36)) / 2, dl = p.dateX - half, dr = p.dateX + half;
        float rl = Math.max(0, row[0] / u), rt = row[1] / u, rr = Math.min(1920, row[2] / u), bl = buttons / u;
        return !(l < rr && r > rl && b > rt) && !(dl < rr && dr > rl && p.dateY + 22 > rt)
                && !(r > bl && t < 136) && !(dr > bl && p.dateY - 22 < 136);
    }

    // ---------- the digits made of weather ----------

    private static final float DIGIT = 166, ONE = 120, COLON = 76, TALL = 200; // the width of each character, for digits of this height
    private static final String[] MADE = {null, null, "rain", "snow", "wind", "fog", "storm"}; // by WeatherScene's numbers; drizzle is rain
    private static final int[][] DIM = {null, null, {10, 14, 18, 30}, {14, 16, 20, 46}, {10, 10, 10, 36}, {28, 30, 32, 42}, {20, 20, 30, 42}}; // dark: this color, this much of it (%)
    private static JSONObject parts;

    private static float slot(char c) { return c == ':' ? COLON : c == '1' ? ONE : DIGIT; }

    private static float wideWx(Place p, String s) {
        float w = 0;
        for (int i = 0; i < s.length(); i++) w += slot(s.charAt(i));
        return w * p.size / TALL;
    }

    private static float leftWx(Place p, String s) {
        float w = wideWx(p, s);
        return p.hold.equals("l") ? p.x : p.hold.equals("r") ? p.x - w : p.x - w / 2;
    }

    /** One time as a finished picture: the parts side by side, without what is behind the landscape. One part at a time is in memory. */
    private static Bitmap join(Context c, Place p, int kind, boolean dark, float u, String time, RectF box) throws Exception {
        synchronized (MADE) {
            if (parts == null) parts = new JSONObject(new String(read(c, "wxclock/parts/parts.json"), "UTF-8")).getJSONObject("parts");
        }
        String made = MADE[kind];
        JSONObject sizes = parts.getJSONObject(made);
        Bitmap art = Bitmap.createBitmap(Math.round(box.width() * u), Math.round(box.height() * u), Bitmap.Config.ARGB_8888);
        boolean done = false;
        try {
            Canvas to = new Canvas(art);
            to.translate(-box.left * u, -box.top * u);
            to.scale(u, u);
            int n = time.length();
            String[] name = new String[n];
            char before = 0;
            boolean b = false;
            for (int i = 0; i < n; i++) {
                char d = time.charAt(i);
                if (d == ':') { name[i] = "colon"; continue; }
                b = d == before && !b; // two equal digits side by side do not look like copies
                before = d;
                name[i] = d + (b ? "b" : "a");
            }
            Paint front = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), back = new Paint(front);
            if (dark) {
                int[] m = DIM[kind];
                float a = m[3] / 100f, k = 1 - a;
                float[] v = {k, 0, 0, 0, m[0] * a, 0, k, 0, 0, m[1] * a, 0, 0, k, 0, m[2] * a, 0, 0, 0, 1, 0};
                front.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(v)));
                if (kind == WeatherScene.FOG) v[18] = .6f;
                back.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(v)));
            }
            float s = p.size / TALL;
            for (int pass = 0; pass < (kind == WeatherScene.SNOW && p.ground ? 3 : 2); pass++) {
                float x = leftWx(p, time);
                for (int i = 0; i < n; i++) {
                    char d = time.charAt(i);
                    String part = pass == 0 ? name[i] + "-back" : pass == 1 ? name[i] : d == ':' ? "heap-colon" : d == '1' ? "heap-1" : "heap";
                    org.json.JSONArray at = sizes.getJSONArray(part);
                    float l = x + (float) at.getDouble(0) * s, t = p.y + (float) at.getDouble(1) * s;
                    Bitmap pic = picture(c, "wxclock/parts/" + made + "-" + part + ".webp");
                    to.drawBitmap(pic, null, new RectF(l, t, l + (float) at.getDouble(2) * s, t + (float) at.getDouble(3) * s), pass == 0 ? back : front);
                    pic.recycle();
                    x += slot(d) * s;
                }
            }
            if (p.mask != null) {
                Paint cut = new Paint(Paint.FILTER_BITMAP_FLAG);
                cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
                cut.setColorFilter(new ColorMatrixColorFilter(new float[]{0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0})); // white takes away
                Bitmap m = picture(c, "wxclock/masks/" + p.id + ".webp");
                to.setMatrix(null);
                to.drawBitmap(m, null, new RectF(0, 0, art.getWidth(), art.getHeight()), cut);
                m.recycle();
            }
            done = true;
            return art;
        } finally { if (!done) art.recycle(); }
    }

    private static Bitmap picture(Context c, String name) throws java.io.IOException {
        byte[] b = read(c, name);
        Bitmap m = BitmapFactory.decodeByteArray(b, 0, b.length);
        if (m == null) throw new java.io.IOException("not a picture: " + name);
        return m;
    }

    /** One clock, ready to draw: the digits of this minute with their shadow, without what is behind the landscape. */
    static final class Face {
        final Place at;
        final Spot spot;
        final int kind;     // NONE = the thin clock, else what it is made of
        final boolean dark;
        final float u;
        private final int color;
        private final Bitmap mask, art, sheet; // sheet = the digits of a painting
        private final float l, t;
        private String time = "";

        /** Made of weather: finished, for this minute only. Off the main thread. */
        Face(Context c, Spot s, int kind, boolean dark, float u, String time) throws Exception {
            spot = s;
            at = s.wx;
            this.kind = kind;
            this.dark = dark;
            this.u = u;
            this.time = time;
            color = 0;
            mask = sheet = null;
            RectF box = at.mask != null ? at.mask : new RectF(500, 136, 1420, 456);
            l = Math.round(box.left * u);
            t = Math.round(box.top * u);
            art = join(c, at, kind, dark, u, time, box);
        }

        /** Of a painting: its digits, side by side with the same step for each. May run off the main thread. */
        Face(Context c, Art.Painting m, float u, boolean dark, String time) {
            spot = m.spot;
            at = m.place;
            kind = WeatherScene.NONE;
            this.dark = dark;
            this.u = u;
            color = 0;
            mask = null;
            Bitmap b = null;
            try { b = picture(c, "art/" + (dark && m.sheetDark != null ? m.sheetDark : m.sheet)); }
            catch (java.io.IOException e) { android.util.Log.w("BruceTV", "No digits for " + m.id, e); }
            sheet = b;
            l = Math.round((at.x - m.p) * u);
            t = Math.round((at.y - m.p) * u);
            art = Bitmap.createBitmap(Math.round((m.wide() + 2 * m.p) * u), Math.round((m.h + 2 * m.p) * u), Bitmap.Config.ARGB_8888);
            time(time);
        }

        private void painted(Canvas c, Art.Painting m, String s) {
            if (sheet == null) return;
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            if (dark && m.sheetDark == null) {
                ColorMatrix k = new ColorMatrix();
                k.setScale(m.mul, m.mul, m.mul, 1);
                p.setColorFilter(new ColorMatrixColorFilter(k));
            }
            float x = m.center ? (int) ((5 - s.length()) * (m.w + m.gap) / 2f) : 0;
            for (int i = 0; i < s.length(); i++) {
                int n = s.charAt(i) == ':' ? 10 : s.charAt(i) - '0', w = n == 10 ? m.cw : m.w, from = n * (m.w + 2 * m.p), wide = w + 2 * m.p, high = m.h + 2 * m.p;
                float to = Math.round(x);
                c.drawBitmap(sheet, new android.graphics.Rect(from, 0, from + wide, high), new RectF(to * u, 0, (to + wide) * u, high * u), p);
                x += w + m.gap;
            }
        }

        /** The thin clock. May run off the main thread. */
        Face(Context c, Spot s, float u, int color, boolean dark, String time) {
            Place p = s.thin;
            spot = s;
            at = p;
            kind = WeatherScene.NONE;
            this.dark = dark;
            this.u = u;
            this.color = color;
            Bitmap m = null;
            if (p.mask != null) try {
                byte[] b = read(c, "clock/" + p.id + ".webp");
                Bitmap g = BitmapFactory.decodeByteArray(b, 0, b.length);
                int w = g.getWidth(), h = g.getHeight();
                int[] px = new int[w * h];
                g.getPixels(px, 0, w, 0, 0, w, h);
                for (int i = 0; i < px.length; i++) px[i] = (px[i] & 0xFF) << 24; // white takes away
                m = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
            } catch (Exception e) { android.util.Log.w("BruceTV", "No clock mask for " + p.id, e); }
            mask = m;
            sheet = null;
            RectF box = p.mask;
            if (box == null) {
                float half = wide(digits(p.size), "00:00") / 2 + 24;
                box = new RectF(p.x - half, p.y - 24, p.x + half, p.y + p.size);
            }
            l = Math.round(box.left * u);
            t = Math.round(box.top * u);
            art = Bitmap.createBitmap(Math.round(box.width() * u), Math.round(box.height() * u), Bitmap.Config.ARGB_8888);
            time(time);
        }

        void time(String s) {
            if (s.equals(time) || kind != WeatherScene.NONE) return;
            time = s;
            art.eraseColor(0);
            Canvas c = new Canvas(art);
            if (at.art != null) { painted(c, at.art, s); return; }
            Paint ink = digits(at.size * u);
            float x = left(at, at.x * u, ink, s) - l, y = (at.y + .711f * at.size) * u - t;
            Path path = new Path(), one = new Path();
            for (int i = 0; i < s.length(); i++) {
                ink.getTextPath(s, i, i + 1, x, y, one);
                path.addPath(one);
                x += ink.measureText(s, i, i + 1) - at.size * u / 58;
            }
            ink.setColor(color);
            ink.setShadowLayer(7.8f * u, 0, 2 * u, 0x8C000000); // a CSS blur of 10
            c.drawPath(path, ink);
            if (mask == null) return;
            Paint cut = new Paint(Paint.FILTER_BITMAP_FLAG);
            cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            c.drawBitmap(mask, null, new RectF(0, 0, art.getWidth(), art.getHeight()), cut);
        }

        void draw(Canvas c, Paint p) { if (!art.isRecycled()) c.drawBitmap(art, l, t, p); }

        /** It is off the screen: its pictures go now, not when Java gets to it. */
        void free() {
            art.recycle();
            if (mask != null) mask.recycle();
            if (sheet != null) sheet.recycle();
        }

        /** Nothing would change on the screen between these two. */
        boolean like(Face f) { return f.at == at && f.kind == kind && f.dark == dark && f.time.equals(time); }

        /** The box over which the dark look measures how bright the photo is, as parts of the screen. */
        static RectF behind(Place p) {
            RectF b = p.mask == null ? new RectF(620, 116, 1300, 366) : new RectF(p.mask.left, p.dateY - 25, p.mask.right, p.mask.bottom);
            return new RectF(b.left / 1920, Math.min(b.top, p.mask == null ? b.top : p.mask.top) / 1080, b.right / 1920, b.bottom / 1080);
        }
    }

    // ---------- the view ----------

    private static final ExecutorService MAKER = Executors.newSingleThreadExecutor(); // the photos' own thread can be busy with the internet for minutes
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final int CROSS = 2000, STEP = 300; // the scene comes and goes; half of a new minute
    private static Face last; // made of weather and on the screen: a rebuilt screen starts with it
    private Quiet q;
    private Face now, next;  // next = of the photo that is fading in, or of the other weather
    private Face minute;     // the new minute coming over now
    private float step;      // 0 to 1: it comes; 1 to 2: the old one goes
    private Spot spot;       // where the clock belongs
    private volatile int want = WeatherScene.NONE; // what it belongs to be made of
    private boolean seen;    // plain Home is in front
    private boolean making;  // a picture is on its way
    private boolean hold;    // Home is sliding away or back
    private ValueAnimator run; // our own change; the change of a photo comes from outside
    private String failed = "";
    private Spot photo;      // the next photo waits for its clock
    private Consumer<Face> ready;
    private long began;
    private BooleanSupplier busy; // a photo is on its way
    private String today = "";
    private float part;      // how far it is
    private String weather = "";
    private int code = -1;
    private boolean day = true;
    private Paint ink;
    private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG), draw = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean listening;
    private final BroadcastReceiver ticks = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { tick(); }
    };

    public QuietClock(Context c, AttributeSet a) { super(c, a); }

    private java.util.function.DoubleSupplier buttons; // where the top buttons begin

    void use(Quiet q, BooleanSupplier busy, java.util.function.DoubleSupplier buttons) {
        this.q = q;
        this.buttons = buttons;
        this.busy = busy;
        ink = q.paint(34, 400);
    }

    // Only for testing over adb, see MainActivity.testWeather(). In memory only.
    static String testTime;
    static long testEnd;

    static String time(Context c) {
        String t = testTime;
        if (t != null && SystemClock.elapsedRealtime() < testEnd) return t;
        return DateFormat.format(DateFormat.is24HourFormat(c) ? "H:mm" : "h:mm", new Date()).toString();
    }

    private Face thin(Spot s) { return s.thin.art != null ? new Face(getContext(), s.thin.art, q.u, q.dark, time(getContext())) : new Face(getContext(), s, q.u, q.clock, q.dark, time(getContext())); }

    /** The clock of this photo, made of this weather (NONE = the thin one, or the own one of a painting). If a picture of the weather clock can not be read: the thin one. May run off the main thread. */
    Face face(Spot s, int kind) {
        if (kind == WeatherScene.DRIZZLE) kind = WeatherScene.RAIN;
        if (kind != WeatherScene.NONE) try {
            return new Face(getContext(), s, kind, q.dark, q.u, time(getContext()));
        } catch (Throwable e) { android.util.Log.w("BruceTV", "weather clock", e); }
        return thin(s);
    }

    /** The place the dark look measures: always the one of the thin clock. */
    Place at() { return spot == null ? null : spot.thin; }

    boolean at(Spot s) { return s.same(spot); }

    /** This clock from now on, in this very frame. */
    void set(Face f) {
        stop();
        if (f != next) drop(next);
        next = null;
        part = 0;
        spot = f.spot;
        swap(f);
        tick();
    }

    /** The clock of the photo that fades in; the old one stays with the old photo. */
    void fade(Face f, float part) {
        if (f != next) { stop(); drop(next); next = f; tick(); }
        this.part = part;
        if (part >= 1) set(f);
        invalidate();
    }

    /** Another picture is on the screen: the thin clock moves with it, the weather clock as soon as it is made. */
    void place(Spot s) {
        stop();
        drop(next);
        next = null;
        if (now == null && last != null && s.thin.art == null) { swap(last); began = SystemClock.uptimeMillis(); }
        move(s);
    }

    /** The apps, their size or the top buttons changed. */
    void move(Spot s) {
        spot = s;
        if (now == null || s.thin.art != null || now.kind == WeatherScene.NONE && next == null) swap(thin(s));
        tick();
    }

    private void swap(Face f) {
        Face old = now;
        now = f;
        last = f.kind == WeatherScene.NONE ? null : f;
        if (old != f) drop(old);
    }

    private static void drop(Face f) { if (f != null) f.free(); }

    // ---------- made of weather ----------

    /** The scene that is chosen (or none), whether or not it is being drawn; seen = plain Home is in front. A change waits until it can be seen. */
    void made(int kind, boolean seen) {
        want = kind == WeatherScene.DRIZZLE ? WeatherScene.RAIN : kind;
        this.seen = seen;
        sync();
    }

    /** Makes the clock for the next photo, then calls back; with null when there is none. */
    void ready(Spot s, Consumer<Face> then) {
        photo = s;
        ready = then;
        sync();
    }

    private int kind(Spot s) { return s.thin.art != null || failed.equals(time(getContext())) ? WeatherScene.NONE : want; }

    /** Is the clock on the screen the right one? If not: make the right one, then change softly. One change after the other. */
    void sync() {
        if (hold || q == null || now == null || making || run != null || next != null || !isAttachedToWindow()) return;
        String t = time(getContext());
        Spot s = photo != null ? photo : spot;
        int k = kind(s);
        if (photo == null) {
            if (k != now.kind && !seen) k = now.kind;
            boolean thin = k == WeatherScene.NONE;
            if (now.kind == k && now.at == (thin ? s.thin : s.wx) && (thin || now.dark == q.dark && now.time.equals(t))) return;
            long since = SystemClock.uptimeMillis() - began;
            if (now.kind == k && now.dark != q.dark && since < 3000 && (since < 150 || busy.getAsBoolean())) { // the light changed: go with the photo if there is a new one
                UI.removeCallbacks(again);
                UI.postDelayed(again, 200);
                return;
            }
        }
        making = true;
        int what = k;
        MAKER.execute(() -> {
            Face f = null;
            try { f = face(s, what); } catch (Throwable e) { android.util.Log.w("BruceTV", "clock", e); }
            Face made = f;
            UI.post(() -> {
                making = false;
                if (!isAttachedToWindow() || next != null || run != null || !s.same(photo != null ? photo : spot)) { // meanwhile something else belongs here
                    drop(made);
                    sync();
                    return;
                }
                if (made == null || made.kind != what) failed = t; // the thin clock for this minute; the next one tries again
                if (photo != null) {
                    Consumer<Face> then = ready;
                    photo = null;
                    ready = null;
                    then.accept(made);
                } else if (made != null) show(made);
                sync();
            });
        });
    }

    private final Runnable again = this::sync;

    private void show(Face f) {
        boolean soft = isShown() && getWindowVisibility() == VISIBLE;
        if (soft && f.kind != now.kind) change(f, CROSS);
        else if (soft && f.dark != now.dark && f.kind != WeatherScene.NONE) change(f, MainActivity.FADE);
        else if (soft && f.at == now.at && f.kind != WeatherScene.NONE) change(f, 0);
        else { swap(f); invalidate(); }
    }

    /** Old and new cross in this time; 0 = only a new minute: the new one comes over the old one, then the old one goes, so nothing dips. */
    private void change(Face f, int ms) {
        if (ms > 0) next = f; else minute = f;
        ValueAnimator a = ValueAnimator.ofFloat(0, ms > 0 ? 1 : 2).setDuration(ms > 0 ? ms : 2 * STEP);
        a.setInterpolator(null); // steady
        a.addUpdateListener(x -> {
            if (run != x) return;
            if (ms > 0) part = (float) x.getAnimatedValue(); else step = (float) x.getAnimatedValue();
            invalidate();
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator x) {
                if (run != x) return;
                run = null;
                minute = next = null;
                part = step = 0;
                swap(f);
                invalidate();
                sync();
            }
        });
        run = a;
        a.start();
    }

    /** Something else decides now: our own change ends where it was. */
    private void stop() {
        ValueAnimator a = run;
        if (a == null) return;
        run = null;
        a.cancel();
        drop(minute);
        drop(next);
        minute = next = null;
        part = step = 0;
    }

    // ---------- what the moving weather keeps away from ----------

    /** Where the date line of this photo (0) and of the next one (1), and their clocks (2, 3), are on the screen; false when there is none.
     *  With a weather clock it is their new place from the first moment, and the box of the widest time. */
    boolean box(int i, float[] b, int o) {
        Face f = i % 2 == 0 ? now : next;
        if (f == null || i % 2 > 0 && run != null) return false;
        boolean wx = kind(f.spot) != WeatherScene.NONE || f.kind != WeatherScene.NONE;
        Place p = wx ? f.spot.wx : f.spot.thin;
        if (i < 2) {
            float half = wide(p) / 2;
            b[o] = p.dateX * q.u - half;
            b[o + 1] = (p.dateY - 22) * q.u;
            b[o + 2] = p.dateX * q.u + half;
            b[o + 3] = (p.dateY + 22) * q.u;
        } else if (wx) {
            b[o] = leftWx(p, "20:00") * q.u;
            b[o + 1] = p.y * q.u;
            b[o + 2] = b[o] + wideWx(p, "20:00") * q.u;
            b[o + 3] = (p.y + p.size) * q.u;
        } else {
            b[o] = f.l;
            b[o + 1] = f.t;
            b[o + 2] = f.l + f.art.getWidth();
            b[o + 3] = f.t + f.art.getHeight();
        }
        return true;
    }

    void weather(String text, int code, boolean day) {
        weather = text == null ? "" : text;
        this.code = code;
        this.day = day;
        invalidate();
    }

    /** While Home and All apps slide the clock is a finished picture: nothing in it changes, and what was changing goes on afterwards. */
    void hold(boolean on) {
        if (hold == on) return;
        hold = on;
        if (run != null) { if (on) run.pause(); else run.resume(); }
        if (!on && q != null) tick();
    }

    void tick() {
        if (hold) return;
        String t = time(getContext());
        today = DateFormat.format("EEEE, MMM d", new Date()).toString();
        if (now != null) now.time(t);
        if (next != null) next.time(t);
        setContentDescription(t);
        invalidate();
        sync();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED); // also when 12 or 24 hours is chosen
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(Intent.ACTION_DATE_CHANGED);
        getContext().registerReceiver(ticks, f);
        listening = true;
        if (q != null) tick();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (listening) getContext().unregisterReceiver(ticks);
        listening = false;
        UI.removeCallbacks(again);
        stop();
    }

    @Override protected void onDraw(Canvas c) {
        if (q == null || now == null) return;
        Face n = next != null && next.like(now) ? null : next; // both in the normal place: nothing changes
        float a = n == null ? 1 : 1 - part;
        shades(c, now.at, a);
        if (n != null) shades(c, n.at, part);
        digits(c, now, minute != null && step > 1 ? 2 - step : a);
        if (minute != null) digits(c, minute, Math.min(1, step));
        if (n != null) digits(c, n, part);
        Place p = now.at, o = n == null ? p : n.at;
        if (o.art == p.art && o.dateX == p.dateX && o.dateY == p.dateY && o.dateSize == p.dateSize) a = 1;
        date(c, p, a);
        if (a < 1) date(c, o, part);
    }

    private void digits(Canvas c, Face f, float a) {
        if (a <= 0) return;
        pic.setAlpha(Math.round(255 * a));
        f.draw(c, pic);
    }

    private final Paint soft = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** What a painting needs behind pale digits and a white date (light look). */
    private void shades(Canvas c, Place p, float a) {
        Art.Painting m = p.art;
        if (m == null || q.dark || a <= 0) return;
        float u = q.u, w = m.wide();
        HomeShade.oval(c, soft, (p.x - .3f * w) * u, (p.y - .8f * m.h) * u, (p.x + 1.3f * w) * u, (p.y + 1.8f * m.h) * u, m.clockShade * a);
        if (m.dateShade <= 0) return;
        float l = p.dateX * u, d = wide(p);
        if (m.dateCenter) l -= d / 2;
        HomeShade.oval(c, soft, l - 170 * u, (p.dateY - 150) * u, l + d + 170 * u, (p.dateY + 150) * u, m.dateShade * a);
    }

    /** How wide the date line is here. */
    private float wide(Place p) {
        ink.setTextSize(p.dateSize * q.ts);
        float w = ink.measureText(today);
        return weather.isEmpty() ? w : w + 32 * q.u + ink.measureText("|") + (code < 0 ? 0 : 36 * q.ts * p.dateSize / 34 + 16 * q.u) + ink.measureText(weather);
    }

    private void date(Canvas c, Place p, float a) {
        if (a <= 0) return;
        String s = today;
        float w = wide(p), size = p.dateSize, y = p.dateY * q.u, x = p.dateX * q.u - w / 2;
        int color = q.text, shadow = Math.round(0xA6 * a) << 24; // it does not follow the paint by itself
        float blur = 7.8f * q.u, down = 2 * q.u;
        Art.Painting m = p.art;
        boolean two = false;
        if (m != null) {
            float end = p.dateY - 20 < 136 ? Math.min(1872 * q.u, (float) buttons.getAsDouble()) : 1872 * q.u, mid = p.dateX * q.u;
            float room = m.dateCenter ? 2 * (end - mid) : end - mid;
            if (w > room) {
                two = m.two != null && !weather.isEmpty();
                if (!two) { // only with large text on the TV: a little smaller
                    size *= (room - 32 * q.u) / (w - 32 * q.u);
                    w = room;
                }
            }
            x = m.dateCenter ? mid - w / 2 : mid;
            if (!q.dark && m.dateInk != Color.WHITE) {
                color = m.dateInk;
                shadow = Quiet.fade(0x8CFFF3E0, a);
                blur = 6.2f * q.u;
                down = q.u;
            }
        }
        ink.setTextSize(size * q.ts);
        ink.setColor(color);
        ink.setShadowLayer(blur, 0, down, shadow);
        ink.setAlpha(Math.round(255 * a));
        float gap = 16 * q.u, icon = code < 0 ? 0 : 36 * q.ts * size / 34, first = ink.measureText(s), bar = ink.measureText("|");
        if (two) y = m.two[0] * q.u;
        float base = Quiet.base(ink, y);
        c.drawText(s, x, base, ink);
        if (weather.isEmpty()) return;
        if (two) {
            y = m.two[1] * q.u;
            base = Quiet.base(ink, y);
        } else {
            x += first + gap;
            ink.setAlpha(Math.round(128 * a));
            c.drawText("|", x, base, ink);
            ink.setAlpha(Math.round(255 * a));
            x += bar + gap;
        }
        if (icon > 0) {
            draw.setShadowLayer(blur, 0, down, shadow);
            draw.setColor(Quiet.fade(color, a));
            c.save();
            c.translate(x, y - icon / 2);
            c.scale(icon / 24, icon / 24);
            c.drawPath(sky(), draw);
            c.restore();
            x += icon + gap;
        }
        c.drawText(weather, x, base, ink);
    }

    // ---------- the weather picture, one color ----------

    private Path sky;
    private int skyOf = -1;

    /** The weather (WMO code) as a shape of 24 by 24. */
    private Path sky() {
        int of = code * 2 + (day ? 1 : 0);
        if (sky != null && skyOf == of) return sky;
        skyOf = of;
        Path p = new Path();
        if (code <= 1) light(p, 12, 12, 1);
        else if (code == 2) {
            light(p, 8.5f, 8.5f, .72f);
            Path cut = new Path(), cloud = new Path();
            cloud(cut, 13.6f, 15, 1.02f);
            cloud(cloud, 13.6f, 15, .82f);
            p.op(cut, Path.Op.DIFFERENCE);
            p.addPath(cloud);
        } else if (code == 3) cloud(p, 12, 12.5f, 1);
        else if (code < 50) for (int i = 0; i < 4; i++) bar(p, i % 2 == 0 ? 3 : 6, 5 + 4.4f * i, i % 2 == 0 ? 18 : 21, 6.8f + 4.4f * i);
        else {
            cloud(p, 12, 8.6f, .86f);
            boolean snow = code >= 71 && code <= 77 || code == 85 || code == 86;
            if (code >= 95) {
                float[] z = {13, 14.5f, 8.4f, 19.6f, 11.4f, 19.6f, 10, 23.6f, 15.4f, 18, 12.2f, 18};
                p.moveTo(z[0], z[1]);
                for (int i = 2; i < z.length; i += 2) p.lineTo(z[i], z[i + 1]);
                p.close();
            } else for (int i = 0; i < 3; i++) {
                float x = 7.4f + 4.6f * i;
                if (snow) p.addCircle(x, i == 1 ? 21.4f : 18.6f, 1.35f, Path.Direction.CW);
                else {
                    p.moveTo(x + .9f, 16.4f);
                    p.lineTo(x + 2.5f, 16.4f);
                    p.lineTo(x + .3f, 22.4f);
                    p.lineTo(x - 1.3f, 22.4f);
                    p.close();
                }
            }
        }
        return sky = p;
    }

    /** Sun, or the moon at night. */
    private void light(Path p, float x, float y, float s) {
        if (!day) {
            Path cut = new Path();
            p.addCircle(x, y, 9 * s, Path.Direction.CW);
            cut.addCircle(x + 4.6f * s, y - 3.4f * s, 7.6f * s, Path.Direction.CW);
            p.op(cut, Path.Op.DIFFERENCE);
            return;
        }
        p.addCircle(x, y, 5 * s, Path.Direction.CW);
        android.graphics.Matrix m = new android.graphics.Matrix();
        for (int i = 0; i < 8; i++) {
            Path ray = new Path();
            ray.addRoundRect(x - .95f * s, y - 11 * s, x + .95f * s, y - 7.2f * s, .95f * s, .95f * s, Path.Direction.CW);
            m.setRotate(45 * i, x, y);
            ray.transform(m);
            p.addPath(ray);
        }
    }

    private static void cloud(Path p, float x, float y, float s) {
        Path a = new Path(), b = new Path();
        a.addRoundRect(x - 11 * s, y - 1.5f * s, x + 11 * s, y + 7.5f * s, 4.5f * s, 4.5f * s, Path.Direction.CW);
        b.addCircle(x - 2 * s, y - 1.6f * s, 6.4f * s, Path.Direction.CW);
        a.op(b, Path.Op.UNION);
        b.reset();
        b.addCircle(x + 5.4f * s, y + .8f * s, 4.4f * s, Path.Direction.CW);
        a.op(b, Path.Op.UNION);
        p.addPath(a);
    }

    private static void bar(Path p, float l, float t, float r, float b) { p.addRoundRect(l, t, r, b, .9f, .9f, Path.Direction.CW); }
}
