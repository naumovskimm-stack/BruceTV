package com.bearacle.tv;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.function.IntConsumer;

/** The window of the hold OK menu and of the small questions after it. */
final class QuietMenu {
    private QuietMenu() { }

    /** app = its round picture stands before the title, or null. text = lines under the title, or null. body = something to fill in, or null. first = the row that is selected. */
    static Dialog show(Context c, Quiet q, RoundIcons icons, MainActivity.App app, String title, String text, View body, List<String> rows, int first, IntConsumer pick) {
        Dialog d = new Dialog(c, R.style.QuietMenu);
        FrameLayout box = new FrameLayout(c);
        GradientDrawable back = new GradientDrawable();
        back.setColor(q.dark ? 0xFF1A1C20 : 0xFF20252E);
        back.setStroke(px(q, 2), q.dark ? Dark.LINE : 0x24FFFFFF);
        back.setCornerRadius(40 * q.u);
        box.setBackground(back);
        int left = 40;
        if (app != null) {
            View icon = new View(c) {
                @Override protected void onDraw(Canvas x) { q.app(x, icons.get(app.pkg), app.label, getWidth() / 2f, getHeight() / 2f, getWidth(), q.light(true, false), 1); }
            };
            box.addView(icon, at(q, 40, 28, 72, 72));
            left = 136;
        }
        TextView head = line(c, q, title, 40, 600);
        box.addView(head, at(q, left, 28, 720 - left, 72));
        int y = 128;
        if (text != null) {
            TextView t = line(c, q, text, 28, 400);
            t.setSingleLine(false);
            t.setTextColor(q.sub);
            t.measure(View.MeasureSpec.makeMeasureSpec(px(q, 680), View.MeasureSpec.EXACTLY), 0);
            box.addView(t, at(q, 40, 108, 680, Math.round(t.getMeasuredHeight() / q.u)));
            y = 108 + Math.round(t.getMeasuredHeight() / q.u) + 24;
        }
        if (body != null) {
            box.addView(body, at(q, 40, 112, 680, 88));
            y = 220;
        }
        FrameLayout list = new FrameLayout(c);
        for (int i = 0; i < rows.size(); i++) {
            int n = i;
            TextView r = line(c, q, rows.get(i), 34, 400);
            r.setPadding(px(q, 36), 0, px(q, 24), 0);
            r.setBackground(row(q));
            r.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{q.nameOn, q.text}));
            r.setFocusable(true);
            r.setDefaultFocusHighlightEnabled(false);
            r.setOnClickListener(v -> { d.dismiss(); pick.accept(n); });
            list.addView(r, at(q, 24, 88 * i, 712, 80));
            if (i == first && body == null) r.requestFocus();
        }
        int high = 88 * rows.size() - 8, room = Math.min(high, 960 - y - 28);
        ScrollView scroll = new ScrollView(c);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);
        scroll.addView(list, new ViewGroup.LayoutParams(-1, px(q, high)));
        box.addView(scroll, at(q, 0, y, 760, room));
        d.setContentView(box, new ViewGroup.LayoutParams(px(q, 760), px(q, y + room + 28)));
        Window w = d.getWindow();
        w.setLayout(px(q, 760), px(q, y + room + 28));
        w.setGravity(Gravity.CENTER);
        w.setDimAmount(.5f);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        d.show();
        View on = body != null ? body : list.getChildAt(first);
        on.requestFocus();
        return d;
    }

    /** A long text: Up and Down move it, Back closes it. */
    static void read(Context c, Quiet q, String title, String text) {
        Dialog d = new Dialog(c, R.style.QuietMenu);
        FrameLayout box = new FrameLayout(c);
        GradientDrawable back = new GradientDrawable();
        back.setColor(q.dark ? 0xFF1A1C20 : 0xFF20252E);
        back.setStroke(px(q, 2), q.dark ? Dark.LINE : 0x24FFFFFF);
        back.setCornerRadius(40 * q.u);
        box.setBackground(back);
        box.addView(line(c, q, title, 40, 600), at(q, 40, 28, 1320, 72));
        TextView t = line(c, q, text, 28, 400);
        t.setSingleLine(false);
        t.setEllipsize(null);
        t.setTextColor(q.sub);
        ScrollView scroll = new ScrollView(c);
        scroll.setFocusable(true);
        scroll.setDefaultFocusHighlightEnabled(false);
        scroll.addView(t);
        box.addView(scroll, at(q, 40, 116, 1320, 780));
        d.setContentView(box, new ViewGroup.LayoutParams(px(q, 1400), px(q, 920)));
        Window w = d.getWindow();
        w.setLayout(px(q, 1400), px(q, 920));
        w.setGravity(Gravity.CENTER);
        w.setDimAmount(.5f);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        d.show();
        scroll.requestFocus();
    }

    private static int px(Quiet q, float v) { return Math.round(v * q.u); }

    private static FrameLayout.LayoutParams at(Quiet q, int x, int y, int w, int h) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(px(q, w), px(q, h), Gravity.TOP | Gravity.LEFT);
        p.leftMargin = px(q, x);
        p.topMargin = px(q, y);
        return p;
    }

    private static TextView line(Context c, Quiet q, String s, float size, int weight) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * q.ts);
        t.setTypeface(Quiet.font(weight));
        t.setTextColor(q.text);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    /** Behind a selected row. */
    static Drawable row(Quiet q) {
        GradientDrawable on = new GradientDrawable();
        on.setColor(q.dark ? Dark.FILL : 0x24FFFFFF);
        on.setStroke(px(q, 2), q.ring);
        on.setCornerRadius(40 * q.u);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, on);
        return s;
    }
}
