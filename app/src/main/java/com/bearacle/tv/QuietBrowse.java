package com.bearacle.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.TransitionDrawable;
import android.os.SystemClock;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.util.Log;
import android.view.KeyEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.animation.AnimationUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Up on a top button: only the wallpaper with its clock, and Left and Right go through the pictures (spec.md, N14). OK keeps one, everything else gives
 * back the picture that was there. This view is the arrows and the words at the bottom; the picture and the clock are those of Home.
 * One change at a time: a press only says where to go (goal), and pump() takes the next step whenever nothing is on its way.
 */
public final class QuietBrowse extends View {
    private static final int SUN = 0, ART = 1, COLOR = 2, ONE = 3;
    private static final int OUT = 200, CHANGE = 300, WORDS = 4000, PATIENCE = 15_000;

    private MainActivity m;
    private View[] away;
    private final Set<Integer> eaten = new HashSet<>(); // keys that did something here: nothing more until they are let go
    private boolean on;     // browsing
    private boolean settle; // Home is back, its picture is still on the way
    private boolean begun;  // the picture that was there is known
    private boolean left;   // another screen came in front while browsing
    private boolean loading, changing; // a picture is being read; it is fading in
    private int kind, pick;
    private Photos all;
    private List<? extends Photos.Photo> ring;
    private int n, start, at, goal, dir = 1; // the pictures: how many, the one that was there, the one on the screen, the one that is wanted, the way it goes
    private MainActivity.Pic orig; // what was there, without its bitmap
    private int waits = -1; // the picture that is not saved yet
    private long since;

    public QuietBrowse(Context c, AttributeSet a) { super(c, a); }

    void use(MainActivity m) {
        this.m = m;
        away = new View[]{m.qRow, m.qTop, m.findViewById(R.id.homeHint)};
        ink = m.q.paint(28, 600);
        ink.setTextAlign(Paint.Align.CENTER);
    }

    /** Only the wallpaper is there. */
    boolean on() { return on; }

    /** The picture is ours: nobody else changes it. */
    boolean busy() { return on || settle; }

    // ---------- the remote ----------

