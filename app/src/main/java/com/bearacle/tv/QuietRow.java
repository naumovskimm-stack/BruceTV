package com.bearacle.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** The round apps on Home. The selected one opens into a pill with its name. The row draws all of them itself, so a step is one repaint and no new layout. */
public class QuietRow extends ViewGroup {
    static final int MOVE = 160, SWAP = 140;

    /** One round app: takes the focus and the keys, the row draws it. */
    static final class Item extends View {
        final String key, name;
        CharSequence shortName;
        float wide;                                     // of the name
        float x, w, open, ink, light;                   // now: left edge, width, 0 circle to 1 pill, name, brightness
        float x0, w0, open0, ink0, light0, x1, w1, light1; // where this step began and ends
        boolean fresh = true;                           // not drawn yet: goes to its place at once

        Item(Context c, String key, String name) {
            super(c);
            this.key = key;
            this.name = name;
            setFocusable(true);
            setContentDescription(name);
            setWillNotDraw(true);
            setDefaultFocusHighlightEnabled(false);
        }

        @Override protected void onFocusChanged(boolean on, int dir, Rect from) {
            super.onFocusChanged(on, dir, from);
            QuietRow row = (QuietRow) getParent();
            if (row == null) return;
            if (on) {
                if (row.sel == this) return; // it was held: it looks like that already
                row.sel = row.last = this;
            } else if (row.hold) return;
            else if (row.sel == this) row.sel = null;
            row.aim(MOVE);
        }
    }

    Quiet q;
    RoundIcons icons;
    QuietTop up;        // where Up goes
    boolean names = true;
    String moving;      // this app is being moved
    Item sel, last;     // selected now; the last one that was, for the way back from the top buttons
    boolean hold;       // All apps is open or on its way: the selected app stays open for the way back, also without the focus
    boolean still;      // Home is out of sight: changes are there at once
    private long began; // 0 = nothing moves, -1 = starts with the next frame
    private int time;
    private TextPaint ink;
    private final Paint edge = new Paint();

    public QuietRow(Context c, AttributeSet a) {
        super(c, a);
        setWillNotDraw(false);
    }

    void use(Quiet q, RoundIcons icons, QuietTop up) {
        this.q = q;
        this.icons = icons;
        this.up = up;
        ink = q.paint(46, 600);
        edge.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
    }

    /** Shows these apps. Those that were there already keep their place in the hands of the user: the selection stays, or goes to the one that took its place. */
    void fill(List<MainActivity.App> apps, Function<MainActivity.App, Item> make) {
        List<Item> want = new ArrayList<>();
        for (MainActivity.App a : apps) {
            Item old = find(a.pkg);
            want.add(old != null && old.name.equals(a.label) ? old : make.apply(a));
        }
        Item kept = sel;
        int at = Math.max(0, indexOfChild(kept != null ? kept : last));
        Item next = want.isEmpty() ? null : want.get(Math.min(at, want.size() - 1)); // takes the place of the selected app when that is gone
        for (int i = getChildCount() - 1; i >= 0; i--) if (getChildAt(i) != kept) removeViewAt(i);
        for (int i = 0; i < want.size(); i++) { // the selected one stays in the window, the others go around it
            Item v = want.get(i);
            if (v.shortName == null) measure(v);
            if (v != kept) addView(v, i);
        }
        if (kept != null && !want.contains(kept)) {
            if (kept.isFocused()) (next != null ? next : up.back()).requestFocus(); // first, or the focus would run off by itself
            else sel = next;
            removeView(kept);
        }
        if (last != null && last.getParent() != this) last = next;
        aim(MOVE);
        requestLayout();
    }

    Item find(String key) {
        for (int i = 0; i < getChildCount(); i++) if (((Item) getChildAt(i)).key.equals(key)) return (Item) getChildAt(i);
        return null;
    }

    private void measure(Item v) {
        v.shortName = TextUtils.ellipsize(v.name, ink, 520 * q.u, TextUtils.TruncateAt.END);
        v.wide = ink.measureText(v.shortName, 0, v.shortName.length());
    }

