package com.bearacle.tv;

import android.animation.ObjectAnimator;
import android.content.Intent;
import android.provider.Settings;
import android.view.View;

import java.util.List;
import java.util.function.IntConsumer;

/** The pages of the settings window: Control Center, its sections, Display, Inputs and Update. What they do is in MainActivity. */
final class QuietSettings {
    static final String LIST = "list"; // Control Center itself; its sections have the keys of CC_SECTIONS
    private static final String WEATHER = "weather";
    private static String[] keep; // the page and the row that were open when the screen was rebuilt (light and dark)
    private final MainActivity m;
    private final QuietPanel p;
    String page; // null = the window is closed
    private String from, fromRow; // what opened Display, Inputs and the like; null = Home
    private String[] away; // the page and the row that opened Wallpaper or All apps, which take the place of the window; null = not from here
    private Updater.Release found; // a new version that waits until nothing is open

    QuietSettings(MainActivity m) {
        this.m = m;
        p = (QuietPanel) m.controlOverlay;
        p.use(m.q);
    }

    // ---------- opening and closing ----------

    /** Makes key the open page, and tells whether the window itself still has to come up (then without motion inside it). */
    private boolean turn(String key) {
        boolean fresh = page == null;
        page = key;
        away = null;
        if (fresh) m.showOverlay(p);
        else {
            int now = ((android.graphics.drawable.ColorDrawable) m.dim.getBackground()).getColor(), to = m.menuShade();
            if (now != to) ObjectAnimator.ofArgb(m.dim, "backgroundColor", now, to).setDuration(150).start();
        }
        return fresh;
    }

    /** A page that goes back to the row that opened it, or to Home. */
    private boolean sub(String key) {
        from = page;
        fromRow = page == null ? null : p.selected();
        return turn(key);
    }

    void open(String key, String row) {
        if (key.equals(LIST)) list(row); else if (key.equals(WEATHER)) weather(row); else section(key, row);
    }

    /** Opens Wallpaper or All apps from a row here. */
    private void leave(Runnable screen) {
        String[] at = {page, p.selected()};
        screen.run(); // closes the window
        away = at;
    }

    /** Wallpaper or All apps is open, and Back goes to the row here that opened it. */
    boolean returns() { return away != null; }

    void back() {
        if (away != null) { open(away[0], away[1]); return; }
        if (busy()) return; // a download runs to its end, as before
        if (page.equals(LIST)) { m.closeOverlays(); return; }
        for (String[] s : MainActivity.CC_SECTIONS) if (s[0].equals(page)) { list(s[1]); return; }
        done();
    }

    private void done() {
        if (from == null) m.closeOverlays(); else open(from, fromRow);
    }

    /** The window is going away: Back, Home, or another screen instead of it. */
    void closed() {
        page = null;
        away = null;
    }

    boolean busy() { return "download".equals(page); }

    /** Before the screen is rebuilt with this window open. */
    void keep() { keep = page == null ? null : new String[]{page, p.selected()}; }

    static boolean kept() { return keep != null; }

    /** The rebuilt screen starts with the window as it was. */
    void again(View opener) {
        String[] k = keep;
        keep = null;
        open(k[0], k[1]);
        m.opener = opener;
        for (View v : new View[]{p, m.home, m.dim}) v.animate().cancel();
        p.setAlpha(1);
        p.setTranslationX(0);
        m.home.setVisibility(View.INVISIBLE);
        m.dim.setAlpha(1);
        m.home.post(() -> p.select(k[1])); // the window may have given the first focus to something else
    }

    void state(String name, String state) { if (page != null) p.state(name, state); }

    /** A row that does nothing now. */
    void faint(String name, boolean on) { if (page != null) p.faint(name, on); }

    /** Back from one of the TV's own menus: what may have changed there. */
    void refresh() {
        if ("net".equals(page)) {
            p.state("Wi-Fi", m.netName());
            p.state("Bluetooth", m.btName());
        } else if ("panel".equals(page) && Settings.System.canWrite(m) != sees) display(null);
    }

    private boolean sees; // Display shows the backlight

    // ---------- pages ----------

    private void list(String row) {
        boolean now = turn(LIST);
        p.begin("Control Center");
        for (int i = 0; i < MainActivity.CC_SECTIONS.length; i++) {
            String[] s = MainActivity.CC_SECTIONS[i];
            p.section(MainActivity.CC_ICONS[i], s[1], s[2], () -> section(s[0], null));
        }
        p.end(28, row, 0, now);
    }