    /** Before anything else gets the key. True: it is dealt with. */
    boolean key(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, fresh = down && e.getRepeatCount() == 0;
        if (!down) return eaten.remove(k);
        if (!on) {
            if (!fresh) return eaten.contains(k);
            eaten.remove(k);
            if (k != KeyEvent.KEYCODE_DPAD_UP || !open()) return false;
            eaten.add(k);
            return true;
        }
        int d = k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : k == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 0;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (fresh || eaten.contains(k) && begun && !loading && !changing && waits < 0 && mod(goal) == at) step(d, fresh); // held: the next one when this one is there
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (fresh) { playSoundEffect(SoundEffectConstants.CLICK); keep(); }
                break;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                if (fresh) back();
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (fresh) { playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN); back(); }
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_TAB:
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_BUTTON_A:
                break;
            default:
                return false; // the volume and so on
        }
        if (fresh) eaten.add(k);
        return true;
    }

    private void step(int d, boolean sound) {
        if (kind == ONE) return;
        if (sound) playSoundEffect(d > 0 ? SoundEffectConstants.NAVIGATION_RIGHT : SoundEffectConstants.NAVIGATION_LEFT);
        dir = d;
        goal += d;
        if (begun) { goal = mod(goal); ahead(); }
        pump();
    }

    // ---------- in and out ----------

    private boolean open() {
        View v = m.getCurrentFocus();
        if (v == null || v.getParent() != m.qTop || m.moving != null || m.slide.busy() || !m.front || !m.plainHome()) return false;
        v.playSoundEffect(SoundEffectConstants.NAVIGATION_UP);
        on = true;
        if (settle) settle = false; // it goes on from there
        else {
            String mode = m.prefs.getString("wall", "sun");
            kind = m.sunMode() ? m.valleyOnly() ? ONE : m.artMode() ? ART : SUN : mode.startsWith("grad:") ? COLOR : ONE;
            begun = false;
            goal = 0;
            pick = m.wallPick;
        }
        waits = -1;
        for (View w : away) w.animate().alpha(0).setDuration(OUT).start();
        say(kind == ONE ? "This wallpaper has one picture · Back" : "OK keeps it · Back cancels");
        setVisibility(VISIBLE);
        animate().alpha(1).setDuration(OUT).withEndAction(null).start();
        m.weatherScene();
        Log.i("BruceBrowse", "open " + kind);
        if (begun) ahead();
        pump();
        return true;
    }

    /** The picture that was there, and Home. Nothing was stored. */
    void back() {
        if (!on) return;
        goal = start;
        leave();
    }

    /** The picture that is wanted stays until the next part of the day; when it is not saved yet the one on the screen. */
    private void keep() {
        if (begun && kind != ONE) {
            if (kind != COLOR && photo(goal) != null && !all.ready(photo(goal))) goal = at;
            Photos.Photo p = kind == COLOR ? null : photo(goal);
            if (kind == COLOR && goal != start) {
                pick = ++m.wallPick;
                m.prefs.edit().putString("wall", "grad:" + goal).apply();
            }
            if (p != null) {
                all.keep(p, orig.slot);
                orig = pic(p);
            }
            start = goal;
            Log.i("BruceBrowse", "keep " + (p == null ? goal : p.id));
        }
        leave();
    }

    private void leave() {
        on = false;
        settle = begun && kind != ONE;
        waits = -1;
        m.homeAt = SystemClock.uptimeMillis(); // a second Back right away does nothing
        for (View w : away) w.animate().alpha(1).setDuration(OUT).start();
        animate().alpha(0).setDuration(OUT).withEndAction(() -> { if (!on) setVisibility(INVISIBLE); }).start();
        m.weatherScene();
        Log.i("BruceBrowse", "leave");
        if (settle) { if (all != null) all.browse(null, hold(), null); pump(); }
        else done();
    }

    /** Another wallpaper is on the screen. */
    void gone() {
        if (!busy() || kind == ONE) return;
        begun = false;
        if (on) leave(); else done();
    }

    private void done() {
        settle = begun = false;
        if (all != null) all.browse(null, Collections.emptySet(), null);
        all = null;
        ring = null;
        orig = null;
        if (m.isDestroyed()) return;
        m.followSun(true); // what waited: the light, the part of the day, a new photo
        m.settings.waiting();
    }

    void paused() {
        if (!on) return;
        back();
        left = true;
    }

    void resumed() { left = false; }

    /** The Home button. False: it was not about browsing. */
    boolean home() {
        boolean was = on || left;
        left = false;
        back();
        return was;
    }

    // ---------- the pictures ----------

    private int mod(int i) { return Math.floorMod(i, n); }

    /** Null: the drawn valley, which stood in for a photo that was not saved yet. */
    private Photos.Photo photo(int i) { return i == start && orig.photo == null ? null : ring.get(i); }

    private boolean ready(int i) { return photo(i) == null || all.ready(photo(i)); }

    private MainActivity.Pic pic(Photos.Photo p) {
        MainActivity.Pic c = new MainActivity.Pic();
        c.part = orig.part;
        c.slot = orig.slot;
        c.paint = orig.paint;
        c.pick = pick;
        c.photo = p;
        c.key = p == null ? orig.key : p.id;
        return c;
    }

    private final Runnable pump = this::pump;

    private void pump(long ms) {
        m.ui.removeCallbacks(pump);
        m.ui.postDelayed(pump, ms);
    }

    private void begin() throws Exception {
        begun = true;
        if (kind == COLOR) {
            n = MainActivity.GRADIENTS.length;
            start = at = mod(Integer.parseInt(m.prefs.getString("wall", "sun").substring(5)));
        } else {
            MainActivity.Pic c = MainActivity.cur;
            orig = c;
            orig = pic(c.photo); // lets go of its bitmap when it is not on the screen
            orig.key = c.key;
            all = kind == ART ? MainActivity.art(m) : MainActivity.photos(m);
            ring = all.ring(orig.part);
            n = ring.size();
            Photos.Photo p = c.photo != null ? c.photo : kind == ART ? ((Art) all).shown() : all.of(day());
            start = at = Math.max(0, ring.indexOf(p));
        }
        goal = mod(start + goal);
        ahead();
    }

    private DayPart day() { return new DayPart(orig.part, Math.floorDiv(orig.slot, 4L)); }

    /** Fetch what is wanted and two on each side of it. */
    private void ahead() {
        if (kind == COLOR || kind == ONE || !on) return;
        List<Photos.Photo> want = new ArrayList<>();
        for (int k : new int[]{0, dir, -dir, 2 * dir, -2 * dir}) if (photo(mod(goal + k)) != null) want.add(photo(mod(goal + k)));
        Set<String> hold = hold();
        for (Photos.Photo p : want) hold.add(p.id);
        all.browse(want, hold, () -> m.ui.post(pump));
    }

    /** Never cleaned up now: what was there, what is there and what Home wants next. */
    private Set<String> hold() {
        Set<String> s = new HashSet<>();
        if (orig.photo != null) s.add(orig.photo.id);
        if (photo(at) != null) s.add(photo(at).id);
        if (photo(goal) != null) s.add(photo(goal).id);
        if (kind == SUN) for (Photos.Photo p : all.wanted(day())) s.add(p.id);
        return s;
    }

    /** The next step, if there is one and nothing is on its way. */
    private void pump() {
        m.ui.removeCallbacks(pump);
        if (!busy() || kind == ONE) return;
        if (m.isDestroyed()) { done(); return; }
        if (m.wallPick != pick) { gone(); return; }
        if (loading || changing) return; // it calls again
        if (m.fading != null || m.loading > 0 || m.slide.busy() || !begun && kind != COLOR && MainActivity.cur == null) { pump(50); return; }
        if (!begun) try { begin(); } catch (Exception e) { Log.w("BruceBrowse", "no list", e); begun = false; kind = ONE; return; }
        if (goal == at) { waits = -1; if (settle) done(); return; }
        if (kind == COLOR) { color(goal); return; }
        if (ready(goal)) { waits = -1; load(goal); return; }
        if (settle) { done(); return; } // its file is lost: Home finds another one
        Photos.Photo p = photo(goal);
        long now = SystemClock.uptimeMillis();
        if (waits != goal) { waits = goal; since = now; invalidate(); }
        if (now - since > PATIENCE) all.giveUp(p);
        if (!all.hopeless(p)) { pump(250); return; }
        waits = -1;
        int next = at;
        for (int k = 1; k < n && next == at; k++) if (ready(mod(goal + k * dir))) next = mod(goal + k * dir); // the next saved one that way
        goal = next;
        if (next == at) say("No other picture is saved yet"); else ahead();
        pump();
    }

    private void load(int g) {
        loading = true;
        m.loading++;
        MainActivity.Pic c = pic(photo(g));
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        float[] row = m.qRow.widest();
        float buttons = m.qTop.left();
        int made = m.clockKind();
        Photos from = all;
        MainActivity.PIC.execute(() -> {
            try {
                c.bm = MainActivity.cut(c.photo == null ? m.valleyBytes(new DayPart(c.part, 0)) : Files.readAllBytes(from.file(c.photo).toPath()), dm.widthPixels, dm.heightPixels);
                c.spot = m.spotOf(c.photo, row, buttons);
                if (m.darkOn) c.shade = c.art() != null ? c.art().shade : Dark.shade(m.small(c.drawable(getResources())), c.part == DayPart.NIGHT, QuietClock.Face.behind(c.spot.thin));
                c.face = m.qClock.face(c.spot, made);
            } catch (Throwable e) {
                Log.w("BruceBrowse", "picture", e);
                if (e instanceof IOException && c.bm == null && c.photo != null) from.file(c.photo).delete(); // a damaged file
            }
            m.ui.post(() -> {
                loading = false;
                m.loading--;
                if (c.face == null) {
                    if (c.photo != null) from.giveUp(c.photo); else goal = at;
                    pump();
                } else if (!busy() || goal != g || m.wallPick != pick || m.isDestroyed()) { // the last press counts
                    c.face.free();
                    pump();
                } else show(c, g);
            });
        });
    }

    private void show(MainActivity.Pic c, int g) {
        if (m.slide.busy()) { m.ui.postDelayed(() -> { if (busy()) show(c, g); else c.face.free(); }, 50); loading = true; return; }
        loading = false;
        MainActivity.Pic old = MainActivity.cur;
        MainActivity.cur = c;
        at = g;
        Log.i("BruceBrowse", "show " + c.key + ", " + (g + 1) + " of " + n);
        m.updateCredit();
        if (old != null && seen()) {
            changing = true;
            m.quietFade(old, c, CHANGE, () -> { changing = false; pump(); });
        } else {
            m.put(c);
            pump();
        }
    }

    private boolean seen() { return m.front && (on || m.plainHome()); }

    private void color(int g) {
        Drawable to = m.gradient(g);
        TransitionDrawable d = new TransitionDrawable(new Drawable[]{m.gradient(at), m.gradient(g)});
        at = g;
        Log.i("BruceBrowse", "show color " + g);
        if (m.darkOn) m.wallShade = Dark.shade(m.small(to), m.now().part == DayPart.NIGHT, m.qClock.at() != null ? QuietClock.Face.behind(m.qClock.at()) : null);
        changing = true;
        int ms = seen() ? CHANGE : 0;
        if (ms > 0) {
            m.wall.setImageDrawable(d);
            d.startTransition(ms);
            m.findViewById(R.id.scrim).animate().alpha(m.darkOn ? m.wallShade : 0).setDuration(ms).start();
        }
        m.ui.postDelayed(() -> {
            changing = false;
            if (busy() && m.wallPick == pick && !m.isDestroyed()) {
                m.wall.setImageDrawable(to);
                m.applyShade();
            }
            pump();
        }, ms);
    }

    // ---------- the arrows and the words ----------

    private TextPaint ink;
    private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private String words = "";
    private long said;

    private void say(String s) {
        words = s;
        said = AnimationUtils.currentAnimationTimeMillis();
        setContentDescription(s);
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        if (m == null) return;
        Quiet q = m.q;
        float x = getWidth() / 2f, y = 92 * q.u;
        long now = AnimationUtils.currentAnimationTimeMillis(), ms = now - said;
        if (kind == ONE) { line(c, x, y, 1); return; }
        float a = ms < WORDS ? 1 : 1 - (ms - WORDS) / (float) OUT;
        if (a > 0) {
            line(c, x, 30 * q.u, a);
            if (ms < WORDS) postInvalidateDelayed(WORDS - ms); else postInvalidateOnAnimation();
        }
        q.pill(c, x - 66 * q.u, y - 22 * q.u, x + 66 * q.u, y + 22 * q.u, 0, 0x9E080A0E, 0, 1);
        float beat = waits < 0 ? 1 : .6f + .4f * (float) Math.cos((SystemClock.uptimeMillis() - since) * 2 * Math.PI / 1000);
        for (int d = -1; d <= 1; d += 2) {
            arrow.setColor(Quiet.fade(q.text, waits >= 0 && d == dir ? beat : 1));
            path.rewind();
            path.moveTo(x + d * 38 * q.u, y);
            path.lineTo(x + d * 20 * q.u, y - 11 * q.u);
            path.lineTo(x + d * 20 * q.u, y + 11 * q.u);
            path.close();
            c.drawPath(path, arrow);
        }
        if (waits >= 0) postInvalidateOnAnimation();
    }

    private void line(Canvas c, float x, float y, float a) {
        float half = ink.measureText(words) / 2 + 18 * m.q.u;
        m.q.pill(c, x - half, y - 22 * m.q.u, x + half, y + 22 * m.q.u, 0, 0x9E080A0E, 0, a);
        ink.setAlpha(Math.round(255 * a));
        c.drawText(words, x, Quiet.base(ink, y), ink);
    }
}
