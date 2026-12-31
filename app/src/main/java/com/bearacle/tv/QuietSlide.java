package com.bearacle.tv;

import android.animation.ValueAnimator;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.view.animation.PathInterpolator;

import java.util.HashSet;
import java.util.Set;

/**
 * Down on Home brings All apps in from below, Up on its first row or Back is the same way back (design.md, "All apps on Down").
 * One number says how far it is: 0 is Home, 1 is All apps. Everything that moves or fades is a finished picture (a layer), so nothing is
 * drawn again on the way. It can be turned round at any moment, from the place where it is.
 */
final class QuietSlide {
    /** true: Home goes up and All apps comes in from below. false: the simpler change, for when a TV cannot keep up with the first one. */
    static final boolean SLIDE = true;
    private static final int TIME = SLIDE ? 420 : 320, TURN = 200; // the whole way; turned round halfway it takes its share, but not less than this
    private static final PathInterpolator WAY = new PathInterpolator(.25f, .1f, .25f, 1), TURNED = new PathInterpolator(0, 0, .2f, 1);
    private static final float SKY = .4f; // the clock and the weather are gone here

    private final MainActivity m;
    private final View[] moved, layers;
    private final Set<Integer> eaten = new HashSet<>(); // keys that did something here: nothing more until they are let go
    private boolean open; // All apps is there, or on its way in or out, by this slide
    private boolean busy; // on its way now
    private int to;       // where it goes: 0 Home, 1 All apps
    private float p, p0;  // where it is; where this way began
    private float ran, time;
    private boolean turned, bare; // turned round halfway; there were no apps on Home when it began
    private int frames, slow;
    private long last, pressed, first;
    boolean late;         // an app came or went meanwhile
    private final Runnable frame = this::frame;

    QuietSlide(MainActivity m) {
        this.m = m;
        moved = new View[]{m.qRow, m.qTop, m.findViewById(R.id.homeHint)};
        layers = new View[]{moved[0], moved[1], moved[2], m.sky, m.appsOverlay};
    }

    boolean busy() { return busy; }

    // ---------- the remote ----------

