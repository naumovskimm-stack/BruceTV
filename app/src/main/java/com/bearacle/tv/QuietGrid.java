package com.bearacle.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;

/** All apps and the inside of a folder, six in a row. Shows four whole rows and moves by whole rows. The children only take the focus and the keys; the grid draws them. */
public class QuietGrid extends ViewGroup {
    static final int COLS = 6, ROWS = 4;

    static final class Item extends View {
        final String key, name;
        String[] inside; // a folder: the first four apps in it
        private StaticLayout rest, bold;
        private float x, y, on, light, x0, y0, on0, light0, x1, y1, light1;
        private boolean fresh = true;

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
            QuietGrid g = (QuietGrid) getParent();
            if (g == null) return;
            if (on) {
                if (g.sel == this) return; // it was held: it looks like that already
                g.sel = this;
            } else if (g.hold) return;
            else if (g.sel == this) g.sel = null;
            g.aim(140);
        }
    }

    boolean hold;  // on the way back to Home: the selected app keeps its ring without the focus
    boolean still; // the whole page is moving: changes in it are there at once
    String moving, count = "";
    private Quiet q;
    private RoundIcons icons;
    private Item sel;
    private int top;          // the first row that shows
    private float off, off0;  // where the page is now, in rows; where this move began
    private long began, rolled;
    private int time;
    private TextPaint ink, inkOn, small;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);

    public QuietGrid(Context c, AttributeSet a) {
        super(c, a);
        setWillNotDraw(false);
    }

    void use(Quiet q, RoundIcons icons) {
        this.q = q;
        this.icons = icons;
        ink = q.paint(28, 500);
        inkOn = q.paint(28, 700);
        inkOn.setColor(q.nameOn);
        small = q.paint(28, 400);
        small.setColor(q.sub);
        small.setTextAlign(Paint.Align.RIGHT);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(4 * q.u);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setColor(q.sub);
    }

    /** The selected app; the first one when there is none. */
    View now() { return sel != null ? sel : getChildAt(0); }

    private int rows() { return (getChildCount() + COLS - 1) / COLS; }

    /** Back to the first row, without a slide. */
    void toTop() {
        top = 0;
        off = off0 = 0;
        rolled = 0;
    }

    @Override public void onViewAdded(View v) { requestLayout(); }

    @Override public void onViewRemoved(View v) { if (v == sel) sel = null; }

    /** The tile at i and its neighbor at j change places in the list; the moved one keeps the focus. */
    void swap(int i, int j) {
        View other = getChildAt(j);
        removeViewAt(j);
        addView(other, i);
    }

    void aim(int ms) {
        if (q == null) return;
        step();
        int n = getChildCount(), old = top;
        if (sel != null) {
            int r = indexOfChild(sel) / COLS;
            top = Math.max(r - ROWS + 1, Math.min(r, top));
        }
        top = Math.max(0, Math.min(rows() - ROWS, top));
        if (still) { off = off0 = top; rolled = 0; }
        else if (top != old) { off0 = off; rolled = -1; }
        boolean snap = true;
        for (int i = 0; i < n; i++) {
            Item v = (Item) getChildAt(i);
            v.x1 = (240 + 288 * (i % COLS)) * q.u;
            v.y1 = (270 + 215 * (i / COLS)) * q.u;
            v.light1 = q.lightApps(v == sel, moving != null);
            if (v.fresh || still) { v.x = v.x1; v.y = v.y1; v.light = v.light1; v.on = v == sel ? 1 : 0; } else snap = false;
            v.x0 = v.x;
            v.y0 = v.y;
            v.on0 = v.on;
            v.light0 = v.light;
        }
        began = snap ? 0 : -1;
        time = ms;
        place();
        invalidate();
    }

    private void place() {
        for (int i = 0; i < getChildCount(); i++) {
            float x = (96 + 288 * (i % COLS)) * q.u, y = (188 + 215 * (i / COLS - top)) * q.u;
            getChildAt(i).layout(Math.round(x), Math.round(y), Math.round(x + 288 * q.u), Math.round(y + 236 * q.u));
        }
    }

    private boolean step() {
        if (began == 0 && rolled == 0) return false;
        long now = AnimationUtils.currentAnimationTimeMillis();
        if (began < 0) began = now;
        if (rolled < 0) rolled = now;
        if (began > 0) {
            float ms = now - began, t = Quiet.ease(ms / time), out = Quiet.ease(ms / 110);
            for (int i = 0; i < getChildCount(); i++) {
                Item v = (Item) getChildAt(i);
                v.x = Quiet.mix(v.x0, v.x1, t);
                v.y = Quiet.mix(v.y0, v.y1, t);
                v.light = Quiet.mix(v.light0, v.light1, t);
                v.on = v == sel ? Quiet.mix(v.on0, 1, t) : Quiet.mix(v.on0, 0, out);
            }
            if (ms >= time) began = 0;
        }
        if (rolled > 0) {
            float t = (now - rolled) / 200f;
            off = Quiet.mix(off0, top, Quiet.ease(t));
            if (t >= 1) rolled = 0;
        }
        return began != 0 || rolled != 0;
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h)); }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) { aim(140); }

    @Override protected void dispatchDraw(Canvas c) { }

    @Override protected void onDraw(Canvas c) {
        if (q == null) return;
        boolean more = step();
        c.drawText(count, 1824 * q.u, Quiet.base(small, 84 * q.u), small);
        int save = c.save();
        c.clipRect(0, 176 * q.u, getWidth(), getHeight());
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i) != sel) item(c, (Item) getChildAt(i));
        if (sel != null) item(c, sel);
        q.alpha = 1;
        c.restoreToCount(save);
        if (top > 0) arrow(c, 270, -1);
        if (top + ROWS < rows()) arrow(c, 915, 1);
        if (more) postInvalidateOnAnimation();
    }

    private void arrow(Canvas c, float y, int dir) {
        float x = 1860 * q.u, w = 14 * q.u, h = 7 * q.u * dir;
        y *= q.u;
        c.drawLine(x - w, y - h, x, y + h, line);
        c.drawLine(x, y + h, x + w, y - h, line);
    }

    private void item(Canvas c, Item v) {
        float at = (v.y / q.u - 270) / 215 - off, clear = 1 - 2.5f * Math.max(-at, at - ROWS + 1); // only whole rows: one that leaves fades out on its way
        if (clear <= 0) return;
        v.fresh = false;
        q.alpha = Math.min(1, clear);
        float x = v.x, y = v.y - off * 215 * q.u, big = 1 + .12f * v.on, d = 116 * q.u * big, r = d / 2 + 9 * q.u * big;
        if (v.on > 0) q.chosen(c, x - r, y - r, x + r, y + r, big, moving != null, v.on * q.alpha);
        if (v.inside == null) q.app(c, icons.get(v.key), v.name, x, y, d, v.light, 1 - v.on);
        else {
            q.disc(c, x, y, d, Quiet.dim(0xFF4E525C, v.light));
            for (int i = 0; i < v.inside.length; i++) {
                float s = 19 * q.u * big;
                q.app(c, icons.get(v.inside[i]), "", x + (i % 2 == 0 ? -s : s), y + (i < 2 ? -s : s), 34 * q.u * big, v.light, 0);
            }
        }
        TextPaint p = v.on > .5f ? inkOn : ink;
        StaticLayout s = v.on > .5f ? v.bold : v.rest;
        if (s == null) {
            s = StaticLayout.Builder.obtain(v.name, 0, v.name.length(), p, Math.round(272 * q.u)).setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).setLineSpacing(31 * q.ts - (p.getFontMetrics().descent - p.getFontMetrics().ascent), 1).build();
            if (v.on > .5f) v.bold = s; else v.rest = s;
        }
        p.setAlpha(Math.round(255 * q.alpha * (moving != null && v != sel ? .7f : 1)));
        c.save();
        c.translate(x - 136 * q.u, y + (72 + 12 * v.on) * q.u);
        s.draw(c);
        c.restore();
    }

    /** Stops at every edge; the last row may be shorter. Up on the first row leaves All apps, see QuietSlide. */
    @Override public View focusSearch(View v, int dir) {
        int i = indexOfChild(v), last = getChildCount() - 1;
        if (i < 0) return v;
        if (dir == FOCUS_LEFT || dir == FOCUS_BACKWARD) return i % COLS > 0 ? getChildAt(i - 1) : v;
        if (dir == FOCUS_RIGHT || dir == FOCUS_FORWARD) return i % COLS < COLS - 1 && i < last ? getChildAt(i + 1) : v;
        if (dir == FOCUS_UP) return i >= COLS ? getChildAt(i - COLS) : v;
        return i + COLS <= last ? getChildAt(i + COLS) : i / COLS < last / COLS ? getChildAt(last) : v;
    }
}
