package com.bearacle.tv;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.animation.DecelerateInterpolator;
import android.app.Activity;
import android.app.ActivityManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    static final String PREFS = "bearacle";
    static final String PLAY_STORE = "com.android.vending";
    static final String[] DEFAULT_FAVS = {
            PLAY_STORE, "org.smarttube.stable", "com.nuvio.tv", "com.limelight", "com.netflix.ninja",
            "com.disney.disneyplus", "com.amazon.amazonvideo.livingroom", "com.stremio.one",
            "com.wbd.stream", "com.apple.atve.androidtv.appletv"};
    static final String DEFAULT_FOLDERS = "{}"; // no folders until the user makes some
    static final int[][] GRADIENTS = {
            {0xFF000428, 0xFF004E92}, {0xFF0F2027, 0xFF2C5364}, {0xFF141E30, 0xFF243B55},
            {0xFF42275A, 0xFF734B6D}, {0xFF3A1C71, 0xFFD76D77, 0xFFFFAF7B}, {0xFF232526, 0xFF414345}};

    static class App { String pkg, label, dir; Drawable art; boolean banner; ResolveInfo from; android.content.pm.ActivityInfo info; }
    static final String TIZENTUBE = "io.gh.reisxd.tizentube.cobalt", YOUTUBE = "com.google.android.youtube.tv";

    final ExecutorService bg = Executors.newFixedThreadPool(2);
    final Handler ui = new Handler(Looper.getMainLooper());
    final Map<String, App> apps = new HashMap<>();
    Quiet q;         // the looks of the home screen
    RoundIcons icons;
    QuietRow qRow;
    QuietTop qTop;
    QuietGrid qGrid;
    QuietClock qClock;
    QuietSettings settings;
    QuietSlide slide;
    QuietBrowse browse;
    View shown;      // the menu that is open over Home, or null
    View opener;     // what was selected on Home when a menu opened, for the way back
    String favsBefore; // the Home row as it was before the move, for Back
    List<App> sorted = new ArrayList<>();
    boolean appsDirty = true;
    long weatherAt, weatherTry;
    String openFolder;
    boolean darkOn;  // dark mode as it was when this screen inflated; the look is a theme, so a change recreates the screen
    long homeAt;     // when the home screen last came back (uptime ms): Back is ignored for a second after it
    boolean backFresh; // the last Back press was a short one, made after that second
    String moving;   // package being repositioned on the Home row (left/right moves it, OK drops it), or a grid key while moving in Apps
    int moveFrom = -1; // where the move in Apps began; -1 = the move is on the Home row
    final List<String> gridKeys = new ArrayList<>(); // what the tiles in Apps are, in order: a package, or "/" and a folder's name
    CharSequence appsTip;
    long wallTry;
    volatile int wallPick; // counts wallpaper choices, so a slow download cannot undo a newer choice
    static final String HOME_HINT = "Hold OK on an app for options";
    static final int OVERLAY_DIM = 0x66000000; // behind Apps, Wallpaper and Control Center, so their text reads
    String weatherText = "";

    SharedPreferences prefs;
    ImageView wall;
    View home, dim, appsOverlay, wallOverlay, controlOverlay;
    View homeShade;  // the shade of Home, a view of its own so the slide can fade it in place
    HomeShade homeLook;
    View sky;        // the weather and the clock together, for the same reason
    View[] overlays;
    LinearLayout wallRow;
    ViewGroup favRow, grid;
    TextView appsTitle, appsHint, homeHint;
    int wxCode = -1;
    boolean wxDay = true;
    WeatherScene scene;   // the moving weather over the picture
    long wxAt;            // when wxCode and the wind were fetched
    float wxWind = Float.NaN, wxGust = Float.NaN; // km/h; NaN = not known
    boolean front, unfocused; // this screen is resumed; something else has the remote

    final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            appsDirty = true;
            if (!isFinishing()) refreshApps();
        }
    };
    final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { followSun(false); fetchPhotos(); checkDaily(); refreshWeather(false); weatherScene(); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!prefs.contains("setup_done") && !prefs.contains("setup_started")) {
            if (prefs.getAll().isEmpty()) startActivity(new Intent(this, SetupActivity.class)); // a fresh install: set it up
            else prefs.edit().putBoolean("setup_done", true).apply(); // already in use
        }
        if (!prefs.getBoolean("sunMoved", false) && !prefs.getAll().isEmpty()) { // once, after the update to 3.6: "Nature daily" (it was the default) becomes "Time of day"
            SharedPreferences.Editor e = prefs.edit().putBoolean("sunMoved", true);
            if (prefs.getString("wall", "nature").equals("nature")) e.putString("wall", "sun");
            e.apply();
        }
        if (!prefs.getBoolean("namesMoved", false) && !prefs.getAll().isEmpty()) // once, after the update to 4.1: the name on the selected app, no tips under the apps; a choice after that stays
            prefs.edit().putBoolean("namesMoved", true).putBoolean("showNames", true).putBoolean("showHints", false).apply();
        darkOn = dark();
        if (darkOn) getTheme().applyStyle(R.style.SkinDark, true);
        setContentView(R.layout.layout_quiet);
        applyPicture();
        wall = findViewById(R.id.wall);
        dim = findViewById(R.id.dim);
        home = findViewById(R.id.home);
        homeShade = findViewById(R.id.homeShade);
        sky = findViewById(R.id.sky);
        appsOverlay = findViewById(R.id.appsOverlay);
        wallOverlay = findViewById(R.id.wallOverlay);
        controlOverlay = findViewById(R.id.controlOverlay);
        overlays = new View[]{appsOverlay, wallOverlay, controlOverlay};
        favRow = findViewById(R.id.favRow);
        wallRow = findViewById(R.id.wallRow);
        grid = findViewById(R.id.grid);
        appsTitle = findViewById(R.id.appsTitle);
        appsHint = findViewById(R.id.appsHint);
        quietSetup();
        appsTip = appsHint.getText();
        homeHint = findViewById(R.id.homeHint);
        quietOver();
        applyButtons();
        applyHints();
        // last known weather, so a fresh start isn't empty until the network answers
        int hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        weatherText = prefs.getString("wxText", "");
        wxCode = prefs.getInt("wxCode", -1);
        wxDay = prefs.getBoolean("wxDay", hr >= 7 && hr < 19);
        wxAt = prefs.getLong("wxAt", 0);
        wxWind = prefs.getFloat("wxWind", Float.NaN);
        wxGust = prefs.getFloat("wxGust", Float.NaN);
        scene = findViewById(R.id.weatherScene);
        qClock.weather(shortWeather(weatherText), wxCode, wxDay);

        click(R.id.actInputs, v -> showInputs());
        click(R.id.actWall, v -> showWallpapers());
        click(R.id.wallCredit, v -> showCredit());
        click(R.id.actSettings, v -> showControl());
        click(R.id.actSleep, v -> sleep());
        click(R.id.statusPill, v -> showControl());

        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pf.addDataScheme("package");
        registerReceiver(pkgReceiver, pf);

        qClock.made(clockKind(), false);
        refreshApps(); // the place of the clock depends on the apps
        applyStoredWallpaper();
        String keep = keepFocus;
        keepFocus = null;
        if (QuietSettings.kept()) settings.again(kept(keep));
        else home.post(() -> { if (keep == null) qTop.last = null; restoreFocus(keep); followSun(true); }); // after layout, or the window gives first focus to a top button
    }

    @Override
    protected void onResume() {
        super.onResume();
        front = true;
        browse.resumed();
        KeyService.front(this, true);
        updateNet();
        settings.refresh();
        registerReceiver(tick, new IntentFilter(Intent.ACTION_TIME_TICK));
        refreshWeather(true);
        weatherScene();
        fetchPhotos();
        checkDaily();
        autoCheckUpdate();
    }

    @Override
    protected void onStop() {
        super.onStop();
        slide.end(); // not in onPause: the Home button pauses this screen for a moment too, and then the slide just turns
    }

    @Override
    protected void onPause() {
        super.onPause();
        front = false;
        browse.paused();
        if (!isChangingConfigurations()) weatherScene(); // a rebuilt screen goes on with the same scene
        KeyService.front(this, false);
        endMove();
        unregisterReceiver(tick);
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(pkgReceiver);
        bg.shutdownNow();
        if (fading != null) fading.cancel();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home pressed while already home: reset to the home screen.
        KeyService.homePressed();
        if (settings.busy()) return; // an update is being downloaded: its window stays
        endMove();
        if (!browse.home() && !slide.back()) { closeOverlays(); focusFirstFav(); } // from All apps: the same way back as Up and Back
        testDay(intent);
        testWeather(intent);
        testTime(intent);
        if (intent.hasExtra("time") || intent.hasExtra("weather")) ui.postDelayed(qClock::tick, 300);
    }

    @Override
    public void onBackPressed() {
        if (moving != null) { if (moveFrom >= 0) dropInApps(false); else cancelMove(); }
        else if (slide.busy()) slide.back(); // on the way down it turns round, on the way up it is already going
        else if (appsOverlay.getVisibility() == View.VISIBLE && openFolder != null) {
            String was = "/" + openFolder;
            renderGrid(null);
            View tile = grid.getChildAt(gridKeys.indexOf(was));
            if (tile != null) tile.requestFocus(); else focusFirst(grid);
        } else if (settings.page != null) settings.back();
        else if (slide.back()) return;
        else if (settings.returns()) settings.back();
        else if (home.getVisibility() != View.VISIBLE) closeOverlays();
        else if (backFresh && plainHome()) screensaver();
        // A launcher never finishes on Back.
    }

    /** Nothing open over Home, not even a menu that is still fading in. */
    boolean plainHome() {
        if (browse.on()) return false;
        for (View v : overlays) if (v.getVisibility() == View.VISIBLE) return false;
        return home.getVisibility() == View.VISIBLE;
    }

    /** Back from an app, a dialog or the screensaver. */
    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        unfocused = !hasFocus;
        weatherScene();
        if (!hasFocus) { browse.back(); return; }
        homeAt = android.os.SystemClock.uptimeMillis();
        followSun(true);
        settings.waiting();
    }

    // ---------- apps ----------

    void refreshApps() {
        if (slide.busy()) { slide.late = true; return; } // the pictures stand still during the slide
        if (moveFrom >= 0) endMove(); // the list is about to be rebuilt
        if (appsDirty) { loadApps(); appsDirty = false; }
        if (moving != null && !apps.containsKey(moving)) endMove(); // it was just removed
        List<App> first = new ArrayList<>();
        for (String p : favs()) if (apps.containsKey(p)) first.add(apps.get(p));
        icons.now(first);
        java.util.LinkedHashSet<App> all = new java.util.LinkedHashSet<>(first);
        all.addAll(sorted);
        icons.make(all);
        renderFavs(-1);
        if (appsOverlay.getVisibility() == View.VISIBLE) rebuildGrid();
    }

    void loadApps() {
        PackageManager pm = getPackageManager();
        apps.clear();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                String p = ri.activityInfo.packageName;
                if (p.equals(getPackageName())) continue; // not itself
                if (apps.containsKey(p)) continue;
                App a = new App();
                a.pkg = p;
                a.dir = String.valueOf(ri.activityInfo.applicationInfo.sourceDir);
                a.label = ri.loadLabel(pm).toString();
                a.from = ri;
                a.info = ri.activityInfo;
                apps.put(p, a);
            }
        }
        sorted = new ArrayList<>(apps.values());
        sorted.sort((x, y) -> x.pkg.equals(PLAY_STORE) ? -1 : y.pkg.equals(PLAY_STORE) ? 1
                : x.label.compareToIgnoreCase(y.label));
    }

    List<String> favs() {
        String s = prefs.getString("favs", null);
        if (s == null) return new ArrayList<>(Arrays.asList(DEFAULT_FAVS));
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split(",")));
    }

    void saveFavs(List<String> f) { prefs.edit().putString("favs", TextUtils.join(",", f)).apply(); }

    void renderFavs(int focusIndex) {
        List<App> on = new ArrayList<>();
        for (String p : favs()) if (apps.containsKey(p)) on.add(apps.get(p));
        qRow.names = showNames();
        qRow.fill(on, this::quietItem);
        if (focusIndex >= 0 && !on.isEmpty()) favRow.getChildAt(Math.min(focusIndex, on.size() - 1)).requestFocus();
        placeClock();
    }

    /** All apps in their order, or the apps of one folder. */
    void renderGrid(String folder) {
        openFolder = folder;
        appsTitle.setText(folder == null ? "All apps" : folder);
        grid.removeAllViews();
        gridKeys.clear();
        JSONObject fs = folders();
        if (folder == null) gridKeys.addAll(mainKeys(fs));
        else for (App a : folderApps(fs, folder)) gridKeys.add(a.pkg);
        int n = folder == null ? apps.size() : gridKeys.size();
        qGrid.count = n == 1 ? "1 app" : n + " apps";
        appsHint.setText(appsTip());
        for (String k : gridKeys) grid.addView(quietTile(k, fs));
    }

    /** Draws the open list again with the focus still on the same tile, or on the one that took its place. */
    void rebuildGrid() {
        int i = grid.indexOfChild(grid.getFocusedChild());
        String key = i < 0 ? null : gridKeys.get(i);
        renderGrid(openFolder);
        if (gridKeys.contains(key)) i = gridKeys.indexOf(key);
        if (i >= 0 && !gridKeys.isEmpty()) grid.getChildAt(Math.min(i, gridKeys.size() - 1)).requestFocus();
    }

    /** The main list: the user's own order when there is one, with new apps at the end. Else Play Store first, then folders, then A to Z. */
    List<String> mainKeys(JSONObject fs) {
        List<String> std = new ArrayList<>();
        if (apps.containsKey(PLAY_STORE)) std.add(PLAY_STORE);
        for (Iterator<String> it = fs.keys(); it.hasNext(); ) {
            String n = it.next();
            if (!folderApps(fs, n).isEmpty()) std.add("/" + n);
        }
        for (App a : sorted)
            if (!a.pkg.equals(PLAY_STORE) && folderOf(fs, a.pkg) == null) std.add(a.pkg);
        List<String> own = order();
        if (own == null) return std;
        List<String> fresh = new ArrayList<>(std);
        fresh.removeAll(own);
        if (!fresh.isEmpty()) { own.addAll(fresh); saveOrder(own); } // from now on they have a place too
        own.retainAll(std); // a removed app leaves no gap; its place stays saved, as an app is also gone for a moment while it updates
        return own;
    }

    /** The user's own order of the main Apps list, or null. */
    List<String> order() {
        String s = prefs.getString("order", null);
        if (s == null) return null;
        try { return strings(new JSONArray(s)); } catch (Exception e) { return null; }
    }

    void saveOrder(List<String> keys) { prefs.edit().putString("order", new JSONArray(keys).toString()).apply(); }

    static List<String> strings(JSONArray a) {
        List<String> out = new ArrayList<>();
        for (int i = 0; a != null && i < a.length(); i++) if (!out.contains(a.optString(i))) out.add(a.optString(i));
        return out;
    }

    void folderMenu(String name) {
        List<String> opts = new ArrayList<>();
        orderOptions(opts);
        opts.add("Delete folder (apps stay installed)");
        choose(null, name, opts, w -> {
            if (orderOption(opts.get(w), "/" + name)) return;
            JSONObject fs = folders();
            fs.remove(name);
            saveFolders(fs);
            renderGrid(null);
            focusFirst(grid);
        });
    }

    /** A menu: a title and a list to pick from. With the picture of the app before its name. */
    void choose(App a, String title, List<String> opts, java.util.function.IntConsumer pick) {
        QuietMenu.show(this, q, icons, a, title, null, null, opts, 0, pick);
    }

    void appMenu(App a) {
        List<String> f = favs();
        int idx = f.indexOf(a.pkg);
        boolean inFolder = folderOf(folders(), a.pkg) != null;
        List<String> opts = new ArrayList<>();
        opts.add(idx >= 0 ? "Remove from Home" : "Add to Home");
        if (idx >= 0 && f.size() > 1) opts.add("Move on Home");
        orderOptions(opts);
        opts.add(inFolder ? "Remove from folder" : "Add to folder…");
        opts.add("App info");
        opts.add("Uninstall");
        choose(a, a.label, opts, w -> {
            if (orderOption(opts.get(w), a.pkg)) return;
            switch (opts.get(w)) {
                case "Remove from Home": f.remove(idx); saveFavs(f); renderFavs(-1); break;
                case "Add to Home": f.add(a.pkg); saveFavs(f); renderFavs(-1); toast(a.label + " added to Home"); break;
                case "Move on Home": startMove(a); break;
                case "Add to folder…": pickFolder(a); break;
                case "Remove from folder": moveToFolder(a.pkg, null); break;
                case "App info": start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg))); break;
                case "Uninstall": start(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))); break;
            }
        });
    }

    /** Home row reorder: the app lifts out and follows left/right until OK or Back drops it. */
    void startMove(App a) {
        moving = a.pkg;
        favsBefore = TextUtils.join(",", favs());
        if (home.getVisibility() != View.VISIBLE) closeOverlays(false);
        homeHint.setText("◀ ▶  move " + a.label + "   ·   OK to drop it here   ·   Back to cancel");
        qRow.moving = moving;
        homeHint.setVisibility(showHints() ? View.VISIBLE : View.GONE);
        renderFavs(shown(favs(), favs().indexOf(a.pkg)));
    }

    void endMove() {
        if (moving == null) return;
        if (moveFrom >= 0) { dropInApps(true); return; }
        String p = moving;
        moving = null;
        homeHint.setText(HOME_HINT);
        applyHints();
        qRow.moving = null;
        qRow.aim(QuietRow.SWAP);
    }

    /** Back: the app goes back to where it was. */
    void cancelMove() {
        String p = moving;
        endMove();
        if (favsBefore.equals(TextUtils.join(",", favs()))) return;
        saveFavs(favsBefore.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(favsBefore.split(","))));
        renderFavs(shown(favs(), favs().indexOf(p)));
    }

    void moveFav(int dir) {
        List<String> f = favs();
        int i = f.indexOf(moving), j = i + dir;
        while (j >= 0 && j < f.size() && !apps.containsKey(f.get(j))) j += dir; // skip uninstalled packages
        if (i < 0 || j < 0 || j >= f.size()) return;
        int at = shown(f, i);
        f.remove(i);
        f.add(j, moving);
        saveFavs(f);
        if (shown(f, j) != at) qRow.swap(at, at + dir);
    }

    // The same in Apps, for the main list and inside a folder: a tile is a key of gridKeys, and all four arrows move it.

    void orderOptions(List<String> opts) {
        if (appsOverlay.getVisibility() != View.VISIBLE || gridKeys.size() < 2) return;
        opts.add("Move in Apps");
        if (openFolder == null ? order() != null : !byName(gridKeys).equals(gridKeys)) opts.add("Sort A to Z");
    }

    boolean orderOption(String opt, String key) {
        if (opt.equals("Move in Apps")) startMoveInApps(key);
        else if (opt.equals("Sort A to Z")) {
            String title = openFolder == null ? "Sort Apps A to Z?" : "Sort " + openFolder + " A to Z?";
            String text = "Your own order " + (openFolder == null ? "in Apps" : "in this folder") + " will be lost. Home stays as it is.";
            QuietMenu.show(this, q, icons, null, title, text, null, Arrays.asList("Sort", "Cancel"), 1, w -> { if (w == 0) sortApps(); });
        } else return false;
        return true;
    }

    void startMoveInApps(String key) {
        int i = gridKeys.indexOf(key);
        View t = i < 0 ? null : grid.getChildAt(i);
        if (t == null) return;
        moving = key;
        moveFrom = i;
        qGrid.moving = key;
        t.requestFocus();
        appsHint.setText("◀ ▶ ▲ ▼  move " + t.getContentDescription() + "   ·   OK to drop it here   ·   Back to cancel");
        appsHint.setTextColor(q.text);
        qGrid.aim(140);
    }

    void moveInApps(int code) {
        int cols = QuietGrid.COLS, last = gridKeys.size() - 1, i = gridKeys.indexOf(moving);
        int j = code == KeyEvent.KEYCODE_DPAD_LEFT ? i - 1 : code == KeyEvent.KEYCODE_DPAD_RIGHT ? i + 1
                : code == KeyEvent.KEYCODE_DPAD_UP ? i - cols : i + cols;
        if (code == KeyEvent.KEYCODE_DPAD_DOWN && j > last && i / cols < last / cols) j = last; // the last row is shorter
        if (i >= 0 && j >= 0 && j <= last) shiftTile(i, j);
    }

    /** Moves tile i to place j by moving the tiles between around it, so it never loses focus. */
    void shiftTile(int i, int j) {
        for (int step = j > i ? 1 : -1; i != j; i += step) {
            qGrid.swap(i, i + step);
            java.util.Collections.swap(gridKeys, i, i + step);
        }
    }

    /** OK keeps the new place, Back puts the tile back where it was. */
    void dropInApps(boolean keep) {
        String key = moving;
        int from = moveFrom, i = gridKeys.indexOf(key);
        moving = null;
        moveFrom = -1;
        appsHint.setText(appsTip());
        appsHint.setTextColor(q.sub);
        qGrid.moving = null;
        qGrid.aim(140);
        if (i < 0 || grid.getChildAt(i) == null) return;
        if (i == from) return;
        if (!keep) { shiftTile(i, from); return; }
        JSONObject fs = folders();
        List<String> all = openFolder == null ? order() : strings(fs.optJSONArray(openFolder));
        if (all == null) all = new ArrayList<>(gridKeys);
        all.remove(key); // next to its new neighbor, so apps that are not here now keep their place
        all.add(i > 0 ? all.indexOf(gridKeys.get(i - 1)) + 1 : Math.max(0, all.indexOf(gridKeys.get(1))), key);
        if (openFolder == null) saveOrder(all);
        else saveFolder(fs, openFolder, all);
    }

    void saveFolder(JSONObject fs, String name, List<String> pkgs) {
        try { fs.put(name, new JSONArray(pkgs)); } catch (Exception e) { return; }
        saveFolders(fs);
    }

    /** Back to the standard order; inside a folder, its apps by name. */
    void sortApps() {
        if (openFolder == null) prefs.edit().remove("order").apply();
        else {
            JSONObject fs = folders();
            saveFolder(fs, openFolder, byName(strings(fs.optJSONArray(openFolder))));
        }
        rebuildGrid();
    }

    List<String> byName(List<String> pkgs) {
        List<String> l = new ArrayList<>(pkgs);
        l.sort((x, y) -> {
            App a = apps.get(x), b = apps.get(y);
            return a == null || b == null ? Boolean.compare(a == null, b == null) : a.label.compareToIgnoreCase(b.label);
        });
        return l;
    }

    /** Position in the favorites row, which skips uninstalled packages. */
    int shown(List<String> f, int i) {
        int n = 0;
        for (int j = 0; j < i; j++) if (apps.containsKey(f.get(j))) n++;
        return n;
    }

    // ---------- folders ----------

    JSONObject folders() {
        try { return new JSONObject(prefs.getString("folders", DEFAULT_FOLDERS)); }
        catch (Exception e) { return new JSONObject(); }
    }

    void saveFolders(JSONObject f) { prefs.edit().putString("folders", f.toString()).apply(); }

    String folderOf(JSONObject fs, String pkg) {
        for (Iterator<String> it = fs.keys(); it.hasNext(); ) {
            String n = it.next();
            JSONArray arr = fs.optJSONArray(n);
            for (int i = 0; arr != null && i < arr.length(); i++) if (pkg.equals(arr.optString(i))) return n;
        }
        return null;
    }

    List<App> folderApps(JSONObject fs, String name) {
        List<App> out = new ArrayList<>();
        JSONArray arr = fs.optJSONArray(name);
        for (int i = 0; arr != null && i < arr.length(); i++) {
            App a = apps.get(arr.optString(i));
            if (a != null) out.add(a);
        }
        return out;
    }

    /** Moves pkg out of any folder and, when target is not null, into target. */
    void moveToFolder(String pkg, String target) {
        JSONObject fs = folders();
        try {
            for (Iterator<String> it = fs.keys(); it.hasNext(); ) {
                String n = it.next();
                JSONArray arr = fs.getJSONArray(n), keep = new JSONArray();
                for (int i = 0; i < arr.length(); i++) if (!pkg.equals(arr.optString(i))) keep.put(arr.optString(i));
                fs.put(n, keep);
            }
            if (target != null) {
                JSONArray arr = fs.optJSONArray(target);
                fs.put(target, (arr == null ? new JSONArray() : arr).put(pkg));
            }
        } catch (Exception ignored) { }
        saveFolders(fs);
        if (appsOverlay.getVisibility() == View.VISIBLE) { renderGrid(openFolder); focusFirst(grid); }
    }

    void pickFolder(App a) {
        List<String> names = new ArrayList<>();
        for (Iterator<String> it = folders().keys(); it.hasNext(); ) names.add(it.next());
        names.add("New folder…");
        choose(null, "Add " + a.label + " to", names, w -> {
            if (w < names.size() - 1) { moveToFolder(a.pkg, names.get(w)); return; }
            EditText et = new EditText(this);
            et.setSingleLine(true);
            et.setHint("Folder name");
            if (darkOn) Dark.field(et);
            Runnable create = () -> {
                String n = et.getText().toString().trim();
                if (!n.isEmpty()) moveToFolder(a.pkg, n);
            };
            et.setTextColor(q.text);
            et.setHintTextColor(q.sub);
            QuietMenu.show(this, q, icons, null, "New folder", null, et, Arrays.asList("Create"), 0, x -> create.run());
        });
    }

    void launch(String pkg) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) { toast("Can't open this app"); return; }
        start(i);
    }

    void start(Intent i) {
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { toast("Not available on this TV"); }
    }

    // ---------- the looks ----------

    /** What the views draw with, and the lines of text at their places (design.md, "Quiet"; pixels of a 1920 wide screen). */
    void quietSetup() {
        q = new Quiet(this, darkOn);
        qRow = findViewById(R.id.favRow);
        qTop = findViewById(R.id.qTop);
        qGrid = findViewById(R.id.grid);
        qClock = findViewById(R.id.qClock);
        icons = new RoundIcons(this, bg, ui, () -> { qRow.invalidate(); qGrid.invalidate(); });
        qRow.use(q, icons, qTop);
        qTop.use(q, qRow);
        qGrid.use(q, icons);
        qClock.use(q, () -> loading > 0 || fading != null, () -> qTop.left());
        homeLook = new HomeShade(q);
        homeShade.setBackground(homeLook);
        dim.forceHasOverlappingRendering(false); // one even color each: they fade without a layer of their own
        homeShade.forceHasOverlappingRendering(false);
        slide = new QuietSlide(this);
        browse = findViewById(R.id.browse);
        browse.use(this);
        qBox(browse, 360, 930, 1200, 130);
        qBox(qRow, 0, 795, 1920, 240);
        qBox(qTop, 0, 0, 1920, 200);
        qText(appsTitle, 84, 52, 300, q.text);
        qText(appsHint, 142, 28, 400, q.sub);
        qText(findViewById(R.id.homeHint), 1022, 28, 500, q.text);
    }

    /** Wallpaper and the settings window (design.md, "Quiet", part 11). */
    void quietOver() {
        settings = new QuietSettings(this);
        TextView title = findViewById(R.id.wallTitle), credit = findViewById(R.id.wallCredit);
        qText(title, 672, 52, 300, q.text);
        QuietTile.shadow(title, q);
        qBox(findViewById(R.id.wallStrip), 0, 734, 1920, QuietTile.H);
        wallRow.setPadding(Math.round(86 * q.u), 0, Math.round(86 * q.u), 0);
        qText(credit, 0, 28, 400, q.text);
        qBox(credit, 72, 998, 1776, 56);
        credit.getLayoutParams().width = FrameLayout.LayoutParams.WRAP_CONTENT;
        credit.setMaxWidth(Math.round(1776 * q.u));
        credit.setPadding(Math.round(24 * q.u), 0, Math.round(24 * q.u), 0);
        credit.setTextColor(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{q.nameOn, q.text}));
        credit.setBackground(QuietMenu.row(q));
        credit.setDefaultFocusHighlightEnabled(false);
        QuietTile.shadow(credit, q);
        android.graphics.drawable.ShapeDrawable shade = new android.graphics.drawable.ShapeDrawable(new android.graphics.drawable.shapes.RectShape()); // so the picture you choose is seen
        shade.setShaderFactory(new android.graphics.drawable.ShapeDrawable.ShaderFactory() {
            @Override public Shader resize(int w, int h) {
                return new android.graphics.LinearGradient(0, 0, 0, h, new int[]{0x0004060A, 0x0004060A, 0xD104060A, 0xD104060A}, new float[]{0, .45f, .78f, 1}, Shader.TileMode.CLAMP);
            }
        });
        wallOverlay.setBackground(shade);
    }

    void qBox(View v, float x, float y, float w, float h) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Math.round(w * q.u), Math.round(h * q.u), Gravity.TOP | Gravity.LEFT);
        p.leftMargin = Math.round(x * q.u);
        p.topMargin = Math.round(y * q.u);
        v.setLayoutParams(p);
    }

    /** One line of text with its middle at y. */
    void qText(TextView t, float y, float size, int weight, int color) {
        qBox(t, 96, y - 40, 1728, 80);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * q.ts);
        t.setTypeface(Quiet.font(weight));
        t.setTextColor(color);
    }

    CharSequence appsTip() { return openFolder == null ? appsTip : "Folder. Press Back for all apps"; }

    /** An app of the Home row. */
    QuietRow.Item quietItem(App a) {
        QuietRow.Item v = new QuietRow.Item(this, a.pkg, a.label);
        keys(v, () -> launch(a.pkg), () -> appMenu(a));
        return v;
    }

    View quietTile(String key, JSONObject fs) {
        App a = apps.get(key);
        QuietGrid.Item v = new QuietGrid.Item(this, key, a != null ? a.label : key.substring(1));
        if (a != null) { keys(v, () -> launch(a.pkg), () -> appMenu(a)); return v; }
        List<App> in = folderApps(fs, v.name);
        v.inside = new String[Math.min(4, in.size())];
        for (int i = 0; i < v.inside.length; i++) v.inside[i] = in.get(i).pkg;
        keys(v, () -> { renderGrid(v.name); qGrid.toTop(); focusFirst(grid); }, () -> folderMenu(v.name));
        return v;
    }

    /** OK opens; holding OK, or Menu, shows the menu. */
    void keys(View v, Runnable open, Runnable menu) {
        v.setOnClickListener(x -> open.run());
        v.setOnLongClickListener(x -> { menu.run(); return true; });
        v.setOnKeyListener((x, k, e) -> {
            if (k != KeyEvent.KEYCODE_MENU || e.getAction() != KeyEvent.ACTION_UP) return false;
            menu.run();
            return true;
        });
    }

    // ---------- overlays ----------

    // Short fade (hardware layer, so it's just a texture blend) then hide; a cancelled fade does nothing.
    void fadeOut(View v, int hidden) {
        v.animate().cancel();
        v.animate().alpha(0f).translationY(0f).setDuration(110).withLayer().setListener(new AnimatorListenerAdapter() {
            boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                v.animate().setListener(null);
                if (cancelled) return;
                v.setVisibility(hidden);
                if (v == appsOverlay) grid.removeAllViews(); // free hidden tiles
                else if (v == controlOverlay) ((QuietPanel) v).clear();
                else if (v == wallOverlay) wallRow.removeAllViews();
            }
        }).start();
    }

    void showOverlay(View o) {
        browse.back();
        slide.off();
        boolean fresh = o.getVisibility() != View.VISIBLE;
        for (View v : overlays) if (v != o && v.getVisibility() == View.VISIBLE) fadeOut(v, View.GONE);
        if (home.getVisibility() == View.VISIBLE) {
            opener = getCurrentFocus();
            fadeOut(home, View.INVISIBLE);
        }
        shown = o;
        if (o != controlOverlay) settings.closed();
        dim.setBackgroundColor(menuShade());
        o.animate().cancel();
        if (fresh) {
            o.setAlpha(0f);
            if (o == controlOverlay) o.setTranslationX(24 * q.u); // from the right
            else if (o != wallOverlay) o.setTranslationY(px(14)); // Wallpaper has its own shade, which must reach the edge
        }
        o.setVisibility(View.VISIBLE);
        dim.animate().alpha(1f).setDuration(200).start();
        o.animate().alpha(1f).translationX(0f).translationY(0f).setDuration(200).setInterpolator(new DecelerateInterpolator()).withLayer().setListener(null).start();
        weatherScene();
    }

    /** The color between the picture and the open menu. */
    int menuShade() {
        if (shown == null) return OVERLAY_DIM;
        if (shown == wallOverlay || shown == controlOverlay && "panel".equals(settings.page)) return 0; // the picture shows what is being chosen
        return shown == controlOverlay ? 0x59000000 : darkOn ? 0x8006090E : 0x9906090E;
    }

    void closeOverlays() { closeOverlays(true); }

    void closeOverlays(boolean refocus) {
        browse.back();
        slide.off();
        boolean wasOpen = home.getVisibility() != View.VISIBLE || home.getAlpha() < 1f;
        shown = null;
        settings.closed();
        for (View v : overlays) if (v.getVisibility() == View.VISIBLE) fadeOut(v, View.GONE);
        home.animate().cancel();
        home.setVisibility(View.VISIBLE);
        if (wasOpen) {
            scene.hide(); // it is a part of Home, which fades in first
            homeAt = android.os.SystemClock.uptimeMillis();
            home.setAlpha(0f);
            home.animate().alpha(1f).setDuration(200).withLayer().setListener(null).start();
        }
        dim.animate().alpha(0f).setDuration(200).start();
        openFolder = null;
        if (wasOpen && refocus) wayBack().requestFocus();
        if (wasOpen) ui.postDelayed(() -> { followSun(true); weatherScene(); settings.waiting(); }, 250); // once the menu has faded out
    }

    void focusFirst(ViewGroup g) { if (g.getChildCount() > 0) g.getChildAt(0).requestFocus(); }

    void focusFirstFav() {
        if (favRow.getChildCount() > 0) favRow.getChildAt(0).requestFocus();
        else qTop.back().requestFocus();
    }

    /** Where Home goes on after a menu: what was selected there, else the app that took its place, else the top button used last. */
    View wayBack() {
        if (opener != null && opener.isAttachedToWindow()) return opener;
        View v = qRow.back();
        return v != null ? v : qTop.back();
    }

    void showApps() {
        renderGrid(null);
        showOverlay(appsOverlay);
        qGrid.toTop();
        focusFirst(grid);
    }

    void quietPlace(QuietTile t) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.round(QuietTile.W * q.u), Math.round(QuietTile.H * q.u));
        lp.setMarginEnd(Math.round((QuietTile.STEP - QuietTile.W) * q.u));
        t.setLayoutParams(lp);
    }

    // ---------- memory and restart ----------

    long availMem() {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(mi);
        return mi.availMem;
    }

    /** Stops every launchable app that is still sitting in memory (this launcher is not one of them). */
    void optimize() {
        ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        long before = availMem();
        for (String p : apps.keySet()) am.killBackgroundProcesses(p);
        toast("Optimizing…");
        ui.postDelayed(() -> {
            long freed = (availMem() - before) / 1_000_000;
            toast(freed > 20 ? "Freed " + freed + " MB" : "Memory is already clean");
        }, 1200);
    }

    void restartTv() {
        String title = "Restart the TV?", text = "Everything will close and the TV will start again.";
        Runnable go = () -> {
            if (KeyService.powerMenu()) toast("Choose Restart");
            else { toast("Turn on \"Bruce TV Home button\" in Accessibility to use Restart"); start(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
        };
        QuietMenu.show(this, q, icons, null, title, text, null, Arrays.asList("Restart", "Cancel"), 1, w -> { if (w == 0) go.run(); });
    }

    // ---------- control center ----------

    static final String[][] CC_SECTIONS = { // key, title, what is inside
            {"quick", "Quick actions", "Sleep · Inputs · All apps · Screensaver · Fire pit"},
            {"net", "Network & sound", "Wi-Fi · Bluetooth · Sound"},
            {"display", "Display & wallpaper", "Display · Light and dark · Wallpaper"},
            {"home", "Home screen", "App name · Tips · Inputs button"},
            {"system", "System", "Settings · Setup · Updates · Restart · Memory"}};
    static final int[] CC_ICONS = {R.drawable.ic_power, R.drawable.ic_wifi, R.drawable.ic_brightness, R.drawable.ic_home, R.drawable.ic_settings};

    /** Control Center: the list of sections. */
    void showControl() { settings.open(QuietSettings.LIST, null); }

    String btName() {
        try {
            BluetoothAdapter ad = ((BluetoothManager) getSystemService(BLUETOOTH_SERVICE)).getAdapter();
            if (ad != null) return ad.isEnabled() ? "On" : "Off";
        } catch (Exception ignored) { }
        return "Unavailable";
    }

    void nextDark() {
        String next = darkMode().equals("auto") ? "on" : darkMode().equals("on") ? "off" : "auto";
        prefs.edit().putString("dark", next).apply();
        setTileSub("Light and dark", darkLabel());
        applyDark();
    }

    String scenes() { return prefs.getString("scenes", "on"); }

    String scenesLabel() { return scenes().equals("off") ? "Off" : scenes().equals("calm") ? "Calm" : "On"; }

    void nextScenes() {
        prefs.edit().putString("scenes", scenes().equals("on") ? "calm" : scenes().equals("calm") ? "off" : "on").apply();
        setTileSub("Weather scenes", scenesLabel());
        settings.state("Weather", weatherLabel());
        for (String s : new String[]{"Weather", "Weather clock"}) settings.faint(s, scenes().equals("off"));
        weatherScene();
    }

    static final String[] BY_HAND = {"Rain", "Drizzle", "Snow", "Wind", "Fog", "Storm"};

    /** The weather that was chosen to be on Home always, whatever it is outside; null = automatic. */
    String byHand() {
        String s = prefs.getString("wxHand", null);
        return s != null && Arrays.asList(BY_HAND).contains(s) ? s : null;
    }

    void setByHand(String s) {
        prefs.edit().putString("wxHand", s).apply(); // null takes it out
        weatherScene();
    }

    String weatherLabel() { return (byHand() == null ? "Automatic" : byHand()) + (scenes().equals("off") ? " \u00b7 scenes are off" : ""); }

    /** The clock is made of the weather while a scene is chosen. */
    boolean wxClock() { return prefs.getBoolean("wxClock", true); }

    String clockLabel() { return wxClock() ? "On" : "Off"; }

    void nextClock() {
        prefs.edit().putBoolean("wxClock", !wxClock()).apply();
        settings.state("Weather clock", clockLabel());
        weatherScene();
    }

    void updates() {
        if (update != null) showUpdate(update);
        else { toast("Checking for updates..."); checkUpdate(true); }
    }

    // ---------- updates (GitHub releases, see Updater) ----------

    Updater.Release update; // the newer release found by the last check, else null
    long updTry;

    String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; }
    }

    String updateLabel() { return update != null ? "v" + update.version + " available" : "Up to date · v" + version(); }

    /** On Home resume, at most every 6 hours; a new version pops the "What's new" modal once, the Control Center tile stays. */
    void autoCheckUpdate() {
        long now = System.currentTimeMillis();
        if (now - updTry < 6 * 3_600_000L) return;
        updTry = now;
        checkUpdate(false);
    }

    void checkUpdate(boolean manual) {
        bg.execute(() -> {
            try {
                Updater.Release r = Updater.latest();
                boolean fresh = r != null && Updater.newer(r.version, version());
                ui.post(() -> {
                    update = fresh ? r : null;
                    setTileSub("Updates", updateLabel());
                    boolean tell = fresh && (manual || !r.version.equals(prefs.getString("updSeen", "")));
                    if (tell) settings.found(r);
                    else if (manual) toast("Bruce TV is up to date (v" + version() + ")");
                });
            } catch (Exception e) {
                if (manual) ui.post(() -> toast("Couldn't check for updates"));
            }
        });
    }

    void setTileSub(String title, String sub) { settings.state(title, sub); }
    static String notes(Updater.Release r) {
        return r.notes.isEmpty() ? "No release notes." : r.notes
                .replaceAll("(?m)^#+\\s*", "").replace("**", "").replaceAll("(?m)^[-*]\\s+", "•  ");
    }

    /** "What's new" with the release notes; Update now downloads and hands over to the system installer. */
    void showUpdate(Updater.Release r) { settings.update(r); }

    void installUpdate(Updater.Release r) {
        if (!getPackageManager().canRequestPackageInstalls()) { // build.ps1 grants this over adb; otherwise ask once
            toast("Allow Bruce TV to install apps, then try again");
            start(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        QuietPanel.Slider bar = settings.download(r.version);
        download(r, bar::set, settings::downloaded);
    }

    void download(Updater.Release r, java.util.function.IntConsumer progress, Runnable end) {
        bg.execute(() -> {
            try {
                File apk = Updater.download(this, r, p -> ui.post(() -> progress.accept(p)));
                Updater.install(this, apk);
                ui.post(end);
            } catch (Exception e) {
                ui.post(() -> { end.run(); toast("Update failed: " + e.getMessage()); });
            }
        });
    }

    void fireplace() {
        if (!FirePitActivity.video(this).exists()) { toast("Copy " + FirePitActivity.FILE + " to the TV first (see build.ps1 -Video)"); return; }
        closeOverlays();
        startActivity(new Intent(this, FirePitActivity.class));
    }

    int brightness() { return Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 128); }

    // The TV's own Picture menu (backlight, contrast...) is stored behind a signature permission and is applied to
    // video, not to the app layer, so the launcher can't follow it. Color and contrast are the launcher's own picture controls.
    // Both default to neutral (100%): a fresh install must not tint the picture.
    void setBacklight(int pct) {
        Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
        Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, Math.max(15, Math.round(pct * 255 / 100f)));
    }

    void askBacklight() { start(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + getPackageName()))); }

    void setPicture(String key, int pct) {
        prefs.edit().putInt(key, pct).apply();
        applyPicture();
    }

    int colorPct() { return prefs.getInt("pColorP", 100); }

    int contrastPct() { return prefs.getInt("pContrastP", 100); }

    /** Colour and contrast over the whole launcher window (Android 12+). */
    void applyPicture() {
        if (Build.VERSION.SDK_INT < 31) return;
        float sat = colorPct() / 100f, c = contrastPct() / 100f;
        View root = findViewById(android.R.id.content);
        if (sat == 1f && c == 1f) { root.setRenderEffect(null); return; }
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(sat);
        float t = 127.5f * (1 - c); // contrast pivots on mid grey
        m.postConcat(new ColorMatrix(new float[]{c, 0, 0, 0, t, 0, c, 0, 0, t, 0, 0, c, 0, t, 0, 0, 0, 1, 0}));
        root.setRenderEffect(RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(m)));
    }

    boolean showNames() { return prefs.getBoolean("showNames", true); }

    void sleep() {
        closeOverlays();
        if (KeyService.sleep()) return;
        toast("Turn on \"Bruce TV Home button\" in Accessibility to use Sleep");
        start(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
    }

    /** Android's own way to start the screensaver chosen in the TV's settings. */
    static Intent dreamIntent() { return new Intent(Intent.ACTION_MAIN).setClassName("com.android.systemui", "com.android.systemui.Somnambulator"); }

    void screensaver() {
        if (KeyService.openArt()) return;
        try {
            startActivity(dreamIntent());
        } catch (Exception e) {
            start(new Intent(Settings.ACTION_DREAM_SETTINGS));
        }
    }

    String darkMode() { return prefs.getString("dark", "auto"); }

    String darkLabel() {
        String m = darkMode();
        return m.equals("on") ? "Dark" : m.equals("off") ? "Light" : "Auto (follows the sun)";
    }

    boolean dark() {
        String m = testing() ? "auto" : darkMode();
        return m.equals("on") || (m.equals("auto") && now().dark());
    }

    /** Dark mode has its own colors for everything, so the screen is recreated when it flips. */
    void applyDark() {
        if (dark() != darkOn) flip();
        else applyShade();
    }

    static String keepFocus; // what was selected when the light changed: "fav:3" or "id:<view id>"

    /** Light to dark or back, with the same item still selected afterwards. */
    void flip() {
        keepFocus(getCurrentFocus(), plainHome());
        keepOpen();
        shadeWas = darkOn ? findViewById(R.id.scrim).getAlpha() : 0;
        recreate();
    }

    /** The settings window stays open while the screen is rebuilt under it, and closing it goes back to where it was opened. */
    void keepOpen() {
        settings.keep();
        if (settings.page != null) keepFocus(opener, true);
    }

    void keepFocus(View f, boolean on) {
        keepFocus = f == null || !on ? null
                : f.getParent() == favRow ? "fav:" + favRow.indexOfChild(f)
                : f.getId() != View.NO_ID ? "id:" + f.getId() : null;
    }

    static float shadeWas = -1; // the shade just before the light changed; the new screen goes on from there
    long shadeEnd;

    void restoreFocus(String keep) {
        View v = kept(keep);
        if (v == null || !v.requestFocus()) focusFirstFav();
    }

    View kept(String keep) {
        if (keep == null) return null;
        int n = Integer.parseInt(keep.substring(keep.indexOf(':') + 1));
        return keep.startsWith("fav:") ? favRow.getChildAt(n) : findViewById(n);
    }

    float wallShade = Dark.SHADE; // dark mode: the shade for a wallpaper that is not one of the Time of day pictures

    float darkShade() { return cur != null ? cur.shade : wallShade; }

    /** The shading between the picture and the rest. In dark mode always black, as much as the picture needs. In light mode Home has its own shade at the top and the bottom. */
    void applyShade() {
        if (!slide.busy()) { // the slide has it in hand
            dim.animate().cancel();
            dim.setBackgroundColor(menuShade()); // only behind the menus, so their text reads
            dim.setVisibility(View.VISIBLE);
            dim.setAlpha(home.getVisibility() != View.VISIBLE ? 1f : 0f);
        }
        View scrim = findViewById(R.id.scrim);
        scrim.setBackgroundColor(Color.BLACK);
        scrim.setVisibility(View.VISIBLE); // fully see-through costs nothing: it is not drawn
        long now = android.os.SystemClock.uptimeMillis();
        if (shadeWas >= 0) {
            scrim.setAlpha(shadeWas);
            shadeWas = -1;
            shadeEnd = now + FADE;
        }
        if (fading != null) return; // it takes the shade along
        scrim.animate().cancel();
        float to = darkOn ? darkShade() : 0;
        if (now < shadeEnd) scrim.animate().alpha(to).setDuration(shadeEnd - now).start(); else scrim.setAlpha(to);
    }

    // ---------- inputs, settings ----------

    void showInputs() {
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        List<TvInputInfo> list = new ArrayList<>();
        List<String> names = new ArrayList<>();
        if (tim != null) for (TvInputInfo in : tim.getTvInputList()) {
            if (!in.isPassthroughInput() || in.isHidden(this)) continue;
            CharSequence l = in.loadCustomLabel(this);
            if (TextUtils.isEmpty(l)) l = in.loadLabel(this);
            list.add(in);
            names.add(l.toString());
        }
        if (list.isEmpty()) { launch("com.mediatek.tv.oneworld.tvcenter"); return; }
        java.util.function.IntConsumer pick = w -> start(new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(list.get(w).getId())));
        settings.inputs(names, pick);
    }

    void openSettings() { start(new Intent(Settings.ACTION_SETTINGS)); }

    // ---------- wallpaper ----------

    File wallFile() { return new File(getFilesDir(), "wall.jpg"); }

    void applyStoredWallpaper() {
        if (sunMode()) {
            if (cur != null) { // the screen was rebuilt: keep the picture, followSun() changes it with a fade if it is time
                wall.setImageDrawable(cur.drawable(getResources()));
                qClock.place(spotOf(cur.photo));
                skin(cur, cur, 1);
                readShade();
            } else {
                wall.setImageDrawable(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, SKY[now().part])); // the few frames until the saved photo is read
                loadDay(false);
            }
            applyShade();
            return;
        }
        String mode = prefs.getString("wall", "sun");
        if (mode.startsWith("grad:")) { showWall(gradient(Integer.parseInt(mode.substring(5)))); return; }
        if (!wallFile().exists()) { showWall(gradient(0)); return; }
        if (fading != null) fading.cancel();
        cur = null;
        wallShade = Dark.SHADE;
        applyShade();
        skin(null, null, 1);
        qClock.place(QuietClock.HOME);
        wall.setImageDrawable(gradient(0)); // until the photo decodes
        bg.execute(() -> {
            try {
                Bitmap bm = decode(Files.readAllBytes(wallFile().toPath()), 1920);
                ui.post(() -> { if (mode.equals(prefs.getString("wall", "sun")) && !testing()) showWall(new BitmapDrawable(getResources(), bm)); });
            } catch (Exception ignored) { }
        });
    }

    /** Any wallpaper but the Time of day pictures (those go through showDay). */
    void showWall(Drawable d) {
        browse.gone();
        if (fading != null) fading.cancel();
        cur = null;
        wallShade = Dark.SHADE;
        skin(null, null, 1);
        qClock.place(QuietClock.HOME);
        wall.setImageDrawable(d);
        applyShade();
        readShade();
        updateCredit();
        weatherScene(); // Art has none
    }

    // ---------- time of day ----------

    /** A picture of the "Time of day" set, a painting, or the drawn valley when photo is null, cut to the shape of the screen. */
    static class Pic {
        String key;
        int part;
        long slot;
        int pick;                 // wallPick when it was asked for
        boolean paint;            // for Art
        Photos.Photo photo;
        Bitmap bm;
        float shade = Dark.SHADE; // dark mode
        QuietClock.Spot spot;     // where its clock goes
        QuietClock.Face face;     // and that clock, until it is on the screen
        Art.Painting art() { return photo instanceof Art.Painting ? (Art.Painting) photo : null; }
        BitmapDrawable drawable(android.content.res.Resources r) { return new BitmapDrawable(r, bm); }
    }

    static Pic cur; // the picture on the screen; null with any other wallpaper. Outlives a rebuild of the screen, so that never shows black.
    static Photos photos;
    static Art art;
    static final ExecutorService PIC = Executors.newSingleThreadExecutor(); // reads and cuts one picture at a time
    static final int FADE = 1500;
    static final int[][] SKY = {{0xFF8FA9D6, 0xFFF3B9A6, 0xFFFFE3B0}, {0xFF5BA9E6, 0xFFBFE3F7}, {0xFF2B2A5E, 0xFFB5476B, 0xFFFF9A56}, {0xFF050A1E, 0xFF1D2F5C}};
    int loading; // pictures on their way to the screen

    // Only for testing over adb, see testDay(). In memory only.
    static int testPart = -1;
    static boolean testValley;
    static long testEnd;

    static boolean testing() { return testPart >= 0 && android.os.SystemClock.elapsedRealtime() < testEnd; }

    /** adb shell am start -n com.bearacle.tv/.MainActivity --es part night [--ez valley true] [--es photo n25, or a painting: a52178]
     *  shows that part of the day, whatever the clock and the settings say. "--es part auto", 30 minutes or a restart of the app ends it. Nothing is saved, only Art goes on to its next painting. */
    void testDay(Intent i) {
        String p = i.getStringExtra("part");
        if (p == null) return;
        testPart = Arrays.asList(DayPart.NAMES).indexOf(p);
        testValley = i.getBooleanExtra("valley", false);
        Photos.test = testPart < 0 ? null : i.getStringExtra("photo");
        testEnd = android.os.SystemClock.elapsedRealtime() + 30 * 60_000;
        android.util.Log.i("BruceDay", "test: " + (testPart < 0 ? "off" : p + (testValley ? ", valley" : "")));
        fetchPhotos();
        ui.postDelayed(() -> followSun(true), 300); // after the menu that may have been open
    }

    // For the weather by hand, and for testing over adb, see testWeather().
    static final String[] TEST_WX = {"clear", "none", "drizzle", "rain", "snow", "wind", "fog", "storm", "old"};
    static final int[][] TEST_CODE = {{0, 5}, {3, 5}, {53, 18}, {63, 18}, {73, 10}, {3, 55}, {45, 5}, {95, 48}, {63, 18}}; // weather code, wind
    static int testWx = -1, testWind; // in memory only
    static long testWxEnd;

    /** adb shell am start -n com.bearacle.tv/.MainActivity --es weather rain [--ei wind 40] [--es part night]
     *  shows the scene of that weather, by the same rules as real weather. "--es weather auto", 30 minutes or a restart of the app ends it. Nothing is saved. */
    void testWeather(Intent i) {
        String w = i.getStringExtra("weather");
        if (w == null) return;
        testWx = Arrays.asList(TEST_WX).indexOf(w);
        testWind = testWx < 0 ? 0 : i.getIntExtra("wind", TEST_CODE[testWx][1]);
        testWxEnd = android.os.SystemClock.elapsedRealtime() + 30 * 60_000;
        if (testWx < 0) QuietClock.testTime = null;
        android.util.Log.i("BruceWx", "test: " + (testWx < 0 ? "off" : w + ", wind " + testWind));
        ui.postDelayed(this::weatherScene, 300); // after the menu that may have been open
    }

    /** adb shell am start -n com.bearacle.tv/.MainActivity --es time 11:11
     *  shows exactly this time on the clock. "--es time auto", "--es weather auto", 30 minutes or a restart of the app ends it. Nothing is saved. */
    void testTime(Intent i) {
        String t = i.getStringExtra("time");
        if (t == null) return;
        QuietClock.testTime = t.matches("(1?[0-9]|0[0-9]|2[0-3]):[0-5][0-9]") ? t : null;
        QuietClock.testEnd = android.os.SystemClock.elapsedRealtime() + 30 * 60_000;
        android.util.Log.i("BruceWx", "test time: " + (QuietClock.testTime == null ? "off" : t));
    }

    /** What the clock is made of: the scene that is chosen, also while a menu stops it. */
    int clockKind() { return wxClock() && !painted() ? wxNow(null) : WeatherScene.NONE; }

    /** Tells the moving weather what belongs on Home now, and whether Home is in front at all. */
    void weatherScene() {
        if (isDestroyed() || slide.busy()) return;
        float[] w = {0};
        int kind = painted() ? WeatherScene.NONE : wxNow(w);
        boolean seen = front && !unfocused, plain = plainHome() || browse.on();
        qClock.made(wxClock() && !painted() ? kind : WeatherScene.NONE, seen && plain);
        scene.show(kind, w[0], scenes().equals("calm"), darkOn, seen && plain, seen && !plain);
    }

    /** The scene of the weather now, or none; speed[0] gets the wind. */
    int wxNow(float[] speed) {
        long at = wxAt;
        int code = wxCode;
        float wind = wxWind, gust = wxGust;
        String hand = byHand();
        if (hand != null) {
            int[] w = TEST_CODE[Arrays.asList(TEST_WX).indexOf(hand.toLowerCase(java.util.Locale.ROOT))];
            code = w[0];
            wind = gust = w[1];
            at = System.currentTimeMillis();
        }
        if (testWx >= 0 && android.os.SystemClock.elapsedRealtime() < testWxEnd) {
            code = TEST_CODE[testWx][0];
            wind = gust = testWind;
            at = System.currentTimeMillis() - (TEST_WX[testWx].equals("old") ? WeatherScene.OLD + 60_000 : 0);
        }
        if (speed != null) speed[0] = wind;
        return scenes().equals("off") || Math.abs(System.currentTimeMillis() - at) > WeatherScene.OLD ? WeatherScene.NONE : WeatherScene.pick(code, wind, gust);
    }

    DayPart now() {
        long t = System.currentTimeMillis();
        DayPart d = DayPart.at(t, TimeZone.getDefault().getOffset(t), prefs.getLong("sunRise", 0), prefs.getLong("sunSet", 0));
        return testing() ? d.next(testPart) : d;
    }

    /** "Time of day" ("sun"), "Art" or "Drawn valley" is the wallpaper. */
    boolean sunMode() {
        String m = prefs.getString("wall", "sun");
        return testing() || m.equals("sun") || m.equals("art") || m.equals("valley");
    }

    boolean artMode() {
        return testing() && Photos.test != null ? Photos.test.startsWith("a") : !valleyOnly() && prefs.getString("wall", "sun").equals("art");
    }

    /** What is on the screen belongs to Art, also when that is the drawn valley: no moving weather and no weather clock. */
    boolean painted() { return cur != null ? cur.paint : artMode(); }

    boolean valleyOnly() { return testing() ? testValley : prefs.getString("wall", "sun").equals("valley"); }

    static synchronized Photos photos(Context c) throws Exception {
        if (photos == null) try (InputStream in = c.getAssets().open("photos.json")) {
            photos = new Photos(new String(readAll(in), "UTF-8"), new File(c.getFilesDir(), "photos"), c.getSharedPreferences(PREFS, MODE_PRIVATE));
        }
        return photos;
    }

    static synchronized Art art(Context c) throws Exception {
        if (art == null) try (InputStream in = c.getAssets().open("art/art.json")) {
            art = new Art(new String(readAll(in), "UTF-8"), new File(c.getFilesDir(), "art"), c.getSharedPreferences(PREFS, MODE_PRIVATE));
        }
        return art;
    }

    /** Changes the picture, and light to dark, when the sun says so. Only on plain Home: never under an open menu or dialog, or while an app is being moved.
     *  back = just returned to Home: a photo that arrived meanwhile may take the place of its backup. */
    void followSun(boolean back) {
        if (fading != null) { again = true; return; } // one change after the other
        if (moving != null || browse.busy() || !plainHome() || !hasWindowFocus() || isDestroyed() || loading > 0) return;
        if (dark() != darkOn) { flip(); return; } // the rebuilt screen starts with the old picture and comes back here
        if (!sunMode()) { if (cur != null) applyStoredWallpaper(); return; } // a test ended
        if (back || cur == null || cur.slot != now().slot()) loadDay(true);
    }

    /** Save the photos for now and the next four parts, quietly in the background. */
    void fetchPhotos() {
        if (!sunMode() || valleyOnly()) return;
        DayPart d = now();
        boolean paint = artMode();
        Context app = getApplicationContext();
        live = new java.lang.ref.WeakReference<>(this);
        PIC.execute(() -> { try { if (paint) art(app).fetch(MainActivity::photoSaved); else photos(app).fetch(d, MainActivity::photoSaved); } catch (Exception e) { android.util.Log.w("BruceDay", "photo list", e); } });
    }

    static volatile java.lang.ref.WeakReference<MainActivity> live = new java.lang.ref.WeakReference<>(null);

    /** A photo arrived: if it is for now and plain Home is showing, fade to it. */
    static void photoSaved() {
        MainActivity a = live.get();
        if (a != null) a.ui.post(a::showSaved);
    }

    void showSaved() {
        if (loading > 0) ui.postDelayed(this::showSaved, 1000);
        else if (artMode() && shown == wallOverlay && cur != null && cur.photo == null) loadDay(false); // Art was just chosen: this is its first painting
        else followSun(true);
    }

    void loadDay(boolean fade) { loadDay(fade, false); }

    /** Off the main thread: pick today's photo, else a saved one, else the valley, and hand it to showDay(). next = another painting. */
    void loadDay(boolean fade, boolean next) {
        DayPart d = now();
        boolean valley = valleyOnly(), paint = artMode();
        int pick = wallPick, made = paint || !wxClock() ? WeatherScene.NONE : wxNow(null);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        loading++;
        float[] row = qRow.widest();
        float buttons = qTop.left();
        PIC.execute(() -> {
            Pic n = null;
            try {
                n = pic(d, valley, paint, next, dm.widthPixels, dm.heightPixels);
                n.pick = pick;
                n.paint = paint;
                if (n.bm != null) {
                    n.spot = spotOf(n.photo, row, buttons);
                    if (!fade) n.face = qClock.face(n.spot, made);
                    if (darkOn) n.shade = n.art() != null ? n.art().shade : Dark.shade(small(n.drawable(getResources())), n.part == DayPart.NIGHT, QuietClock.Face.behind(n.spot.thin));
                }
            } catch (Throwable e) {
                android.util.Log.w("BruceDay", "picture", e);
            }
            Pic p = n;
            ui.post(() -> {
                loading--;
                if (p != null) showDay(p, fade);
                if (paint && artTile != null && artTile.isAttachedToWindow()) loadThumb(artTile, this::artThumb);
                if (next && p != null && p.bm == null) toast("No other painting is saved yet");
                if (qClock.at() == null) qClock.place(QuietClock.HOME); // never without a clock
            });
        });
    }

    /** bm stays null when that picture is already on the screen. */
    Pic pic(DayPart d, boolean valley, boolean paint, boolean next, int w, int h) throws Exception {
        Pic n = new Pic(), c = cur;
        n.part = d.part;
        n.slot = d.slot();
        while (!valley) {
            Photos all = paint ? art(this) : photos(this);
            n.photo = paint ? art(this).pick(n.slot, next) : all.best(d);
            next = false;
            if (n.photo == null) break;
            n.key = n.photo.id;
            if (c != null && c.key.equals(n.key)) return n;
            try {
                n.bm = cut(Files.readAllBytes(all.file(n.photo).toPath()), w, h);
                return n;
            } catch (java.io.IOException e) {
                if (!all.file(n.photo).delete()) break; // a damaged file: away with it, and take the next best
            }
        }
        n.photo = null;
        n.key = "valley-" + DayPart.NAMES[d.part];
        if (c != null && c.key.equals(n.key)) return n;
        try (InputStream in = getAssets().open(n.key + ".png")) { n.bm = cut(readAll(in), w, h); }
        return n;
    }

    /** The middle of a picture in the shape of the screen. Only that piece is decoded, so nothing bigger than the screen gets into memory. */
    static Bitmap cut(byte[] b, int w, int h) throws java.io.IOException {
        BitmapRegionDecoder r = BitmapRegionDecoder.newInstance(b, 0, b.length, false);
        try {
            int iw = r.getWidth(), ih = r.getHeight();
            int cw = Math.min(iw, Math.round(ih * (float) w / h)), ch = Math.min(ih, Math.round(iw * (float) h / w));
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 1;
            while (cw / (o.inSampleSize * 2) >= w) o.inSampleSize *= 2;
            int x = (iw - cw) / 2, y = (ih - ch) / 2;
            Bitmap bm = r.decodeRegion(new Rect(x, y, x + cw, y + ch), o);
            if (bm == null) throw new java.io.IOException("not a picture");
            return bm;
        } finally { r.recycle(); }
    }

    void showDay(Pic n, boolean fade) {
        if (isDestroyed() || !sunMode() || n.pick != wallPick) return; // or something else was chosen meanwhile
        if (n.bm == null) { if (cur != null && cur.key.equals(n.key)) { cur.slot = n.slot; cur.part = n.part; if (cur.paint != n.paint) { cur.paint = n.paint; weatherScene(); } } return; }
        if (fade && (!plainHome() || !hasWindowFocus() || moving != null)) return; // a menu opened meanwhile: the next return to Home does it
        if (n.face == null) { // its clock first, for this very minute and weather
            loading++;
            qClock.ready(n.spot, f -> {
                loading--;
                n.face = f;
                if (f != null) showDay(n, fade);
            });
            return;
        }
        Pic old = cur;
        cur = n;
        if ((old != null && old.paint) != n.paint) weatherScene();
        android.util.Log.i("BruceDay", DayPart.NAMES[n.part] + " " + n.key + ", dark=" + darkOn + ", sunrise " + new Date(prefs.getLong("sunRise", 0)) + ", sunset " + new Date(prefs.getLong("sunSet", 0)));
        updateCredit();
        if (fading != null) fading.cancel();
        if (fade && old != null) { quietFade(old, n, FADE, null); return; }
        put(n);
    }

    /** cur, without a fade. */
    void put(Pic n) {
        qClock.set(n.face);
        n.face = null;
        skin(n, n, 1);
        applyShade();
        wall.setImageDrawable(n.drawable(getResources()));
    }

    ValueAnimator fading; // a photo is changing now
    boolean again;        // the sun or a new photo asked for the next change meanwhile

    /** The shade of Home and the color of the top buttons, on the way from one picture to the next; null = any other wallpaper. */
    void skin(Pic old, Pic n, float part) {
        Art.Painting a = old == null ? null : old.art(), b = n == null ? null : n.art();
        homeLook.show(a, b, part);
        int from = a == null || darkOn ? q.text : a.buttonInk, to = b == null || darkOn ? q.text : b.buttonInk;
        float g = !darkOn && from != Color.WHITE ? 1 : 0, h = !darkOn && to != Color.WHITE ? 1 : 0;
        qTop.ink(from == to ? to : (int) new android.animation.ArgbEvaluator().evaluate(part, from, to), Quiet.mix(g, h, part));
    }

    /** The photo, the shade, the clock with its mask and the date change together. then = when it is over, or stopped by something else. */
    void quietFade(Pic old, Pic n, int ms, Runnable then) {
        QuietFade d = new QuietFade(old.bm, n.bm);
        View scrim = findViewById(R.id.scrim);
        QuietClock.Face face = n.face;
        n.face = null;
        scrim.animate().cancel();
        float from = scrim.getAlpha();
        wall.setImageDrawable(d);
        ValueAnimator a = ValueAnimator.ofFloat(0, 1).setDuration(ms);
        a.setInterpolator(null); // steady
        a.addUpdateListener(x -> {
            float p = (float) x.getAnimatedValue();
            d.part(p);
            qClock.fade(face, p);
            scrim.setAlpha(Quiet.mix(from, darkOn ? n.shade : 0, p));
            skin(old, n, p);
        });
        a.addListener(new AnimatorListenerAdapter() {
            boolean cut;
            @Override public void onAnimationCancel(Animator x) { cut = true; fading = null; }
            @Override public void onAnimationEnd(Animator x) {
                if (cut) { if (then != null) then.run(); return; } // something else is on the screen already
                fading = null;
                wall.setImageDrawable(n.drawable(getResources())); // lets go of the old picture
                skin(n, n, 1);
                placeClock();
                if (again) followSun(true);
                again = false;
                if (then != null) then.run();
            }
        });
        fading = a;
        qClock.fade(face, 0);
        a.start();
    }

    /** Where the clock goes on this photo, unless the apps or the buttons are in the way there. */
    QuietClock.Spot spotOf(Photos.Photo p) { return spotOf(p, qRow.widest(), qTop.left()); }

    QuietClock.Spot spotOf(Photos.Photo p, float[] row, float buttons) {
        if (p instanceof Art.Painting) return ((Art.Painting) p).spot; // always its own
        QuietClock.Place at = p == null ? null : QuietClock.place(this, p.id), wx = p == null ? null : QuietClock.placeWx(this, p.id);
        return new QuietClock.Spot(at != null && QuietClock.fits(at, q.u, q.ts, row, buttons) ? at : QuietClock.NORMAL,
                wx != null && QuietClock.fitsWx(wx, q.u, q.ts, row, buttons) ? wx : QuietClock.NORMAL_WX);
    }

    /** The apps or the top buttons changed. */
    void placeClock() {
        qClock.invalidate(); // the date of a painting looks at the buttons
        if (fading != null || cur == null || qClock.at() == null) return;
        QuietClock.Spot s = spotOf(cur.photo);
        if (qClock.at(s)) return;
        qClock.move(s);
        readShade(); // the shade depends on what is behind the clock
    }

    static String credit(Photos.Photo p) {
        if (p instanceof Art.Painting) return "Painting: “" + p.title + "”, " + p.by + ", " + ((Art.Painting) p).year + " · " + p.source;
        return "Photo: “" + p.title + "”, " + p.by + " · " + p.license + " · " + p.source + " · cropped and shaded";
    }

    /** Wallpaper screen: who made the picture on the screen. */
    void updateCredit() {
        TextView t = findViewById(R.id.wallCredit);
        boolean on = cur != null && cur.photo != null;
        t.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) t.setText(credit(cur.photo));
    }

    void showCredit() {
        if (cur == null || cur.photo == null) return;
        Photos.Photo p = cur.photo;
        Art.Painting a = cur.art();
        if (a != null) {
            String text = "By " + p.by + ", " + a.year + "\n" + p.source + "\nCropped" + (darkOn ? " and shaded" : "") + "\n\nPage of the painting:\n" + p.page
                    + "\n\nLicense: " + p.license + "\n" + p.licenseUrl + "\n\nDigits: " + a.font.replaceAll("([a-z])(?=[A-Z])", "$1 ").replace("-", " ") + (a.fontLicense == null ? "" : ", " + a.fontLicense);
            QuietMenu.show(this, q, icons, null, p.title, text, null, Arrays.asList("Close", "Font licenses"), 0, w -> {
                if (w == 0) return;
                try (InputStream in = getAssets().open("art/font-licenses.txt")) { QuietMenu.read(this, q, "Font licenses", new String(readAll(in), "UTF-8")); }
                catch (Exception e) { toast("Can't read the licenses"); }
            });
            return;
        }
        String text = "By " + p.by + "\n" + p.source + "\nCropped and shaded\n\nPhoto page:\n" + p.page
                + "\n\nLicense: " + p.license + (p.licenseUrl.isEmpty() ? "" : "\n" + p.licenseUrl);
        QuietMenu.show(this, q, icons, null, p.title, text, null, Arrays.asList("Close"), 0, w -> { });
    }

    /** "⛅ Partly cloudy  12°C  (H 13° / L 9°)" -> "Partly cloudy 12°C" */
    static String shortWeather(String s) {
        return s.replaceAll("\\s*\\(.*\\)\\s*$", "").replaceFirst("^[^\\p{L}]+", "").replaceAll("\\s{2,}", " ");
    }

    /** Average brightness (0..1) of a region of the thumbnail, given as fractions of its size. */
    static float luma(Bitmap b, float x0, float y0, float x1, float y1) {
        long sum = 0;
        int n = 0;
        for (int y = (int) (y0 * b.getHeight()); y < y1 * b.getHeight(); y++)
            for (int x = (int) (x0 * b.getWidth()); x < x1 * b.getWidth(); x++, n++) {
                int p = b.getPixel(x, y);
                sum += Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114;
            }
        return n == 0 ? 0f : sum / (n * 255000f);
    }

    /** Dark mode: how black the shade over the picture must be, from a small copy of it and from what is behind the clock. */
    void readShade() {
        if (!darkOn) return;
        Drawable d = cur != null ? cur.drawable(getResources()) : wall.getDrawable();
        if (d == null) return;
        if (cur != null && cur.art() != null) { cur.shade = cur.art().shade; applyShade(); return; } // a painting says it itself
        float a = Dark.shade(small(d), (cur != null ? cur.part : now().part) == DayPart.NIGHT, qClock.at() != null ? QuietClock.Face.behind(qClock.at()) : null);
        if (cur != null) cur.shade = a; else wallShade = a;
        applyShade();
    }

    /** A tiny copy of a wallpaper in the shape of the screen. */
    Bitmap small(Drawable d) {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int w = 96, h = Math.max(1, w * dm.heightPixels / dm.widthPixels);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        if (d instanceof BitmapDrawable) {
            Bitmap s = ((BitmapDrawable) d).getBitmap();
            while (s.getWidth() > 4 * w) s = Bitmap.createScaledBitmap(s, s.getWidth() / 2, s.getHeight() / 2, true); // halve, so nothing is skipped over
            float k = Math.max((float) w / s.getWidth(), (float) h / s.getHeight()); // centre-crop, like the wallpaper view
            c.save();
            c.translate((w - s.getWidth() * k) / 2, (h - s.getHeight() * k) / 2);
            c.scale(k, k);
            c.drawBitmap(s, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
            c.restore();
        } else {
            Rect old = d.copyBounds();
            d.setBounds(0, 0, w, h);
            d.draw(c);
            d.setBounds(old);
        }
        return b;
    }

    GradientDrawable gradient(int i) {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR, GRADIENTS[i % GRADIENTS.length]);
    }

    /** Fetch today's photo for a daily mode ("nature" or "bing") and make it the wallpaper. */
    void setDaily(String mode, boolean say) {
        String day = today();
        int choice = wallPick;
        bg.execute(() -> {
            try {
                String[] pick = mode.equals("nature") ? natureToday() : null;
                // a photo's 1920 px version is made on first request, which can take longer than the usual timeout
                byte[] data = pick != null ? http(pick[0], 60_000) : http("https://www.bing.com" + bingImages(1).getJSONObject(0).getString("url"), 60_000);
                if (!saveWallpaper(data, mode, choice)) return;
                prefs.edit().putString("bingDay", day).apply(); // only a success counts: a failed try (network not up after wake) is retried
                if (say && pick != null) ui.post(() -> toast(pick[1]));
            } catch (Exception e) {
                android.util.Log.w("Bearacle", "daily wallpaper", e);
                ui.postDelayed(this::checkDaily, 150_000); // the network may still be coming up after the TV woke: try again, whether or not Home stays in front
            }
        });
    }

    /** Daily photo modes: fetch today's photo if the current one is older (retries every 2 min until it works). */
    void checkDaily() {
        long now = System.currentTimeMillis();
        String mode = prefs.getString("wall", "sun");
        if (!(mode.equals("nature") || mode.equals("bing")) || today().equals(prefs.getString("bingDay", "")) || now - wallTry < 120_000) return;
        wallTry = now;
        setDaily(mode, false);
    }

    // Wikimedia Commons "featured pictures": landscapes first, then birds and other wildlife. No account or key needed.
    static final String[] NATURE = {"landscapes", "mountains", "lakes", "beaches", "waterfalls", "forests", "sunsets", "nature",
            "birds_in_flight", "animals_in_flight", "Passeriformes", "Galliformes", "Anseriformes", "Cetacea", "Crocodilia", "Testudines", "Squamata"};

    /** Wide JPEGs of at least 1920 px from those categories, as {1920 px url, title}; kept on the TV for a month. */
    List<String[]> natureList() throws Exception {
        File cache = new File(getFilesDir(), "nature.txt");
        List<String[]> out = new ArrayList<>();
        if (cache.exists() && System.currentTimeMillis() - cache.lastModified() < 30L * 86_400_000) {
            for (String ln : new String(Files.readAllBytes(cache.toPath()), "UTF-8").split("\n")) {
                String[] p = ln.split("\t", 2);
                if (p.length == 2) out.add(p);
            }
            if (!out.isEmpty()) return out;
        }
        Map<String, String[]> found = new HashMap<>();
        for (String c : NATURE) {
            try {
                JSONObject pages = new JSONObject(new String(http("https://commons.wikimedia.org/w/api.php?action=query&format=json&generator=categorymembers"
                        + "&gcmtitle=Category:Featured_pictures_of_" + c + "&gcmtype=file&gcmlimit=500&prop=imageinfo&iiprop=url|size|mime&iiurlwidth=1920"), "UTF-8"))
                        .getJSONObject("query").getJSONObject("pages");
                for (Iterator<String> it = pages.keys(); it.hasNext(); ) {
                    JSONObject page = pages.getJSONObject(it.next());
                    JSONObject ii = page.getJSONArray("imageinfo").getJSONObject(0);
                    int w = ii.getInt("width"), h = ii.getInt("height");
                    if (!"image/jpeg".equals(ii.optString("mime")) || w < 1920 || w < h * 1.4 || w > h * 2.3) continue; // fills a TV screen
                    String title = page.getString("title").replaceFirst("^File:", "").replaceAll("\\.\\w+$", "").replace('_', ' ');
                    found.put(ii.getString("thumburl"), new String[]{ii.getString("thumburl"), title});
                }
            } catch (Exception ignored) { } // one category failing doesn't stop the rest
        }
        out.addAll(found.values());
        if (out.isEmpty()) throw new Exception("no nature photos");
        StringBuilder sb = new StringBuilder();
        for (String[] p : out) sb.append(p[0]).append('\t').append(p[1]).append('\n');
        Files.write(cache.toPath(), sb.toString().getBytes("UTF-8"));
        return out;
    }

    /** One photo per day: the same list order on every TV, shuffled once, walked one step a day (no repeats until it's used up). */
    String[] natureToday() throws Exception {
        List<String[]> l = natureList();
        l.sort((a, b) -> a[0].compareTo(b[0]));
        Collections.shuffle(l, new Random(7));
        long now = System.currentTimeMillis(), day = (now + TimeZone.getDefault().getOffset(now)) / 86_400_000L;
        return l.get((int) (day % l.size()));
    }

    JSONArray bingImages(int n) throws Exception {
        return new JSONObject(new String(http("https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=" + n + "&mkt=en-US")))
                .getJSONArray("images");
    }

    /** Background thread: store bytes as the wallpaper and show it. */
    boolean saveWallpaper(byte[] data, String mode, int pick) throws Exception {
        Bitmap bm = decode(data, 1920);
        if (bm == null) throw new Exception("bad image");
        if (pick != wallPick) return false; // something else was chosen meanwhile
        try (FileOutputStream out = new FileOutputStream(wallFile())) { out.write(data); }
        prefs.edit().putString("wall", mode).apply();
        ui.post(() -> { if (!testing()) showWall(new BitmapDrawable(getResources(), bm)); });
        return true;
    }

    void showWallpapers() {
        String readImages = Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_IMAGES : Manifest.permission.READ_EXTERNAL_STORAGE; // READ_MEDIA_IMAGES is new in Android 13
        if (checkSelfPermission(readImages) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{readImages}, 1);
        wallRow.removeAllViews();
        showOverlay(wallOverlay);
        updateCredit();

        DayPart d = now();
        View sun = wallTile("Time of day", null, -1);
        sun.setOnClickListener(v -> { pickDay("sun"); toast("Photos that follow the sun"); });
        loadThumb(sun, () -> {
            Photos.Photo p = photos(this).best(d);
            return p != null ? Files.readAllBytes(photos(this).file(p).toPath()) : valleyBytes(d);
        });
        View paint = artTile = wallTile("Art", null, -1);
        paint.setOnClickListener(v -> {
            if (testing() || !artMode()) { pickDay("art"); toast("Paintings that follow the sun. OK again: the next one"); }
            else if (loading == 0) { wallPick++; loadDay(false, true); fetchPhotos(); }
        });
        loadThumb(paint, this::artThumb);
        View valley = wallTile("Drawn valley", null, -1);
        valley.setOnClickListener(v -> { pickDay("valley"); toast("A drawn valley that follows the sun"); });
        loadThumb(valley, () -> valleyBytes(d));
        View nature = wallTile("Nature daily", null, -1);
        nature.setOnClickListener(v -> { wallPick++; prefs.edit().putBoolean("sunMoved", true).apply(); setDaily("nature", true); toast("Nature photo of the day"); });
        bg.execute(() -> {
            try { String[] n = natureToday(); loadThumb(nature, () -> http(n[0].replace("/1920px-", "/500px-"))); } catch (Exception ignored) { }
        });
        View daily = wallTile("Bing daily", null, -1);
        daily.setOnClickListener(v -> { wallPick++; setDaily("bing", false); toast("Bing photo of the day"); });
        for (int i = 0; i < GRADIENTS.length; i++) {
            int gi = i;
            View t = wallTile(null, gradient(i), -1);
            t.setOnClickListener(v -> {
                wallPick++;
                prefs.edit().putString("wall", "grad:" + gi).apply();
                showWall(gradient(gi));
            });
        }
        String use = prefs.getString("wall", "sun"); // starts on the one in use; which picture "file" was is not known
        View on = use.equals("art") ? paint : use.equals("valley") ? valley : use.equals("nature") ? nature : use.equals("bing") ? daily
                : use.startsWith("grad:") ? wallRow.getChildAt(5 + Integer.parseInt(use.substring(5)) % GRADIENTS.length) : sun;
        on.requestFocus();
        for (File f : localImages()) {
            View t = wallTile(f.getName(), null, -1);
            loadThumb(t, () -> Files.readAllBytes(f.toPath()));
            t.setOnClickListener(v -> {
                int pick = ++wallPick;
                bg.execute(() -> {
                    try { saveWallpaper(Files.readAllBytes(f.toPath()), "file", pick); } catch (Exception e) { ui.post(() -> toast("Can't read image")); }
                });
            });
        }
        bg.execute(() -> {
            try {
                JSONArray imgs = bingImages(8);
                ui.post(() -> {
                    View f = wallRow.getFocusedChild();
                    int was = f == null ? 0 : f.getLeft();
                    if (f != null) wallRow.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() { // these push the others to the right: the selected one stays where it is
                        @Override public boolean onPreDraw() {
                            wallRow.getViewTreeObserver().removeOnPreDrawListener(this);
                            View strip = findViewById(R.id.wallStrip);
                            if (f.getLeft() > was) strip.scrollTo(strip.getScrollX() + f.getLeft() - was, 0);
                            return true;
                        }
                    });
                    for (int i = 0; i < imgs.length(); i++) {
                        String url = "https://www.bing.com" + imgs.optJSONObject(i).optString("url");
                        View t = wallTile(i == 0 ? "Today" : null, null, 4 + i);
                        loadThumb(t, () -> http(url));
                        t.setOnClickListener(v -> {
                            int pick = ++wallPick;
                            bg.execute(() -> {
                                try { saveWallpaper(http(url), "file", pick); } catch (Exception e) { ui.post(() -> toast("Download failed")); }
                            });
                        });
                    }
                    loadThumb(daily, () -> http("https://www.bing.com" + imgs.optJSONObject(0).optString("url")));
                });
            } catch (Exception ignored) { }
        });
    }

    View artTile;

    /** The painting on the screen or the one that comes first; from the museum, small, while it is not saved. */
    byte[] artThumb() throws Exception {
        Art.Painting p = art(this).shown();
        File f = art(this).file(p);
        return f.exists() ? Files.readAllBytes(f.toPath()) : Photos.get(p.image.replace("/1920,1080/", "/640,360/"));
    }

    byte[] valleyBytes(DayPart d) throws Exception {
        try (InputStream in = getAssets().open("valley-" + DayPart.NAMES[d.part] + ".png")) { return readAll(in); }
    }

    /** Wallpaper screen: "Time of day", "Art" or "Drawn valley" chosen. */
    void pickDay(String mode) {
        wallPick++;
        testPart = -1; // a choice ends a test
        Photos.test = null;
        prefs.edit().putString("wall", mode).apply();
        loadDay(false);
        fetchPhotos();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (wallOverlay.getVisibility() == View.VISIBLE && r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED)
            showWallpapers();
    }

    List<File> localImages() {
        List<File> out = new ArrayList<>();
        File root = Environment.getExternalStorageDirectory();
        for (String dir : new String[]{"Wallpapers", "Pictures", "Download", "DCIM"}) {
            File[] fs = new File(root, dir).listFiles();
            if (fs == null) continue;
            for (File f : fs) {
                String n = f.getName().toLowerCase(Locale.ROOT);
                if (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")) out.add(f);
            }
        }
        return out;
    }

    View wallTile(String text, Drawable d, int at) {
        QuietTile t = new QuietTile(this, q, text == null ? "" : text);
        if (d != null) t.pic.setImageDrawable(d);
        quietPlace(t);
        wallRow.addView(t, at);
        return t;
    }

    interface Bytes { byte[] get() throws Exception; }

    /** Decodes src off the main thread into the tile's first child (an ImageView). */
    void loadThumb(View tile, Bytes src) {
        bg.execute(() -> {
            try {
                Bitmap bm = decode(src.get(), 320);
                ui.post(() -> ((ImageView) ((ViewGroup) tile).getChildAt(0)).setImageBitmap(bm));
            } catch (Exception ignored) { }
        });
    }

    // ---------- weather ----------

    /** Every half hour. After a failure: again on the next return to Home (back), or five minutes later while Home stays open. */
    void refreshWeather(boolean back) {
        long now = System.currentTimeMillis();
        if (Math.abs(now - weatherAt) < 30 * 60_000 || !back && Math.abs(now - weatherTry) < 5 * 60_000) return;
        weatherAt = weatherTry = now;
        bg.execute(() -> {
            try {
                JSONObject loc = new JSONObject(new String(http("http://ip-api.com/json/?fields=lat,lon")));
                JSONObject w = new JSONObject(new String(http(String.format(Locale.US,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code,is_day,precipitation,snowfall,wind_speed_10m,wind_gusts_10m"
                                + "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset&timezone=auto&forecast_days=1",
                        loc.getDouble("lat"), loc.getDouble("lon")))));
                saveSun(w);
                JSONObject c = w.getJSONObject("current");
                JSONObject d = w.getJSONObject("daily");
                String s = wx(c.getInt("weather_code")) + "  " + Math.round(c.getDouble("temperature_2m")) + "°C  (H "
                        + Math.round(d.getJSONArray("temperature_2m_max").getDouble(0)) + "° / L "
                        + Math.round(d.getJSONArray("temperature_2m_min").getDouble(0)) + "°)";
                int code = c.getInt("weather_code");
                boolean isDay = c.optInt("is_day", 1) == 1;
                float wind = (float) c.optDouble("wind_speed_10m"), gust = (float) c.optDouble("wind_gusts_10m"); // NaN when missing
                long got = System.currentTimeMillis();
                prefs.edit().putString("wxText", s).putInt("wxCode", code).putBoolean("wxDay", isDay).putLong("wxAt", got).putFloat("wxWind", wind).putFloat("wxGust", gust).apply();
                ui.post(() -> { weatherText = s; wxCode = code; wxDay = isDay; wxAt = got; wxWind = wind; wxGust = gust; qClock.weather(shortWeather(s), code, isDay); weatherScene(); followSun(false); });
            } catch (Exception e) {
                android.util.Log.w("Bearacle", "weather", e);
                weatherAt = 0; // retry on next resume
            }
        });
    }

    /** Keeps the last good sun times. The place is guessed from the internet address, so a reply for another time zone (a VPN) is ignored. */
    void saveSun(JSONObject w) {
        try {
            int offset = w.getInt("utc_offset_seconds");
            if (offset * 1000L != TimeZone.getDefault().getOffset(System.currentTimeMillis())) return;
            JSONObject d = w.getJSONObject("daily");
            long rise = DayPart.epoch(d.getJSONArray("sunrise").getString(0), offset), set = DayPart.epoch(d.getJSONArray("sunset").getString(0), offset);
            if (DayPart.usable(rise, set)) prefs.edit().putLong("sunRise", rise).putLong("sunSet", set).apply();
        } catch (Exception e) {
            android.util.Log.w("BruceDay", "sun times", e); // the weather itself still shows
        }
    }

    static String wx(int c) {
        if (c == 0) return "☀️ Clear";
        if (c <= 2) return "🌤️ Partly cloudy";
        if (c == 3) return "☁️ Cloudy";
        if (c <= 48) return "🌫️ Fog";
        if (c <= 57) return "🌦️ Drizzle";
        if (c <= 67) return "🌧️ Rain";
        if (c <= 77) return "❄️ Snow";
        if (c <= 82) return "🌦️ Showers";
        if (c <= 86) return "🌨️ Snow showers";
        return "⛈️ Thunderstorm";
    }

    // ---------- Control Center > Home screen ----------
    boolean showHints() { return prefs.getBoolean("showHints", true); }

    /** "Show tips under the apps". */
    void applyHints() { homeHint.setVisibility(showHints() ? View.VISIBLE : View.GONE); }

    boolean showInputsButton() { return prefs.getBoolean("showInputsBtn", true); }

    void applyButtons() {
        qTop.show(R.id.actInputs, showInputsButton());
        placeClock();
    }

    // ---------- network ----------
    String netName() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc != null) return nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "Ethernet" : "Connected";
        } catch (Exception ignored) { }
        return "Not connected";
    }

    void updateNet() {
        findViewById(R.id.statusPill).setContentDescription(netName());
        qTop.invalidate();
    }

    // ---------- helpers ----------

    void click(int id, View.OnClickListener l) { findViewById(id).setOnClickListener(l); }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_DOWN)
            backFresh = e.getRepeatCount() == 0 && e.getEventTime() - homeAt > 1000; // a held Back repeats
        if (browse.key(e)) return true;
        if (moving != null && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_DPAD_UP
                || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) { // reorder mode owns the d-pad
                if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER) endMove();
                else if (moveFrom >= 0) moveInApps(code);
                else if (code == KeyEvent.KEYCODE_DPAD_LEFT) moveFav(-1);
                else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) moveFav(1);
            }
            return true;
        }
        if (slide.key(e)) return true;
        return super.dispatchKeyEvent(e);
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    int px(int dp) { return Math.round(dp * getResources().getDisplayMetrics().density); }

    static String today() { return new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date()); }

    static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return out.toByteArray();
    }

    static byte[] http(String url) throws Exception { return http(url, 15000); }

    static byte[] http(String url, int readTimeout) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(readTimeout);
        c.setRequestProperty("User-Agent", "BruceTV/2.0");
        try (InputStream in = c.getInputStream()) { return readAll(in); }
        finally { c.disconnect(); }
    }

    /** Decode with power-of-two downsampling so the width stays >= maxW (saves RAM on this 2 GB TV). */
    static Bitmap decode(byte[] b, int maxW) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        int s = 1;
        while (o.outWidth / (s * 2) >= maxW) s *= 2;
        o.inSampleSize = s;
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(b, 0, b.length, o);
    }
}
