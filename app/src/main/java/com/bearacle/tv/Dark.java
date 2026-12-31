package com.bearacle.tv;

import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;

/** The dark look (design.md, "Dark look"): its colors and the shade over the picture. */
final class Dark {
    static final int TEXT = 0xFFB3AB9D, SUB = 0xFF9A9285, FILL = 0xFF26272A, RIM = 0xFFB3AB9D, INK = 0xFFD3CBBE,
            LINE = 0x1FD8CDBB, GOOD = 0xFF7FA37A, BAD = 0xFFC9776B;
    static final float SHADE = 0.82f; // over the picture until it has been read: never start bright

    private Dark() { }

    /** How black the layer over a picture must be, from a small copy of it: dark enough on the whole, and darker still when it is bright behind the clock (parts of the screen; null = the corner). */
    static float shade(Bitmap b, boolean night, android.graphics.RectF clock) {
        float w = Math.max(.01f, MainActivity.luma(b, 0, 0, 1, 1)), c = Math.max(.01f, clock == null ? MainActivity.luma(b, .05f, .05f, .34f, .42f)
                : MainActivity.luma(b, clock.left, clock.top, clock.right, clock.bottom));
        return Math.max(.45f, Math.min(SHADE, Math.max(1 - (night ? .12f : .15f) / w, 1 - .17f / c)));
    }

    static ColorStateList ink(int selected, int normal) {
        return new ColorStateList(new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_selected}, {}}, new int[]{selected, selected, normal});
    }

    static void field(EditText e) {
        e.setTextColor(TEXT);
        e.setHintTextColor(SUB);
        e.setBackgroundTintList(ColorStateList.valueOf(RIM));
        e.setImeOptions(EditorInfo.IME_FLAG_NO_FULLSCREEN); // some keyboards else cover the screen with a white page
    }
}
