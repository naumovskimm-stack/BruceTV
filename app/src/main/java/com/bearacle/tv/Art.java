package com.bearacle.tv;

import android.content.SharedPreferences;
import android.graphics.Color;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** The "Art" wallpapers: 30 paintings of the National Gallery of Art, each with a clock of its own (assets/art, design.md "Art wallpapers"). Fetched and kept like the photos, in a folder of their own. */
final class Art extends Photos {
    /** All numbers are pixels of a 1920 wide screen. */
    static final class Painting extends Photo {
        String year, sheet, sheetDark, font, fontLicense;
        int w, h, cw, p, gap; // of a digit; cw = of the colon; p = room around each for its shadow
        boolean center;       // the clock; else its left edge stays
        boolean dateCenter;
        float[] two;          // the date and the weather on two lines, or null
        float mul;            // dark look: how bright the digits are
        int dateInk, buttonInk;
        float clockShade, dateShade, buttonShade, shade; // shade = dark look, over the whole picture
        final QuietClock.Place place = new QuietClock.Place();
        final QuietClock.Spot spot = new QuietClock.Spot(place, place);

        float wide() { return 4 * w + cw + 4 * gap; }
    }

    private final List<Painting> all = new ArrayList<>(); // in the order they are shown
    private final List<Painting> seen = new ArrayList<>(); // of this round, the one on the screen last
    private final SharedPreferences prefs;
    private long at; // the part of the day the last one was chosen for

    Art(String json, File dir, SharedPreferences prefs) throws Exception {
        super(dir);
        this.prefs = prefs;
        JSONArray a = new JSONArray(json);
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i), c = o.getJSONObject("clock"), d = o.getJSONObject("date"), l = o.getJSONObject("light"), f = o.getJSONObject("font");
            Painting p = new Painting();
            p.id = o.getString("id");
            p.title = o.getString("title");
            p.by = o.getString("by");
            p.year = o.getString("year");
            p.source = o.getString("source");
            p.license = o.getString("license");
            p.licenseUrl = o.getString("licenseUrl");
            p.page = o.getString("page");
            p.image = o.getString("image");
            p.sheet = o.getString("sheet");
            p.sheetDark = o.isNull("sheetDark") ? null : o.getString("sheetDark");
            p.mul = (float) o.getDouble("digitsDarkMul");
            p.w = c.getInt("w");
            p.h = c.getInt("h");
            p.cw = c.getInt("cw");
            p.p = c.getInt("p");
            p.gap = c.getInt("gap");
            p.center = c.getString("align").equals("center");
            p.place.id = p.id;
            p.place.art = p;
            p.place.x = c.getInt("x");
            p.place.y = c.getInt("y");
            p.place.size = p.h;
            p.place.dateX = d.getInt("x");
            p.place.dateY = d.getInt("y");
            p.dateCenter = d.getString("align").equals("center");
            if (!d.isNull("twoLinesY")) p.two = new float[]{d.getJSONArray("twoLinesY").getInt(0), d.getJSONArray("twoLinesY").getInt(1)};
            p.dateInk = Color.parseColor(l.getString("dateInk"));
            p.buttonInk = Color.parseColor(l.getString("buttonInk"));
            p.clockShade = (float) l.getDouble("clockShade");
            p.dateShade = (float) l.getDouble("dateShade");
            p.buttonShade = (float) l.getDouble("buttonShade");
            p.shade = (float) o.getJSONObject("dark").getDouble("pictureShade");
            p.font = f.getString("name");
            p.fontLicense = f.isNull("license") ? null : f.getString("license");
            all.add(p);
        }
        Collections.shuffle(all, new Random(SEED)); // always the same order; no painter twice in a row
        at = prefs.getLong("artSlot", -1);
        for (String id : prefs.getString("artSeen", "").split(",")) for (Painting p : all) if (p.id.equals(id) && !seen.contains(p)) seen.add(p);
    }

    private static final int SEED = 3;

    private boolean saved(Painting p) { return file(p).exists(); }

    /** The painting for this part of the day (its number, DayPart.slot()), or another one now (next). Every one comes once before any comes again.
     *  Without the internet: a saved one, the one that was not seen for longest; null when there is none. */
    synchronized Painting pick(long slot, boolean next) {
        if (MainActivity.testing() && test != null) for (Painting p : all) if (p.id.equals(test)) return saved(p) ? p : null;
        Painting on = seen.isEmpty() ? null : seen.get(seen.size() - 1), n = null;
        if (on != null && saved(on) && slot == at && !next) return on;
        if (seen.size() == all.size()) seen.clear();
        for (Painting p : all) if (n == null && p != on && !seen.contains(p) && saved(p)) n = p;
        for (Painting p : seen) if (n == null && p != on && saved(p)) n = p;
        if (n == null && on != null && saved(on)) n = on;
        if (n == null) return null;
        on(n, slot);
        return n;
    }

    private void on(Painting n, long slot) {
        seen.remove(n);
        seen.add(n);
        at = slot;
        List<String> ids = new ArrayList<>();
        for (Painting p : seen) ids.add(p.id);
        prefs.edit().putLong("artSlot", at).putString("artSeen", TextUtils.join(",", ids)).apply();
    }

    /** OK while browsing: this one counts as seen, those that were only passed do not. */
    @Override synchronized void keep(Photo p, long slot) {
        if (MainActivity.testing() && test != null) { test = p.id; return; }
        if (seen.size() == all.size()) seen.clear();
        on((Painting) p, slot);
    }

    @Override List<? extends Photo> ring(int part) { return all; }

    /** The one on the screen, or the first one that will be. */
    synchronized Painting shown() { return seen.isEmpty() ? all.get(0) : seen.get(seen.size() - 1); }

    /** All of them, the next ones first: together they are small (18 MB). */
    private synchronized List<Photo> wanted() {
        List<Photo> l = new ArrayList<>();
        if (MainActivity.testing()) for (Painting p : all) if (p.id.equals(test)) l.add(p);
        for (Painting p : all) if (!l.contains(p) && !seen.contains(p)) l.add(p);
        for (Painting p : all) if (!l.contains(p)) l.add(p);
        return l;
    }

    void fetch(Runnable saved) {
        boolean none = true;
        for (Painting p : all) none &= !saved(p);
        fetch(wanted(), none ? 0 : startDelay, saved); // the very first one is waited for
    }
}
