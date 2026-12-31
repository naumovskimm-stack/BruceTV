package com.bearacle.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.widget.TextView;

import java.io.InputStream;
import java.util.Random;

/**
 * Moving weather over the photo and under the clock and the apps (design.md, "Weather scenes"). A view of its own, so its
 * 25 frames per second repaint nothing else. Everything is given in pixels of a 1920 wide screen. The scene is kept
 * outside the view: it goes on where it was when the screen is rebuilt for light or dark.
 */
public class WeatherScene extends View {
    static final int NONE = 0, DRIZZLE = 1, RAIN = 2, SNOW = 3, WIND = 4, FOG = 5, STORM = 6;
    static final String[] NAMES = {"none", "drizzle", "rain", "snow", "wind", "fog", "storm"};
    static final long OLD = 90 * 60_000;
    private static final int FRAME = 40;
    private static final float COME = 2, SHUT = .3f, BACK = .6f, SOFT = 44, NO_WIND = 8;

    /** Which scene belongs to this weather (WMO code, km/h; NaN = not known). */
    static int pick(int code, float wind, float gust) {
        if (code >= 95) return STORM;
        if (code >= 71 && code <= 77 || code == 85 || code == 86) return SNOW;
        if (code >= 61 && code <= 67 || code >= 80 && code <= 82) return RAIN;
        if (code >= 51 && code <= 57) return DRIZZLE;
        if (code == 45 || code == 48) return FOG;
        return code >= 0 && (wind >= 40 || gust >= 60) ? WIND : NONE;
    }

    // ---------- the numbers; pairs are light, dark ----------

    private static final int[][] TINT = {null, {0x4736424E, 0x1A0E1318}, {0x6636424E, 0x290E1318}, {0x705C6C7E, 0x24141A20}, {0x4D46505A, 0x0F0E1318}, {0xB3626C75, 0x5C1C2228}, {0x8F1E2833, 0x4D06090D}};
    /** Mist: picture (0 mist, 1 cloud), color light and dark, pixels a second to the right, top, height. */
    private static final int[][][] MIST = {{},
            {{0, 0x57B4C0CA, 0x335E6A74, 20, 0, 1080}},
            {{0, 0x57B4C0CA, 0x335E6A74, 28, 0, 1080}},
            {{0, 0x5CC4CDD6, 0x2E6A747E, 14, 0, 1080}},
            {{0, 0x42C0C9D1, 0x265E6872, 150, 0, 1080}},
            {{0, 0x8AAEB8C0, 0x52646F78, 12, -60, 1200}, {0, 0x80A2ADB6, 0x4758636C, -20, -200, 1000}},
            {{1, 0xCC121920, 0x9905070A, 46, 0, 620}, {0, 0x4D93A1AE, 0x2E4C5862, 90, 300, 780}}};
    private static final int[][] DROPS = {{}, {40, 20, 0}, {70, 60, 34}, {}, {}, {}, {80, 76, 44}};
    private static final int[] LONG = {60, 96, 140}, THICK = {4, 6, 8}, FALL = {1000, 1500, 2100};
    private static final int[][] DROP = {{0x57E6EEF5, 0x4294A5B4}, {0x75E6EEF5, 0x5794A5B4}, {0x94E6EEF5, 0x6B94A5B4}};
    private static final int[] FLAKES = {90, 76, 16}, SINK = {48, 92, 165}, SWAY = {10, 22, 34};
    private static final int[][] SIZE = {{7, 11}, {17, 29}, {36, 56}};
    private static final int[][] FLAKE = {{0xCCFFFFFF, 0x8CA9B0B7}, {0xF2FFFFFF, 0xADA9B0B7}, {0x52FFFFFF, 0x2BA9B0B7}};
    private static final int LEAVES = 26, LINES = 9;
    private static final int[][] LEAF = {{0xFFD98A34, 0xFF96622A}, {0xFFB9552B, 0xFF803F22}, {0xFFC9A93C, 0xFF857034}};
    private static final int[] AIR = {0x80FFFFFF, 0x4DA3AEB8};

    /** One scene: its pictures and where its shapes began. Made once, off the main thread. */
    private static final class Scene {
        final int kind;
        final float wind;
        final boolean calm;
        final float lean; // sideways for each pixel down
        final Bitmap[] mist = new Bitmap[2], drop = new Bitmap[3], flake = new Bitmap[4], leaf = new Bitmap[6];
        Bitmap air;
        int n, leaves;       // drops or flakes, or the lines of air with the leaves after them
        int[] layer;
        float[] x, y, a, b;

