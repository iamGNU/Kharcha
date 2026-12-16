package app.fin.sms;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.IntConsumer;

/**
 * Pictures instead of rows of numbers: rings, bars, the step path, icons and date tiles.
 * Plain Canvas drawing, no libraries. Colours come from Ui (see the note there on how they were checked).
 */
final class Gfx {
    private final Context c;
    private final Ui u;

    Gfx(Context c, Ui u) {
        this.c = c;
        this.u = u;
    }

    // ================================================================ icons

    /**
     * Emoji for a category: the first row with a matching word wins. Keywords of 3 letters or fewer must be the
     * whole word ("car" isn't "card"); longer ones match the start of a word ("grocer" matches "groceries").
     * Only emoji from Unicode 12 or older, so they draw on Android 10.
     */
    private static final String[][] CATEGORY = {
            {"🛒", "grocer", "kirana", "vegetable", "fruit", "supermarket", "blinkit", "zepto", "bigbasket", "instamart", "dmart", "milk"},
            {"☕", "coffee", "chai", "cafe", "tea"},
            {"🍺", "alcohol", "drinks", "beer", "bar", "pub", "wine"},
            {"🍲", "food", "eat", "eating", "restaurant", "dining", "swiggy", "zomato", "lunch", "dinner", "breakfast",
                    "snack", "meal", "tiffin", "canteen"},
            {"🏠", "rent", "house", "home", "maintenance", "society", "furniture"},
            {"⛽", "fuel", "petrol", "diesel", "cng"},
            {"✈️", "flight", "flights", "air", "airline"},
            {"🧳", "trip", "holiday", "vacation", "hotel", "stay", "tour"},
            {"🚕", "travel", "transport", "cab", "taxi", "uber", "ola", "auto", "metro", "bus", "train", "commute",
                    "rapido", "parking", "toll"},
            {"🚗", "car", "vehicle", "bike", "scooter", "servicing"},
            {"🛍️", "shopping", "clothes", "clothing", "amazon", "flipkart", "myntra", "shoes", "fashion"},
            {"📶", "internet", "wifi", "broadband", "fiber", "fibre"},
            {"📱", "phone", "mobile", "recharge"},
            {"🔁", "subscription", "subscriptions", "spotify", "netflix", "prime", "youtube", "hotstar", "ott"},
            {"💡", "electricity", "power", "bill", "bills", "utilities", "utility", "water", "gas", "cylinder"},
            {"🎬", "fun", "entertainment", "movie", "movies", "cinema", "party", "outing", "games", "gaming", "concert"},
            {"💊", "health", "medical", "medicine", "medicines", "doctor", "pharmacy", "hospital", "clinic", "dental"},
            {"💪", "gym", "fitness", "sport", "sports", "yoga"},
            {"📚", "education", "book", "books", "course", "fees", "school", "college", "tuition", "learning"},
            {"🎁", "gift", "gifts", "wedding", "festival", "diwali"},
            {"💼", "salary", "wage", "wages", "bonus", "payroll", "stipend", "pay"},
            {"🏦", "interest", "dividend", "dividends", "bank"},
            {"💸", "refund", "refunds", "cashback", "reimbursement"},
            {"💻", "freelance", "business", "client", "consulting", "software", "laptop"},
            {"👪", "family", "parents", "mom", "dad", "mother", "father", "home support"},
            {"💇", "salon", "haircut", "grooming", "beauty", "personal care", "spa"},
            {"🛡️", "insurance", "premium", "policy"},
            {"🧾", "emi", "emis", "loan", "loans", "tax", "taxes", "fine", "fee"},
            {"📈", "invest", "investment", "investments", "sip", "sips", "mutual", "stocks", "shares"},
            {"🤝", "donation", "donations", "charity", "lent", "borrowed"},
            {"🐾", "pet", "pets", "dog", "vet"},
            {"🧸", "kid", "kids", "child", "children", "baby", "toy", "toys"},
    };

