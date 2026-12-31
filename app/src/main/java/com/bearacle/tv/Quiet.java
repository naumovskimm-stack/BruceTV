package com.bearacle.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;

/** The look (design.md, "Quiet"): its colors and what its views share. All sizes there are pixels of a 1920 wide screen; u turns them into pixels of this one. */
final class Quiet {
    static final int FILL = 0x8C080A0E; // behind an app that is being moved
    final boolean dark;
    final float u, ts; // ts = text: u with the TV's text size, within what the places allow
    final int text, sub, ring, move, fill, bar, clock, circle, topFill, topInk, nameOn; // bar: a switch that is on, a slider
    float alpha = 1; // of the apps drawn now
    private final RectF box = new RectF();
    private final Paint pic = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint letter;
    private static final ColorFilter[] GRAY = new ColorFilter[65];

    Quiet(Context c, boolean dark) {
        this.dark = dark;
        u = c.getResources().getDisplayMetrics().widthPixels / 1920f;
        ts = u * Math.max(.85f, Math.min(1.15f, c.getResources().getConfiguration().fontScale));
        text = dark ? 0xFFB3AB9D : Color.WHITE;
        sub = dark ? 0xFF9C9486 : 0xDBFFFFFF;
        ring = dark ? Dark.RIM : Color.WHITE;
        move = dark ? 0xFF6C9CC8 : 0xFF4FA3FF;
        fill = dark ? 0xE61E1F22 : 0xE620252E;
        bar = dark ? 0xFFA39C90 : Color.WHITE;
        clock = dark ? 0xFF948C7F : Color.WHITE;
        circle = dark ? 0x993C3A36 : 0x42FFFFFF;
        topFill = dark ? Dark.FILL : fill;
        topInk = nameOn = dark ? Dark.INK : Color.WHITE;
        letter = paint(40, 500);
        letter.setTextAlign(Paint.Align.CENTER);
    }

    /** Text of this many pixels and weight. */
    TextPaint paint(float px, int weight) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(font(weight));
        p.setTextSize(px * ts);
        p.setColor(text);
        return p;
    }

    static Typeface font(int weight) {
        return weight == 300 ? Typeface.create("sans-serif-light", Typeface.NORMAL) : weight == 500 ? Typeface.create("sans-serif-medium", Typeface.NORMAL)
                : Typeface.create(Typeface.DEFAULT, weight, false);
    }

    /** Baseline of a line of text with its middle at y. */
    static float base(Paint p, float y) { return y - (p.ascent() + p.descent()) / 2; }

    /** How bright an app picture is: 1 = as it is. */
    float light(boolean selected, boolean moving) { return selected ? dark ? moving ? .78f : .85f : 1 : (dark ? .55f : 1) * (moving ? .4f : 1); }

    /** The same in All apps, where a thin line needs calmer pictures around it. */
    float lightApps(boolean selected, boolean moving) { return dark || selected || moving ? light(selected, moving) : .75f; }

    /** The shape behind the selected app: a thin line, or the blue ring while it is being moved. */
    void chosen(Canvas c, float l, float t, float r, float b, float big, boolean moving, float a) {
        pill(c, l, t, r, b, (moving ? 5 : 2) * u * big, moving ? FILL : fill, moving ? move : ring, a);
    }

    static ColorFilter gray(float g) {
        int i = Math.round(Math.max(0, Math.min(1, g)) * 64);
        if (i == 64) return null;
        if (GRAY[i] == null) GRAY[i] = new PorterDuffColorFilter(Color.rgb(i * 255 / 64, i * 255 / 64, i * 255 / 64), PorterDuff.Mode.MULTIPLY);
        return GRAY[i];
    }

    static int fade(int color, float a) { return color & 0xFFFFFF | Math.round((color >>> 24) * Math.max(0, Math.min(1, a))) << 24; }

    static int dim(int color, float g) { return Color.argb(color >>> 24, Math.round(Color.red(color) * g), Math.round(Color.green(color) * g), Math.round(Color.blue(color) * g)); }

    /** Starts fast and lands softly. */
    static float ease(float t) { t = Math.max(0, Math.min(1, t)); return 1 - (1 - t) * (1 - t); }

    static float mix(float a, float b, float t) { return a + (b - a) * t; }

    /** A round app picture d pixels wide. Until it is ready: a gray disc with the first letter. edge = how clear the thin line inside its edge is. */
    void app(Canvas c, Bitmap b, String name, float x, float y, float d, float light, float edge) {
        if (b != null) {
            pic.setColorFilter(gray(light));
            pic.setAlpha(Math.round(255 * alpha));
            box.set(x - d / 2, y - d / 2, x + d / 2, y + d / 2);
            c.drawBitmap(b, null, box, pic);
        } else {
            disc(c, x, y, d, dim(0xFF4E525C, light));
            letter.setTextSize(d * .46f);
            letter.setColor(fade(dim(Color.WHITE, light), alpha));
            if (!name.isEmpty()) c.drawText(name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(), x, base(letter, y), letter);
        }
        if (edge > 0) {
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2 * u);
            line.setColor(fade(dim(0x24FFFFFF, light), edge * alpha));
            c.drawCircle(x, y, d / 2 - u, line);
        }
    }

    void disc(Canvas c, float x, float y, float d, int color) {
        line.setStyle(Paint.Style.FILL);
        line.setColor(fade(color, alpha));
        c.drawCircle(x, y, d / 2, line);
    }

    /** The shape around something selected: filled, with a ring of this width just inside its edge. */
    void pill(Canvas c, float l, float t, float r, float b, float width, int fill, int ring, float a) {
        float h = (b - t) / 2;
        line.setStyle(Paint.Style.FILL);
        line.setColor(fade(fill, a));
        c.drawRoundRect(l, t, r, b, h, h, line);
        if (width <= 0) return;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(width);
        line.setColor(fade(ring, a));
        float w = width / 2;
        c.drawRoundRect(l + w, t + w, r - w, b - w, h - w, h - w, line);
    }
}