        Scene(Context c, int kind, float wind, boolean calm) throws java.io.IOException {
            this.kind = kind;
            this.wind = wind;
            this.calm = calm;
            float turn = Math.min(28, 3 + .42f * (Float.isNaN(wind) ? NO_WIND : wind));
            lean = (float) Math.tan(Math.toRadians(turn)) * (kind == SNOW ? 1.6f : 1);
            for (int[] m : MIST[kind]) if (mist[m[0]] == null) mist[m[0]] = clear(c, m[0] == 0 ? "mist" : "cloud");
            Random r = new Random(11);
            int[] count = kind == SNOW ? FLAKES : kind == WIND ? new int[]{LINES, LEAVES} : DROPS[kind];
            int all = 0;
            for (int k : count) all += some(k);
            layer = new int[all];
            x = new float[all];
            y = new float[all];
            a = new float[all];
            b = new float[all];
            for (int l = 0; l < count.length; l++) for (int i = 0, k = some(count[l]); i < k; i++, n++) {
                layer[n] = l;
                x[n] = r.nextFloat();
                y[n] = (i + r.nextFloat()) / k;
                a[n] = r.nextFloat();
                b[n] = r.nextFloat();
            }
            if (kind == SNOW) for (int i = 0; i < 4; i++) (flake[i] = clear(c, i == 3 ? "flake-near" : "flake-" + (i + 1))).setHasMipMap(true); // most are drawn much smaller
            else if (kind == WIND) {
                air = clear(c, "air");
                Bitmap one = read(c, "leaf");
                for (int i = 0; i < 6; i++) leaf[i] = colored(one, LEAF[i / 2][i % 2]);
            } else if (n > 0) {
                Bitmap one = clear(c, "drop");
                for (int l = 0; l < 3; l++) drop[l] = turned(one, THICK[l], LONG[l], turn);
            }
        }

        private int some(int k) { return calm ? (k + 1) / 2 : k; }

        private static Bitmap read(Context c, String name) throws java.io.IOException {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            try (InputStream in = c.getAssets().open("weather/" + name + ".png")) {
                Bitmap b = BitmapFactory.decodeStream(in, null, o);
                if (b == null) throw new java.io.IOException(name);
                return b;
            }
        }

        /** A gray picture as opacity only, one byte for a pixel: white is solid. */
        private static Bitmap clear(Context c, String name) throws java.io.IOException {
            Bitmap g = read(c, name);
            int w = g.getWidth(), h = g.getHeight();
            int[] px = new int[w * h];
            g.getPixels(px, 0, w, 0, 0, w, h);
            for (int i = 0; i < px.length; i++) px[i] = (px[i] & 0xFF) << 24;
            return plain(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).extractAlpha());
        }

        private static Bitmap plain(Bitmap b) {
            b.setDensity(Bitmap.DENSITY_NONE);
            return b;
        }

        /** The drop in its real size, leaning with the wind. */
        private static Bitmap turned(Bitmap b, int w, int h, float turn) {
            double t = Math.toRadians(turn);
            int bw = (int) Math.ceil(w * Math.cos(t) + h * Math.sin(t)) + 2, bh = (int) Math.ceil(h * Math.cos(t) + w * Math.sin(t)) + 2;
            Bitmap o = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(o);
            c.rotate(-turn, bw / 2f, bh / 2f);
            c.drawBitmap(b, null, new RectF((bw - w) / 2f, (bh - h) / 2f, (bw + w) / 2f, (bh + h) / 2f), new Paint(Paint.FILTER_BITMAP_FLAG));
            return plain(o.extractAlpha());
        }

