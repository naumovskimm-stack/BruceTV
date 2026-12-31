package com.bearacle.tv;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/** The shade of Home at the top and the bottom. A painting has its own, much less, so its colors stay (design.md "Art wallpapers"). */
final class HomeShade extends Drawable {
    private final Quiet q;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Art.Painting from, to; // null = any other wallpaper
    private float part = 1;

    HomeShade(Quiet q) { this.q = q; }

    /** On the way from one picture to the next. */
    void show(Art.Painting from, Art.Painting to, float part) {
        if (this.from == from && this.to == to && (this.part == part || from == to)) return;
        this.from = from;
        this.to = to;
        this.part = part;
        invalidateSelf();
    }

    @Override public void draw(Canvas c) {
        if (from != to) one(c, from, 1 - part);
        one(c, to, from == to ? 1 : part);
    }

    private void one(Canvas c, Art.Painting m, float a) {
        if (a <= 0) return;
        int w = getBounds().width(), h = getBounds().height();
        float top = m == null ? 0 : 780 * q.u;
        paint.setAlpha(Math.round(255 * a));
        paint.setShader(m == null ? new LinearGradient(0, 0, 0, h, new int[]{0x5704080E, 0x0004080E, 0x0004080E, 0xB804080E}, new float[]{0, .38f, .62f, 1}, Shader.TileMode.CLAMP)
                : new LinearGradient(0, top, 0, h, 0x0004080E, 0x5704080E, Shader.TileMode.CLAMP));
        c.drawRect(0, top, w, h, paint);
        if (m != null && !q.dark) oval(c, paint, 1200 * q.u, -110 * q.u, 2080 * q.u, 290 * q.u, m.buttonShade * a);
    }

    /** A soft dark spot: full in the middle, gone at the edge of this box. */
    static void oval(Canvas c, Paint p, float l, float t, float r, float b, float a) {
        if (a <= 0) return;
        Shader s = new RadialGradient(0, 0, 1, new int[]{Quiet.fade(0xFF04080E, a), Quiet.fade(0xFF04080E, .8f * a), 0x0004080E}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP);
        Matrix m = new Matrix();
        m.setScale((r - l) / 2, (b - t) / 2);
        m.postTranslate((l + r) / 2, (t + b) / 2);
        s.setLocalMatrix(m);
        p.setShader(s);
        p.setAlpha(255);
        c.drawRect(l, t, r, b, p);
    }

    @Override public void setAlpha(int a) { }
    @Override public void setColorFilter(ColorFilter f) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
