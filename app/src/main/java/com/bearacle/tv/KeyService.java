package com.bearacle.tv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashSet;
import java.util.Set;

/** Sends the remote's Home button to Bruce TV (Google TV otherwise forces its own home), lets Control Center sleep the TV,
 *  and lets left and right browse Sony's art. */
public class KeyService extends AccessibilityService {

    static KeyService instance;
    private static boolean onScreen; // Bruce TV, in this run of the app

    /** Notes for the first moments after an update. In a file of their own: the launcher takes empty settings for a fresh install. */
    private static SharedPreferences notes(Context c) { return c.getSharedPreferences("update", MODE_PRIVATE); }

    /** Bruce TV came on screen or left it. An update kills the app while it is on screen, so then "front" stays set. */
    static void front(Context c, boolean on) {
        onScreen = on;
        if (on && instance != null) instance.homeShown();
        SharedPreferences.Editor e = notes(c).edit().putBoolean("front", on);
        if (on) e.remove("installAt"); // back from the TV's "Update this app?" screen
        e.apply();
    }

    /** Our own updater hands over the file: the TV's confirm screen comes in front of Bruce TV. */
    static void installing(Context c) { notes(c).edit().putLong("installAt", System.currentTimeMillis()).commit(); }

    @Override
    protected void onServiceConnected() {
        instance = this;
        filter(false); // after a crash the TV may still have the art's settings
        IntentFilter f = new IntentFilter(Intent.ACTION_DREAMING_STARTED);
        f.addAction(Intent.ACTION_DREAMING_STOPPED);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        if (!listening) registerReceiver(screen, f);
        listening = true;
        reopenAfterUpdate();
    }

    /** An update stops Bruce TV, and Google's home appears before this service runs again, too early for onAccessibilityEvent.
     *  So once after an update: open Bruce TV if it was on screen. If another app was, leave that alone. */
    private void reopenAfterUpdate() {
        long updated;
        try { updated = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime; } catch (PackageManager.NameNotFoundException e) { return; }
        SharedPreferences n = notes(this);
        long before = n.getLong("updated", 0), sinceInstall = System.currentTimeMillis() - n.getLong("installAt", 0);
        if (updated == before) { // a plain restart, also after a crash or a power cut: those leave the note behind too
            if (!onScreen) n.edit().putBoolean("front", false).apply();
            return;
        }
        boolean open = before != 0 && (n.getBoolean("front", false) || (sinceInstall >= 0 && sinceInstall < 10 * 60_000));
        n.edit().putLong("updated", updated).remove("installAt").commit(); // on disk before anything opens, so it can never repeat
        android.util.Log.i("BruceHome", "updated, " + (open ? "opening Bruce TV" : before == 0 ? "first run" : "another app was in front"));
        if (open) openHome();
    }

    private void openHome() { startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }

    @Override
    public boolean onUnbind(Intent i) {
        instance = null;
        art = OFF;
        ui.removeCallbacksAndMessages(null);
        if (listening) unregisterReceiver(screen);
        listening = false;
        return super.onUnbind(i);
    }

