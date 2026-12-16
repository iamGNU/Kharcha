package app.fin.sms;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The app's palette and the handful of building blocks every screen is made of. */
final class Ui {
    private final Context c;
    final boolean night;
    final int bg, surface, text, muted, line, accent, onAccent, danger, good, tint;
    /** Status text for "needs attention" (amber, readable as text on both backgrounds). Always with words. */
    final int warn;
    /**
     * Chart colours, checked for colour-blind separation (dataviz validator) in the pairs they're drawn in:
     * these first three hues pass in every pair, so the month ring (aqua, orange, blue) and the asset donut
     * (blue, orange, aqua, grey for gold) stay apart whichever slices are missing. Planned parts (still to set
     * aside, bills due) reuse their colour with stripes rather than adding a fourth hue.
     * grey: a neutral for "Old dues" in the month ring. No fourth hue clears every pair, so it's a grey,
     * checked against the three hues in both modes (normal-vision ΔE ≥ 15.7, colour-blind ΔE ≥ 12.5, 3:1 on the card).
     */
    final int blue, orange, aqua, yellow, magenta, soft, grey;

    Ui(Context c) {
        this.c = c;
        night = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bg = night ? 0xFF0D1117 : 0xFFF6F7F9;
        surface = night ? 0xFF161B22 : 0xFFFFFFFF;
        text = night ? 0xFFE6EDF3 : 0xFF1B1F24;
        muted = night ? 0xFF8B949E : 0xFF6A737D;
        line = night ? 0xFF30363D : 0xFFE3E6EA;
        accent = night ? 0xFF4493F8 : 0xFF1F6FEB;
        onAccent = Color.WHITE;
        danger = night ? 0xFFF85149 : 0xFFCF222E;
        good = night ? 0xFF3FB950 : 0xFF1A7F37;
        warn = night ? 0xFFD29922 : 0xFF9A6700;
        tint = night ? 0xFF15233A : 0xFFEAF1FE;
        blue = night ? 0xFF338CED : 0xFF257DE0;
        orange = night ? 0xFFE76624 : 0xFFF47230;
        aqua = night ? 0xFF00A888 : 0xFF00B894;
        yellow = night ? 0xFFD28E05 : 0xFFF2A600;
        magenta = night ? 0xFFE24D8B : 0xFFEE7FAC;
        soft = night ? 0xFF21262D : 0xFFF0F2F5;
        grey = night ? 0xFF656C76 : 0xFF6A737D;
    }

    /** The same colour, see-through: a is 0-255. */
    static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }

    int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    TextView tv(String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    static <T extends TextView> T medium(T t) {
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    TextView big(String s) {
        TextView t = tv(s, 40, text);
        t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        return t;
    }

    /** Small grey heading above a group of rows. */
    TextView label(String s) {
        TextView t = tv(s, 13, muted);
        t.setPadding(0, dp(24), 0, dp(6));
        return t;
    }

    TextView link(String s) {
        TextView t = tv(s, 15, accent);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(12), dp(14), dp(12));
        t.setBackground(ripple(Color.TRANSPARENT, dp(10)));
        t.setClickable(true);
        return t;
    }

    TextView primary(String s) {
        TextView t = medium(tv(s, 16, onAccent));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(52));
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        t.setBackground(ripple(accent, dp(14)));
        t.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(16);
        t.setLayoutParams(lp);
        return t;
    }

    TextView secondary(String s) {
        TextView t = primary(s);
        t.setTextColor(text);
        t.setBackground(pressable(surface, dp(14), line));
        return t;
    }

    TextView chip(String s) {
        TextView t = tv(s, 14, text);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setMinHeight(dp(40));
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        t.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        styleChip(t, false);
        return t;
    }

    void styleChip(TextView t, boolean on) {
        t.setTextColor(on ? onAccent : text);
        t.setBackground(on ? ripple(accent, dp(20)) : pressable(surface, dp(20), line));
    }

    EditText field(String hint) {
        EditText e = new EditText(c);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setHint(hint);
        e.setHintTextColor(muted);
        e.setTextColor(text);
        e.setMinHeight(dp(50));
        e.setPadding(dp(14), dp(10), dp(14), dp(10));
        e.setBackground(rounded(surface, dp(12), line));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        e.setLayoutParams(lp);
        return e;
    }

    /** A rounded white card with a hairline border. */
    LinearLayout card() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(14), dp(16), dp(14));
        l.setBackground(pressable(surface, dp(16), line));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        l.setLayoutParams(lp);
        return l;
    }

    LinearLayout hrow() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBaselineAligned(false);   // otherwise buttons in a row get shifted down and clipped
        return l;
    }

    LinearLayout vcol() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, -2, w);
    }

    View divider() {
        View v = new View(c);
        v.setBackgroundColor(line);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.7f))));
        return v;
    }

    GradientDrawable rounded(int fill, float radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    RippleDrawable ripple(int fill, int radius) {
        GradientDrawable mask = rounded(Color.WHITE, radius, 0);
        int rippleColor = fill == Color.TRANSPARENT ? (muted & 0x00FFFFFF) | 0x33000000 : 0x40FFFFFF;
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                fill == Color.TRANSPARENT ? null : rounded(fill, radius, 0), mask);
    }

    Drawable pressable(int fill, int radius, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf((muted & 0x00FFFFFF) | 0x26000000),
                rounded(fill, radius, stroke), rounded(Color.WHITE, radius, 0));
    }
}