    /** The app at i and its neighbor at j change places; the one that is being moved keeps the focus. */
    void swap(int i, int j) {
        View other = getChildAt(j);
        removeViewAt(j);
        addView(other, i);
        aim(SWAP);
    }

    private float circle() { return 92 * q.u; }
    private float high() { return 128 * q.u; }
    private float pill(Item v) { return names ? v.wide + 190 * q.u : high(); }

    /** The widest this row can get: left edge, top and right edge on the screen. Without apps nothing is in the way. */
    float[] widest() {
        if (getChildCount() == 0) return new float[]{960 * q.u, 1080 * q.u, 960 * q.u};
        float w = 0;
        for (int i = 0; i < getChildCount(); i++) w = Math.max(w, pill((Item) getChildAt(i)));
        w += (circle() + 44 * q.u) * (getChildCount() - 1);
        float mid = 960 * q.u, half = w > 1728 * q.u ? mid : w / 2;
        return new float[]{mid - half, 915 * q.u - high() / 2 - 14 * q.u, mid + half};
    }

    /** Where the apps are at this moment, on the screen; false without apps. */
    boolean box(float[] b, int o) {
        int n = getChildCount();
        if (n == 0 || getHeight() == 0) return false;
        Item a = (Item) getChildAt(0), z = (Item) getChildAt(n - 1);
        float mid = getTop() + getHeight() / 2f, h = high() / 2;
        b[o] = a.x;
        b[o + 1] = mid - h;
        b[o + 2] = z.x + z.w;
        b[o + 3] = mid + h;
        return true;
    }

    /** Works out where everything belongs now, and goes there from wherever it is at this moment. */
    void aim(int ms) {
        int n = getChildCount();
        if (q == null || n == 0) return;
        step();
        Item mid = sel != null ? sel : last != null ? last : (Item) getChildAt(0);
        float total = -44 * q.u, to = 0;
        for (int i = 0; i < n; i++) {
            Item v = (Item) getChildAt(i);
            v.w1 = v == sel ? pill(v) : circle();
            if (v == mid) to = total + 44 * q.u + v.w1 / 2;
            total += 44 * q.u + v.w1;
        }
        float x = 960 * q.u - total / 2;
        if (total > 1728 * q.u) x = Math.min(96 * q.u, Math.max(1824 * q.u - total, 960 * q.u - to));
        boolean snap = true;
        for (int i = 0; i < n; i++) {
            Item v = (Item) getChildAt(i);
            v.x1 = x;
            x += v.w1 + 44 * q.u;
            v.light1 = q.light(v == sel, moving != null);
            if (v.fresh || still) { v.x = v.x1; v.w = v.w1; v.open = v.ink = v == sel ? 1 : 0; v.light = v.light1; } else snap = false;
            v.x0 = v.x;
            v.w0 = v.w;
            v.open0 = v.open;
            v.ink0 = v.ink;
            v.light0 = v.light;
        }
        began = snap ? 0 : -1;
        time = ms;
        place();
        invalidate();
    }

    /** Puts the views, which only take focus, where their pictures are going. */
    private void place() {
        for (int i = 0; i < getChildCount(); i++) {
            Item v = (Item) getChildAt(i);
            int h = Math.round(v == sel ? high() : circle()), t = (getHeight() - h) / 2;
            v.layout(Math.round(v.x1), t, Math.round(v.x1 + v.w1), t + h);
        }
    }