    /** The system power menu (Power off / Restart on Google TV). */
    static boolean powerMenu() { return instance != null && instance.performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); }

    static boolean sleep() { return instance != null && instance.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); }

    /** Google TV opens its own home on every Home press, so swap it out the moment it appears. */
    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getClassName() == null) return;
        String cls = e.getClassName().toString();
        // Google TV's launcher, or the classic Android TV one that operator boxes (ARRIS...) still ship
        boolean googleHome = (cls.startsWith("com.google.android.apps.tv.launcherx.home.") && cls.endsWith("HomeActivity"))
                || cls.equals("com.google.android.tvlauncher.MainActivity");
        if (googleHome) { stopArt(); openHome(); return; }
        if (art == OPENING || art == SHOWING) inFront(String.valueOf(e.getPackageName()), cls, e.isFullScreen());
    }

    @Override public void onInterrupt() { }

    // ---------- Sony's art and the remote ----------
    // Sony's screensaver ends on every button, but Sony's normal art screen shows the same pictures and changes them with left and right.
    // So "the art" is that screen, and only while it is on this service sees the remote's buttons. It never logs or keeps them.

    private static final String SONY = "com.sony.dtv.livingfit";
    private static final ComponentName SONY_ART = new ComponentName(SONY, SONY + ".MainActivity");
    private static final String[] HOMES = {"com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher"}; // as in key_service.xml

    private static final int OFF = 0,
            DREAM = 1,    // the TV's own screensaver runs
            WAKING = 2,   // left or right ended it: the art screen comes next
            OPENING = 3,  // the art screen is loading
            SHOWING = 4;
    private int art = OFF;
    private boolean covered;  // another app came in front while the art was loading: its buttons are its own
    private boolean listening;
    private long idleMs;      // the TV's own time without a button before the screensaver
    private long dreamAt;     // the art was left alone that long: start the screensaver as soon as Bruce TV is back
    private final Set<Integer> held = new HashSet<>(); // buttons whose press we took: the release is ours too
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable giveUp = this::stopArt, open = this::showArt, unfilter = () -> filter(false), idle = this::idleArt;

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = String.valueOf(i.getAction());
            if (a.equals(Intent.ACTION_DREAMING_STARTED)) {
                stopArt();
                if (hasArt()) { art = DREAM; filter(true); }
            } else if (a.equals(Intent.ACTION_DREAMING_STOPPED)) {
                if (art == WAKING) {
                    ui.removeCallbacks(giveUp);
                    art = OPENING;
                    covered = false;
                    ui.postDelayed(open, 500); // opened under a screensaver that is still closing, the art stays black
                } else if (art == DREAM) stopArt();
            } else if (art == OPENING || art == SHOWING) leaveArt(); // screen off: Sony's screen would keep the TV on after it wakes
            else stopArt();
        }
    };

    /** Opens the art instead of the screensaver. False: this TV has no Sony art, or another screensaver is chosen. */
    static boolean openArt() { return instance != null && instance.hasArt() && instance.showArt(); }

    /** Home was pressed, or something else brought Bruce TV to its home screen. */
    static void homePressed() { if (instance != null) instance.stopArt(); }

    private boolean hasArt() {
        try {
            String chosen = Settings.Secure.getString(getContentResolver(), "screensaver_components");
            AccessibilityServiceInfo me = getServiceInfo();
            return chosen != null && chosen.startsWith(SONY + "/")
                    && me != null && (me.getCapabilities() & AccessibilityServiceInfo.CAPABILITY_CAN_REQUEST_FILTER_KEY_EVENTS) != 0
                    && getPackageManager().getActivityInfo(SONY_ART, 0).exported;
        } catch (Exception e) { return false; }
    }

    private boolean showArt() {
        stopTimers();
        art = OPENING;
        covered = false;
        filter(true);
        try {
            startActivity(new Intent(SONY + ".action.LAUNCH").setComponent(SONY_ART)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        } catch (Exception e) { stopArt(); return false; }
        ui.postDelayed(giveUp, 8000); // it never came
        return true;
    }

    /** From now on every button is the TV's again. A button that is still down stays ours until it is released. */
    private void stopArt() {
        if (art == OFF) return;
        art = OFF;
        stopTimers();
        if (held.isEmpty()) filter(false);
        else ui.postDelayed(unfilter, 2000);
    }

    private void leaveArt() { stopArt(); openHome(); }

    private void stopTimers() { for (Runnable r : new Runnable[]{giveUp, open, unfilter, idle}) ui.removeCallbacks(r); }

    /** Nobody touched the remote: Sony's art screen would keep the TV on all night, the TV's own screensaver lets it sleep. */
    private void idleArt() {
        dreamAt = SystemClock.uptimeMillis();
        leaveArt();
    }

    private void homeShown() {
        if (art == SHOWING) stopArt();
        boolean dream = dreamAt != 0 && SystemClock.uptimeMillis() - dreamAt < 10_000;
        dreamAt = 0;
        if (dream) ui.postDelayed(() -> { // once Sony's screen is gone
            try {
                if (onScreen) startActivity(MainActivity.dreamIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception e) { /* the TV starts it by itself later */ }
        }, 1000);
    }

    /** Buttons and the windows of all apps: only while the art is on. */
    private void filter(boolean on) {
        AccessibilityServiceInfo i = getServiceInfo();
        if (i == null) return;
        int flags = on ? i.flags | AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS : i.flags & ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        if (!on) held.clear();
        if (flags == i.flags && on == (i.packageNames == null)) return;
        i.flags = flags;
        i.packageNames = on ? null : HOMES; // null = all apps
        setServiceInfo(i);
        android.util.Log.i("BruceArt", on ? "sees the buttons" : "no longer sees the buttons"); // never which button
    }

    /** A window came in front while the art loads or shows. */
    private void inFront(String pkg, String cls, boolean fullScreen) {
        if (pkg.equals(getPackageName())) return; // see homeShown()
        if (pkg.equals(SONY)) {
            if (art != OPENING || cls.startsWith("android.")) return; // android.* = the end of its screensaver
            ui.removeCallbacks(giveUp);
            art = SHOWING;
            idleMs = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 600_000);
            waitIdle();
        } else if (isApp(pkg, cls, fullScreen)) {
            if (art == SHOWING) stopArt();
            else covered = true;
        }
    }

    /** An app's screen, not the volume bar or another small window on top. */
    private boolean isApp(String pkg, String cls, boolean fullScreen) {
        PackageManager pm = getPackageManager();
        try { pm.getActivityInfo(new ComponentName(pkg, cls), 0); return true; } catch (PackageManager.NameNotFoundException e) { /* not a screen, or hidden from us */ }
        try { pm.getApplicationInfo(pkg, 0); return false; } catch (PackageManager.NameNotFoundException e) { return fullScreen; }
    }

    private void waitIdle() {
        ui.removeCallbacks(idle);
        if (idleMs > 0) ui.postDelayed(idle, idleMs);
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_UP) {
            boolean ours = held.remove(code);
            if (art == OFF && held.isEmpty()) { ui.removeCallbacks(unfilter); ui.post(unfilter); }
            return ours;
        }
        if (art == SHOWING) waitIdle();
        if (e.getRepeatCount() > 0) return held.contains(code);
        if (!take(code)) return false;
        held.add(code);
        return true;
    }

    /** What a press does while the art is on. True: it is ours, and no app gets it. */
    private boolean take(int code) {
        boolean side = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean upDown = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
        boolean end = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
                || code == KeyEvent.KEYCODE_BACK;
        switch (art) {
            case DREAM: // left and right pass through: they end the screensaver
                if (side) { art = WAKING; ui.postDelayed(giveUp, 6000); }
                return upDown;
            case WAKING:
                if (end) { art = DREAM; ui.removeCallbacks(giveUp); } // changed their mind: ends as always
                return side || upDown;
            case OPENING:
                if (covered) return false;
                if (end) ui.post(this::leaveArt);
                return end || side || upDown;
            case SHOWING:
                if (end) ui.post(this::leaveArt);
                return end || upDown;
        }
        return false;
    }
}