    /** An emoji for this category, or null (then the avatar shows its first letter). */
    static String categoryEmoji(String category) {
        if (category == null || category.isEmpty()) return null;
        String low = category.toLowerCase(Locale.ROOT);
        String[] words = low.split("[^\\p{L}\\p{N}]+");
        for (String[] row : CATEGORY) {
            for (int i = 1; i < row.length; i++) {
                String k = row[i];
                if (k.contains(" ")) {
                    if (low.contains(k)) return row[0];
                    continue;
                }
                for (String w : words) {
                    if (k.length() <= 3 ? w.equals(k) : w.startsWith(k)) return row[0];
                }
            }
        }
        return null;
    }

    static String accountEmoji(String type) {
        switch (type == null ? "" : type.toLowerCase(Locale.ROOT)) {
            case "bank": return "🏦";
            case "cash": return "💵";
            case "card": return "💳";
            case "wallet": return "👛";
            case "savings": return "🐷";
            case "loan": return "🧾";
            case "receivable": return "🤝";
            case "fd": return "🔒";
            case "stocks": return "📊";
            case "ppf": case "epf": case "nps": return "🏛️";
            case "gold": return "💰";
            case "mf": case "investment": return "📈";
            default: return "💰";
        }
    }

    static String policyEmoji(String type) {
        switch (type == null ? "" : type) {
            case "health": return "🩺";
            case "term": case "life": return "🛡️";
            case "vehicle": return "🚗";
            case "home": return "🏠";
            case "travel": return "✈️";
            default: return "📄";
        }
    }

    static String recEmoji(String kind) {
        switch (kind == null ? "" : kind) {
            case "sip": return "📈";
            case "rd": return "🐷";
            case "emi": return "🧾";
            case "premium": return "🛡️";
            case "bill": return "💡";
            case "subscription": return "🔁";
            case "income": return "💼";
            default: return "🔁";
        }
    }

    /** The money plan's steps. */
    static String stepEmoji(String key) {
        switch (key) {
            case "starter": return "🌱";
            case "health": return "🩺";
            case "term": return "🛡️";
            case "debt": return "💳";
            case "full": return "☂️";
            case "invest": return "📈";
            case "goal": return "🎯";
            case "freedom": return "🏝️";
            default: return "🎯";
        }
    }