        private static Bitmap colored(Bitmap b, int color) {
            Bitmap o = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
            Paint p = new Paint();
            p.setColorFilter(new android.graphics.PorterDuffColorFilter(color, android.graphics.PorterDuff.Mode.MULTIPLY));
            new Canvas(o).drawBitmap(b, null, new RectF(0, 0, b.getWidth(), b.getHeight()), p);
            o.setHasMipMap(true);
            return plain(o);
        }
    }

    // ---------- the scene that is on the screen; outlives a rebuild of the screen ----------

    private static WeatherScene owner; // the newest view: only this one moves
    private static Scene now;
    private static double t = 2;       // seconds this scene has been moving
    private static float level, open;  // the scene comes and goes; Home comes and goes. Both 0 to 1
    private static float tone = -1;    // 0 light, 1 dark

    private int want = NONE;
    private float wind;
    private boolean calm, awake, going, loading, blank, frozen;
    private boolean dark;
    private long last, due, shut;
    private final Paint ink = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF at = new RectF();
    private final Runnable wake = () -> postOnAnimation(this.frame), frame = this::frame, hide = this::hide;

    public WeatherScene(Context c, AttributeSet as) {
        super(c, as);
        owner = this;
        if (now == null || open <= 0) setVisibility(INVISIBLE); // not drawn at all
    }

    /** What belongs on the screen now. awake = plain Home is in front. atOnce = Home itself is fading away with this view inside it. */
    void show(int kind, float wind, boolean calm, boolean dark, boolean awake, boolean atOnce) {
        if (owner != this) return;
        frozen = false;
        if (kind != want || awake != this.awake) Log.i("BruceWx", NAMES[kind] + (kind == NONE ? "" : ", wind " + wind + (calm ? ", calm" : "")) + (awake ? "" : ", resting"));
        want = kind;
        this.wind = wind;
        this.calm = calm;
        this.dark = dark;
        if (awake != this.awake) shut = SystemClock.uptimeMillis();
        this.awake = awake;
        if (!awake && atOnce && open > 0) {
            stop();
            postDelayed(hide, 120);
            return;
        }
        if (awake) removeCallbacks(hide);
        if (open <= 0 && now != null && (now.kind != kind || now.calm != calm || !same(now.wind, wind))) { // nobody sees it: change it here
            if (now.kind != kind) level = 0;
            now = null;
        }
        if (now == null ? awake && kind != NONE : awake || open > 0) go();
    }

    private static boolean same(float a, float b) { return Float.compare(a, b) == 0; }

    /** Gone in this very frame; it comes back softly. */
    void hide() {
        if (owner != this) return;
        removeCallbacks(hide);
        stop();
        open = 0;
        invalidate();
        setVisibility(INVISIBLE);
        Log.i("BruceWx", "drawing stopped");
    }

    /** Home is sliding away or back: the picture stands still. show() lets it go on. */
    void freeze() {
        frozen = true;
        stop();
    }

    private void go() {
        if (going || frozen) return;
        going = true;
        last = 0;
        due = 0;
        postOnAnimation(frame);
    }

    private void stop() {
        going = false;
        removeCallbacks(wake);
        removeCallbacks(frame);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        collect();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stop();
        removeCallbacks(hide);
    }

    /** One step: about 25 times a second, by the real time. */
    private void frame() {
        if (!going || owner != this || !isAttachedToWindow()) { going = false; return; }
        long ms = AnimationUtils.currentAnimationTimeMillis();
        float d = last == 0 ? 0 : Math.max(0, Math.min(250, ms - last)) / 1000f;
        last = ms;
        if (blank) { // the last picture was an empty one, which lets go of the scene's pictures
            blank = false;
            if (now == null && want == NONE) { rest(); return; }
        }
        open = awake ? Math.min(1, open + d / BACK) : SystemClock.uptimeMillis() - shut > 600 ? 0 : Math.max(0, open - d / SHUT);
        if (now != null) {
            t += Math.min(.1f, d) * (now.calm ? .5f : 1);
            level = now.kind == want ? Math.min(1, level + d / COME) : Math.max(0, level - d / COME);
            if (level <= 0 && now.kind != want) now = null;
        }
        if (tone < 0 || now == null) tone = dark ? 1 : 0;
        else tone = dark ? Math.min(1, tone + d * 1000 / MainActivity.FADE) : Math.max(0, tone - d * 1000 / MainActivity.FADE);
        if (!awake && open <= 0) { rest(); return; }
        if (now == null) {
            if (want == NONE) blank = true;
            else load();
            if (loading) { going = false; invalidate(); return; }
        }
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        invalidate();
        due = ms - due > FRAME ? ms + FRAME : due + FRAME;
        postDelayed(wake, Math.max(0, due - SystemClock.uptimeMillis() - 12)); // the next picture of the screen after that
    }

    private void rest() {
        stop();
        setVisibility(INVISIBLE);
        Log.i("BruceWx", "drawing stopped");
    }

    private void load() {
        if (loading) return;
        loading = true;
        Context c = getContext().getApplicationContext();
        int k = want;
        float w = wind;
        boolean half = calm;
        MainActivity.PIC.execute(() -> {
            Scene s = null;
            try { s = new Scene(c, k, w, half); } catch (Throwable e) { Log.w("BruceWx", "pictures", e); }
            Scene made = s;
            post(() -> {
                loading = false;
                if (made == null || owner != this) return;
                if (now == null && want == k) { now = made; if (level > 0) level = 1; }
                if (now != null || awake && want != NONE) go();
            });
        });
    }

    // ---------- quiet places: shapes are gone before they touch the date line, the buttons or the apps ----------

    private static final int MOST = 8;
    private final float[] box = new float[4 * MOST];
    private final boolean[] leafOnly = new boolean[MOST];
    private int boxes;
    private final int[] xy = new int[2];
    private QuietClock clock;
    private QuietRow row;
    private QuietTop top;
    private TextView tip;

    /** Finds what stands on the picture. */
    private void collect() {
        View root = getRootView();
        clock = root.findViewById(R.id.qClock);
        row = root.findViewById(R.id.favRow);
        top = root.findViewById(R.id.qTop);
        tip = root.findViewById(R.id.homeHint);
    }

    private void places(float u) {
        boxes = 0;
        for (int i = 0; i < 4; i++) if (clock.box(i, box, 4 * boxes)) add(u, i > 1);
        if (row.box(box, 4 * boxes)) add(u, false);
        for (int i = 0; i < 2; i++) if (top.box(i, box, 4 * boxes)) add(u, false);
        android.text.Layout w = tip.isShown() && tip.getWidth() > 0 && tip.length() > 0 ? tip.getLayout() : null;
        if (w == null) return;
        tip.getLocationInWindow(xy);
        int o = 4 * boxes;
        box[o] = xy[0] + tip.getTotalPaddingLeft() + w.getLineLeft(0); // only as wide as its words
        box[o + 1] = xy[1];
        box[o + 2] = xy[0] + tip.getTotalPaddingLeft() + w.getLineRight(0);
        box[o + 3] = xy[1] + tip.getHeight();
        add(u, false);
    }

    private void add(float u, boolean leaf) {
        for (int i = 4 * boxes; i < 4 * boxes + 4; i++) box[i] /= u;
        leafOnly[boxes++] = leaf;
    }

    /** 0 for a shape that touches a quiet place, 1 from 44 pixels away. */
    private float clear(float l, float t, float r, float b, boolean leaf) {
        float a = SOFT * SOFT;
        for (int i = 0, o = 0; i < boxes; i++, o += 4) {
            if (leafOnly[i] && !leaf) continue;
            float dx = Math.max(0, Math.max(box[o] - r, l - box[o + 2])), dy = Math.max(0, Math.max(box[o + 1] - b, t - box[o + 3])), q = dx * dx + dy * dy;
            if (q < a) a = q;
        }
        return a >= SOFT * SOFT ? 1 : (float) Math.sqrt(a) / SOFT;
    }

    // ---------- drawing; makes no objects ----------

    /** The color between light and dark, this much of it. */
    private static int shade(int[] pair, float k) { return shade(pair[0], pair[1], k); }

    private static int shade(int a, int b, float k) {
        float d = Math.max(0, tone);
        return Color.argb(Math.round(k * Quiet.mix(a >>> 24, b >>> 24, d)), Math.round(Quiet.mix(a >> 16 & 255, b >> 16 & 255, d)), Math.round(Quiet.mix(a >> 8 & 255, b >> 8 & 255, d)), Math.round(Quiet.mix(a & 255, b & 255, d)));
    }

    private static float wrap(double v, float by) { return (float) (v - Math.floor(v / by) * by); }

    private static float soft(float v) { return v * v * (3 - 2 * v); }

    @Override protected void onDraw(Canvas c) {
        Scene s = now;
        float k = soft(level) * soft(open);
        if (s == null || k <= 0 || owner != this) return;
        float u = getWidth() / 1920f;
        places(u);
        if (u != 1) c.scale(u, u);
        c.drawColor(shade(TINT[s.kind], k));
        for (int[] m : MIST[s.kind]) {
            ink.setColor(shade(m[1], m[2], k));
            float x = wrap(t * m[3], 3840);
            at.set(x - 3840, m[4], x, m[4] + m[5]);
            c.drawBitmap(s.mist[m[0]], null, at, ink);
            if (x >= 1920) continue;
            at.offset(3840, 0);
            c.drawBitmap(s.mist[m[0]], null, at, ink);
        }
        if (s.kind == SNOW) flakes(c, s, k); else if (s.kind == WIND) wind(c, s, k); else if (s.n > 0) drops(c, s, k);
    }

    private void drops(Canvas c, Scene s, float k) {
        for (int i = 0, l = -1, color = 0; i < s.n; i++) {
            if (s.layer[i] != l) color = shade(DROP[l = s.layer[i]], k);
            int len = LONG[l];
            Bitmap p = s.drop[l];
            float span = 1080 + 2 * len;
            double fall = s.y[i] * span + t * FALL[l] * (.88f + .24f * s.a[i]);
            int n = (int) (fall / span);
            float y = (float) (fall - (double) n * span) - len, w = p.getWidth() / 2f, h = p.getHeight() / 2f;
            float x = wrap(s.x[i] + n * .618, 1) * (1920 + 1080 * s.lean) - 1080 * s.lean + y * s.lean;
            if (x < -w || x > 1920 + w || y < -h || y > 1080 + h) continue;
            float a = clear(x - w, y - h, x + w, y + h, false);
            if (a <= .01f) continue;
            ink.setColor(a == 1 ? color : Quiet.fade(color, a));
            c.drawBitmap(p, x - w, y - h, ink);
        }
    }

    private void flakes(Canvas c, Scene s, float k) {
        for (int i = 0, l = -1, color = 0; i < s.n; i++) {
            if (s.layer[i] != l) color = shade(FLAKE[l = s.layer[i]], k);
            double fall = s.y[i] * 1160 + t * SINK[l] * (.8f + .4f * s.a[i]);
            int n = (int) (fall / 1160);
            float y = (float) (fall - n * 1160.0) - 40, z = Quiet.mix(SIZE[l][0], SIZE[l][1], wrap(s.a[i] * 7 + s.b[i], 1)) / 2;
            float x = wrap(wrap(s.x[i] + n * .618, 1) * 2000 + y * s.lean + SWAY[l] * Math.sin(t * (.7f + .7f * s.b[i]) + s.b[i] * 6.28f), 2000) - 40;
            float a = clear(x - z, y - z, x + z, y + z, false);
            if (a <= .01f) continue;
            ink.setColor(a == 1 ? color : Quiet.fade(color, a));
            at.set(x - z, y - z, x + z, y + z);
            c.drawBitmap(s.flake[l == 2 ? 3 : i % 3], null, at, ink);
        }
    }

    private void wind(Canvas c, Scene s, float k) {
        int color = shade(AIR, k * (.75f + .25f * (float) Math.sin(1.3 * t)));
        for (int i = 0; i < s.n; i++) {
            float a, b = s.b[i];
            if (s.layer[i] == 0) { // thin lines of air
                float w = Quiet.mix(260, 520, s.a[i]) / 2, x = wrap(s.x[i] * 3000 + t * 1250, 3000) - 540, y = 70 + 740 * s.y[i];
                if (x < -w || x > 1920 + w || (a = clear(x - w, y - 13, x + w, y + 13, false)) <= .01f) continue;
                ink.setColor(Quiet.fade(color, a));
                at.set(x - w, y - 13, x + w, y + 13);
                c.drawBitmap(s.air, null, at, ink);
                continue;
            }
            float z = Quiet.mix(30, 66, s.a[i]), v = Quiet.mix(420, 860, s.a[i]);
            float x = wrap(s.x[i] * 2080 + v * (t - .19 * Math.cos(1.3 * t)), 2080) - 80;
            float y = 60 + 760 * s.y[i] + 46 * (float) Math.sin(t * (1.8f + 1.4f * b) + 9 * s.x[i]) + 30 * (float) Math.sin(1.3 * t);
            float f = z * (.3f + .7f * (float) Math.abs(Math.cos(t * (2.2f + 2.4f * b) + 6 * b)));
            double turn = t * (1.6f + 2.2f * b) + 6 * s.x[i];
            float cos = (float) Math.abs(Math.cos(turn)), sin = (float) Math.abs(Math.sin(turn)), w = (z * cos + f * sin) / 2, h = (z * sin + f * cos) / 2;
            if ((a = clear(x - w, y - h, x + w, y + h, true)) <= .01f) continue;
            c.save();
            c.translate(x, y);
            c.rotate((float) Math.toDegrees(turn % (2 * Math.PI)));
            at.set(-z / 2, -f / 2, z / 2, f / 2);
            int leaf = i % 3 * 2;
            if (tone < 1) { ink.setColor(Math.round(255 * a * k) << 24); c.drawBitmap(s.leaf[leaf], null, at, ink); }
            if (tone > 0) { ink.setColor(Math.round(255 * a * k * tone) << 24); c.drawBitmap(s.leaf[leaf + 1], null, at, ink); }
            c.restore();
        }
    }
}
