package app.fin.sms;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.method.PasswordTransformationMethod;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DateFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Kharcha: your finances on the phone.
 * Setup is two calm screens (SMS access, then the laptop's PIN). After that there are four tabs:
 * Home (this month, what's coming up, budgets), Activity (bank SMS to review, then every entry),
 * Wealth (net worth, investments, FDs, insurance, SIPs) and Goals, plus a + button to add.
 * Everything works away from home; changes reach the laptop next time you're on home Wi-Fi.
 */
public class MainActivity extends Activity {
    private static final int REQ_NOTIFY = 2, REQ_BACKUP = 3, REQ_RESTORE = 4;
    private static final String[] TAB_NAMES = {"Home", "Activity", "Wealth", "Plan"};
    private static final int[] TAB_ICONS = {R.drawable.ic_home, R.drawable.ic_history,
            R.drawable.ic_wealth, R.drawable.ic_goals};
    static final int HOME = 0, ACTIVITY = 1, WEALTH = 2, GOALS = 3;

    final Handler h = new Handler(Looper.getMainLooper());
    Ui u;
    Gfx g;
    private WealthUi wui;
    PlanUi pui;
    Guide guide;
    private FrameLayout frame;
    private String screen = "";
    private volatile boolean busy;
    private ScrollView activeScroll;

    // main screen
    Ledger L;
    private long seenVersion = -1;
    int tab;
    ScrollView scroll;
    LinearLayout content;
    private LinearLayout nav, historyList, reviewBox;
    private TextView fab, statusView, badge;
    private final ImageView[] navIcons = new ImageView[4];
    private final TextView[] navLabels = new TextView[4];
    private View page;                                   // the page on top, if any
    private final List<View> pages = new ArrayList<>();
    private String month = LocalDate.now().toString().substring(0, 7);
    String query = "", accountFilter;
    /** Activity filters: kind of entry, and one category in one month (from tapping it on Home). */
    String typeFilter, catFilter, catMonth;
    private boolean allCategories;
    private int historyLimit = 80;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (getActionBar() != null) getActionBar().hide();
        u = new Ui(this);
        g = new Gfx(this, u);
        wui = new WealthUi(this);
        pui = new PlanUi(this, wui);
        guide = new Guide(this, wui);
        frame = new FrameLayout(this);
        frame.setBackgroundColor(u.bg);
        setContentView(frame);
        getWindow().getDecorView().setBackgroundColor(u.bg);
        systemBarIcons();

        frame.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            boolean ime = false;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets b = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                top = b.top;
                bottom = b.bottom;
                ime = insets.isVisible(WindowInsets.Type.ime());
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(0, top, 0, bottom);
            // While typing, the tab bar and + button would only crowd the keyboard.
            if (nav != null) nav.setVisibility(ime ? View.GONE : View.VISIBLE);
            if (fab != null) fab.setVisibility(ime || page != null ? View.GONE : View.VISIBLE);
            return insets;
        });
        // When the keyboard opens, keep the field being typed in (and what's under it) visible.
        frame.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            View f = getCurrentFocus();
            ScrollView sv = activeScroll;
            if (!(f instanceof EditText) || sv == null || !isInside(f, sv)) return;
            Rect r = new Rect();
            f.getDrawingRect(r);
            sv.offsetDescendantRectToMyCoords(f, r);
            int visibleBottom = sv.getScrollY() + sv.getHeight() - sv.getPaddingBottom();
            int want = r.bottom + u.dp(96);
            if (want > visibleBottom) sv.smoothScrollBy(0, want - visibleBottom);
        });
    }

    private static boolean isInside(View v, View parent) {
        for (Object p = v.getParent(); p instanceof View; p = ((View) p).getParent()) if (p == parent) return true;
        return false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Store.phoneOnly(this)) {
            Local.commit(this);                 // bank SMS shared while the app was closed
            Reminders.schedule(this);
        }
        render(false);
        if (Store.paired(this)) {
            SyncJob.schedulePeriodic(this);
            Reminders.schedule(this);
            syncNow();
        }
        h.postDelayed(ticker, 2000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        h.removeCallbacks(ticker);
    }

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!busy) render(false);
            if ("main".equals(screen)) {
                if (Store.version != seenVersion) refresh();
                else updateStatus();
            }
            h.postDelayed(this, 2000);
        }
    };

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {             // Android 9–12; newer ones use backCallback
        if (canGoBack()) goBack();
        else super.onBackPressed();
    }

    private boolean canGoBack() {
        return page != null || ("main".equals(screen) && tab != 0);
    }

    private void goBack() {
        if (page != null) closePage();
        else if ("main".equals(screen) && tab != 0) selectTab(0);
        updateBack();
    }

    private Object backCallback;               // an OnBackInvokedCallback on Android 13+

    /**
     * Android 13+ (and every phone once the app targets Android 16) asks for back handling up front:
     * we take it only while there's a page or tab to go back from, so otherwise the system's
     * "back to home" animation works as usual.
     */
    void updateBack() {
        if (Build.VERSION.SDK_INT < 33) return;
        android.window.OnBackInvokedDispatcher d = getOnBackInvokedDispatcher();
        boolean want = canGoBack();
        if (want && backCallback == null) {
            android.window.OnBackInvokedCallback cb = this::goBack;
            d.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            backCallback = cb;
        } else if (!want && backCallback != null) {
            d.unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) backCallback);
            backCallback = null;
        }
    }

    // ================================================================ setup screens

    private String wantedScreen() {
        if (Store.phoneOnly(this) || Store.paired(this)) return "main";
        return "laptop".equals(Store.mode(this)) ? "connect" : "welcome";
    }

    private void render(boolean force) {
        String want = wantedScreen();
        if (!force && want.equals(screen)) return;
        screen = want;
        hideKeyboard();
        frame.removeAllViews();
        pages.clear();
        page = null;
        nav = null;
        fab = null;
        statusView = null;
        switch (want) {
            case "welcome": welcomeScreen(); break;
            case "connect": connectScreen(); break;
            default: mainScreen();
        }
        updateBack();
    }

    private LinearLayout setupColumn() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout col = u.vcol();
        col.setPadding(u.dp(28), u.dp(16), u.dp(28), u.dp(16));
        sv.addView(col, new ScrollView.LayoutParams(-1, -1));
        frame.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        activeScroll = sv;
        return col;
    }

    private View flex() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f));
        v.setMinimumHeight(u.dp(24));
        return v;
    }

    private View logo() {
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u.dp(64), u.dp(64));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = u.dp(20);
        iv.setLayoutParams(lp);
        return iv;
    }

    private TextView setupTitle(String s) {
        TextView t = Ui.medium(u.tv(s, 24, u.text));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private TextView setupBody(String s) {
        TextView t = u.tv(s, 15, u.muted);
        t.setLineSpacing(0, 1.2f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, u.dp(10), 0, u.dp(28));
        return t;
    }

    /** First run: keep everything on this phone (the usual way), restore a backup, or sync with fin.py on a laptop. */
    private void welcomeScreen() {
        LinearLayout col = setupColumn();
        col.addView(flex());
        col.addView(logo());
        col.addView(setupTitle("Kharcha"));
        col.addView(setupBody("Track spending, savings, investments and goals in one calm place. "
                + "Everything stays on this phone: no account, no sign-up."));
        TextView start = u.primary("Start");
        start.setOnClickListener(v -> {
            Store.setMode(this, "phone");
            Store.prefs(this).edit().putBoolean("guide_now", true).apply();     // straight into the guided start
            Local.commit(this);
            tab = 0;
            render(true);
        });
        col.addView(start);
        TextView restore = u.link("Restore from a backup");
        restore.setGravity(Gravity.CENTER);
        restore.setOnClickListener(v -> pickBackup());
        col.addView(restore, new LinearLayout.LayoutParams(-1, -2));
        col.addView(flex());
        if (!Flavor.LAPTOP) return;            // the Google Play build has no network access at all
        TextView laptop = u.link("I use fin.py on my laptop");
        laptop.setGravity(Gravity.CENTER);
        laptop.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        laptop.setOnClickListener(v -> {
            Store.setMode(this, "laptop");
            render(true);
        });
        col.addView(laptop, new LinearLayout.LayoutParams(-1, -2));
    }

    private void connectScreen() {
        LinearLayout col = setupColumn();
        col.addView(flex());
        col.addView(logo());
        col.addView(setupTitle("Connect to your laptop"));
        TextView how = setupBody("");
        String cmd = "python3 fin.py serve";
        SpannableString sp = new SpannableString(
                "On your laptop, run " + cmd + " and keep it open. Then enter your finance PIN.");
        int at = sp.toString().indexOf(cmd);
        sp.setSpan(new TypefaceSpan("monospace"), at, at + cmd.length(), 0);
        sp.setSpan(new ForegroundColorSpan(u.text), at, at + cmd.length(), 0);
        how.setText(sp);
        col.addView(how);

        EditText address = u.field("Laptop address, e.g. 192.168.1.20:8000");
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setGravity(Gravity.CENTER);
        address.setText(Store.server(this));
        address.setVisibility(View.GONE);
        col.addView(address);

        EditText pin = pinField();
        col.addView(pin);

        TextView go = u.primary("Connect");
        enable(go, false);
        col.addView(go);

        TextView note = u.tv(Store.takeNotice(this), 14, u.muted);
        note.setGravity(Gravity.CENTER);
        note.setPadding(u.dp(4), u.dp(12), u.dp(4), u.dp(4));
        col.addView(note);

        TextView manual = u.link("Enter the address myself");
        manual.setOnClickListener(v -> {
            address.setVisibility(View.VISIBLE);
            manual.setVisibility(View.GONE);
            address.requestFocus();
        });
        col.addView(manual);
        col.addView(flex());
        TextView back = u.link("Use Kharcha without a laptop");
        back.setGravity(Gravity.CENTER);
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        back.setOnClickListener(v -> {
            Store.setMode(this, "");
            render(true);
        });
        col.addView(back, new LinearLayout.LayoutParams(-1, -2));

        pin.addTextChangedListener(new Watcher(s -> enable(go, s.length() >= 4 && !busy)));
        Runnable connect = () -> {
            if (busy || pin.length() < 4) return;
            busy = true;
            enable(go, false);
            String typed = address.getVisibility() == View.VISIBLE ? address.getText().toString().trim() : "";
            String code = pin.getText().toString().trim();
            note.setTextColor(u.muted);
            note.setText(typed.isEmpty() ? "Looking for your laptop…" : "Connecting…");
            new Thread(() -> {
                String server = typed.isEmpty() ? Api.findLaptop(this) : typed;
                String err;
                if (server == null) {
                    err = "Couldn't find your laptop. Check that fin.py serve is running and "
                            + "you're on the same Wi-Fi.";
                } else {
                    h.post(() -> note.setText("Connecting…"));
                    err = Api.pair(this, server, code, Build.MANUFACTURER + " " + Build.MODEL);
                    if (err == null) {
                        h.post(() -> note.setText("Getting your finances…"));
                        SyncJob.schedulePeriodic(this);
                        Api.sync(this);
                    }
                }
                final String error = err;
                h.post(() -> {
                    busy = false;
                    if (error == null) {
                        tab = 0;
                        render(true);
                        return;
                    }
                    pin.setText("");
                    note.setTextColor(u.danger);
                    note.setText(error);
                });
            }).start();
        };
        go.setOnClickListener(v -> connect.run());
        pin.setOnEditorActionListener((v, action, e) -> { connect.run(); return true; });
    }

    private EditText pinField() {
        EditText e = u.field("PIN");
        e.setSingleLine(true);       // must come before setInputType, or the PIN shows as digits
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setTransformationMethod(PasswordTransformationMethod.getInstance());
        e.setTypeface(Typeface.DEFAULT);   // the password style would switch to a typewriter font
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        e.setLetterSpacing(0.3f);
        e.setGravity(Gravity.CENTER);
        e.setMinHeight(u.dp(56));
        e.setImeOptions(EditorInfo.IME_ACTION_GO);
        return e;
    }

    // ================================================================ main screen

    private void mainScreen() {
        LinearLayout col = u.vcol();
        frame.addView(col, new FrameLayout.LayoutParams(-1, -1));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = u.vcol();
        content.setPadding(u.dp(20), u.dp(8), u.dp(20), u.dp(96));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        col.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        activeScroll = scroll;

        col.addView(u.divider());
        nav = u.hrow();
        nav.setBackgroundColor(u.surface);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = u.vcol();
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, u.dp(8), 0, u.dp(8));
            item.setBackground(u.ripple(Color.TRANSPARENT, u.dp(12)));
            item.setOnClickListener(v -> selectTab(idx));
            FrameLayout iconBox = new FrameLayout(this);
            ImageView icon = new ImageView(this);
            icon.setImageResource(TAB_ICONS[i]);
            iconBox.addView(icon, new FrameLayout.LayoutParams(u.dp(24), u.dp(24), Gravity.CENTER));
            if (i == ACTIVITY) {
                badge = u.tv("", 10, u.onAccent);
                Ui.medium(badge);
                badge.setGravity(Gravity.CENTER);
                badge.setMinWidth(u.dp(17));
                badge.setPadding(u.dp(4), 0, u.dp(4), 0);
                badge.setBackground(u.rounded(u.danger, u.dp(9), 0));
                iconBox.addView(badge, new FrameLayout.LayoutParams(-2, u.dp(17), Gravity.TOP | Gravity.END));
            }
            item.addView(iconBox, new LinearLayout.LayoutParams(u.dp(44), u.dp(28)));
            TextView label = u.tv(TAB_NAMES[i], 12, u.muted);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0, u.dp(2), 0, 0);
            item.addView(label);
            navIcons[i] = icon;
            navLabels[i] = label;
            nav.addView(item, Ui.weight(1));
        }
        col.addView(nav, new LinearLayout.LayoutParams(-1, -2));

        fab = new TextView(this);
        fab.setBackground(u.ripple(u.accent, u.dp(28)));
        fab.setElevation(u.dp(4));
        fab.setClickable(true);
        fab.setContentDescription("Add an entry");
        fab.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_add, 0, 0, 0);
        fab.setCompoundDrawableTintList(ColorStateList.valueOf(u.onAccent));
        fab.setPadding(u.dp(16), 0, 0, 0);
        fab.setOnClickListener(v -> {
            if (tab == WEALTH) wui.addSheet();
            else if (tab == GOALS) wui.goalForm(null);
            else if (L != null && L.loaded && L.accounts.isEmpty()) openAccountForm();   // nothing to pay from yet
            else openEntryForm(null, null);
        });
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(u.dp(56), u.dp(56), Gravity.BOTTOM | Gravity.END);
        flp.rightMargin = u.dp(20);
        flp.bottomMargin = u.dp(76);
        frame.addView(fab, flp);

        snack = u.tv("", 14, u.bg);
        snack.setBackground(u.rounded(u.text, u.dp(12), 0));
        snack.setPadding(u.dp(16), u.dp(12), u.dp(16), u.dp(12));
        snack.setElevation(u.dp(6));
        snack.setMaxLines(2);
        snack.setEllipsize(android.text.TextUtils.TruncateAt.END);
        snack.setVisibility(View.GONE);
        snack.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        slp.leftMargin = u.dp(16);
        slp.rightMargin = u.dp(88);             // leaves the + button free
        slp.bottomMargin = u.dp(80);
        frame.addView(snack, slp);

        refresh();
        if (Store.prefs(this).getBoolean("guide_now", false)) {
            Store.prefs(this).edit().remove("guide_now").apply();
            if (L != null && L.loaded) h.post(guide::start);
        }
    }

    void selectTab(int i) {
        if (page != null) closeAllPages();
        if (i != ACTIVITY) { accountFilter = null; catFilter = null; typeFilter = null; }
        if (i == tab && i == ACTIVITY) { query = ""; catFilter = null; typeFilter = null; }   // tap again: everything
        tab = i;
        historyLimit = 80;
        renderTab();
        scroll.scrollTo(0, 0);
        updateBack();
    }

    /** Reloads the data and redraws, keeping the scroll position. */
    void refresh() {
        if (!"main".equals(screen) || content == null) return;
        seenVersion = Store.version;
        L = Ledger.load(this);
        if (page != null) {
            updateNav();
            return;
        }
        if (tab == ACTIVITY && historyList != null && catFilter == null) {   // the category card has totals to redraw
            fillReview();
            fillHistory();
            updateNav();
            updateStatus();
            return;
        }
        int y = scroll.getScrollY();
        renderTab();
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    private void renderTab() {
        if (L == null) L = Ledger.load(this);
        content.removeAllViews();
        historyList = null;
        reviewBox = null;
        switch (tab) {
            case ACTIVITY: activityTab(); break;
            case WEALTH: wui.wealthTab(); break;
            case GOALS: wui.goalsTab(); break;
            default: homeTab();
        }
        updateNav();
    }

    private void updateNav() {
        if (nav == null) return;
        for (int i = 0; i < 4; i++) {
            int col = i == tab ? u.accent : u.muted;
            navIcons[i].setImageTintList(ColorStateList.valueOf(col));
            navLabels[i].setTextColor(col);
        }
        int n = L == null ? 0 : L.inbox.size();
        badge.setText(n > 99 ? "99+" : String.valueOf(n));
        badge.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
        if (fab != null && nav.getVisibility() == View.VISIBLE)
            fab.setVisibility(page != null ? View.GONE : View.VISIBLE);
        if (fab != null) fab.setContentDescription(tab == WEALTH ? "Add an account, investment, FD, SIP or policy"
                : tab == GOALS ? "Add a milestone" : "Add an entry");
    }

    void header(String title, View right) {
        LinearLayout row = u.hrow();
        row.setPadding(0, u.dp(14), 0, 0);
        TextView t = Ui.medium(u.tv(title, 28, u.text));
        row.addView(t, Ui.weight(1));
        if (right != null) row.addView(right);
        content.addView(row);
        if (Store.phoneOnly(this)) {
            content.addView(new View(this), new LinearLayout.LayoutParams(-1, u.dp(8)));
            return;
        }
        statusView = u.tv("", 13, u.muted);
        statusView.setPadding(0, u.dp(2), u.dp(8), u.dp(8));
        statusView.setBackground(u.ripple(Color.TRANSPARENT, u.dp(8)));
        statusView.setOnClickListener(v -> syncNow(true));   // a tap also looks for a laptop that changed address
        content.addView(statusView, new LinearLayout.LayoutParams(-2, -2));
        updateStatus();
    }

    private void updateStatus() {
        if (statusView == null) return;
        int waiting = Store.ops(this).length() + Store.queue(this).length();
        long last = Store.lastOk(this);
        String s;
        if (busy) s = "Syncing…";
        else if (waiting > 0) s = waiting + (waiting == 1 ? " change waits" : " changes wait") + " for home Wi-Fi · tap to retry";
        else if (last == 0) s = "Not synced yet · tap to sync";
        else if (!Store.lastReached(this)) s = "Away from home · synced " + when(last);
        else s = "Synced " + when(last);
        statusView.setText(s);
    }

    private static String when(long t) {
        return DateUtils.isToday(t) ? DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(t))
                : DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(t));
    }

    /** A new phone-only ledger: start with where the money is. */
    private void firstAccount() {
        LinearLayout card = u.card();
        card.addView(Ui.medium(u.tv("Welcome", 18, u.text)));
        TextView t = u.tv("Start by adding where your money is: a bank account, cash in hand, or a credit card. "
                + "You can add investments, FDs and goals later.", 15, u.muted);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, u.dp(6), 0, u.dp(14));
        card.addView(t);
        TextView add = u.primary("Add an account");
        add.setOnClickListener(v -> openAccountForm());
        card.addView(add);
        content.addView(spaced(card, 16));
    }

    /** Phone-only mode keeps the only copy, so suggest a backup now and then. */
    private void backupNudge() {
        if (!Store.phoneOnly(this) || L.txs.size() < 20) return;
        long now = System.currentTimeMillis(), day = 24L * 3600 * 1000;
        long at = Store.prefs(this).getLong("backup_at", 0), snooze = Store.prefs(this).getLong("backup_snooze", 0);
        if (now - at < 30 * day || now < snooze) return;
        LinearLayout card = u.card();
        TextView t = u.tv(at == 0 ? "Your finances are only on this phone. Save a backup somewhere safe."
                : "Your last backup was " + when(at) + ". Save a fresh one?", 15, u.text);
        t.setLineSpacing(0, 1.2f);
        card.addView(t);
        LinearLayout row = u.hrow();
        row.setGravity(Gravity.END);
        TextView later = u.link("Later");
        later.setTextColor(u.muted);
        later.setOnClickListener(v -> {
            Store.prefs(this).edit().putLong("backup_snooze", now + 7 * day).apply();
            renderTab();
        });
        TextView save = u.link("Save a backup");
        save.setOnClickListener(v -> saveBackup());
        row.addView(later);
        row.addView(save);
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
        content.addView(spaced(card, 12));
    }

    void notLoaded() {
        TextView t = u.tv("Your finances will show up here after the first sync with your laptop. "
                + "Be on home Wi-Fi with fin.py serve running.", 15, u.muted);
        t.setLineSpacing(0, 1.2f);
        t.setPadding(0, u.dp(24), 0, 0);
        content.addView(t);
    }

    // ---------------------------------------------------------------- Home

    private void homeTab() {
        LocalDate first = LocalDate.parse(month + "-01");
        LocalDate now = LocalDate.now();
        boolean current = month.equals(now.toString().substring(0, 7));
        String title = first.getMonth().getDisplayName(TextStyle.FULL, Locale.getDefault())
                + (first.getYear() != now.getYear() ? " " + first.getYear() : "");
        LinearLayout arrows = u.hrow();
        TextView prev = arrow("‹", "Previous month");
        prev.setOnClickListener(v -> { month = first.minusMonths(1).toString().substring(0, 7); renderTab(); });
        TextView next = arrow("›", "Next month");
        next.setOnClickListener(v -> { month = first.plusMonths(1).toString().substring(0, 7); renderTab(); });
        next.setEnabled(!current);
        next.setAlpha(current ? 0.25f : 1f);
        arrows.addView(prev);
        arrows.addView(next);
        header(title, arrows);
        problemsCard();
        if (!L.loaded) { notLoaded(); return; }
        boolean offer = current && guide.wanted();
        if (offer) guide.homeCard();
        if (L.accounts.isEmpty()) { if (!offer) firstAccount(); return; }
        backupNudge();

        Ledger.Month m = L.month(month);
        Plan plan = current ? Plan.of(L) : null;
        heroCard(m, plan, first);

        if (current && !L.inbox.isEmpty()) {
            LinearLayout nudge = u.card();
            nudge.setOrientation(LinearLayout.HORIZONTAL);
            nudge.setGravity(Gravity.CENTER_VERTICAL);
            nudge.setBackground(u.pressable(u.tint, u.dp(16), 0));
            int n = L.inbox.size();
            nudge.addView(g.avatar("✉️", null, 36));
            nudge.addView(u.tv(n + " bank SMS to review", 15, u.text), Ui.weight(1));
            nudge.addView(Ui.medium(u.tv("Review", 15, u.accent)));
            nudge.setOnClickListener(v -> selectTab(ACTIVITY));
            content.addView(nudge);
        }
        if (current) pui.homeCards(plan);
        if (current) wui.comingUp();
        spendingCard(m);
        trendCard(first);
    }

    /** The month at a glance: a ring of where the income went, with what's safe to spend in the middle. Tap a part to see what it is. */
    private void heroCard(Ledger.Month m, Plan p, LocalDate first) {
        LinearLayout card = u.card();
        ((LinearLayout.LayoutParams) card.getLayoutParams()).topMargin = u.dp(8);
        String name = first.getMonth().getDisplayName(TextStyle.FULL, Locale.getDefault());
        List<Gfx.Seg> segs = new ArrayList<>();
        View center;
        String title;
        BigDecimal base = p == null ? BigDecimal.ZERO : p.expected ? p.income : p.got;
        boolean planned = p != null && base.signum() > 0;
        BigDecimal whole = planned ? base : m.income;
        if (planned) {
            title = (p.expected ? "Your expected " : "Your ") + L.cmp(base) + " this month";
            segs.add(new Gfx.Seg("Set aside", p.setAside.doubleValue(), u.aqua, false).tag("set"));
            segs.add(new Gfx.Seg("To set aside", p.left.doubleValue(), u.aqua, true).tag("left"));
            segs.add(new Gfx.Seg("Spent", p.spent.add(p.emiPaid).doubleValue(), u.orange, false).tag("spent"));
            segs.add(new Gfx.Seg("Bills due", p.billsLeft.doubleValue(), u.orange, true).tag("bills"));
            segs.add(new Gfx.Seg("Old dues", p.oldPaid.doubleValue(), u.grey, false).tag("old"));
            segs.add(new Gfx.Seg("Already gone", p.shortBy.doubleValue(), u.line, false).track().tag("gone"));
            boolean over = p.safe.signum() < 0;
            segs.add(new Gfx.Seg("Safe to spend", Math.max(0, p.safe.doubleValue()), u.blue, false).tag("safe"));
            center = over ? g.centerText("Over plan", L.cmp(p.safe.abs()), u.danger, "this month")
                    : g.centerText("Safe to spend", L.cmp(p.safe), u.text,
                    p.perDay.signum() > 0 ? L.cmp(p.perDay) + " a day" : null);
        } else if (m.income.signum() > 0) {
            title = "Your " + L.cmp(m.income) + " in " + name;
            BigDecimal saved = m.income.subtract(m.spent);
            segs.add(new Gfx.Seg("Spent", m.spent.doubleValue(), u.orange, false).tag("spent"));
            segs.add(new Gfx.Seg("Saved", Math.max(0, saved.doubleValue()), u.aqua, false).tag("saved"));
            center = saved.signum() >= 0
                    ? g.centerText("Saved", saved.multiply(BigDecimal.valueOf(100)).divide(m.income, 0, RoundingMode.HALF_UP) + "%", u.text, "of income")
                    : g.centerText("Overspent", L.cmp(saved.abs()), u.danger, null);
        } else {
            title = m.spent.signum() > 0 ? "No income added for " + name : "Nothing added for " + name + " yet";
            segs.add(new Gfx.Seg("Spent", m.spent.doubleValue(), u.orange, false).tag("spent"));
            center = g.centerText("Spent", L.cmp(m.spent), u.text, null);
        }
        LinearLayout head = u.hrow();
        head.addView(u.tv(title, 13, u.muted), Ui.weight(1));
        if (planned) {
            TextView why = u.tv("What's this?", 13, u.accent);
            why.setPadding(u.dp(8), u.dp(4), 0, u.dp(4));
            why.setBackground(u.ripple(Color.TRANSPARENT, u.dp(8)));
            why.setOnClickListener(v -> explainRing(p));
            head.addView(why);
        }
        card.addView(head);
        int parts = 0;
        for (Gfx.Seg s : segs) if (s.value > 0) parts++;
        String hint = parts > 1 ? "Tap a part of the ring to see what it is." : null;
        TextView note = u.tv(hint == null ? "" : hint, 13, u.muted);
        note.setLineSpacing(0, 1.15f);
        note.setPadding(0, u.dp(6), 0, 0);
        note.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout row = g.donut(segs, 140, 16, center,
                s -> g.centerText(s.label, L.cmp(s.value), u.text, shareOf(s.value, whole)),
                s -> L.cmp(s.value),
                s -> {
                    note.setText(s == null ? (hint == null ? "" : hint) : meaning((String) s.tag, p, m));
                    note.setTextColor(s == null ? u.muted : u.text);
                });
        row.setPadding(0, u.dp(12), 0, u.dp(4));
        if (parts == 0) {
            TextView t = u.tv("Add your income and what you spend, and this ring shows where your money goes.", 14, u.muted);
            t.setLineSpacing(0, 1.15f);
            t.setPadding(u.dp(18), 0, 0, 0);
            row.addView(t, Ui.weight(1));
        }
        card.addView(row);
        if (hint != null) card.addView(note);
        if (planned) todayLine(card, p);
        content.addView(card);
    }

    private static String shareOf(double v, BigDecimal whole) {
        if (whole.signum() <= 0) return null;
        double pct = v / whole.doubleValue() * 100;
        return (pct > 0 && pct < 1 ? "<1" : String.valueOf(Math.round(pct))) + "% of income";
    }

    /** One part of the Home ring, in plain words with its exact amount. */
    private String meaning(String key, Plan p, Ledger.Month m) {
        switch (key) {
            case "set":
                return L.fmt(p.setAside) + " moved to savings, your emergency fund and investments this month."
                        + (p.target.signum() > 0 ? " Your plan asks for " + L.fmt(p.target) + " first." : "");
            case "left":
                return L.fmt(p.left) + " still to move to savings this month. Do it first, before you spend.";
            case "spent": {
                BigDecimal all = p == null ? m.spent : p.spent.add(p.emiPaid);
                return L.fmt(all) + " spent this month" + (p != null && p.emiPaid.signum() > 0
                        ? ", " + L.fmt(p.emiPaid) + " of it EMIs" : "") + ". Tap a category below to see its entries.";
            }
            case "bills":
                return L.fmt(p.billsLeft) + " of bills, EMIs and premiums still to pay before the month ends.";
            case "old":
                return L.fmt(p.oldPaid) + " paid towards money you owed before you started tracking, like an old card bill. "
                        + "It came out of this month's money, so it's counted here.";
            case "gone":
                return "Your plan leaves " + L.fmt(p.shortBy.add(p.safe.max(BigDecimal.ZERO))) + ", but your bank, cash and wallets hold "
                        + L.fmt(p.available.max(BigDecimal.ZERO)) + " once card dues, bills and saving still to do are taken off. "
                        + "The other " + L.fmt(p.shortBy) + " went in an earlier month or isn't added yet. "
                        + "If your bank has more, check its balance in Wealth.";
            case "safe":
                return L.fmt(p.safe) + " left for everything else this month" + (p.perDay.signum() > 0
                        ? ": about " + L.fmt(p.perDay) + " a day for the " + p.daysLeft + (p.daysLeft == 1 ? " day" : " days") + " left." : ".");
            case "saved":
                return L.fmt(m.income.subtract(m.spent)) + " of " + L.fmt(m.income) + " not spent this month.";
            default:
                return "";
        }
    }

    /** Today's spending against today's share of what's safe to spend. */
    private void todayLine(LinearLayout card, Plan p) {
        String today = LocalDate.now().toString();
        BigDecimal spentToday = BigDecimal.ZERO;
        for (Ledger.Tx t : L.txs) if ("expense".equals(t.type) && today.equals(t.date)) spentToday = spentToday.add(t.amount);
        if (p.daysLeft <= 0) return;
        BigDecimal share = p.safe.add(spentToday).divide(BigDecimal.valueOf(p.daysLeft), 0, RoundingMode.HALF_UP);
        if (share.signum() <= 0) return;
        boolean over = spentToday.compareTo(share) > 0;
        View line = new View(this);
        line.setBackgroundColor(u.line);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, 1);
        llp.topMargin = u.dp(10);
        card.addView(line, llp);
        LinearLayout r = u.hrow();
        r.setPadding(0, u.dp(12), 0, 0);
        r.addView(Ui.medium(u.tv("Today", 15, u.text)), Ui.weight(1));
        String said = over ? L.cmp(spentToday) + " spent · " + L.cmp(spentToday.subtract(share)) + " over"
                : spentToday.signum() == 0 ? "Nothing spent yet · " + L.cmp(share) + " to use"
                : L.cmp(spentToday) + " spent · " + L.cmp(share.subtract(spentToday)) + " left";
        r.addView(u.tv(said, 14, over ? u.warn : u.muted));
        card.addView(r);
        View m = g.meter(spentToday.doubleValue(), Math.max(share.doubleValue(), spentToday.doubleValue()),
                over ? share.doubleValue() : 0, u.blue);          // past today's share: red, with a tick where it ended
        ((LinearLayout.LayoutParams) m.getLayoutParams()).topMargin = u.dp(6);
        card.addView(m);
        r.setContentDescription("Today: " + L.fmt(spentToday) + " spent of today's share, " + L.fmt(share)
                + (over ? ". Over by " + L.fmt(spentToday.subtract(share)) : ""));
    }

    /** Plain words for each part of the ring. */
    private void explainRing(Plan p) {
        String text = "Your income this month is split into:\n\n"
                + "● Set aside: what you've already moved to savings, your emergency fund or investments.\n\n"
                + "● To set aside (striped): what your plan still asks you to move. Do this first, before spending.\n\n"
                + "● Spent: what you've spent so far, EMIs included.\n\n"
                + "● Bills due (striped): bills, EMIs and SIPs still to come this month.\n\n"
                + (p.oldPaid.signum() > 0 ? "● Old dues: paid this month towards money you owed before you started tracking, "
                        + "like an old card bill.\n\n" : "")
                + (p.shortBy.signum() > 0 ? "● Already gone: money your plan expected that isn't in your bank, cash or wallets: "
                        + "spent in an earlier month, or not added yet.\n\n" : "")
                + "● Safe to spend: what's left after all of that"
                + (p.perDay.signum() > 0 ? ", about " + L.cmp(p.perDay) + " a day for the " + p.daysLeft + " days left." : ".")
                + " It's never more than your bank, cash and wallets really hold, after card dues and bills."
                + "\n\nTap any part of the ring to see its amount. The Today line shows today's share.";
        new AlertDialog.Builder(this).setTitle("Where your money goes").setMessage(text)
                .setPositiveButton("Got it", null).show();
    }

    /** Where the money went, biggest first: an icon, a bar, and the budget line where there is one. */
    private void spendingCard(Ledger.Month m) {
        List<String> cats = new ArrayList<>(m.spentBy.keySet());
        for (String b : L.budgets.keySet()) if (!m.spentBy.containsKey(b)) cats.add(b);
        cats.sort((a, b) -> m.spentBy.getOrDefault(b, BigDecimal.ZERO).compareTo(m.spentBy.getOrDefault(a, BigDecimal.ZERO)));
        LinearLayout card = u.card();
        LinearLayout top = u.hrow();
        top.addView(Ui.medium(u.tv("Spending", 16, u.text)), Ui.weight(1));
        if (m.spent.signum() > 0) top.addView(u.tv(L.cmp(m.spent), 14, u.muted));
        card.addView(top);
        if (cats.isEmpty()) card.addView(spaced(u.tv("Nothing spent yet.", 14, u.muted), 6));
        double scale = 0;
        for (String c : cats) {
            scale = Math.max(scale, m.spentBy.getOrDefault(c, BigDecimal.ZERO).doubleValue());
            if (L.budgets.get(c) != null) scale = Math.max(scale, L.budgets.get(c).doubleValue());
        }
        List<String> show = new ArrayList<>();
        for (int i = 0; i < cats.size(); i++) {           // the biggest five, and anything over its budget
            String c = cats.get(i);
            BigDecimal lim = L.budgets.get(c);
            boolean over = lim != null && m.spentBy.getOrDefault(c, BigDecimal.ZERO).compareTo(lim) > 0;
            if (allCategories || cats.size() <= 6 || i < 5 || over) show.add(c);
        }
        int shown = show.size();
        for (String c : show) {
            card.addView(categoryRow(c, m.spentBy.getOrDefault(c, BigDecimal.ZERO), L.budgets.get(c), scale));
        }
        LinearLayout links = u.hrow();
        links.setPadding(0, u.dp(10), 0, 0);
        TextView addBudget = u.link("Set a budget");
        addBudget.setPadding(0, u.dp(10), u.dp(12), 0);
        addBudget.setOnClickListener(v -> budgetDialog(null));
        links.addView(addBudget);
        links.addView(new View(this), Ui.weight(1));
        if (shown < cats.size()) {
            TextView all = u.link("Show all " + cats.size());
            all.setPadding(u.dp(12), u.dp(10), 0, 0);
            all.setOnClickListener(v -> { allCategories = true; refresh(); });
            links.addView(all);
        }
        card.addView(links);
        content.addView(card);
    }

    /** Spending over the last six months as bars; tap one to see that month. */
    private void trendCard(LocalDate first) {
        String earliest = null;
        for (Ledger.Tx t : L.txs) if ("expense".equals(t.type) && (earliest == null || t.date.compareTo(earliest) < 0)) earliest = t.date;
        if (earliest == null) return;
        LocalDate from = first.minusMonths(5);
        LocalDate firstEntry = safeDate(earliest).withDayOfMonth(1);
        if (firstEntry.isAfter(from)) from = firstEntry;
        int n = (int) java.time.temporal.ChronoUnit.MONTHS.between(from, first) + 1;
        if (n < 2) return;
        double[] vals = new double[n];
        String[] labels = new String[n], amounts = new String[n];
        double sum = 0;
        for (int i = 0; i < n; i++) {
            LocalDate d = from.plusMonths(i);
            vals[i] = L.month(d.toString().substring(0, 7)).spent.doubleValue();
            labels[i] = d.getMonth().getDisplayName(TextStyle.SHORT, Locale.getDefault());
            amounts[i] = L.cmp(vals[i]);
            if (i < n - 1) sum += vals[i];
        }
        double avg = sum / (n - 1);
        LinearLayout card = u.card();
        LinearLayout top = u.hrow();
        top.addView(Ui.medium(u.tv("Month by month", 16, u.text)), Ui.weight(1));
        TextView avgText = u.tv("- - " + L.cmp(avg) + " usual", 13, u.muted);
        avgText.setContentDescription("Dashed line: " + L.cmp(avg) + ", your usual month before this one");
        top.addView(avgText);
        card.addView(top);
        final LocalDate start = from;
        View bars = g.monthBars(vals, labels, amounts, n - 1, avg, i -> {
            month = start.plusMonths(i).toString().substring(0, 7);
            renderTab();
            scroll.scrollTo(0, 0);
        });
        ((LinearLayout.LayoutParams) bars.getLayoutParams()).topMargin = u.dp(10);
        card.addView(bars);
        content.addView(card);
    }

    private View categoryRow(String cat, BigDecimal spent, BigDecimal limit, double scale) {
        LinearLayout box = u.hrow();
        box.setPadding(0, u.dp(12), 0, u.dp(4));
        box.setBackground(u.ripple(Color.TRANSPARENT, u.dp(8)));
        box.setClickable(true);
        box.setOnClickListener(v -> {                  // what made up this number
            catFilter = cat;
            catMonth = month;
            typeFilter = null;
            query = "";
            selectTab(ACTIVITY);
        });
        box.addView(g.avatar(Gfx.categoryEmoji(cat), cat, 36));
        LinearLayout col = u.vcol();
        LinearLayout r = u.hrow();
        TextView name = u.tv(cat, 15, u.text);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(name, Ui.weight(1));
        r.addView(u.tv(L.cmp(spent), 15, u.text));
        col.addView(r);
        col.addView(g.meter(spent.doubleValue(), scale, limit == null ? 0 : limit.doubleValue(), u.blue));
        if (limit != null) {
            boolean over = spent.compareTo(limit) > 0;
            TextView t = u.tv(over ? "⚠ " + L.cmp(spent.subtract(limit)) + " over budget" : L.cmp(limit.subtract(spent)) + " left of " + L.cmp(limit),
                    12, over ? u.danger : u.muted);
            col.addView(t);
        }
        box.addView(col, Ui.weight(1));
        box.setContentDescription(cat + ", " + L.fmt(spent) + (limit == null ? "" : ", budget " + L.fmt(limit))
                + ". Shows its entries");
        return box;
    }

    TextView arrow(String s, String desc) {
        TextView t = u.tv(s, 26, u.muted);
        t.setGravity(Gravity.CENTER);
        t.setContentDescription(desc);
        t.setBackground(u.ripple(Color.TRANSPARENT, u.dp(22)));
        t.setClickable(true);
        t.setLayoutParams(new LinearLayout.LayoutParams(u.dp(44), u.dp(44)));
        return t;
    }

    void problemsCard() {
        List<String> probs = Store.problems(this);
        if (probs.isEmpty()) return;
        LinearLayout card = u.card();
        card.setBackground(u.rounded(u.surface, u.dp(16), u.danger));
        card.addView(Ui.medium(u.tv("Your laptop couldn't save these:", 15, u.danger)));
        for (String p : probs) {
            TextView t = u.tv("• " + p, 14, u.text);
            t.setPadding(0, u.dp(6), 0, 0);
            card.addView(t);
        }
        TextView ok = u.link("OK");
        ok.setGravity(Gravity.END);
        ok.setOnClickListener(v -> { Store.clearProblems(this); refresh(); });
        card.addView(ok, new LinearLayout.LayoutParams(-1, -2));
        content.addView(card);
    }

    private void budgetDialog(String cat) {
        LinearLayout box = u.vcol();
        box.setPadding(u.dp(22), u.dp(8), u.dp(22), 0);
        EditText name = u.field("Category, e.g. Food");
        EditText amt = u.field("Monthly limit");
        amt.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        BigDecimal cur = cat == null ? null : L.budgets.get(cat);
        if (cur != null) amt.setText(Ledger.plain(cur));
        if (cat == null) box.addView(name);
        box.addView(amt);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(cat == null ? "Monthly budget" : "Monthly budget for " + cat)
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    String c = cat != null ? cat : L.matchCategory(name.getText().toString());
                    BigDecimal v = Ledger.parse(amt.getText().toString());
                    if (c.isEmpty() || v == null || v.signum() <= 0) return;
                    queue("budget", fields("category", c, "amount", Ledger.plain(v)), "Budget for " + c);
                });
        if (cur != null) b.setNeutralButton("Remove", (d, w) ->
                queue("budget", fields("category", cat, "amount", "0"), "Remove budget for " + cat));
        AlertDialog d = b.show();
        (cat == null ? name : amt).requestFocus();
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }

    // ---------------------------------------------------------------- Activity: bank SMS to review, then every entry

    private void activityTab() {
        header("Activity", null);
        smsCard();
        if (!L.loaded) { notLoaded(); return; }
        reviewBox = u.vcol();
        content.addView(reviewBox);
        fillReview();
        EditText search = u.field("Search entries");
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setText(query);
        search.addTextChangedListener(new Watcher(s -> { query = s; historyLimit = 80; fillHistory(); }));
        search.setOnEditorActionListener((v, a, e) -> { hideKeyboard(); return true; });
        ((LinearLayout.LayoutParams) search.getLayoutParams()).topMargin = u.dp(16);
        content.addView(search);
        if (accountFilter != null) {
            TextView chip = u.chip(accountFilter + "  ✕");
            u.styleChip(chip, true);
            chip.setContentDescription("Showing " + accountFilter + " only. Tap to show everything");
            chip.setOnClickListener(v -> { accountFilter = null; renderTab(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = u.dp(10);
            content.addView(chip, lp);
        }
        if (catFilter != null) {
            categoryHeader();
        } else {
            String[] kinds = {"All", "Spent", "Received", "Moved"};
            String[] types = {null, "expense", "income", "transfer"};
            HorizontalScrollView chips = chipRow(java.util.Arrays.asList(kinds), () -> {
                for (int i = 0; i < types.length; i++) if (java.util.Objects.equals(types[i], typeFilter)) return kinds[i];
                return "All";
            }, pick -> {
                typeFilter = types[java.util.Arrays.asList(kinds).indexOf(pick)];
                historyLimit = 80;
                fillHistory();
            });
            ((LinearLayout) chips.getChildAt(0)).setPadding(0, u.dp(12), 0, 0);
            content.addView(chips);
        }
        historyList = u.vcol();
        content.addView(historyList);
        fillHistory();
    }

    /** Bank SMS come in by sharing them from the messages app: no SMS access needed. */
    private void smsCard() {
        if (Store.flag(this, "sms_card_hidden")) return;
        LinearLayout card = u.card();
        card.addView(u.tv("No typing needed: in your messages app, long-press a bank SMS, tap Share, "
                + "then Kharcha. It shows up here, filled in.", 15, u.text));
        TextView hide = u.link("Got it");
        hide.setGravity(Gravity.END);
        hide.setOnClickListener(v -> { Store.setFlag(this, "sms_card_hidden"); renderTab(); });
        card.addView(hide, new LinearLayout.LayoutParams(-1, -2));
        content.addView(card);
    }

    private void fillReview() {
        if (reviewBox == null) return;
        reviewBox.removeAllViews();
        int q = Store.queue(this).length();
        if (q > 0) {
            TextView t = u.tv(q + (q == 1 ? " bank SMS is" : " bank SMS are")
                    + " on this phone and will show up here after the next sync at home.", 14, u.muted);
            t.setPadding(0, u.dp(12), 0, 0);
            reviewBox.addView(t);
        }
        if (L.inbox.isEmpty()) return;
        reviewBox.addView(u.label(L.inbox.size() == 1 ? "1 to review" : L.inbox.size() + " to review"));
        for (Ledger.Item it : L.inbox) reviewBox.addView(reviewCard(it));
    }

    private View reviewCard(Ledger.Item it) {
        LinearLayout card = u.card();
        card.setClickable(true);
        card.setOnClickListener(v -> openEntryForm(null, it));
        LinearLayout top = u.hrow();
        TextView amt = Ui.medium(u.tv(signed(it.type, it.amount), 20, amountColor(it.type)));
        top.addView(amt, Ui.weight(1));
        top.addView(u.tv(dayLabel(it.date), 13, u.muted));
        card.addView(top);
        TextView what = u.tv(it.description.isEmpty() ? it.sender : it.description, 15, u.text);
        what.setPadding(0, u.dp(4), 0, 0);
        card.addView(what);
        boolean ready = complete(it.type, it.amount, it.account, it.to, it.category);
        String guess;
        if ("transfer".equals(it.type)) {
            guess = "Transfer · " + orAsk(it.account, "From?") + " → " + orAsk(it.to, "To?");
        } else {
            guess = cap(it.type) + " · " + orAsk(it.category, "Category?") + " · " + orAsk(it.account, "Account?");
        }
        TextView g = u.tv(guess, 13, u.muted);
        g.setPadding(0, u.dp(2), 0, 0);
        card.addView(g);
        if (!it.note.isEmpty()) {
            boolean dup = it.note.contains("duplicate") || it.note.contains("recorded") || it.note.contains("same reference");
            TextView n = u.tv(it.note, 13, dup ? u.danger : u.muted);
            n.setPadding(0, u.dp(6), 0, 0);
            card.addView(n);
        }
        LinearLayout row = u.hrow();
        row.setPadding(0, u.dp(14), 0, 0);      // a margin on the buttons would push them out of a centred row
        TextView skip = u.secondary("Skip");
        skip.setMinHeight(u.dp(44));
        TextView save = u.primary(ready ? "Save" : "Fill in");
        save.setMinHeight(u.dp(44));
        LinearLayout.LayoutParams l1 = Ui.weight(1), l2 = Ui.weight(1);
        l1.rightMargin = u.dp(10);
        row.addView(skip, l1);
        row.addView(save, l2);
        card.addView(row);
        skip.setOnClickListener(v -> queue("review", fields("id", it.id, "action", "skip"),
                "Skip " + L.fmt(it.amount) + " " + it.description));
        save.setOnClickListener(v -> {
            if (!ready) { openEntryForm(null, it); return; }
            JSONObject f = fields("id", it.id, "action", "save", "type", it.type, "amount", Ledger.plain(it.amount),
                    "account", it.account, "to", it.to, "category", it.category, "description", it.description,
                    "date", it.date);
            put(f, "remember", !it.last4.isEmpty() && !L.knownLast4.contains(it.last4));
            queue("review", f, label(it.description, it.category, it.amount));
        });
        return card;
    }

    private String orAsk(String v, String ask) { return v == null || v.isEmpty() ? ask : v; }

    private static boolean complete(String type, BigDecimal amount, String account, String to, String category) {
        if (amount == null || amount.signum() <= 0 || account.isEmpty()) return false;
        if ("transfer".equals(type)) return !to.isEmpty() && !to.equalsIgnoreCase(account);
        return !category.isEmpty();
    }

    private void fillHistory() {
        historyList.removeAllViews();
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<Ledger.Tx> hits = new ArrayList<>();
        Map<String, BigDecimal> daySpent = new HashMap<>();
        for (Ledger.Tx t : L.txs) {
            if (accountFilter != null && !accountFilter.equals(t.account) && !accountFilter.equals(t.to)) continue;
            if (typeFilter != null && !typeFilter.equals(t.type)) continue;
            if (catFilter != null && !("expense".equals(t.type) && t.category.equalsIgnoreCase(catFilter)
                    && t.date.startsWith(catMonth))) continue;
            if (!q.isEmpty() && !matches(t, q)) continue;
            hits.add(t);
            if ("expense".equals(t.type)) daySpent.merge(t.date, t.amount, BigDecimal::add);
        }
        int total = hits.size(), shown = 0;
        String lastDate = null;
        for (Ledger.Tx t : hits) {
            if (shown >= historyLimit) break;
            if (!t.date.equals(lastDate)) {
                LinearLayout day = u.hrow();
                day.setPadding(0, u.dp(18), 0, u.dp(2));
                day.addView(u.tv(dayLabel(t.date), 13, u.muted), Ui.weight(1));
                BigDecimal spent = daySpent.get(t.date);
                if (spent != null && spent.signum() > 0) day.addView(u.tv(L.cmp(spent) + " spent", 13, u.muted));
                historyList.addView(day);
                lastDate = t.date;
            }
            historyList.addView(txRow(t));
            shown++;
        }
        if (total == 0) {
            boolean filtered = typeFilter != null || catFilter != null || accountFilter != null;
            TextView t = u.tv(!q.isEmpty() ? "Nothing matches “" + query.trim() + "”."
                    : filtered ? "Nothing here yet." : "No entries yet. Tap + to add one.", 15, u.muted);
            t.setPadding(0, u.dp(24), 0, 0);
            historyList.addView(t);
        }
        if (total > shown) {
            TextView more = u.link("Show more");
            more.setOnClickListener(v -> { historyLimit += 200; fillHistory(); });
            historyList.addView(more, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    /** Shown above Activity after tapping a category on Home: what it adds up to, and its budget. */
    private void categoryHeader() {
        LocalDate d = safeDate(catMonth + "-01");
        String when = d.getMonth().getDisplayName(TextStyle.FULL, Locale.getDefault())
                + (d.getYear() != LocalDate.now().getYear() ? " " + d.getYear() : "");
        BigDecimal spent = L.month(catMonth).spentBy.getOrDefault(catFilter, BigDecimal.ZERO);
        BigDecimal limit = L.budgets.get(catFilter);
        LinearLayout card = u.card();
        ((LinearLayout.LayoutParams) card.getLayoutParams()).topMargin = u.dp(12);
        LinearLayout top = u.hrow();
        top.addView(g.avatar(Gfx.categoryEmoji(catFilter), catFilter, 40));
        LinearLayout col = u.vcol();
        col.addView(Ui.medium(u.tv(catFilter, 17, u.text)));
        col.addView(u.tv(when + " · " + L.cmp(spent) + " spent" + (limit != null ? " of " + L.cmp(limit) : ""), 13, u.muted));
        top.addView(col, Ui.weight(1));
        TextView close = arrow("✕", "Show all entries");
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        close.setOnClickListener(v -> { catFilter = null; renderTab(); });
        top.addView(close);
        card.addView(top);
        if (limit != null) {
            double scale = Math.max(spent.doubleValue(), limit.doubleValue());
            card.addView(g.meter(spent.doubleValue(), scale, limit.doubleValue(), u.blue));
            boolean over = spent.compareTo(limit) > 0;
            card.addView(u.tv(over ? "⚠ " + L.cmp(spent.subtract(limit)) + " over budget"
                    : L.cmp(limit.subtract(spent)) + " left this month", 12, over ? u.danger : u.muted));
        }
        TextView budget = u.link(limit == null ? "Set a budget" : "Change budget");
        budget.setPadding(0, u.dp(10), u.dp(12), 0);
        budget.setOnClickListener(v -> budgetDialog(catFilter));
        card.addView(budget, new LinearLayout.LayoutParams(-2, -2));
        content.addView(card);
    }

    private static boolean matches(Ledger.Tx t, String q) {
        return t.description.toLowerCase(Locale.ROOT).contains(q) || t.category.toLowerCase(Locale.ROOT).contains(q)
                || t.account.toLowerCase(Locale.ROOT).contains(q) || t.to.toLowerCase(Locale.ROOT).contains(q)
                || Ledger.plain(t.amount).contains(q);
    }

    private View txRow(Ledger.Tx t) {
        LinearLayout r = u.hrow();
        r.setPadding(0, u.dp(10), 0, u.dp(10));
        r.setBackground(u.ripple(Color.TRANSPARENT, u.dp(8)));
        r.setClickable(true);
        r.setOnClickListener(v -> txDialog(t));
        r.addView(g.avatar(txEmoji(t), "transfer".equals(t.type) ? t.to : t.category, 36));
        LinearLayout left = u.vcol();
        boolean plainMove = "transfer".equals(t.type) && t.description.isEmpty();
        TextView name = u.tv(plainMove ? "To " + t.to : t.title(), 15, u.text);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        left.addView(name);
        String sub = plainMove ? "From " + t.account : "transfer".equals(t.type) ? t.account + " → " + t.to
                : (t.description.isEmpty() ? t.account : t.category + " · " + t.account);
        if (t.pending()) sub += " · not synced";
        TextView s = u.tv(sub, 13, u.muted);
        s.setSingleLine(true);
        s.setEllipsize(android.text.TextUtils.TruncateAt.END);
        left.addView(s);
        r.addView(left, Ui.weight(1));
        TextView amt = u.tv(signed(t.type, t.amount), 15, amountColor(t.type));
        amt.setPadding(u.dp(12), 0, 0, 0);
        r.addView(amt);
        return r;
    }

    /** A transfer shows where the money went (a card, an FD, a fund); other entries their category. */
    private String txEmoji(Ledger.Tx t) {
        if (!"transfer".equals(t.type)) return Gfx.categoryEmoji(t.category);
        for (Ledger.Account a : L.accounts) {
            if (!a.name.equals(t.to)) continue;
            return L.w.fd(a.name) != null ? "🔒" : Gfx.accountEmoji(a.type);
        }
        return "🔁";
    }

    private void txDialog(Ledger.Tx t) {
        StringBuilder sb = new StringBuilder();
        sb.append(cap(t.type)).append(" · ").append(dayLabel(t.date)).append('\n');
        if ("transfer".equals(t.type)) sb.append(t.account).append(" → ").append(t.to);
        else sb.append(t.category).append(" · ").append(t.account);
        if (!t.description.isEmpty()) sb.append('\n').append(t.description);
        if (t.pending()) sb.append("\n\nNot on your laptop yet. It goes across at the next sync at home.");
        new AlertDialog.Builder(this)
                .setTitle(signed(t.type, t.amount))
                .setMessage(sb.toString())
                .setPositiveButton("Edit", (d, w) -> openEntryForm(t, null))
                .setNegativeButton("Delete", (d, w) -> new AlertDialog.Builder(this)
                        .setMessage("Delete this entry?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete", (d2, w2) -> deleteTx(t))
                        .show())
                .setNeutralButton("Close", null)
                .show();
    }

    private void deleteTx(Ledger.Tx t) {
        say("Deleted: " + L.fmt(t.amount) + " · " + t.title());
        if (t.pending()) {
            Store.removeOps(this, Collections.singleton(t.opId));
            changed();
        } else {
            queue("delete", fields("id", t.id), "Delete " + label(t.description, t.category, t.amount));
        }
    }

    // ---------------------------------------------------------------- settings (shown at the end of Wealth)

    void phoneSettings() {
        content.addView(u.label("This phone"));
        if (Store.phoneOnly(this)) {
            content.addView(settingRow("Adding bank SMS", u.text, v -> smsHelp()));
            content.addView(settingRow("Save a backup", u.text, v -> saveBackup()));
            content.addView(settingRow("Restore from a backup", u.text, v -> pickBackup()));
            content.addView(settingRow("Erase everything on this phone", u.danger, v -> eraseAll()));
            long at = Store.prefs(this).getLong("backup_at", 0);
            TextView when = u.tv(at == 0 ? "No backup yet. Your finances are only on this phone."
                    : "Last backup " + when(at), 13, u.muted);
            when.setPadding(0, u.dp(8), 0, 0);
            content.addView(when);
            return;
        }
        content.addView(settingRow("Adding bank SMS", u.text, v -> smsHelp()));
        content.addView(settingRow("Change laptop address", u.text, v -> changeLaptop()));
        content.addView(settingRow("Disconnect from laptop", u.danger, v -> disconnect()));
        TextView where = u.tv("Laptop: " + Store.server(this), 13, u.muted);
        where.setPadding(0, u.dp(8), 0, 0);
        content.addView(where);
    }

    void smsHelp() {
        new AlertDialog.Builder(this)
                .setTitle("Adding bank SMS")
                .setMessage("In your messages app, long-press a bank SMS, tap Share, then Kharcha. "
                        + "It shows up in Activity, already filled in, for you to check and save.\n\n"
                        + "Kharcha doesn't read your messages itself: you choose each one you share.")
                .setPositiveButton("OK", null).show();
    }

    // ---------------------------------------------------------------- phone-only: backups

    @SuppressWarnings("deprecation")
    void saveBackup() {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE, "kharcha-backup-" + LocalDate.now() + ".zip");
        try {
            startActivityForResult(i, REQ_BACKUP);
        } catch (RuntimeException e) {
            toast("This phone has no app for saving files.");
        }
    }

    @SuppressWarnings("deprecation")
    void pickBackup() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed",
                        "application/octet-stream"});
        try {
            startActivityForResult(i, REQ_RESTORE);
        } catch (RuntimeException e) {
            toast("This phone has no app for opening files.");
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_BACKUP) {
            Local.commit(this);
            JSONObject st = Store.state(this);
            try (java.io.OutputStream os = getContentResolver().openOutputStream(uri, "w")) {
                if (os == null) throw new java.io.IOException("no file");
                Backup.write(st == null ? Local.blank() : st, os);
                Store.prefs(this).edit().putLong("backup_at", System.currentTimeMillis()).apply();
                Store.version++;
                toast("Backup saved");
            } catch (Exception e) {
                toast("Couldn't save the backup. Try another place.");
            }
        } else if (req == REQ_RESTORE) {
            JSONObject st;
            try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("Couldn't open that file.");
                st = Backup.read(in);
            } catch (Exception e) {
                new AlertDialog.Builder(this).setMessage(e.getMessage() == null ? "Couldn't read that file." : e.getMessage())
                        .setPositiveButton("OK", null).show();
                return;
            }
            boolean has = Store.phoneOnly(this) && L != null && (!L.txs.isEmpty() || !L.accounts.isEmpty());
            new AlertDialog.Builder(this)
                    .setTitle("Restore this backup?")
                    .setMessage(Backup.summary(st) + (has ? "\n\nThis replaces everything now on this phone." : ""))
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Restore", (d, w) -> {
                        Store.restore(this, st);
                        Local.commit(this);
                        tab = 0;
                        render(true);
                        toast("Restored");
                    })
                    .show();
        }
    }

    void eraseAll() {
        new AlertDialog.Builder(this)
                .setTitle("Erase everything?")
                .setMessage("This deletes all your entries, accounts, investments and goals from this phone. "
                        + "Save a backup first if you might want them back.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Erase", (d, w) -> {
                    Store.wipeFinances(this);
                    Store.setMode(this, "");
                    Store.prefs(this).edit().remove("backup_at").apply();
                    tab = 0;
                    render(true);
                })
                .show();
    }

    private TextView snack;
    private final Runnable hideSnack = () -> {
        if (snack != null) snack.animate().alpha(0f).setDuration(200).withEndAction(() -> snack.setVisibility(View.GONE));
    };

    /** A short note at the bottom, e.g. what was just saved. */
    void say(String msg) {
        if (snack == null) { toast(msg); return; }
        snack.setText("✓  " + msg);
        snack.animate().cancel();
        snack.setAlpha(0f);
        snack.setVisibility(View.VISIBLE);
        snack.bringToFront();
        snack.animate().alpha(1f).setDuration(150);
        h.removeCallbacks(hideSnack);
        h.postDelayed(hideSnack, 3500);
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    View settingRow(String s, int color, View.OnClickListener click) {
        TextView t = u.tv(s, 15, color);
        t.setPadding(0, u.dp(12), 0, u.dp(12));
        t.setBackground(u.ripple(Color.TRANSPARENT, u.dp(8)));
        t.setOnClickListener(click);
        return t;
    }

    /** The router gave the laptop a new address: point the phone at it, keeping waiting changes. */
    void changeLaptop() {
        EditText address = u.field("e.g. 192.168.1.20:8000");
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(Store.server(this));
        address.setSelectAllOnFocus(true);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(u.dp(20), u.dp(8), u.dp(20), 0);
        box.addView(address);
        new AlertDialog.Builder(this)
                .setTitle("Laptop address")
                .setMessage("Type the address fin.py serve shows, or leave it empty to search this Wi-Fi. "
                        + "Changes waiting on this phone are kept.")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Connect", (d, w) -> {
                    String typed = address.getText().toString().trim();
                    toast(typed.isEmpty() ? "Looking for your laptop…" : "Connecting…");
                    new Thread(() -> {
                        String err;
                        if (typed.isEmpty()) {
                            String found = Api.findMoved(this);
                            if (found != null) Store.setServer(this, found);
                            err = found != null ? null : "Couldn't find your laptop on this Wi-Fi. "
                                    + "Check that fin.py serve is running, or type its address.";
                        } else {
                            err = Api.moveTo(this, typed);
                        }
                        h.post(() -> {
                            if (err != null) {
                                new AlertDialog.Builder(this).setMessage(err)
                                        .setPositiveButton("OK", null).show();
                                return;
                            }
                            toast("Found your laptop at " + Store.server(this));
                            render(false);
                            syncNow();
                        });
                    }).start();
                })
                .show();
    }

    void disconnect() {
        int waiting = Store.ops(this).length();
        String msg = "Disconnect from your laptop? This removes the copy of your finances from this phone.";
        if (waiting > 0) msg += " " + waiting + (waiting == 1 ? " change hasn't" : " changes haven't")
                + " reached your laptop yet and will be lost.";
        new AlertDialog.Builder(this)
                .setMessage(msg)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Disconnect", (d, w) -> {
                    Store.forget(this);
                    Store.wipeFinances(this);
                    Store.setMode(this, "");
                    tab = 0;
                    render(true);
                })
                .show();
    }

    // ================================================================ full-screen forms

    LinearLayout openPage(String title) { return openPage(title, null); }

    /** A full-screen page over the tabs; right: something for the top bar's far end (e.g. a "Later" link). */
    LinearLayout openPage(String title, View right) {
        hideKeyboard();
        LinearLayout pg = u.vcol();
        pg.setBackgroundColor(u.bg);
        pg.setClickable(true);
        LinearLayout bar = u.hrow();
        bar.setPadding(u.dp(6), u.dp(6), u.dp(20), u.dp(6));
        TextView back = arrow("‹", "Back");
        back.setTextColor(u.text);
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        back.setOnClickListener(v -> closePage());
        bar.addView(back);
        bar.addView(Ui.medium(u.tv(title, 20, u.text)), Ui.weight(1));
        if (right != null) bar.addView(right);
        pg.addView(bar);
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout body = u.vcol();
        body.setPadding(u.dp(20), u.dp(4), u.dp(20), u.dp(32));
        sv.addView(body, new ScrollView.LayoutParams(-1, -2));
        pg.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        frame.addView(pg, new FrameLayout.LayoutParams(-1, -1));
        pg.setTag(sv);
        pages.add(pg);
        page = pg;
        if (fab != null) fab.setVisibility(View.GONE);
        activeScroll = sv;
        updateBack();
        return body;
    }

    void closePage() {
        hideKeyboard();
        if (page != null) {
            frame.removeView(page);
            pages.remove(page);
        }
        page = pages.isEmpty() ? null : pages.get(pages.size() - 1);
        activeScroll = page == null ? scroll : (ScrollView) page.getTag();
        refresh();
        updateBack();
    }

    /** Back to the tab, e.g. after saving: the pages underneath would show old numbers. */
    void closeAllPages() {
        hideKeyboard();
        for (View p : pages) frame.removeView(p);
        pages.clear();
        page = null;
        activeScroll = scroll;
        refresh();
        updateBack();
    }

    /** What the entry form is currently set to. */
    private static final class Draft {
        String type, account, to, category, date;
    }

    /** A new transfer with everything filled in, e.g. "Move ₹6,000 to Emergency FD" from your plan. */
    void openTransfer(String from, String to, BigDecimal amount, String note) {
        Ledger.Tx preset = new Ledger.Tx();
        preset.type = "transfer";
        preset.account = from;
        preset.to = to;
        preset.amount = amount;
        preset.description = note;
        openEntryForm(null, null, preset);
    }

    private void openEntryForm(Ledger.Tx edit, Ledger.Item item) { openEntryForm(edit, item, null); }

    /** New entry (all null), edit an entry, review a bank SMS, or a new entry filled in from `preset`. */
    private void openEntryForm(Ledger.Tx edit, Ledger.Item item, Ledger.Tx preset) {
        if (L == null || !L.loaded) {
            new AlertDialog.Builder(this).setMessage("Sync with your laptop once at home first, so the app knows your accounts.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        LinearLayout b = openPage(item != null ? "Review" : edit != null ? "Edit entry" : preset != null ? "Move money" : "New entry");
        Draft f = new Draft();
        List<String> names = L.accountNames();
        String today = LocalDate.now().toString();
        if (edit != null) {
            f.type = edit.type; f.account = edit.account; f.to = edit.to; f.category = edit.category; f.date = edit.date;
        } else if (item != null) {
            f.type = item.type; f.account = item.account; f.to = item.to; f.category = item.category;
            f.date = item.date.isEmpty() ? today : item.date;
        } else if (preset != null) {
            f.type = preset.type; f.account = preset.account; f.to = preset.to; f.category = ""; f.date = today;
        } else {
            f.type = "expense"; f.account = L.defaultAccount.isEmpty() && !names.isEmpty() ? names.get(0) : L.defaultAccount;
            f.to = ""; f.category = ""; f.date = today;
        }
        if (!java.util.Arrays.asList(Ledger.TYPES).contains(f.type)) f.type = "expense";
        for (String keep : new String[]{f.account, f.to}) {     // editing an entry on a settled loan
            if (keep != null && !keep.isEmpty() && !names.contains(keep) && L.account(keep) != null) names.add(keep);
        }
        List<String> closed = L.closedNames();
        closed.removeAll(names);
        boolean[] showClosed = {false};

        if (item != null && !item.note.isEmpty()) {
            boolean dup = item.note.contains("duplicate") || item.note.contains("recorded") || item.note.contains("same reference");
            TextView n = u.tv(item.note, 14, dup ? u.danger : u.muted);
            n.setPadding(0, u.dp(4), 0, u.dp(4));
            b.addView(n);
        }

        // type
        LinearLayout seg = u.hrow();
        seg.setPadding(0, u.dp(8), 0, 0);
        TextView[] segs = new TextView[3];
        boolean[] accountPicked = {edit != null || item != null || preset != null};
        HorizontalScrollView[] accountRow = new HorizontalScrollView[1];
        // amount
        EditText amount = new EditText(this);
        amount.setSingleLine(true);
        amount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 36);
        amount.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        amount.setGravity(Gravity.CENTER);
        amount.setHint(L.currency + "0");
        amount.setHintTextColor(u.line);
        amount.setTextColor(u.text);
        amount.setBackground(null);
        amount.setPadding(0, u.dp(18), 0, u.dp(10));
        BigDecimal start = edit != null ? edit.amount : item != null ? item.amount : preset != null ? preset.amount : null;
        if (start != null && start.signum() > 0) amount.setText(Ledger.plain(start));

        LinearLayout dyn = u.vcol();      // category / accounts, rebuilt when the type changes
        EditText note = u.field("Note (optional)");
        if (edit != null) note.setText(edit.description);
        if (item != null) note.setText(item.description);
        if (preset != null) note.setText(preset.description);

        Runnable[] rebuild = new Runnable[1];
        for (int i = 0; i < 3; i++) {
            final String t = Ledger.TYPES[i];
            TextView s = u.chip(cap(t));
            segs[i] = s;
            LinearLayout.LayoutParams lp = Ui.weight(1);
            lp.rightMargin = i < 2 ? u.dp(8) : 0;
            seg.addView(s, lp);
            s.setOnClickListener(v -> {
                if (t.equals(f.type)) return;
                if ("transfer".equals(f.type) || "transfer".equals(t)) f.category = "";
                f.type = t;
                rebuild[0].run();
            });
        }
        rebuild[0] = () -> {
            for (int i = 0; i < 3; i++) u.styleChip(segs[i], Ledger.TYPES[i].equals(f.type));
            dyn.removeAllViews();
            boolean transfer = "transfer".equals(f.type);
            if (!transfer) {
                dyn.addView(u.label("Category"));
                EditText cat = u.field("e.g. Food, Rent, Salary");
                cat.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
                cat.setText(f.category);
                List<String> cats = L.categories(f.type);
                HorizontalScrollView chips = chipRow(cats.subList(0, Math.min(12, cats.size())), MainActivity::withIcon,
                        () -> f.category, pick -> cat.setText(pick));
                cat.addTextChangedListener(new Watcher(s -> {
                    f.category = s.trim();
                    restyle(chips, f.category);
                    if (!accountPicked[0] && accountRow[0] != null) {      // the account you used last time
                        String last = lastAccountFor(f.type, f.category, names);
                        if (last != null) {
                            f.account = last;
                            restyle(accountRow[0], last);
                        }
                    }
                }));
                ((LinearLayout.LayoutParams) cat.getLayoutParams()).topMargin = 0;
                dyn.addView(cat);
                if (!cats.isEmpty()) dyn.addView(chips);
            }
            List<String> shown = names;
            if (showClosed[0]) {
                shown = new ArrayList<>(names);
                shown.addAll(closed);
            }
            dyn.addView(u.label(transfer ? "From" : "Account"));
            accountRow[0] = chipRow(shown, () -> f.account, pick -> { f.account = pick; accountPicked[0] = true; });
            dyn.addView(accountRow[0]);
            if (transfer) {
                dyn.addView(u.label("To"));
                dyn.addView(chipRow(shown, () -> f.to, pick -> f.to = pick));
                if (!closed.isEmpty() && !showClosed[0]) {        // lending to the same person again
                    TextView more = u.link("Settled loans (" + closed.size() + ")");
                    more.setGravity(Gravity.START);
                    more.setPadding(0, u.dp(10), u.dp(12), u.dp(4));
                    more.setOnClickListener(v -> {
                        showClosed[0] = true;
                        rebuild[0].run();
                    });
                    dyn.addView(more, new LinearLayout.LayoutParams(-2, -2));
                }
            }
        };
        rebuild[0].run();

        // date
        List<String> dateOpts = new ArrayList<>();
        String yesterday = LocalDate.now().minusDays(1).toString();
        dateOpts.add("Today");
        dateOpts.add("Yesterday");
        dateOpts.add("Pick a date");
        HorizontalScrollView[] dateRow = new HorizontalScrollView[1];
        java.util.function.Supplier<String> dateSel = () -> f.date.equals(today) ? "Today"
                : f.date.equals(yesterday) ? "Yesterday" : safeDate(f.date).format(DateTimeFormatter.ofPattern("d MMM yyyy"));
        dateRow[0] = chipRow(dateOpts, dateSel, pick -> {
            if ("Today".equals(pick)) f.date = today;
            else if ("Yesterday".equals(pick)) f.date = yesterday;
            else {
                LocalDate d = safeDate(f.date);
                DatePickerDialog dp = new DatePickerDialog(this, (view, y, m, day) -> {
                    f.date = LocalDate.of(y, m + 1, day).toString();
                    showPickedDate(dateRow[0], f.date, today, yesterday);
                }, d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth());
                dp.getDatePicker().setMaxDate(System.currentTimeMillis());
                dp.show();
            }
            showPickedDate(dateRow[0], f.date, today, yesterday);
        });
        showPickedDate(dateRow[0], f.date, today, yesterday);

        CheckBox remember = null;
        if (item != null && !item.last4.isEmpty() && !L.knownLast4.contains(item.last4)) {
            remember = new CheckBox(this);
            remember.setText("Remember ••" + item.last4 + " is this account");
            remember.setTextColor(u.text);
            remember.setButtonTintList(ColorStateList.valueOf(u.accent));
            remember.setChecked(true);
            remember.setPadding(u.dp(6), u.dp(12), 0, u.dp(12));
        }

        TextView error = u.tv("", 14, u.danger);
        error.setPadding(0, u.dp(12), 0, 0);
        TextView save = u.primary("Save");

        if (edit == null && item == null && preset == null) {
            List<Ledger.Tx> usual = usualEntries(6);
            if (!usual.isEmpty()) {
                TextView again = u.label("Again");
                again.setPadding(0, u.dp(8), 0, 0);
                b.addView(again);
                HorizontalScrollView hs = new HorizontalScrollView(this);
                hs.setHorizontalScrollBarEnabled(false);
                LinearLayout row = u.hrow();
                row.setPadding(0, u.dp(8), 0, u.dp(2));
                for (Ledger.Tx t : usual) {
                    boolean tr = "transfer".equals(t.type);
                    String what = !t.description.isEmpty() ? t.description : tr ? t.account + " → " + t.to : t.category;
                    String icon = tr ? txEmoji(t) : Gfx.categoryEmoji(t.category);
                    TextView c = u.chip((icon == null ? "" : icon + " ") + what + " · " + L.fmt(t.amount));
                    c.setMaxWidth(u.dp(260));
                    c.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    c.setContentDescription("Again: " + what + ", " + L.fmt(t.amount) + ", " + (tr ? "" : t.category + ", ") + t.account);
                    c.setOnClickListener(v -> {
                        f.type = t.type; f.account = t.account; f.to = t.to; f.category = t.category;
                        accountPicked[0] = true;
                        amount.setText(Ledger.plain(t.amount));
                        note.setText(t.description);
                        rebuild[0].run();
                        hideKeyboard();
                    });
                    row.addView(c);
                }
                hs.addView(row);
                b.addView(hs);
            }
        }
        b.addView(seg);
        b.addView(amount);
        b.addView(u.divider());
        b.addView(dyn);
        b.addView(u.label("Date"));
        b.addView(dateRow[0]);
        b.addView(u.label("Note"));
        LinearLayout.LayoutParams nlp = (LinearLayout.LayoutParams) note.getLayoutParams();
        nlp.topMargin = 0;
        b.addView(note);
        if (remember != null) b.addView(remember);
        b.addView(error);
        b.addView(save);
        if (item != null) {
            TextView skip = u.link("Skip this SMS");
            skip.setTextColor(u.muted);
            skip.setOnClickListener(v -> {
                closePage();
                queue("review", fields("id", item.id, "action", "skip"), "Skip " + L.fmt(item.amount) + " " + item.description);
            });
            b.addView(skip, new LinearLayout.LayoutParams(-1, -2));
            TextView sms = u.tv(item.sender + ": " + item.body, 13, u.muted);
            sms.setPadding(0, u.dp(16), 0, 0);
            sms.setTextIsSelectable(true);
            b.addView(u.label("Original SMS"));
            b.addView(sms);
        }
        if (edit == null && item == null && (preset == null || preset.amount == null)) {
            amount.requestFocus();
            h.postDelayed(() -> getSystemService(InputMethodManager.class).showSoftInput(amount, 0), 150);
        }

        final CheckBox rem = remember;
        save.setOnClickListener(v -> {
            BigDecimal amt = Ledger.parse(amount.getText().toString());
            String desc = note.getText().toString().trim();
            String err = null;
            if (amt == null || amt.signum() <= 0) err = "Enter an amount.";
            else if (f.account == null || f.account.isEmpty()) err = "transfer".equals(f.type) ? "Pick where the money came from." : "Pick an account.";
            else if ("transfer".equals(f.type) && (f.to == null || f.to.isEmpty())) err = "Pick where the money went.";
            else if ("transfer".equals(f.type) && f.to.equalsIgnoreCase(f.account)) err = "From and To are the same account.";
            else if (!"transfer".equals(f.type) && (f.category == null || f.category.isEmpty())) err = "Pick or type a category.";
            if (err != null) {
                error.setText(err);
                return;
            }
            boolean transfer = "transfer".equals(f.type);
            JSONObject fl = fields("type", f.type, "amount", Ledger.plain(amt), "account", f.account,
                    "to", transfer ? f.to : "", "category", transfer ? "" : f.category,
                    "description", desc, "date", f.date);
            String label = label(desc, transfer ? "Transfer" : L.matchCategory(f.category), amt);
            String said = L.fmt(amt) + " · " + (transfer ? f.account + " → " + f.to
                    : L.matchCategory(f.category) + " · " + f.account);
            closePage();
            say((edit != null ? "Updated: " : "Saved: ") + said);
            if (item != null) {
                put(fl, "id", item.id);
                put(fl, "action", "save");
                put(fl, "remember", rem != null && rem.isChecked());
                queue("review", fl, label);
            } else if (edit != null && edit.pending()) {
                Store.updateOp(this, edit.opId, fl, label);   // still on the phone: just change it
                changed();
            } else if (edit != null) {
                Store.addOp(this, "delete", fields("id", edit.id), "Edit " + label);
                queue("add", fl, label);
            } else {
                queue("add", fl, label);
            }
        });
    }

    void showPickedDate(HorizontalScrollView row, String date, String today, String yesterday) {
        LinearLayout l = (LinearLayout) row.getChildAt(0);
        TextView pick = (TextView) l.getChildAt(2);
        boolean other = !date.equals(today) && !date.equals(yesterday);
        pick.setText(other ? safeDate(date).format(DateTimeFormatter.ofPattern("d MMM yyyy")) : "Pick a date");
        for (int i = 0; i < l.getChildCount(); i++) {
            u.styleChip((TextView) l.getChildAt(i), i == 0 ? date.equals(today) : i == 1 ? date.equals(yesterday) : other);
        }
    }

    /** A sideways-scrolling row of choices. */
    HorizontalScrollView chipRow(List<String> options, java.util.function.Supplier<String> selected,
                                         Consumer<String> onPick) {
        return chipRow(options, null, selected, onPick);
    }

    /** show: how each choice reads on its chip (e.g. with an icon); choices still match on the plain value. */
    HorizontalScrollView chipRow(List<String> options, java.util.function.Function<String, String> show,
                                 java.util.function.Supplier<String> selected, Consumer<String> onPick) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout l = u.hrow();
        l.setPadding(0, u.dp(8), 0, u.dp(2));
        for (String o : options) {
            TextView c = u.chip(show == null ? o : show.apply(o));
            c.setTag(o);
            c.setOnClickListener(v -> {
                onPick.accept(o);
                restyle(hs, selected.get());
            });
            l.addView(c);
        }
        hs.addView(l);
        restyle(hs, selected.get());
        return hs;
    }

    void restyle(HorizontalScrollView hs, String selected) {
        LinearLayout l = (LinearLayout) hs.getChildAt(0);
        for (int i = 0; i < l.getChildCount(); i++) {
            TextView c = (TextView) l.getChildAt(i);
            String value = c.getTag() instanceof String ? (String) c.getTag() : c.getText().toString();
            u.styleChip(c, selected != null && value.equalsIgnoreCase(selected));
        }
    }

    /** "🍲 Food": a category with its icon, for chips. */
    static String withIcon(String category) {
        String e = Gfx.categoryEmoji(category);
        return e == null ? category : e + " " + category;
    }

    /** The account last used for this kind of entry and category, if it's still open. */
    private String lastAccountFor(String type, String category, List<String> open) {
        for (Ledger.Tx t : L.txs) {
            if (type.equals(t.type) && t.category.equalsIgnoreCase(category)) {
                return open.contains(t.account) ? t.account : null;
            }
        }
        return null;
    }

    /** Your most repeated entries from the last 90 days (same kind, category, note, accounts and amount). */
    private List<Ledger.Tx> usualEntries(int max) {
        String since = LocalDate.now().minusDays(90).toString();
        Map<String, Ledger.Tx> latest = new LinkedHashMap<>();
        Map<String, Integer> count = new HashMap<>();
        for (Ledger.Tx t : L.txs) {                      // newest first
            if (t.date.compareTo(since) < 0 || t.amount == null || t.amount.signum() <= 0) continue;
            String k = t.type + "|" + t.category.toLowerCase(Locale.ROOT) + "|" + t.description.toLowerCase(Locale.ROOT)
                    + "|" + t.account + "|" + t.to + "|" + Ledger.plain(t.amount);
            latest.putIfAbsent(k, t);
            count.merge(k, 1, Integer::sum);
        }
        List<String> keys = new ArrayList<>(latest.keySet());   // already newest first
        keys.sort((a, b) -> count.get(b) - count.get(a));         // stable: ties stay newest first
        List<Ledger.Tx> out = new ArrayList<>();
        for (String k : keys) {
            if (out.size() >= max) break;
            out.add(latest.get(k));
        }
        return out;
    }

    void openAccountForm() {
        LinearLayout b = openPage("New account");
        List<String> types = new ArrayList<>();
        for (String[] t : WealthUi.MONEY_TYPES) types.add(t[0]);
        String[] type = {"bank"};
        b.addView(u.label("Name"));
        EditText name = u.field("e.g. SBI Savings, Paytm");
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        ((LinearLayout.LayoutParams) name.getLayoutParams()).topMargin = 0;
        b.addView(name);
        b.addView(u.label("Type"));
        b.addView(chipRow(types, () -> WealthUi.labelOf(WealthUi.MONEY_TYPES, type[0]),
                pick -> type[0] = WealthUi.valueOf(WealthUi.MONEY_TYPES, pick)));
        b.addView(u.label("Balance right now"));
        EditText bal = u.field("0");
        bal.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
        ((LinearLayout.LayoutParams) bal.getLayoutParams()).topMargin = 0;
        b.addView(bal);
        TextView hint = u.tv("For a credit card or a loan, enter what you owe with a minus, e.g. -4160.", 13, u.muted);
        hint.setPadding(0, u.dp(8), 0, 0);
        b.addView(hint);
        TextView error = u.tv("", 14, u.danger);
        error.setPadding(0, u.dp(12), 0, 0);
        b.addView(error);
        TextView save = u.primary("Add account");
        b.addView(save);
        name.requestFocus();
        h.postDelayed(() -> getSystemService(InputMethodManager.class).showSoftInput(name, 0), 150);
        save.setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            String bs = bal.getText().toString().trim();
            BigDecimal open = bs.isEmpty() ? BigDecimal.ZERO : Ledger.parse(bs);
            if (n.isEmpty()) { error.setText("Give the account a name."); return; }
            if (L.account(n) != null) { error.setText("You already have an account called " + L.account(n).name + "."); return; }
            if (open == null) { error.setText("The balance isn't a number."); return; }
            closePage();
            queue("account_add", fields("name", n, "type", type[0], "opening", Ledger.plain(open)), "New account " + n);
        });
    }

    // ================================================================ actions

    /** Records a change on the phone, shows it straight away, and sends it when possible. */
    void queue(String kind, JSONObject fields, String label) {
        Store.addOp(this, kind, fields, label);
        changed();
    }

    void changed() {
        Local.commit(this);                     // phone-only mode: save it now
        refresh();
        SyncJob.scheduleNow(this);
        syncNow();
    }

    private void syncNow() { syncNow(false); }

    /** look: the person tapped to sync, so search this Wi-Fi if the laptop has a new address. */
    private void syncNow(boolean look) {
        if (busy || !Store.paired(this)) return;
        busy = true;
        updateStatus();
        new Thread(() -> {
            Api.sync(this, true, look);
            h.post(() -> {
                busy = false;
                render(false);            // the laptop may have forgotten this phone
                if ("main".equals(screen)) {
                    if (Store.version != seenVersion) refresh();
                    else updateStatus();
                }
            });
        }).start();
    }

    /** Asks once, after the first SIP, FD or policy is saved, so reminders can be shown. */
    void askNotifications() {
        if (Build.VERSION.SDK_INT < 33 || Store.flag(this, "asked_notify")) return;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return;
        Store.setFlag(this, "asked_notify");
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFY);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == REQ_NOTIFY) Reminders.schedule(this);
    }

    // ================================================================ small helpers

    String signed(String type, BigDecimal v) {
        String s = L.fmt(v);
        return "expense".equals(type) ? "−" + s : "income".equals(type) ? "+" + s : s;
    }

    private int amountColor(String type) {
        return "income".equals(type) ? u.good : "transfer".equals(type) ? u.muted : u.text;
    }

    private String label(String desc, String category, BigDecimal amt) {
        return (desc == null || desc.isEmpty() ? category : desc) + " " + L.fmt(amt);
    }

    static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    static LocalDate safeDate(String s) {
        try {
            return LocalDate.parse(s);
        } catch (Exception e) {
            return LocalDate.now();
        }
    }

    static String dayLabel(String iso) {
        LocalDate d;
        try {
            d = LocalDate.parse(iso);
        } catch (Exception e) {
            return iso;
        }
        LocalDate now = LocalDate.now();
        if (d.equals(now)) return "Today";
        if (d.equals(now.minusDays(1))) return "Yesterday";
        return d.format(DateTimeFormatter.ofPattern(d.getYear() == now.getYear() ? "EEE, d MMM" : "d MMM yyyy"));
    }

    static JSONObject fields(Object... kv) {
        JSONObject o = new JSONObject();
        for (int i = 0; i + 1 < kv.length; i += 2) put(o, (String) kv[i], kv[i + 1] == null ? "" : kv[i + 1]);
        return o;
    }

    static void put(JSONObject o, String k, Object v) {
        try {
            o.put(k, v);
        } catch (JSONException ignored) {
        }
    }

    <T extends View> T spaced(T v, int topDp) {
        v.setPadding(v.getPaddingLeft(), u.dp(topDp), v.getPaddingRight(), v.getPaddingBottom());
        return v;
    }

    private void enable(TextView b, boolean on) {
        b.setEnabled(on);
        b.setAlpha(on ? 1f : 0.4f);
    }

    void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus != null) {
            focus.clearFocus();
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
    }

    @SuppressWarnings("deprecation")
    private void systemBarIcons() {
        if (u.night) return;
        if (Build.VERSION.SDK_INT >= 30) {
            int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getDecorView().post(() -> {
                WindowInsetsController c = getWindow().getInsetsController();
                if (c != null) c.setSystemBarsAppearance(flags, flags);
            });
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
    }

    /** TextWatcher that only cares about the new text. */
    static final class Watcher implements TextWatcher {
        private final Consumer<String> after;
        Watcher(Consumer<String> after) { this.after = after; }
        public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
        public void onTextChanged(CharSequence s, int a, int b, int c) {}
        public void afterTextChanged(Editable s) { after.accept(s.toString()); }
    }
}