    /** Before anything else gets the key. True: it is dealt with. */
    boolean key(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, fresh = down && e.getRepeatCount() == 0;
        if (fresh) eaten.remove(k);
        else if (eaten.contains(k)) {
            if (!down) eaten.remove(k);
            return true;
        }
        if (busy && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_SPACE || k == KeyEvent.KEYCODE_MENU)) {
            if (down) eaten.add(k);
            return true;
        }
        if (!fresh || k != KeyEvent.KEYCODE_DPAD_DOWN && k != KeyEvent.KEYCODE_DPAD_UP) return false;
        View v = m.getCurrentFocus();
        if (v == null) return false;
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (v.getParent() != m.qRow && (v.getParent() != m.qTop || m.qRow.getChildCount() > 0)) return false;
            if (!(busy && to == 0) && !m.plainHome()) return false;
            if (!busy) pressed = e.getEventTime();
            if (!in()) return false;
            v.playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN);
        } else {
            if (v.getParent() != m.qGrid || m.qGrid.indexOfChild(v) >= QuietGrid.COLS || m.openFolder != null) return false;
            if (!busy) pressed = e.getEventTime();
            if (!back()) m.onBackPressed(); // opened from Control Center: Up does what Back does
            v.playSoundEffect(SoundEffectConstants.NAVIGATION_UP);
        }
        eaten.add(k);
        return true;
    }

    // ---------- there and back ----------

    private boolean in() {
        View from = m.getCurrentFocus();
        if (!open) {
            m.renderGrid(null);
            if (m.grid.getChildCount() == 0) return false;
            m.qGrid.toTop();
            m.home.animate().cancel();
            m.home.setAlpha(1);
            m.appsOverlay.animate().cancel();
            m.dim.animate().cancel();
            m.appsOverlay.setAlpha(1);
            m.appsOverlay.setVisibility(View.VISIBLE);
            m.settings.closed();
            open = true;
            p = 0;
            bare = m.qRow.getChildCount() == 0;
        }
        m.opener = from;
        m.shown = m.appsOverlay;
        m.dim.setBackgroundColor(m.menuShade());
        m.qRow.hold = m.qTop.hold = m.qRow.still = m.qGrid.still = true;
        m.qGrid.now().requestFocus();
        m.qGrid.hold = false;
        go(1);
        return true;
    }

    /** Home again, the way All apps came. False when it did not come by this slide. */
    boolean back() {
        if (!open) return false;
        if (busy && to == 0) return true;
        m.homeAt = SystemClock.uptimeMillis();
        m.shown = null;
        m.home.setVisibility(View.VISIBLE);
        m.qGrid.hold = m.qGrid.still = true;
        View v = bare && m.qRow.getChildCount() > 0 ? m.qRow.getChildAt(0) : m.wayBack(); // the first app came to Home meanwhile: that one
        v.requestFocus();
        m.qRow.hold = m.qTop.hold = false;
        go(0);
        return true;
    }

    private void go(int where) {
        turned = busy;
        if (pressed == 0) pressed = SystemClock.uptimeMillis(); // by Back or Home
        to = where;
        p0 = p;
        ran = 0;
        time = turned ? SLIDE ? Math.max(TURN, TIME * Math.abs(to - p)) : TIME * Math.abs(to - p) : TIME;
        if (!ValueAnimator.areAnimatorsEnabled() || p == to) { // the TV is set to no motion, or it had not begun
            p = to;
            arrive();
            return;
        }
        if (busy) return; // its frames are running
        busy = true;
        frames = slow = 0;
        last = first = 0;
        for (View v : layers) v.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        m.scene.freeze();
        m.qClock.hold(true);
        if (m.fading != null) m.fading.pause();
        place();
        m.home.postOnAnimation(frame);
    }

    private void frame() {
        if (!busy) return;
        long now = AnimationUtils.currentAnimationTimeMillis();
        if (frames == 1) first = SystemClock.uptimeMillis();
        if (frames > 1 && now - last > 25) slow++;
        ran += last == 0 ? 17 : Math.min(now - last, frames < 4 ? 17 : 100); // the first frames take their time, the way itself starts with them
        last = now;
        frames++;
        float t = Math.min(1, ran / time);
        p = Quiet.mix(p0, to, SLIDE ? (turned ? TURNED : WAY).getInterpolation(t) : t);
        if (t >= 1) { p = to; arrive(); return; }
        place();
        m.home.postOnAnimation(frame);
    }

    /** Puts everything where it belongs at p. */
    private void place() {
        float u = m.q.u;
        float sky, y, in;
        if (SLIDE) {
            y = -1080 * u * p;
            in = 1080 * u * (1 - p);
            sky = Math.max(0, 1 - p / SKY);
        } else { // Home is gone in the first 120 ms, All apps comes in the 200 after that
            float ms = p * TIME, out = Math.min(1, ms / 120), on = Math.max(0, (ms - 120) / 200);
            sky = 1 - out;
            y = -120 * u * out * out;
            in = 160 * u * (1 - on) * (1 - on);
            for (View v : moved) v.setAlpha(sky);
            m.appsOverlay.setAlpha(on);
        }
        for (View v : moved) v.setTranslationY(Math.round(y));
        m.appsOverlay.setTranslationY(Math.round(in));
        m.sky.setAlpha(sky);
        if (sky == 0 && to == 1) m.scene.hide(); // it comes back softly, once Home has arrived
        m.homeShade.setAlpha(1 - p);
        m.dim.setAlpha(p);
    }

    private void arrive() {
        busy = false;
        m.home.removeCallbacks(frame);
        for (View v : layers) v.setLayerType(View.LAYER_TYPE_NONE, null);
        for (View v : moved) { v.setTranslationY(0); v.setAlpha(1); }
        m.appsOverlay.setTranslationY(0);
        m.sky.setAlpha(1);
        m.homeShade.setAlpha(1);
        m.dim.setAlpha(to);
        m.qGrid.still = false;
        if (to == 1) {
            m.scene.hide();
            m.home.setVisibility(View.INVISIBLE);
        } else {
            open = false;
            m.appsOverlay.setVisibility(View.GONE);
            m.grid.removeAllViews();
            m.openFolder = null;
            m.opener = null;
            m.qGrid.hold = m.qRow.still = false;
        }
        if (frames > 0) Log.i("BruceSlide", (to == 1 ? "All apps" : "Home") + (turned ? ", turned round" : "") + ", first picture after " + (first - pressed) + " ms, " + frames + " frames, " + slow + " late");
        pressed = 0;
        if (m.fading != null) m.fading.resume();
        m.qClock.hold(false);
        if (late) {
            late = false;
            m.refreshApps();
        }
        m.weatherScene();
        if (to == 1) return;
        m.followSun(true);
        m.settings.waiting();
    }

    /** At once where it was going. */
    void end() {
        if (!busy) return;
        p = to;
        arrive();
    }

    /** Something else opens or closes now, in its own way. */
    void off() {
        end();
        if (!open) return;
        open = false;
        m.qRow.hold = m.qTop.hold = false;
        m.qRow.rest();
        m.qRow.still = false;
    }
}