    /** A round icon: the emoji, or the name's first letter when there is none. */
    TextView avatar(String emoji, String name, int sizeDp) {
        TextView t = new TextView(c);
        boolean letter = emoji == null;
        String initial = name == null || name.trim().isEmpty() ? "?" : name.trim().substring(0, 1).toUpperCase(Locale.ROOT);
        t.setText(letter ? initial : emoji);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp * (letter ? 0.4f : 0.46f));
        t.setTextColor(u.muted);
        if (letter) Ui.medium(t);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setBackground(u.rounded(u.soft, u.dp(sizeDp / 2f), 0));
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u.dp(sizeDp), u.dp(sizeDp));
        lp.rightMargin = u.dp(12);
        t.setLayoutParams(lp);
        return t;
    }

    /** A small calendar page: "DEC" over "25". */
    View dateTile(String iso, boolean alert) {
        LocalDate d = Wealth.date(iso);
        LinearLayout v = u.vcol();
        v.setGravity(Gravity.CENTER);
        v.setBackground(u.rounded(u.soft, u.dp(12), 0));
        TextView m = Ui.medium(u.tv(d.getMonth().getDisplayName(TextStyle.SHORT, Locale.getDefault()).toUpperCase(Locale.getDefault()),
                10, alert ? u.danger : u.muted));
        m.setIncludeFontPadding(false);
        v.addView(m);
        TextView day = Ui.medium(u.tv(String.valueOf(d.getDayOfMonth()), 17, alert ? u.danger : u.text));
        day.setIncludeFontPadding(false);
        day.setPadding(0, u.dp(2), 0, 0);
        v.addView(day);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u.dp(44), u.dp(46));
        lp.rightMargin = u.dp(12);
        v.setLayoutParams(lp);
        return v;
    }

    // ================================================================ rings

    /**
     * One slice of a ring. Striped: planned but not done yet (still to set aside, bills due).
     * Track: drawn in the empty ring's grey, for money that isn't anywhere (see the Home ring).
     */
    static final class Seg {
        final double value;
        final int color;
        final boolean striped;
        final String label;
        boolean track;
        /** What the slice is about, for whoever drew it (e.g. a key to look up its explanation). */
        Object tag;

        Seg(String label, double value, int color, boolean striped) {
            this.label = label;
            this.value = value;
            this.color = color;
            this.striped = striped;
        }

        Seg track() { track = true; return this; }

        Seg tag(Object t) { tag = t; return this; }
    }

    /**
     * A ring of slices clockwise from the top, with a 2dp gap between them. of: the whole ring's worth
     * (0 means the slices add up to the whole); what's left over shows as the grey track.
     */
    View ring(List<Seg> segs, double of, int sizeDp, float thickDp, View center) {
        FrameLayout box = new FrameLayout(c);
        box.addView(new RingView(segs, of, thickDp), new FrameLayout.LayoutParams(-1, -1));
        if (center != null) box.addView(center, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        box.setLayoutParams(new LinearLayout.LayoutParams(u.dp(sizeDp), u.dp(sizeDp)));
        return box;
    }

    /** The ring itself. With a tap listener, a tap on a slice reports its index; a tap in the middle reports -1. */
    final class RingView extends View {
        private final List<Seg> segs;
        private final double of;
        private final float thickDp;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] starts, sweeps;
        int picked = -1;
        IntConsumer onTap;
        private float downX, downY;

        RingView(List<Seg> segs, double of, float thickDp) {
            super(c);
            this.segs = segs;
            this.of = of;
            this.thickDp = thickDp;
            starts = new float[segs.size()];
            sweeps = new float[segs.size()];
        }

        void pick(int i) {
            picked = i;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float size = Math.min(getWidth(), getHeight());
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float ro = size / 2f - 1, ri = ro - u.dp(thickDp);
            double sum = 0;
            int shown = 0;
            for (Seg s : segs) if (s.value > 0) { sum += s.value; shown++; }
            double whole = Math.max(of, sum);
            p.setPathEffect(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(u.line);
            if (whole <= 0 || sum < whole) cv.drawPath(sector(cx, cy, ro, ri, 0, 360), p);
            if (whole <= 0) return;
            float gap = shown > 1 || sum < whole ? (float) (u.dp(2) / (Math.PI * (ro + ri)) * 360) : 0;
            float angle = -90;
            for (int i = 0; i < segs.size(); i++) {
                Seg s = segs.get(i);
                sweeps[i] = 0;
                if (s.value <= 0) continue;
                float sweep = (float) (s.value / whole * 360);
                starts[i] = angle;
                sweeps[i] = sweep;
                float drawn = Math.max(0.8f, sweep - gap);
                if (sweep - gap < 0.8f && gap > 0) drawn = Math.max(0.8f, sweep * 0.6f);
                boolean faded = picked >= 0 && picked != i;
                int color = s.track ? (u.night ? 0xFF484F58 : 0xFFD0D7DE) : s.color;
                if (faded) color = Ui.alpha(color, u.night ? 70 : 60);
                fill(cv, p, sector(cx, cy, ro, ri, angle + (sweep - drawn) / 2, drawn), color, s.striped && !faded,
                        getWidth(), getHeight());
                angle += sweep;
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (onTap == null) return false;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getX();
                    downY = e.getY();
                    return true;
                case MotionEvent.ACTION_UP: {
                    if (Math.hypot(e.getX() - downX, e.getY() - downY) > u.dp(12)) return true;
                    float cx = getWidth() / 2f, cy = getHeight() / 2f;
                    float ro = Math.min(getWidth(), getHeight()) / 2f, ri = ro - u.dp(thickDp);
                    double r = Math.hypot(e.getX() - cx, e.getY() - cy);
                    int hit = -1;
                    if (r >= ri - u.dp(14)) {                     // a generous ring: easier than the slice itself
                        double a = Math.toDegrees(Math.atan2(e.getY() - cy, e.getX() - cx));
                        if (a < -90) a += 360;
                        for (int i = 0; i < segs.size(); i++) {
                            if (sweeps[i] > 0 && a >= starts[i] && a < starts[i] + sweeps[i]) hit = i;
                        }
                        if (hit < 0) return true;                 // the empty track: nothing to say
                    }
                    onTap.accept(hit);
                    performClick();
                    return true;
                }
                default:
                    return true;
            }
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }
    }

    /**
     * A ring with its key beside it, both tappable. Picking a slice (on the ring or its key row) fades the
     * others, puts centerFor(slice) in the middle and marks its row; picking it again, or the middle, goes back.
     * Only slices worth more than zero are drawn and listed. onPick hears every change (null: back to normal).
     */
    LinearLayout donut(List<Seg> all, int sizeDp, float thickDp, View center, Function<Seg, View> centerFor,
                       Function<Seg, String> keyText, java.util.function.Consumer<Seg> onPick) {
        List<Seg> segs = new ArrayList<>();
        for (Seg s : all) if (s.value > 0) segs.add(s);
        LinearLayout row = u.hrow();
        FrameLayout box = new FrameLayout(c);
        RingView ring = new RingView(segs, 0, thickDp);
        box.addView(ring, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout middle = new FrameLayout(c);
        middle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (center != null) middle.addView(center);
        box.addView(middle, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        box.setLayoutParams(new LinearLayout.LayoutParams(u.dp(sizeDp), u.dp(sizeDp)));
        row.addView(box);
        LinearLayout key = u.vcol();
        key.setPadding(u.dp(12), 0, 0, 0);
        List<View> rows = new ArrayList<>();
        IntConsumer pick = i -> {
            int now = i == ring.picked ? -1 : i;
            ring.pick(now);
            middle.removeAllViews();
            View mid = now < 0 ? center : centerFor.apply(segs.get(now));
            if (mid != null) {
                if (mid.getParent() != null) ((android.view.ViewGroup) mid.getParent()).removeView(mid);
                middle.addView(mid);
            }
            for (int k = 0; k < rows.size(); k++) {
                rows.get(k).setSelected(k == now);
                rows.get(k).setBackground(u.ripple(k == now ? u.soft : android.graphics.Color.TRANSPARENT, u.dp(8)));
            }
            if (onPick != null) onPick.accept(now < 0 ? null : segs.get(now));
        };
        ring.onTap = i -> pick.accept(i < 0 ? ring.picked : i);
        StringBuilder desc = new StringBuilder();
        for (int i = 0; i < segs.size(); i++) {
            Seg s = segs.get(i);
            final int idx = i;
            View r = keyRow(s, keyText.apply(s));
            r.setPadding(u.dp(6), u.dp(6), u.dp(6), u.dp(6));
            r.setBackground(u.ripple(android.graphics.Color.TRANSPARENT, u.dp(8)));
            r.setClickable(true);
            r.setOnClickListener(v -> pick.accept(idx));
            r.setContentDescription(s.label + ", " + keyText.apply(s) + ". Shows more");
            key.addView(r);
            rows.add(r);
            desc.append(s.label).append(' ').append(keyText.apply(s)).append(i + 1 < segs.size() ? ", " : "");
        }
        ring.setContentDescription(desc.toString());
        ring.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);   // the key rows say it, one by one
        row.addView(key, Ui.weight(1));
        return row;
    }

    /** A colour key: a little square, solid or striped like its slice. */
    View swatch(int color, boolean striped) { return swatch(color, striped, false); }

    View swatch(int color, boolean striped, boolean track) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        View v = new View(c) {
            @Override
            protected void onDraw(Canvas cv) {
                Path path = new Path();
                path.addRoundRect(new RectF(0, 0, getWidth(), getHeight()), u.dp(3), u.dp(3), Path.Direction.CW);
                fill(cv, p, path, track ? (u.night ? 0xFF484F58 : 0xFFD0D7DE) : color, striped, getWidth(), getHeight());
                if (track) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1, u.dp(1)));
                    p.setColor(u.muted);
                    float h = u.dp(0.5f);
                    cv.drawRoundRect(new RectF(h, h, getWidth() - h, getHeight() - h), u.dp(3), u.dp(3), p);
                    p.setStyle(Paint.Style.FILL);
                }
            }
        };
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u.dp(12), u.dp(12));
        lp.rightMargin = u.dp(10);
        v.setLayoutParams(lp);
        return v;
    }

    /** A key row: swatch, what it is, how much. Text stays in the text colours; the swatch carries the colour. */
    View keyRow(Seg s, String amount) {
        LinearLayout r = u.hrow();
        r.setPadding(0, u.dp(5), 0, u.dp(5));
        r.addView(swatch(s.color, s.striped, s.track));
        TextView name = u.tv(s.label, 14, u.text);
        name.setSingleLine(true);
        r.addView(name, Ui.weight(1));
        TextView v = u.tv(amount, 14, u.muted);
        v.setPadding(u.dp(8), 0, 0, 0);
        r.addView(v);
        return r;
    }

    private void fill(Canvas cv, Paint p, Path path, int color, boolean striped, int w, int h) {
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
        if (!striped) {
            p.setColor(color);
            cv.drawPath(path, p);
            return;
        }
        p.setColor(Ui.alpha(color, u.night ? 70 : 60));
        cv.drawPath(path, p);
        cv.save();
        cv.clipPath(path);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(u.dp(1.6f));
        p.setColor(color);
        float step = u.dp(5);
        for (float x = -h; x < w + h; x += step) cv.drawLine(x, h, x + h, 0, p);
        cv.restore();
        p.setStyle(Paint.Style.FILL);
    }

    private static Path sector(float cx, float cy, float ro, float ri, float start, float sweep) {
        Path p = new Path();
        if (sweep >= 359.9f) {
            p.setFillType(Path.FillType.EVEN_ODD);
            p.addCircle(cx, cy, ro, Path.Direction.CW);
            p.addCircle(cx, cy, ri, Path.Direction.CW);
            return p;
        }
        p.arcTo(new RectF(cx - ro, cy - ro, cx + ro, cy + ro), start, sweep, true);
        p.arcTo(new RectF(cx - ri, cy - ri, cx + ri, cy + ri), start + sweep, -sweep, false);
        p.close();
        return p;
    }

    /** Text lines stacked in the middle of a ring. */
    LinearLayout centerText(String top, String big, int bigColor, String bottom) {
        LinearLayout v = u.vcol();
        v.setGravity(Gravity.CENTER_HORIZONTAL);
        if (top != null) {
            TextView t = u.tv(top, 12, u.muted);
            t.setGravity(Gravity.CENTER);
            v.addView(t);
        }
        TextView b = u.tv(big, 24, bigColor);
        b.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setPadding(0, u.dp(2), 0, u.dp(2));
        v.addView(b);
        if (bottom != null) {
            TextView t = u.tv(bottom, 12, u.muted);
            t.setGravity(Gravity.CENTER);
            v.addView(t);
        }
        return v;
    }

    // ================================================================ bars by month

    /**
     * One bar a month, oldest first. The picked month is solid with its amount on top; the rest are faint.
     * A dashed line marks the average. Drag across to see each month's amount; lift (or tap) to pick that month.
     */
    View monthBars(double[] vals, String[] labels, String[] amounts, int picked, double avg, IntConsumer onPick) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTextAlign(Paint.Align.CENTER);
        t.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11, c.getResources().getDisplayMetrics()));
        View v = new View(c) {
            int scrub = -1;
            float x0, y0;
            boolean dragging;

            int at(float x) {
                return Math.max(0, Math.min(vals.length - 1, (int) (x / (getWidth() / (float) vals.length))));
            }

            @Override
            protected void onDraw(Canvas cv) {
                int show = scrub >= 0 ? scrub : picked;
                int n = vals.length;
                if (n == 0) return;
                float w = getWidth(), h = getHeight();
                float top = u.dp(22), bottom = u.dp(22), plot = h - top - bottom;
                double max = avg;
                for (double x : vals) max = Math.max(max, x);
                if (max <= 0) max = 1;
                float slot = w / n, bw = Math.min(u.dp(30), slot * 0.56f), r = u.dp(4);
                p.setStyle(Paint.Style.FILL);
                p.setPathEffect(null);
                p.setColor(u.line);
                cv.drawRect(0, top + plot, w, top + plot + Math.max(1, u.dp(1)), p);
                for (int i = 0; i < n; i++) {
                    float cx = slot * (i + 0.5f);
                    float bh = (float) (vals[i] / max * plot);
                    if (vals[i] > 0) bh = Math.max(bh, u.dp(3));
                    float rr = Math.min(r, bh / 2);
                    Path bar = new Path();
                    bar.addRoundRect(new RectF(cx - bw / 2, top + plot - bh, cx + bw / 2, top + plot),
                            new float[]{rr, rr, rr, rr, 0, 0, 0, 0}, Path.Direction.CW);
                    p.setColor(i == show ? u.blue : Ui.alpha(u.blue, u.night ? 80 : 70));
                    cv.drawPath(bar, p);
                    t.setColor(i == show ? u.text : u.muted);
                    t.setTypeface(i == show ? android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                            : android.graphics.Typeface.DEFAULT);
                    cv.drawText(labels[i], cx, h - u.dp(5), t);
                    if (i == show && amounts[i] != null) {
                        float tx = Math.max(t.measureText(amounts[i]) / 2, Math.min(w - t.measureText(amounts[i]) / 2, cx));
                        cv.drawText(amounts[i], tx, top + plot - bh - u.dp(6), t);
                    }
                }
                if (avg > 0) {
                    float y = (float) (top + plot - avg / max * plot);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1, u.dp(1.2f)));
                    p.setColor(u.muted);
                    p.setPathEffect(new DashPathEffect(new float[]{u.dp(4), u.dp(4)}, 0));
                    cv.drawLine(0, y, w, y, p);
                    p.setPathEffect(null);
                    p.setStyle(Paint.Style.FILL);
                }
            }

            @Override
            public boolean onTouchEvent(MotionEvent e) {
                if (onPick == null || vals.length == 0) return false;
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x0 = e.getX();
                        y0 = e.getY();
                        dragging = false;
                        scrub = at(e.getX());
                        invalidate();
                        return true;
                    case MotionEvent.ACTION_MOVE:         // sideways is ours; up and down still scrolls the page
                        if (!dragging && Math.abs(e.getX() - x0) > u.dp(8) && Math.abs(e.getX() - x0) > Math.abs(e.getY() - y0)) {
                            dragging = true;
                            getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        if (dragging && scrub != at(e.getX())) {
                            scrub = at(e.getX());
                            invalidate();
                        }
                        return true;
                    case MotionEvent.ACTION_UP: {
                        int i = scrub;
                        scrub = -1;
                        invalidate();
                        if (i >= 0) onPick.accept(i);
                        performClick();
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        scrub = -1;
                        invalidate();
                        return true;
                    default:
                        return true;
                }
            }

            @Override
            public boolean performClick() {
                return super.performClick();
            }
        };
        StringBuilder desc = new StringBuilder("Spending by month: ");
        for (int i = 0; i < vals.length; i++) desc.append(labels[i]).append(' ').append(amounts[i] == null ? "" : amounts[i]).append(i + 1 < vals.length ? ", " : "");
        v.setContentDescription(desc.toString());
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, u.dp(150)));
        return v;
    }

    // ================================================================ the step path

    /**
     * The money plan's steps in a row, joined by a line: done ones are a green tick, the one to do now
     * is ringed, the rest wait in grey. states: done, open, ask, skip; current is the index to do now.
     */
    View ladder(String[] keys, String[] states, int current) { return ladder(keys, states, current, null); }

    /** As above; tapping a step's icon calls onStep with its index. */
    View ladder(String[] keys, String[] states, int current, IntConsumer onStep) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTextAlign(Paint.Align.CENTER);
        t.setTextSize(u.dp(15));
        View v = new View(c) {
            @Override
            protected void onDraw(Canvas cv) {
                int n = keys.length;
                float w = getWidth(), cy = getHeight() / 2f, slot = w / n, r = u.dp(15);
                p.setPathEffect(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u.dp(2));
                for (int i = 0; i + 1 < n; i++) {
                    boolean doneHere = "done".equals(states[i]) || "skip".equals(states[i]);
                    boolean doneNext = "done".equals(states[i + 1]) || "skip".equals(states[i + 1]);
                    p.setColor(doneHere && (doneNext || i + 1 == current) ? u.good : u.line);
                    cv.drawLine(slot * (i + 0.5f) + r, cy, slot * (i + 1.5f) - r, cy, p);
                }
                for (int i = 0; i < n; i++) {
                    float cx = slot * (i + 0.5f);
                    String st = states[i];
                    p.setPathEffect(null);
                    if ("done".equals(st)) {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(u.good);
                        cv.drawCircle(cx, cy, r * 0.8f, p);
                        check(cv, p, cx, cy, r * 0.8f, u.onAccent);
                        continue;
                    }
                    if (i == current) {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(u.tint);
                        cv.drawCircle(cx, cy, r, p);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(u.dp(2.5f));
                        p.setColor(u.accent);
                        cv.drawCircle(cx, cy, r, p);
                        t.setAlpha(255);
                    } else if ("skip".equals(st)) {
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(u.dp(1.5f));
                        p.setColor(u.line);
                        p.setPathEffect(new DashPathEffect(new float[]{u.dp(3), u.dp(3)}, 0));
                        cv.drawCircle(cx, cy, r * 0.8f, p);
                        t.setAlpha(80);
                    } else {
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(u.soft);
                        cv.drawCircle(cx, cy, r * 0.8f, p);
                        t.setAlpha(190);
                    }
                    t.setTextSize(i == current ? u.dp(16) : u.dp(13));
                    Paint.FontMetrics fm = t.getFontMetrics();
                    cv.drawText(stepEmoji(keys[i]), cx, cy - (fm.ascent + fm.descent) / 2, t);
                }
            }

            @Override
            public boolean onTouchEvent(MotionEvent e) {
                if (onStep == null) return false;
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    int i = (int) (e.getX() / (getWidth() / (float) keys.length));
                    if (i >= 0 && i < keys.length) onStep.accept(i);
                    performClick();
                }
                return true;
            }

            @Override
            public boolean performClick() {
                return super.performClick();
            }
        };
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, u.dp(44)));
        return v;
    }

    static void check(Canvas cv, Paint p, float cx, float cy, float r, int color) {
        p.setPathEffect(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, r * 0.2f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
        Path t = new Path();
        t.moveTo(cx - r * 0.42f, cy + r * 0.02f);
        t.lineTo(cx - r * 0.1f, cy + r * 0.34f);
        t.lineTo(cx + r * 0.45f, cy - r * 0.3f);
        cv.drawPath(t, p);
    }

    // ================================================================ a bar for one row

    /**
     * A thin bar under a row: fill is how far along, out of the track. A tick marks a limit (a budget),
     * and the fill turns red past it.
     */
    View meter(double value, double scale, double limit, int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        View v = new View(c) {
            @Override
            protected void onDraw(Canvas cv) {
                float w = getWidth(), H = getHeight(), h = u.dp(6), y0 = (H - h) / 2f, r = h / 2f;
                double s = scale <= 0 ? 1 : scale;
                p.setStyle(Paint.Style.FILL);
                p.setColor(u.soft);
                cv.drawRoundRect(new RectF(0, y0, w, y0 + h), r, r, p);
                boolean over = limit > 0 && value > limit;
                float fw = (float) Math.min(w, value / s * w);
                if (value > 0) fw = Math.max(fw, h);
                p.setColor(over ? u.danger : color);
                if (fw > 0) cv.drawRoundRect(new RectF(0, y0, fw, y0 + h), r, r, p);
                if (limit > 0) {
                    float x = (float) Math.min(w - u.dp(1), Math.max(u.dp(1), limit / s * w));
                    p.setColor(u.text);
                    cv.drawRoundRect(new RectF(x - u.dp(1), 0, x + u.dp(1), H), u.dp(1), u.dp(1), p);
                }
            }
        };
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, u.dp(12));
        lp.topMargin = u.dp(5);
        v.setLayoutParams(lp);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }
}