    private void section(String key, String row) {
        boolean now = turn(key);
        String title = key;
        for (String[] s : MainActivity.CC_SECTIONS) if (s[0].equals(key)) title = s[1];
        p.begin(title);
        p.item(R.drawable.ic_back, "Back", null, this::back);
        switch (key) {
            case "quick":
                p.item(R.drawable.ic_power, "Sleep", "Turn the TV off", m::sleep);
                p.item(R.drawable.ic_input, "Inputs", "HDMI sources", m::showInputs);
                p.item(R.drawable.ic_grid, "All apps", "Every app", () -> leave(m::showApps));
                p.item(R.drawable.ic_play, "Screensaver", "Start now", m::screensaver);
                p.item(R.drawable.ic_fire, "Fire pit", "Cozy standby", m::fireplace);
                break;
            case "net":
                p.item(R.drawable.ic_wifi, "Wi-Fi", m.netName(), () -> m.start(new Intent(Settings.ACTION_WIFI_SETTINGS)));
                p.item(R.drawable.ic_bt, "Bluetooth", m.btName(), () -> m.start(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
                p.item(R.drawable.ic_sound, "Sound", "Audio settings", () -> m.start(new Intent(Settings.ACTION_SOUND_SETTINGS)));
                break;
            case "display":
                p.item(R.drawable.ic_brightness, "Display", "Backlight, color, contrast", () -> { sub("panel"); display(null); });
                p.item(R.drawable.ic_moon, "Light and dark", m.darkLabel(), m::nextDark);
                p.item(R.drawable.ic_image, "Wallpaper", "Change", () -> leave(m::showWallpapers));
                p.item(R.drawable.ic_cloud, "Weather", m.weatherLabel(), () -> weather(null));
                p.item(R.drawable.ic_weather, "Weather scenes", m.scenesLabel(), m::nextScenes);
                p.item(R.drawable.ic_wxclock, "Weather clock", m.clockLabel(), m::nextClock);
                for (String s : new String[]{"Weather", "Weather clock"}) faint(s, m.scenes().equals("off")); // they can still be chosen, but nothing shows them now
                break;
            case "home":
                p.toggle(R.drawable.ic_name, "Show app name when focused", null, m.showNames(), on -> { m.prefs.edit().putBoolean("showNames", on).apply(); m.renderFavs(-1); });
                p.toggle(R.drawable.ic_tips, "Show tips under the apps", "Like \"Hold OK on an app for options\"", m.showHints(), on -> { m.prefs.edit().putBoolean("showHints", on).apply(); m.applyHints(); });
                p.toggle(R.drawable.ic_input, "Show the Inputs button", null, m.showInputsButton(), on -> { m.prefs.edit().putBoolean("showInputsBtn", on).apply(); m.applyButtons(); });
                break;
            case "system":
                p.item(R.drawable.ic_settings, "Settings", "All settings", m::openSettings);
                p.item(R.drawable.ic_play, "Setup", "Run the setup again", () -> m.start(new Intent(m, SetupActivity.class)));
                p.item(R.drawable.ic_update, "Updates", m.updateLabel(), m::updates);
                p.item(R.drawable.ic_restart, "Restart the TV", "Asks first", m::restartTv);
                p.item(R.drawable.ic_memory, "Free up memory", "Close background apps", m::optimize);
                break;
        }
        p.end(32, row, 1, now);
    }

    private void display(String row) {
        p.begin("Display");
        sees = Settings.System.canWrite(m);
        if (sees) p.slider("Backlight", 6, 100, Math.round(m.brightness() * 100 / 255f), v -> v + "%", m::setBacklight); // never fully dark
        else p.item(0, "Allow backlight control", null, m::askBacklight);
        p.slider("Color", 80, 150, m.colorPct(), v -> v + "%", v -> m.setPicture("pColorP", v));
        p.slider("Contrast", 90, 130, m.contrastPct(), v -> v + "%", v -> m.setPicture("pContrastP", v));
        p.button("Done", this::done);
        p.end(32, row, 0, false);
    }

    /** The weather on Home: the real one, or always the one chosen here. */
    private void weather(String row) {
        boolean now = turn(WEATHER);
        from = "display";
        fromRow = "Weather";
        String in = m.byHand();
        p.begin("Weather");
        p.item(R.drawable.ic_back, "Back", null, this::back);
        p.choice("Automatic", "Follows the weather outside", in == null, () -> { m.setByHand(null); done(); });
        for (String s : MainActivity.BY_HAND) p.choice(s, null, s.equals(in), () -> { m.setByHand(s); done(); });
        p.end(32, row != null ? row : in == null ? "Automatic" : in, 1, now);
    }

    void inputs(List<String> names, IntConsumer pick) {
        boolean now = sub("inputs");
        p.begin("Inputs");
        for (int i = 0; i < names.size(); i++) {
            int n = i;
            p.item(R.drawable.ic_input, names.get(i), null, () -> { done(); pick.accept(n); });
        }
        p.end(32, null, 0, now);
    }

    // ---------- updates ----------

    /** The check found a new version: its window comes now when the user is at Updates, else on plain Home. */
    void found(Updater.Release r) {
        found = r;
        if ("system".equals(page)) update(r); else waiting();
    }

    void waiting() { if (found != null && m.plainHome() && m.hasWindowFocus() && m.moving == null && !m.isFinishing()) update(found); }

    void update(Updater.Release r) {
        found = null;
        m.prefs.edit().putString("updSeen", r.version).apply();
        boolean now = sub("update");
        p.begin("What's new in v" + r.version);
        p.notes("You have v" + m.version(), MainActivity.notes(r));
        p.button("Update now", () -> m.installUpdate(r));
        p.button("Later", this::done);
        p.end(28, "Update now", 0, now);
    }

    QuietPanel.Slider download(String version) {
        turn("download");
        p.begin("Downloading v" + version);
        QuietPanel.Slider s = p.slider("", 0, 100, 0, v -> v + "%", null);
        s.bar = true;
        p.end(32, null, 0, false);
        return s;
    }

    void downloaded() { if (busy()) { page = "update"; done(); } }
}
