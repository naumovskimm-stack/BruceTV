package com.bearacle.tv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** The old photo with the next one over it. How far the change is comes from outside, so the shade, the clock and the date can go with it. */
final class QuietFade extends Drawable {
    private final Bitmap from, to;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private float part;

    QuietFade(Bitmap from, Bitmap to) {
        this.from = from;
        this.to = to;
    }

    void part(float p) {
        part = p;
        invalidateSelf();
    }

    @Override public void draw(Canvas c) {
        paint.setAlpha(255);
        if (part < 1) c.drawBitmap(from, null, getBounds(), paint);
        paint.setAlpha(Math.round(255 * part));
        c.drawBitmap(to, null, getBounds(), paint);
    }

    // both are cut to the shape of the screen
    @Override public int getIntrinsicWidth() { return to.getWidth(); }
    @Override public int getIntrinsicHeight() { return to.getHeight(); }
    @Override public void setAlpha(int a) { }
    @Override public void setColorFilter(ColorFilter f) { }
    @Override public int getOpacity() { return PixelFormat.OPAQUE; }
}
