package com.bearacle.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;

/** The line of plain icons in the top right corner. Selected: a filled circle with a ring, and its name under it. The children only take the focus and the keys. */
public class QuietTop extends ViewGroup {
    static final class Button extends View {
        Bitmap icon, shade;
        float on, on0;

        public Button(Context c, AttributeSet a) {
            super(c, a);
            setFocusable(true);
            setWillNotDraw(true);
            setDefaultFocusHighlightEnabled(false);
        }

        @Override protected void onFocusChanged(boolean on, int dir, Rect from) {
            super.onFocusChanged(on, dir, from);
            QuietTop top = (QuietTop) getParent();
            if (top == null) return;
            if (top.hold && this == top.last) return; // it keeps its look
            if (on) top.last = this;
            for (int i = 0; i < top.getChildCount(); i++) ((Button) top.getChildAt(i)).on0 = ((Button) top.getChildAt(i)).on;
            top.began = -1;
            top.invalidate();
        }
    }

    private Quiet q;
    private QuietRow down; // where Down goes
    Button last;
    boolean hold; // All apps was opened from the last button, there are no apps: it stays as it is for the way back
    private long began;
    private TextPaint ink;
    private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG);

    public QuietTop(Context c, AttributeSet a) {
        super(c, a);
        setWillNotDraw(false);
    }

    void use(Quiet q, QuietRow down) {
        this.q = q;
        this.down = down;
        inkNow = q.text;
        ink = q.paint(28, 600);
        ink.setTextAlign(Paint.Align.CENTER);
        int s = Math.round(38 * q.u), room = Math.round(8 * q.u);
        for (int i = 0; i < getChildCount(); i++) {
            Button v = (Button) getChildAt(i);
            Drawable d = v.getBackground();
            v.setBackground(null);
            v.icon = Bitmap.createBitmap(s + 2 * room, s + 2 * room, Bitmap.Config.ARGB_8888);
            d.setBounds(room, room, room + s, room + s);
            d.setTint(0xFFFFFFFF);
            d.draw(new Canvas(v.icon));
            Paint blur = new Paint();
            blur.setMaskFilter(new BlurMaskFilter(3.5f * q.u, BlurMaskFilter.Blur.NORMAL)); // a CSS blur of 5
            int[] off = new int[2];
            Bitmap a = v.icon.extractAlpha(blur, off);
            v.shade = Bitmap.createBitmap(v.icon.getWidth(), v.icon.getHeight(), Bitmap.Config.ARGB_8888);
            Paint black = new Paint();
            black.setColor(0x99000000);
            new Canvas(v.shade).drawBitmap(a, off[0], off[1] + q.u, black);
        }
    }

    private int inkNow;       // of the buttons that are not selected
    private float glow;       // 1 = dark ink with a light glow, 0 = a dark shadow
    private static final android.graphics.PorterDuffColorFilter LIGHT = new android.graphics.PorterDuffColorFilter(0xD4FFFAEB, android.graphics.PorterDuff.Mode.SRC_IN);

    /** A painting with a pale sky has dark buttons. */
    void ink(int color, float glow) {
        if (color == inkNow && glow == this.glow) return;
        inkNow = color;
        this.glow = glow;
        invalidate();
    }

    void show(int id, boolean on) {
        View v = findViewById(id);
        if ((v.getVisibility() == VISIBLE) == on) return;
        if (!on && v == last) last = null;
        if (!on && v.isFocused()) findViewById(R.id.actWall).requestFocus();
        v.setVisibility(on ? VISIBLE : GONE);
    }

    /** What Up selects: Wallpaper, after that the button that was used last. */
    View back() { return last != null && last.getVisibility() == VISIBLE ? last : findViewById(R.id.actWall); }

    private float nameL, nameR; // where the name of the selected button is; the same = no name

    /** Where the buttons are on the screen (0), and the name under the selected one (1); false when there is nothing. */
    boolean box(int i, float[] b, int o) {
        float l = i == 0 ? getWidth() : nameL, r = i == 0 ? 0 : nameR;
        if (i == 0) for (int k = 0; k < getChildCount(); k++) {
            View v = getChildAt(k);
            if (v.getVisibility() != VISIBLE) continue;
            l = Math.min(l, v.getLeft());
            r = Math.max(r, v.getRight());
        }
        if (r <= l || q == null) return false;
        b[o] = l;
        b[o + 1] = (i == 0 ? 56 : 140) * q.u;
        b[o + 2] = r;
        b[o + 3] = (i == 0 ? 128 : 184) * q.u;
        return true;
    }

    /** The left edge of the first button, with some air. */
    float left() {
        int n = 0;
        for (int i = 0; i < getChildCount(); i++) if (getChildAt(i).getVisibility() == VISIBLE) n++;
        return (1800 - 88 * (n - 1) - 32 - 24) * q.u;
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h)); }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        float u = getWidth() / 1920f, x = 1800 * u;
        for (int i = getChildCount() - 1; i >= 0; i--) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            v.layout(Math.round(x - 36 * u), Math.round(56 * u), Math.round(x + 36 * u), Math.round(128 * u));
            x -= 88 * u;
        }
    }

    @Override protected void dispatchDraw(Canvas c) { }

    @Override protected void onDraw(Canvas c) {
        if (q == null) return;
        long now = AnimationUtils.currentAnimationTimeMillis();
        if (began < 0) began = now;
        float ms = now - began, y = 92 * q.u;
        nameL = nameR = 0;
        for (int i = 0; i < getChildCount(); i++) {
            Button v = (Button) getChildAt(i);
            if (v.getVisibility() != VISIBLE) continue;
            boolean f = v.isFocused() || hold && v == last;
            v.on = began == 0 ? f ? 1 : 0 : Quiet.mix(v.on0, f ? 1 : 0, Quiet.ease(ms / (f ? 120 : 80)));
            float x = (v.getLeft() + v.getRight()) / 2f, a = v.on, s = v.icon.getWidth() / 2f;
            if (a > 0) q.pill(c, x - 36 * q.u, y - 36 * q.u, x + 36 * q.u, y + 36 * q.u, 2 * q.u, q.topFill, q.ring, a);
            pic.setColorFilter(null);
            pic.setAlpha(Math.round(255 * .85f * (1 - a) * (1 - glow)));
            if (a < 1 && glow < 1) c.drawBitmap(v.shade, x - s, y - s, pic);
            if (a < 1 && glow > 0) {
                pic.setColorFilter(LIGHT);
                pic.setAlpha(Math.round(255 * (1 - a) * glow));
                c.drawBitmap(v.shade, x - s, y - s, pic);
            }
            int from = inkNow, to = q.topInk;
            pic.setColorFilter(new android.graphics.PorterDuffColorFilter(a > .5f ? to : from, android.graphics.PorterDuff.Mode.SRC_IN));
            pic.setAlpha(Math.round(255 * Quiet.mix(.85f, 1, a)));
            c.drawBitmap(v.icon, x - s, y - s, pic);
            if (a <= 0 || v.getContentDescription() == null) continue;
            String name = v.getContentDescription().toString();
            float half = ink.measureText(name) / 2 + 18 * q.u, m = Math.min(x, 1872 * q.u - half);
            nameL = nameR == 0 ? m - half : Math.min(nameL, m - half);
            nameR = Math.max(nameR, m + half);
            q.pill(c, m - half, 140 * q.u, m + half, 184 * q.u, 0, 0x9E080A0E, 0, a);
            ink.setAlpha(Math.round(255 * a));
            c.drawText(name, m, Quiet.base(ink, 162 * q.u), ink);
        }
        if (began != 0 && ms < 120) postInvalidateOnAnimation();
        else began = 0;
    }

    @Override public View focusSearch(View v, int dir) {
        if (dir == FOCUS_DOWN) return down.back() != null ? down.back() : v; // without apps Down opens All apps, see QuietSlide
        int d = dir == FOCUS_LEFT || dir == FOCUS_BACKWARD ? -1 : dir == FOCUS_RIGHT || dir == FOCUS_FORWARD ? 1 : 0;
        if (d != 0) for (int i = indexOfChild(v) + d; i >= 0 && i < getChildCount(); i += d) if (getChildAt(i).getVisibility() == VISIBLE) return getChildAt(i);
        return v;
    }
}
