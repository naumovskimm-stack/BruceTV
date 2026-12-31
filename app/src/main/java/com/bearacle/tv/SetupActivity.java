package com.bearacle.tv;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayDeque;

/** First-time setup: welcome and the Home button. Runs by itself on a fresh install, and from Control Center > System > Setup. */
public class SetupActivity extends Activity {

    static final int WELCOME = 0, HOME = 1, DONE = 2;

    final ArrayDeque<Integer> history = new ArrayDeque<>();
    SharedPreferences prefs;
    LinearLayout box;
    int step;
    boolean asked; // Accessibility was opened from here

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getTheme().applyStyle(R.style.SkinDark, true); // Setup is always dark
        prefs = getSharedPreferences(MainActivity.PREFS, MODE_PRIVATE);
        prefs.edit().putBoolean("setup_started", true).putBoolean("namesMoved", true).apply();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0D0E10);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setDefaultFocusHighlightEnabled(false); // else the whole page turns lighter while no button has focus
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(px(40), px(24), px(40), px(24));
        box.setClipChildren(false); // a focused button grows a little
        scroll.setClipChildren(false);
        scroll.addView(box, new ScrollView.LayoutParams(-1, -1));
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        go(WELCOME, false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (step == HOME) go(step, false); // back from Accessibility settings
    }

    @Override
    public void onBackPressed() {
        if (step == HOME && blocked()) { asked = false; go(HOME, false); return; } // from the help back to how to switch it on
        if (history.isEmpty()) { finishSetup(); return; }
        go(history.pop(), false);
    }

    // ---------- pages ----------

    void go(int s, boolean remember) {
        if (remember) history.push(step);
        step = s;
        box.removeAllViews();
        switch (s) {
            case WELCOME: welcome(); break;
            case HOME: home(); break;
            default: done();
        }
    }

    void next(int s) { go(s, true); }

    void head(String title, String body) {
        box.addView(text(title, 26, true), lp(0, 6));
        if (body != null) box.addView(text(body, 15, false), lp(0, 14));
    }

    void welcome() {
        box.setGravity(Gravity.CENTER);
        head("Welcome to Bruce TV", "There is one thing to set: the Home button. It takes about a minute, and you can run this again any time from Control Center › System › Setup.");
        row(button("Start", () -> next(HOME)), button("Skip for now", () -> finishSetup()));
    }

    /** The remote's Home button only opens Bruce TV while its accessibility service is on; apps can't switch it on themselves, so ask and open the screen. */
    boolean homeKeyOn() {
        String on = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return on != null && on.contains(getPackageName() + "/");
    }

    /**
     * From Android 13 on, the system switches this service straight back off when the app was not installed from a store.
     * Apps can't see that, so coming back with the service still off is the sign.
     */
    boolean blocked() { return asked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !homeKeyOn(); }

    void openAccessibility() {
        asked = true;
        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }

    void home() {
        box.setGravity(Gravity.CENTER);
        if (homeKeyOn()) {
            head("The Home button opens Bruce TV \u2713", "Pressing Home on the remote brings you back here.");
            row(button("Next", () -> next(DONE)));
            return;
        }
        if (blocked()) {
            head("Did the switch go back to Off?", "Android blocks this switch for apps that were not installed from the Play Store. A PC can lift the block once. "
                    + "The steps are at github.com/" + Updater.REPO + ", under Troubleshooting.\n\n"
                    + "Until then Bruce TV works, but the Home button may open the TV's own home screen, and Sleep and Restart stay off.");
            row(button("Try again", this::openAccessibility), button("Skip", () -> next(DONE)));
            return;
        }
        head("Make the Home button open Bruce TV", "Google TV insists on its own home screen. To bring yours back, turn on \u201cBruce TV Home button\u201d in Accessibility. "
                + "Bruce TV uses it for the Home button, Sleep and Restart, and for the remote's buttons while Sony's art is on.\n\nOpen Accessibility, pick \u201cBruce TV Home button\u201d and switch it On.");
        row(button("Open Accessibility settings", this::openAccessibility), button("Skip", () -> next(DONE)));
    }

    void done() {
        box.setGravity(Gravity.CENTER);
        head("All set", "Press Down on Home to see all your apps. Everything else is in Control Center.");
        row(button("Finish", () -> finishSetup()));
    }

    void finishSetup() {
        prefs.edit().putBoolean("setup_done", true).apply();
        finish();
    }

    // ---------- little view helpers ----------

    TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(bold ? Dark.TEXT : Dark.SUB);
        t.setGravity(Gravity.CENTER);
        t.setMaxWidth(px(640));
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    TextView button(String label, Runnable r) {
        TextView t = text(label, 15, true);
        t.setFocusable(true);
        t.setTextColor(Dark.ink(Dark.INK, Dark.TEXT)); // the focused one has a thin line and is bigger
        t.setBackgroundResource(R.drawable.setup_btn);
        t.setPadding(px(22), px(11), px(22), px(11));
        t.setOnClickListener(v -> r.run());
        t.setOnFocusChangeListener((v, f) -> v.animate().scaleX(f ? 1.08f : 1f).scaleY(f ? 1.08f : 1f).setDuration(140).start());
        return t;
    }

    /** Buttons side by side; the first gets focus. */
    void row(View... buttons) {
        LinearLayout r = new LinearLayout(this);
        r.setClipChildren(false);
        r.setGravity(Gravity.CENTER);
        for (View b : buttons) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(px(6), px(8), px(6), px(8));
            r.addView(b, lp);
        }
        box.addView(r, lp(0, 14));
        if (box.findFocus() == null && !buttons[0].requestFocus())
            buttons[0].post(() -> { if (box.findFocus() == null) buttons[0].requestFocus(); }); // the first page has no size yet
    }

    LinearLayout.LayoutParams lp(int top, int bottom) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2);
        l.gravity = Gravity.CENTER_HORIZONTAL;
        l.setMargins(0, px(top), 0, px(bottom));
        return l;
    }

    int px(int dp) { return Math.round(dp * getResources().getDisplayMetrics().density); }
}