    /** Moves everything to where it should be at this moment. True while there is more to come. */
    private boolean step() {
        if (began == 0) return false;
        long now = AnimationUtils.currentAnimationTimeMillis();
        if (began < 0) began = now;
        long ms = now - began;
        float t = Quiet.ease(ms / (float) time);
        for (int i = 0; i < getChildCount(); i++) {
            Item v = (Item) getChildAt(i);
            v.x = Quiet.mix(v.x0, v.x1, t);
            v.w = Quiet.mix(v.w0, v.w1, t);
            v.open = Quiet.mix(v.open0, v == sel ? 1 : 0, t);
            v.light = Quiet.mix(v.light0, v.light1, t);
            v.ink = v == sel ? Math.max(v.ink0, Math.min(1, (ms - 60) / 100f)) : Math.max(0, v.ink0 - ms / 60f);
        }
        if (ms < Math.max(time, MOVE)) return true;
        began = 0;
        return false;
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h)); }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) { place(); }

    @Override protected void dispatchDraw(Canvas c) { } // the items draw nothing themselves

    @Override protected void onDraw(Canvas c) {
        int n = getChildCount();
        if (q == null || n == 0) return;
        boolean more = step();
        Item a = (Item) getChildAt(0), z = (Item) getChildAt(n - 1);
        float side = 96 * q.u;
        boolean cutL = a.x < side - 1, cutR = z.x + z.w > getWidth() - side + 1;
        if (!cutL && !cutR) items(c, 0, getWidth());
        else { // both edges of the screen fade out; only those two strips need a layer
            int save = c.save();
            c.clipRect(side, 0, getWidth() - side, getHeight());
            items(c, side, getWidth() - side);
            c.restoreToCount(save);
            for (int i = 0; i < 2; i++) {
                float l = i == 0 ? 0 : getWidth() - side;
                if (edge.getShader() == null) edge.setShader(new LinearGradient(0, 0, side, 0, 0xFF000000, 0, Shader.TileMode.CLAMP));
                save = c.saveLayer(l, 0, l + side, getHeight(), null);
                items(c, l, l + side);
                c.translate(l, 0);
                if (i == 1) c.scale(-1, 1, side / 2, 0);
                c.drawRect(0, 0, side, getHeight(), edge);
                c.restoreToCount(save);
            }
        }
        for (int i = 0; i < n; i++) ((Item) getChildAt(i)).fresh = false;
        if (more) postInvalidateOnAnimation();
    }

    private void items(Canvas c, float from, float to) {
        for (int i = 0; i < getChildCount(); i++) {
            Item v = (Item) getChildAt(i);
            if (v.x + v.w > from && v.x < to && v != sel) item(c, v);
        }
        if (sel != null && sel.x + sel.w > from && sel.x < to) item(c, sel);
    }

    private void item(Canvas c, Item v) {
        float k = q.u, y = getHeight() / 2f, o = v.open, h = Quiet.mix(92, 128, o) * k / 2, d = Quiet.mix(92, 94, o) * k, x = v.x + Quiet.mix(46, names ? 61 : 64, o) * k + (names ? 5 * q.u * o : 0);
        if (o > 0) q.chosen(c, v.x, y - h, v.x + v.w, y + h, 1, moving != null, o);
        q.app(c, icons.get(v.key), v.name, x, y, d, v.light, 1 - o);
        if (v.ink <= 0 || !names) return;
        int save = c.save();
        c.clipRect(v.x, y - h, v.x + v.w - 5 * q.u, y + h); // the pill may still be opening
        ink.setAlpha(Math.round(255 * v.ink));
        c.drawText(v.shortName, 0, v.shortName.length(), v.x + 134 * k + 5 * q.u, Quiet.base(ink, y), ink);
        c.restoreToCount(save);
    }

    /** Left and Right stop at the ends, Up goes to the top buttons. Down opens All apps, see QuietSlide. */
    @Override public View focusSearch(View v, int dir) {
        int i = indexOfChild(v);
        if (dir == FOCUS_UP) return up.back();
        if (dir == FOCUS_LEFT || dir == FOCUS_BACKWARD) return i > 0 ? getChildAt(i - 1) : v;
        if (dir == FOCUS_RIGHT || dir == FOCUS_FORWARD) return i < getChildCount() - 1 ? getChildAt(i + 1) : v;
        return v;
    }

    /** Home is out of sight and nothing on it is selected any more. */
    void rest() {
        if (sel == null || sel.isFocused()) return;
        sel = null;
        aim(MOVE);
    }

    /** The app that was selected before the way up; null without apps. */
    View back() { return last != null && last.getParent() == this ? last : getChildAt(0); }
}
