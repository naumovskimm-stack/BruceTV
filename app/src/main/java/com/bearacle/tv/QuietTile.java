package com.bearacle.tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.TextView;

/** A picture of the Wallpaper screen, 320 x 180 with its name under it, and a ring around the selected one. */
final class QuietTile extends FrameLayout {
    static final int W = 340, H = 260, STEP = 352;
    private final Quiet q;
    final ImageView pic; // stays the first child: loadThumb() fills it
    private final TextView name;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    QuietTile(Context c, Quiet q, String text) {
        super(c);
        this.q = q;
        setWillNotDraw(false);
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setContentDescription(text);
        pic = new ImageView(c);
        pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
        pic.setBackgroundColor(q.dark ? 0xFF1A1C20 : 0xFF20252E);
        pic.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 28 * q.u); }
        });
        pic.setClipToOutline(true);
        LayoutParams l = new LayoutParams(Math.round(320 * q.u), Math.round(180 * q.u));
        l.leftMargin = l.topMargin = Math.round(10 * q.u);
        addView(pic, l);
        name = new TextView(c);
        name.setText(text);
        name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 28 * q.ts);
        name.setIncludeFontPadding(false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        shadow(name, q);
        LayoutParams n = new LayoutParams(-1, Math.round(44 * q.u));
        n.topMargin = Math.round(208 * q.u);
        addView(name, n);
        look(false);
    }

    static void shadow(TextView t, Quiet q) { t.setShadowLayer(8 * q.u, 0, 2 * q.u, 0x8C000000); }

    private void look(boolean on) {
        pic.setColorFilter(q.dark ? Quiet.gray(on ? .78f : .55f) : null);
        name.setTypeface(Quiet.font(on ? 700 : 400));
        name.setTextColor(on ? q.nameOn : q.sub);
    }

    @Override protected void onFocusChanged(boolean on, int dir, Rect r) {
        super.onFocusChanged(on, dir, r);
        look(on);
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        if (!isFocused()) return;
        float u = q.u;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * u);
        p.setColor(q.ring);
        c.drawRoundRect(u, u, 339 * u, 199 * u, 37 * u, 37 * u, p);
    }

    /** The row they are in: keeps a part of the next one in sight. */
    public static final class Strip extends HorizontalScrollView {
        private boolean soft;

        public Strip(Context c, AttributeSet a) { super(c, a); }

        /** Left and Right are left to the system, which also plays the sound. */
        @Override public boolean executeKeyEvent(android.view.KeyEvent e) { return false; }

        /** Scrolls softly to the selected one, at once when the remote is held. */
        @Override public void scrollBy(int x, int y) {
            if (soft || !isLaidOut()) { super.scrollBy(x, y); return; }
            soft = true;
            smoothScrollBy(x, y);
            soft = false;
        }

        @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect r) {
            int more = getWidth() * 100 / 1920;
            r.left -= more;
            r.right += more;
            return super.computeScrollDeltaToGetChildRectOnScreen(r);
        }
    }
}
