package com.bearacle.tv;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** The window of the settings menus (design.md, "Quiet", part 11): a title over a column of rows, which scrolls when there are too many. All sizes are pixels of a 1920 wide screen.
 *  A page is made with begin(), the rows and end(). The page before it fades out while the window takes its new height. */
public final class QuietPanel extends FrameLayout {
    static final int X = 980, W = 860, MOST = 1080 - 2 * 48, LIST = 104; // LIST: where the scrolling part starts
    private Quiet q;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private FrameLayout page, old, list;
    private final List<View> items = new ArrayList<>(); // what can be selected, from top to bottom
    private int y;
    private float top, high; // of the window as it is drawn now
    private ValueAnimator turn;

    public QuietPanel(Context c, AttributeSet a) {
        super(c, a);
        setWillNotDraw(false);
    }

    void use(Quiet q) { this.q = q; }

    // ---------- making a page ----------

    void begin(String title) {
        if (turn != null) turn.end();
        old = page;
        if (old != null) old.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        items.clear();
        page = new FrameLayout(getContext());
        page.addView(text(title, 44, 300, q.text), at(56, 32, W - 112, 64));
        list = new FrameLayout(getContext());
        y = 116;
    }

    TextView text(String s, float size, int weight, int color) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * q.ts);
        t.setTypeface(Quiet.font(weight));
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private Row add(Row r, int h) {
        list.addView(r, at(24, y - LIST, W - 48, h));
        items.add(r);
        y += h + 8;
        return r;
    }

    /** One of the sections of Control Center. */
    void section(int icon, String name, String sub, Runnable ok) {
        Row r = new Row(getContext(), q, name);
        r.icon = getContext().getDrawable(icon).mutate();
        r.iconSize = 44;
        r.sub = sub;
        r.ok(ok);
        add(r, 112);
    }

    /** A setting with its state on the right; icon 0 = none. */
    void item(int icon, String name, String state, Runnable ok) {
        Row r = new Row(getContext(), q, name);
        if (icon != 0) r.icon = getContext().getDrawable(icon).mutate();
        r.state = state;
        r.ok(ok);
        add(r, 80);
    }

    /** One of a list to choose from; the one in use has a check mark. */
    void choice(String name, String state, boolean now, Runnable ok) {
        Row r = new Row(getContext(), q, name);
        r.icon = now ? getContext().getDrawable(R.drawable.ic_check).mutate() : new android.graphics.drawable.ColorDrawable(0); // the names stay in line
        r.state = state;
        r.ok(ok);
        if (now) r.setContentDescription(r.getContentDescription() + ", in use");
        add(r, 80);
    }

    void button(String name, Runnable ok) {
        Row r = new Row(getContext(), q, name);
        r.center = true;
        r.ok(ok);
        add(r, 80);
    }

    void toggle(int icon, String name, String sub, boolean on, Consumer<Boolean> change) {
        Toggle r = new Toggle(getContext(), q, name, on);
        r.icon = getContext().getDrawable(icon).mutate();
        r.sub = sub;
        r.ok(() -> { r.flip(); change.accept(r.on); });
        add(r, sub == null ? 80 : 96);
    }

    /** show(value) gives the text and may update a preview; change(value) runs only when the remote moves it. */
    Slider slider(String name, int min, int max, int now, java.util.function.IntFunction<String> show, IntConsumer change) {
        Slider r = new Slider(getContext(), q, name, min, max, now, show, change);
        add(r, 112);
        return r;
    }

    /** The release notes: a line under the title, then the points. They scroll on their own when they are long, so the buttons stay in sight. */
    void notes(String sub, String all) {
        page.addView(text(sub, 28, 400, q.sub), at(56, 92, W - 112, 40));
        Notes n = new Notes(getContext(), q);
        FrameLayout box = new FrameLayout(getContext());
        int h = 0;
        for (String l : all.split("\n")) {
            if (l.trim().isEmpty()) continue;
            boolean point = l.startsWith("•");
            TextView t = text(point ? l.substring(1).trim() : l.trim(), 32, 400, q.text);
            t.setSingleLine(false);
            t.setEllipsize(null);
            t.setLineHeight(px(44));
            int x = point ? 72 : 36, w = W - 24 - x - 36;
            t.measure(MeasureSpec.makeMeasureSpec(px(w), MeasureSpec.EXACTLY), 0);
            int th = Math.max(48, Math.round(t.getMeasuredHeight() / q.u));
            box.addView(t, at(x, h, w, th));
            if (point) box.addView(text("•", 32, 400, q.sub), at(36, h, 30, 48));
            h += th + 8;
        }
        int room = Math.min(h, MOST - 156 - 32 - 176 - 12);
        n.addView(box, new ViewGroup.LayoutParams(-1, px(h)));
        n.setFocusable(h > room);
        list.addView(n, at(20, 156 - LIST, W - 40, room));
        if (h > room) items.add(n);
        y = 156 + room + 24;
    }

    /** row = the name of the row to select, or null: number first. now = without motion. */
    void end(int below, String row, int first, boolean now) {
        int all = y - 8 + below, h = Math.min(all, MOST);
        ScrollView s = new Rows(getContext());
        s.setVerticalScrollBarEnabled(false);
        s.setFocusable(false);
        s.setOverScrollMode(OVER_SCROLL_NEVER);
        if (all > h) { // shows that there is more, and keeps the next row in sight
            s.setVerticalFadingEdgeEnabled(true);
            s.setFadingEdgeLength(px(48));
        }
        list.setPadding(0, 0, 0, px(below)); // a scrolling part does not look at the height it is given
        s.addView(list, new ViewGroup.LayoutParams(-1, -2));
        page.addView(s, at(0, LIST, W, h - LIST - (all > h ? 4 : 0)));
        LayoutParams p = at(X, 0, W, h);
        float to = (1080 - h) / 2f;
        p.topMargin = px(to);
        page.setTag(p.topMargin);
        addView(page, p);
        View on = find(row);
        if (on == null) on = items.get(Math.min(first, items.size() - 1));
        if (!on.requestFocus()) { View v = on; post(v::requestFocus); }
        FrameLayout was = old, is = page;
        old = null;
        if (was == null || now) {
            if (was != null) removeView(was);
            top = to;
            high = h;
            invalidate();
            return;
        }
        float top0 = top, high0 = high;
        is.setAlpha(0);
        turn = ValueAnimator.ofFloat(0, 1).setDuration(150);
        turn.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            top = Quiet.mix(top0, to, t);
            high = Quiet.mix(high0, h, t);
            is.setAlpha(t);
            was.setAlpha(1 - t);
            is.setTranslationY(top * q.u - (int) is.getTag()); // the title stays at the window's edge
            was.setTranslationY(top * q.u - (int) was.getTag());
            invalidate();
        });
        turn.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                turn = null;
                is.setTranslationY(0);
                removeView(was);
            }
        });
        turn.start();
    }

    /** Lets go of the page once the window is closed. */
    void clear() {
        if (turn != null) turn.end();
        removeAllViews();
        items.clear();
        page = old = list = null;
    }

    // ---------- the rows of the page ----------

    private Row find(String name) {
        if (name != null) for (View v : items) if (v instanceof Row && ((Row) v).name.equals(name)) return (Row) v;
        return null;
    }

    String selected() {
        for (View v : items) if (v.isFocused() && v instanceof Row) return ((Row) v).name;
        return null;
    }

    void select(String name) {
        Row r = find(name);
        if (r != null) r.requestFocus();
    }

    void state(String name, String state) {
        Row r = find(name);
        if (r == null) return;
        r.state = state;
        r.say();
        r.invalidate();
    }

    void faint(String name, boolean on) {
        Row r = find(name);
        if (r != null) r.setAlpha(on ? .5f : 1);
    }

    /** Up and Down go from row to row and stop at the ends. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode(), step = k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 0;
        if (step == 0) return super.dispatchKeyEvent(e) || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        int i = -1;
        for (int n = 0; n < items.size(); n++) if (items.get(n).isFocused()) i = n;
        if (i >= 0 && items.get(i) instanceof Notes && items.get(i).canScrollVertically(step)) {
            ((Notes) items.get(i)).smoothScrollBy(0, step * px(168));
            return true;
        }
        if (i + step < 0 || i + step >= items.size()) return true;
        View to = items.get(i + step);
        to.requestFocus();
        to.playSoundEffect(step > 0 ? SoundEffectConstants.NAVIGATION_DOWN : SoundEffectConstants.NAVIGATION_UP);
        return true;
    }

    // ---------- drawing ----------

    @Override protected void onDraw(Canvas c) {
        if (page == null) return;
        float l = X * q.u, t = top * q.u, r = (X + W) * q.u, b = (top + high) * q.u;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(q.dark ? 0xFF1A1C20 : 0xFF20252E);
        c.drawRoundRect(l, t, r, b, 40 * q.u, 40 * q.u, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * q.u);
        paint.setColor(q.dark ? Dark.LINE : 0x24FFFFFF);
        c.drawRoundRect(l + q.u, t + q.u, r - q.u, b - q.u, 39 * q.u, 39 * q.u, paint);
    }

    @Override protected void dispatchDraw(Canvas c) {
        int s = c.save();
        if (turn != null) c.clipRect(X * q.u, top * q.u, (X + W) * q.u, (top + high) * q.u);
        super.dispatchDraw(c);
        c.restoreToCount(s);
    }

    private int px(float v) { return Math.round(v * q.u); }

    private LayoutParams at(float x, float y, float w, float h) {
        LayoutParams p = new LayoutParams(px(w), px(h), Gravity.TOP | Gravity.LEFT);
        p.leftMargin = px(x);
        p.topMargin = px(y);
        return p;
    }

    /** The shape of a selected row. */
    private static void ring(Canvas c, Quiet q, Paint p, float w, float h, float corner) {
        float r = Math.min(h / 2, corner * q.u), in = q.u;
        p.setStyle(Paint.Style.FILL);
        p.setColor(q.dark ? Dark.FILL : 0x24FFFFFF);
        c.drawRoundRect(0, 0, w, h, r, r, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * q.u);
        p.setColor(q.ring);
        c.drawRoundRect(in, in, w - in, h - in, r - in, r - in, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** Icon, name, a second line or a state on the right. */
    static class Row extends View {
        final Quiet q;
        final String name;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        final TextPaint big, small;
        Drawable icon;
        int iconSize = 40;
        String sub, state;
        boolean center;

        Row(Context c, Quiet q, String name) {
            super(c);
            this.q = q;
            this.name = name;
            big = q.paint(34, 400);
            small = q.paint(28, 400);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
        }

        void ok(Runnable r) {
            setOnClickListener(v -> r.run());
            say();
        }

        /** For screen readers. */
        void say() { setContentDescription(state != null ? name + ", " + state : sub != null ? name + ", " + sub : name); }

        @Override protected void onFocusChanged(boolean on, int dir, android.graphics.Rect r) {
            super.onFocusChanged(on, dir, r);
            invalidate();
        }

        float corner() { return 44; }

        int ink() { return isFocused() ? q.nameOn : q.text; }

        int ink2() { return isFocused() ? q.nameOn : q.sub; }

        int stateInk() {
            if (isFocused() || state == null) return ink2();
            if (state.equals("On") || state.equals("Connected") || state.equals("Ethernet")) return q.dark ? Dark.GOOD : 0xFFA8E0A0;
            return state.equals("Not connected") ? q.dark ? Dark.BAD : 0xFFFFB4A8 : q.sub;
        }

        /** A line of text with its middle at y, between l and r; right = against r. Slightly narrower letters before it is cut off. */
        void line(Canvas c, String s, TextPaint t, int color, float l, float r, float y, boolean right) {
            t.setTextScaleX(1);
            float w = t.measureText(s), room = r - l;
            if (w > room) t.setTextScaleX(Math.max(.9f, room / w));
            CharSequence cut = w * .9f > room ? TextUtils.ellipsize(s, t, room, TextUtils.TruncateAt.END) : s;
            t.setColor(color);
            c.drawText(cut, 0, cut.length(), right ? r - t.measureText(cut, 0, cut.length()) : l, Quiet.base(t, y), t);
        }

        void icon(Canvas c, Drawable d, float x, float size) {
            float u = q.u, y = (getHeight() - size * u) / 2;
            d.setTint(ink());
            d.setBounds(Math.round(x * u), Math.round(y), Math.round((x + size) * u), Math.round(y + size * u));
            d.draw(c);
        }

        /** Draws what is on the left and tells where the text starts. */
        float left(Canvas c) {
            if (icon == null) return 36;
            icon(c, icon, 36, iconSize);
            return 36 + iconSize + 26;
        }

        /** Draws what is on the right and tells where the text ends. */
        float right(Canvas c) {
            float w = getWidth() / q.u;
            if (state == null) return w - 36;
            float n = 36 + (icon == null ? 0 : iconSize + 26) + big.measureText(name) / q.u + 26, s = Math.min(small.measureText(state) / q.u, w - 36 - n);
            line(c, state, small, stateInk(), (w - 36 - s) * q.u, (w - 36) * q.u, getHeight() / 2f, true);
            return w - 36 - s - 26;
        }

        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), u = q.u;
            if (isFocused()) ring(c, q, p, getWidth(), h, corner());
            big.setTextScaleX(1);
            small.setTextScaleX(1);
            if (center) {
                float half = big.measureText(name) / 2;
                line(c, name, big, ink(), getWidth() / 2f - half, getWidth() / 2f + half + 1, h / 2, false);
                return;
            }
            float l = left(c) * u, r = right(c) * u;
            line(c, name, big, ink(), l, r, sub == null ? h / 2 : h / 2 - 18 * u, false);
            if (sub != null) line(c, sub, small, ink2(), l, r, h / 2 + 21 * u, false);
        }

        float part; // of a slider or switch, as drawn now
        ValueAnimator move;

        void moveTo(float to) {
            if (move != null) move.cancel();
            move = ValueAnimator.ofFloat(part, to).setDuration(120);
            move.addUpdateListener(a -> { part = (float) a.getAnimatedValue(); invalidate(); });
            move.start();
        }
    }

    static final class Toggle extends Row {
        boolean on;

        Toggle(Context c, Quiet q, String name, boolean on) {
            super(c, q, name);
            this.on = on;
            part = on ? 1 : 0;
        }

        @Override void say() { setContentDescription(name + ", " + (on ? "on" : "off")); }

        void flip() {
            on = !on;
            say();
            moveTo(on ? 1 : 0);
        }

        @Override float right(Canvas c) {
            float u = q.u, l = getWidth() - 112 * u, t = (getHeight() - 42 * u) / 2, r = l + 76 * u, b = t + 42 * u, half = 21 * u;
            int off = q.dark ? 0xFF9C9486 : 0xB3FFFFFF;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3 * u);
            p.setColor(Quiet.fade(off, 1 - part));
            if (part < 1) c.drawRoundRect(l + 1.5f * u, t + 1.5f * u, r - 1.5f * u, b - 1.5f * u, half - 1.5f * u, half - 1.5f * u, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Quiet.fade(q.bar, part));
            if (part > 0) c.drawRoundRect(l, t, r, b, half, half, p);
            p.setColor(part > .5f ? q.dark ? 0xFF1A1C20 : 0xFF20252E : off);
            c.drawCircle(l + Quiet.mix(22, 55, part) * u, getHeight() / 2f, 15 * u, p);
            return getWidth() / u - 112 - 20;
        }
    }

    static final class Slider extends Row {
        final int min, max, step;
        final java.util.function.IntFunction<String> show;
        final IntConsumer change;
        int now;
        boolean bar; // a progress bar: nothing to select

        Slider(Context c, Quiet q, String name, int min, int max, int now, java.util.function.IntFunction<String> show, IntConsumer change) {
            super(c, q, name);
            this.min = min;
            this.max = max;
            this.show = show;
            this.change = change;
            step = Math.max(1, (max - min) / 20);
            this.now = Math.max(min, Math.min(max, now));
            part = (this.now - min) / (float) (max - min);
            state = show.apply(this.now);
            say();
        }

        void set(int v) {
            now = Math.max(min, Math.min(max, v));
            state = show.apply(now);
            say();
            moveTo((now - min) / (float) (max - min));
        }

        @Override public boolean onKeyDown(int k, KeyEvent e) {
            int d = bar ? 0 : k == KeyEvent.KEYCODE_DPAD_RIGHT ? step : k == KeyEvent.KEYCODE_DPAD_LEFT ? -step : 0;
            if (d == 0) return super.onKeyDown(k, e);
            int was = now;
            set(now + d);
            if (now != was) change.accept(now);
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float u = q.u, w = getWidth(), l = 36 * u, r = w - 36 * u, y = 82 * u, x = Quiet.mix(l, r, part);
            boolean on = isFocused() && !bar;
            if (on) ring(c, q, p, w, getHeight(), corner());
            line(c, name, big, on ? q.nameOn : q.text, l, r - 160 * u, 36 * u, false);
            line(c, state, small, on ? q.nameOn : q.sub, r - 160 * u, r, 36 * u, true);
            p.setStyle(Paint.Style.FILL);
            p.setColor(q.dark ? 0x2ED8CDBB : 0x38FFFFFF);
            c.drawRoundRect(l, y - 4 * u, r, y + 4 * u, 4 * u, 4 * u, p);
            p.setColor(on || bar ? q.bar : q.dark ? 0xFF6F695F : 0xFFB4B8C0);
            if (part > 0) c.drawRoundRect(l, y - 4 * u, x, y + 4 * u, 4 * u, 4 * u, p);
            if (!bar) c.drawCircle(x, y, 14 * u, p);
        }
    }

    /** Scrolls softly to a row that gets the selection, at once when the remote is held. */
    static final class Rows extends ScrollView {
        private boolean soft;

        Rows(Context c) { super(c); }

        @Override public void scrollBy(int x, int y) {
            if (soft || !isLaidOut()) { super.scrollBy(x, y); return; }
            soft = true;
            smoothScrollBy(x, y);
            soft = false;
        }
    }

    /** Long release notes; selected with Up from the buttons, to scroll them. */
    static final class Notes extends ScrollView {
        final Quiet q;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Notes(Context c, Quiet q) {
            super(c);
            this.q = q;
            setVerticalScrollBarEnabled(false);
            setOverScrollMode(OVER_SCROLL_NEVER);
            setVerticalFadingEdgeEnabled(true);
            setFadingEdgeLength(Math.round(48 * q.u));
            setDefaultFocusHighlightEnabled(false);
            setContentDescription("Release notes");
        }

        @Override protected void onFocusChanged(boolean on, int dir, android.graphics.Rect r) {
            super.onFocusChanged(on, dir, r);
            invalidate();
        }

        @Override public void draw(Canvas c) {
            super.draw(c);
            if (!isFocused()) return;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * q.u);
            p.setColor(q.ring);
            float in = q.u;
            c.translate(getScrollX(), getScrollY());
            c.drawRoundRect(in, in, getWidth() - in, getHeight() - in, 29 * q.u, 29 * q.u, p);
            c.translate(-getScrollX(), -getScrollY());
        }
    }
}
