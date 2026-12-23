package dev.yazwa.nekoclock;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Calendar;
import java.util.Locale;

/** Settings screen: live preview of the widget plus the few knobs it needs. */
public class MainActivity extends Activity {
    private static final String TAG = ClockService.TAG;
    private static final int PREVIEW_SCALE = 2;

    // Material 3 baseline dark scheme: only official color roles, no custom palette.
    private static final int C_SURFACE = 0xFF141218;
    private static final int C_SURFACE_CONTAINER = 0xFF211F26;
    private static final int C_SURFACE_CONTAINER_HIGHEST = 0xFF36343B;
    private static final int C_ON_SURFACE = 0xFFE6E0E9;
    private static final int C_ON_SURFACE_VARIANT = 0xFFCAC4D0;
    private static final int C_OUTLINE = 0xFF938F99;
    private static final int C_OUTLINE_VARIANT = 0xFF49454F;
    private static final int C_PRIMARY = 0xFFD0BCFF;
    private static final int C_ON_PRIMARY = 0xFF381E72;
    private static final int C_SECONDARY_CONTAINER = 0xFF4A4458;
    private static final int C_ON_SECONDARY_CONTAINER = 0xFFE8DEF8;

    private static final int[] SPEEDS = {50, 75, 100, 150, 200, 300};

    private Typeface medium;
    private Typeface regular;

    private LinearLayout col;
    private LinearLayout updateBanner;
    private TextView updateBannerText;
    private String updateUrl;
    private ImageView preview;
    private TextView previewInfo;
    private TextView statusText;
    private View statusDot;
    private ThemeCarouselView themeCarousel;
    private TextView themeHintView;
    private View animRow;
    private View animDivider;
    private View speedRow;
    private View speedDivider;
    private TextView speedValue;
    private TextView scaleValue;
    private TextView notifValue;
    private TextView batteryValue;
    private ToggleView ampmToggle;
    private ToggleView colonToggle;
    private ToggleView animToggle;
    private TextView langEnCheck;
    private TextView langRuCheck;

    private Handler handler;
    private Bitmap previewBitmap;
    private Canvas previewCanvas;
    private String lastInfo = "";

    private final Runnable previewTick = new Runnable() {
        @Override
        public void run() {
            try {
                BitmapDrawable frame = previewFrame();
                preview.setImageDrawable(frame);
                updatePreviewInfo();
            } catch (Throwable t) {
                Log.w(TAG, "preview failed", t);
            }
            if (handler != null) {
                boolean fast = Prefs.anim(MainActivity.this) && Sprites.isAnimated();
                handler.postDelayed(this, fast ? 100 : 1000);
            }
        }
    };

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private String versionName() {
        try {
            String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return v == null ? "" : "v" + v;
        } catch (Throwable t) {
            return "";
        }
    }

    private GradientDrawable shape(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable shape(int color, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable d = shape(color, radiusDp);
        d.setStroke(Math.max(1, dp(strokeDp)), strokeColor);
        return d;
    }

    private static ColorStateList rippleColor() {
        return ColorStateList.valueOf(0x1FE6E0E9);
    }

    private RippleDrawable rippleOver(Drawable content, Drawable mask) {
        return new RippleDrawable(rippleColor(), content, mask);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.setStatusBarColor(C_SURFACE);
        window.setNavigationBarColor(C_SURFACE);

        medium = getResources().getFont(R.font.nunito_medium);
        regular = getResources().getFont(R.font.nunito_regular);

        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int base = dp(16);
        col.setPadding(base, base, base, base);

        buildHeader();
        buildUpdateBanner();
        buildPreview();
        buildPin();
        buildAppearance();
        buildSystem();
        buildLanguage();
        buildStatus();
        buildFooter();
        applyNunito(col);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackgroundColor(C_SURFACE);
        scroll.addView(col, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            // Padding on the ScrollView (not the child) keeps scrolled content clipped
            // under the transparent system bars instead of drawing over the status icons.
            scroll.setPadding(0, insets.getSystemWindowInsetTop(),
                    0, insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(scroll);

        refreshUi();
        checkForUpdates();

        if (Build.VERSION.SDK_INT >= 33 && !Prefs.hideNotif(this) && !hasNotifPermission()) {
            try {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
            } catch (Throwable ignored) {
            }
        }
        ClockService.start(this, null);
    }

    // ---------------------------------------------------------------- layout

    private void applyNunito(View view) {
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            if (tv.getTypeface() != medium) tv.setTypeface(regular);
        } else if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) applyNunito(g.getChildAt(i));
        }
    }

    private void buildHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_launcher);
        icon.setAdjustViewBounds(true);
        icon.setBackground(shape(C_SURFACE_CONTAINER, 12));
        icon.setClipToOutline(true);
        row.addView(icon, new LinearLayout.LayoutParams(dp(46), dp(46)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(14), 0, 0, 0);

        TextView name = new TextView(this);
        name.setText(R.string.app_name);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        name.setTextColor(C_ON_SURFACE);
        name.setTypeface(medium);
        titles.addView(name);

        TextView sub = new TextView(this);
        sub.setText(R.string.tagline);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        sub.setTextColor(C_ON_SURFACE_VARIANT);
        titles.addView(sub);

        row.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView version = new TextView(this);
        version.setText(versionName());
        version.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        version.setTextColor(C_ON_SECONDARY_CONTAINER);
        version.setTypeface(medium);
        version.setLetterSpacing(0.02f);
        version.setPadding(dp(10), dp(4), dp(10), dp(4));
        version.setBackground(shape(C_SECONDARY_CONTAINER, 8));
        row.addView(version);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(18);
        col.addView(row, lp);
    }

    private void buildUpdateBanner() {
        updateBanner = new LinearLayout(this);
        updateBanner.setOrientation(LinearLayout.HORIZONTAL);
        updateBanner.setGravity(Gravity.CENTER_VERTICAL);
        updateBanner.setMinimumHeight(dp(44));
        updateBanner.setPadding(dp(14), dp(8), dp(12), dp(8));
        updateBanner.setBackground(rippleOver(shape(C_SECONDARY_CONTAINER, 12),
                shape(Color.WHITE, 12)));
        updateBanner.setVisibility(View.GONE);

        View dot = new View(this);
        dot.setBackground(shape(C_PRIMARY, 4));
        updateBanner.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));

        updateBannerText = new TextView(this);
        updateBannerText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        updateBannerText.setTextColor(C_ON_SECONDARY_CONTAINER);
        updateBannerText.setTypeface(medium);
        updateBannerText.setPadding(dp(10), 0, dp(8), 0);
        updateBanner.addView(updateBannerText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        arrow.setTextColor(C_PRIMARY);
        arrow.setTypeface(medium);
        updateBanner.addView(arrow);

        updateBanner.setOnClickListener(v -> {
            if (updateUrl != null) openUrl(updateUrl);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        col.addView(updateBanner, lp);
    }

    private void checkForUpdates() {
        UpdateChecker.check(this, (latest, url) -> {
            if (isFinishing() || isDestroyed()) return;
            if (!UpdateChecker.isNewer(latest, versionName())) return;
            updateUrl = url;
            updateBannerText.setText(getString(R.string.update_available, latest));
            updateBanner.setVisibility(View.VISIBLE);
        });
    }

    private void buildPreview() {
        LinearLayout card = card();

        LinearLayout caption = new LinearLayout(this);
        caption.setOrientation(LinearLayout.HORIZONTAL);
        caption.setGravity(Gravity.CENTER_VERTICAL);

        TextView cap = new TextView(this);
        cap.setText(R.string.preview);
        cap.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        cap.setTextColor(C_ON_SURFACE_VARIANT);
        cap.setLetterSpacing(0.04f);
        cap.setTypeface(medium);
        caption.addView(cap, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        previewInfo = new TextView(this);
        previewInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        previewInfo.setTextColor(C_PRIMARY);
        previewInfo.setTypeface(medium);
        caption.addView(previewInfo);

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setPadding(dp(16), dp(16), dp(16), dp(16));

        inner.addView(caption);

        preview = new ImageView(this);
        preview.setAdjustViewBounds(true);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setPadding(dp(6), dp(12), dp(6), dp(10));
        inner.addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(132)));

        card.addView(inner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        col.addView(card);
    }

    private void buildAppearance() {
        sectionLabel(getString(R.string.section_appearance));
        LinearLayout card = card();

        themeHintView = subtitleView("");
        LinearLayout themeHeader = rowViews(getString(R.string.theme), themeHintView, null);
        themeHeader.setMinimumHeight(0);
        themeHeader.setPadding(dp(16), dp(12), dp(16), dp(2));
        themeHeader.setBackground(null);
        card.addView(themeHeader);

        String[] labels = new String[Sprites.THEME_IDS.length];
        int selected = 0;
        String currentTheme = Prefs.theme(this);
        for (int i = 0; i < labels.length; i++) {
            labels[i] = themeLabel(Sprites.THEME_IDS[i]);
            if (Sprites.THEME_IDS[i].equals(currentTheme)) selected = i;
        }
        themeCarousel = new ThemeCarouselView(this, labels, selected);
        themeCarousel.setContentDescription(getString(R.string.theme));
        themeCarousel.setOnThemeSelectedListener(index -> {
            String next = Sprites.THEME_IDS[index];
            if (next.equals(Prefs.theme(this))) return;
            Prefs.theme(this, next);
            Sprites.load(this, next);
            refreshUi();
            rebuild();
        });
        card.addView(themeCarousel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));
        card.addView(divider());

        ampmToggle = new ToggleView(this);
        card.addView(toggleRow(getString(R.string.ampm), getString(R.string.ampm_hint), ampmToggle, () -> {
            Prefs.amPm(this, !Prefs.amPm(this));
            refreshUi();
            rebuild();
        }));
        card.addView(divider());

        colonToggle = new ToggleView(this);
        card.addView(toggleRow(getString(R.string.colon), getString(R.string.colon_hint), colonToggle, () -> {
            Prefs.colon(this, !Prefs.colon(this));
            refreshUi();
            rebuild();
        }));
        card.addView(divider());

        animToggle = new ToggleView(this);
        animRow = toggleRow(getString(R.string.animation), getString(R.string.animation_hint), animToggle, () -> {
            Prefs.anim(this, !Prefs.anim(this));
            refreshUi();
            rebuild();
        });
        card.addView(animRow);
        animDivider = divider();
        card.addView(animDivider);

        speedValue = valueLabel();
        speedRow = stepperRow(getString(R.string.speed), getString(R.string.speed_hint), speedValue,
                () -> cycleSpeed(-1), () -> cycleSpeed(1));
        card.addView(speedRow);
        speedDivider = divider();
        card.addView(speedDivider);

        scaleValue = valueLabel();
        card.addView(stepperRow(getString(R.string.scale), getString(R.string.scale_hint), scaleValue,
                () -> cycleScale(-1), () -> cycleScale(1)));

        col.addView(card);
    }

    private void buildSystem() {
        sectionLabel(getString(R.string.section_system));
        LinearLayout card = card();

        notifValue = smallValue();
        LinearLayout notif = valueRow(getString(R.string.notification), getString(R.string.notification_hint), notifValue);
        notif.setOnClickListener(v -> {
            Prefs.hideNotif(this, !Prefs.hideNotif(this));
            applyNotifMode();
        });
        card.addView(notif);
        card.addView(divider());

        batteryValue = smallValue();
        LinearLayout battery = valueRow(getString(R.string.background_work),
                getString(R.string.background_work_hint), batteryValue);
        battery.setOnClickListener(v -> batteryExempt());
        card.addView(battery);

        col.addView(card);
    }

    private void buildPin() {
        TextView pin = primaryButton(getString(R.string.add_widget));
        pin.setOnClickListener(v -> pinWidget());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        lp.topMargin = dp(4);
        col.addView(pin, lp);
    }

    /** Language stays labelled in English on purpose: everyone recognises it. */
    private void buildLanguage() {
        sectionLabel("LANGUAGE");
        LinearLayout card = card();
        card.addView(languageRow("English", "en", true));
        card.addView(divider());
        card.addView(languageRow("Russian / Русский", "ru", false));
        col.addView(card);
    }

    private LinearLayout languageRow(String label, String tag, boolean english) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(56));
        r.setPadding(dp(16), dp(8), dp(16), dp(8));
        r.setBackground(rippleOver(null, new ColorDrawable(Color.WHITE)));

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(C_ON_SURFACE);
        t.setTypeface(medium);
        r.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView check = new TextView(this);
        check.setText("✓");
        check.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        check.setTextColor(C_PRIMARY);
        check.setGravity(Gravity.CENTER);
        check.setMinWidth(dp(24));
        r.addView(check);
        if (english) {
            langEnCheck = check;
        } else {
            langRuCheck = check;
        }

        r.setOnClickListener(v -> setLanguage(tag));
        return r;
    }

    private String currentLang() {
        String tag = Prefs.lang(this);
        if (tag == null || tag.isEmpty()) tag = Locale.getDefault().getLanguage();
        return "en".equals(tag) ? "en" : "ru";
    }

    private void setLanguage(String tag) {
        if (tag.equals(currentLang())) return;
        Prefs.lang(this, tag);
        recreate();
    }

    private void updateLanguage() {
        boolean en = "en".equals(currentLang());
        if (langEnCheck != null) langEnCheck.setVisibility(en ? View.VISIBLE : View.INVISIBLE);
        if (langRuCheck != null) langRuCheck.setVisibility(en ? View.INVISIBLE : View.VISIBLE);
    }

    @Override
    protected void attachBaseContext(Context base) {
        // The in-app choice overrides the system locale for this process.
        String lang = Prefs.lang(base);
        if (!lang.isEmpty()) {
            Configuration cfg = new Configuration(base.getResources().getConfiguration());
            cfg.setLocale(new Locale(lang));
            base = base.createConfigurationContext(cfg);
        }
        super.attachBaseContext(base);
    }

    private void buildStatus() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6), dp(16), dp(6), dp(0));

        statusDot = new View(this);
        statusDot.setBackground(shape(C_PRIMARY, 4));
        row.addView(statusDot, new LinearLayout.LayoutParams(dp(8), dp(8)));

        statusText = new TextView(this);
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        statusText.setTextColor(C_ON_SURFACE_VARIANT);
        statusText.setPadding(dp(9), 0, 0, 0);
        row.addView(statusText, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        col.addView(row);
    }

    private void buildFooter() {
        TextView foot = new TextView(this);
        foot.setText(R.string.footer);
        foot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        foot.setTextColor(C_ON_SURFACE_VARIANT);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(24), 0, dp(8));
        foot.setClickable(true);
        foot.setOnClickListener(v -> openUrl("https://github.com/journey-ad/Moe-Counter"));
        col.addView(foot);
    }

    // ------------------------------------------------------------- components

    private LinearLayout card() {
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(shape(C_SURFACE_CONTAINER, 16));
        g.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        g.setLayoutParams(lp);
        return g;
    }

    private void sectionLabel(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTextColor(C_ON_SURFACE_VARIANT);
        t.setLetterSpacing(0.04f);
        t.setTypeface(medium);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        lp.bottomMargin = dp(8);
        col.addView(t, lp);
    }

    private TextView subtitleView(String text) {
        TextView s = new TextView(this);
        s.setText(text);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        s.setTextColor(C_ON_SURFACE_VARIANT);
        s.setPadding(0, dp(2), 0, 0);
        return s;
    }

    private LinearLayout row(String title, String subtitle, View right) {
        return rowViews(title, subtitle == null ? null : subtitleView(subtitle), right);
    }

    private LinearLayout rowViews(String title, TextView subtitle, View right) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(72));
        r.setPadding(dp(16), dp(12), dp(16), dp(12));
        r.setBackground(rippleOver(null, new ColorDrawable(Color.WHITE)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(C_ON_SURFACE);
        t.setTypeface(medium);
        texts.addView(t);
        if (subtitle != null) texts.addView(subtitle);

        r.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (right != null) r.addView(right, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    /** Two-line list item: title and a small trailing value on the first line, hint below. */
    private LinearLayout valueRow(String title, String subtitle, TextView value) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setMinimumHeight(dp(72));
        r.setPadding(dp(16), dp(12), dp(16), dp(12));
        r.setBackground(rippleOver(null, new ColorDrawable(Color.WHITE)));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(C_ON_SURFACE);
        t.setTypeface(medium);
        top.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.leftMargin = dp(12);
        top.addView(value, vp);

        r.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (subtitle != null) {
            TextView s = new TextView(this);
            s.setText(subtitle);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            s.setTextColor(C_ON_SURFACE_VARIANT);
            s.setPadding(0, dp(2), 0, 0);
            r.addView(s);
        }
        return r;
    }

    private LinearLayout toggleRow(String title, String subtitle, ToggleView toggle,
                                   final Runnable onToggle) {
        LinearLayout r = row(title, subtitle, toggle);
        r.setOnClickListener(v -> onToggle.run());
        return r;
    }

    private LinearLayout stepperBox(TextView value, final Runnable onMinus, final Runnable onPlus) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);

        TextView minus = roundButton("−");
        minus.setOnClickListener(v -> onMinus.run());
        box.addView(minus);

        value.setGravity(Gravity.CENTER);
        value.setMinWidth(dp(54));
        box.addView(value);

        TextView plus = roundButton("+");
        plus.setOnClickListener(v -> onPlus.run());
        box.addView(plus);
        return box;
    }

    private LinearLayout stepperRow(String title, String subtitle, TextView value,
                                    final Runnable onMinus, final Runnable onPlus) {
        return row(title, subtitle, stepperBox(value, onMinus, onPlus));
    }

    private TextView valueLabel() {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(C_ON_SURFACE);
        t.setTypeface(medium);
        return t;
    }

    private TextView smallValue() {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTextColor(C_ON_SURFACE_VARIANT);
        t.setTypeface(medium);
        return t;
    }

    private TextView roundButton(String symbol) {
        TextView b = new TextView(this);
        b.setText(symbol);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        b.setTextColor(C_ON_SURFACE_VARIANT);
        b.setTypeface(medium);
        b.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.TRANSPARENT);
        circle.setStroke(Math.max(1, dp(1)), C_OUTLINE);
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        b.setBackground(rippleOver(circle, mask));
        b.setClickable(true);
        b.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(40));
        b.setLayoutParams(lp);
        return b;
    }

    private TextView primaryButton(String text) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(C_ON_PRIMARY);
        b.setTypeface(medium);
        b.setGravity(Gravity.CENTER);
        b.setLetterSpacing(0.01f);
        GradientDrawable fill = shape(C_PRIMARY, 20);
        GradientDrawable mask = shape(Color.WHITE, 20);
        b.setBackground(rippleOver(fill, mask));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(C_OUTLINE_VARIANT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(16);
        v.setLayoutParams(lp);
        return v;
    }

    // ------------------------------------------------------------- behaviour

    private String themeLabel(String id) {
        if ("naked".equals(id)) return getString(R.string.theme_naked);
        if ("green".equals(id)) return getString(R.string.theme_green);
        if ("summer".equals(id)) return getString(R.string.theme_summer);
        if ("pink".equals(id)) return getString(R.string.theme_pink);
        if ("blue".equals(id)) return getString(R.string.theme_blue);
        if ("purple".equals(id)) return getString(R.string.theme_purple);
        return getString(R.string.theme_rule34);
    }

    private void cycleSpeed(int dir) {
        int cur = Prefs.speed(this);
        int idx = 2;
        for (int i = 0; i < SPEEDS.length; i++) {
            if (SPEEDS[i] == cur) {
                idx = i;
                break;
            }
        }
        Prefs.speed(this, SPEEDS[(idx + dir + SPEEDS.length) % SPEEDS.length]);
        refreshUi();
        rebuild();
    }

    private void cycleScale(int dir) {
        int s = Prefs.scale(this);
        Prefs.scale(this, (s + dir + 7) % 7);
        refreshUi();
        rebuild();
    }

    private void refreshUi() {
        if (ampmToggle != null) ampmToggle.setOn(Prefs.amPm(this), true);
        if (colonToggle != null) colonToggle.setOn(Prefs.colon(this), true);
        if (animToggle != null) animToggle.setOn(Prefs.anim(this), true);
        Sprites.load(this);
        if (themeHintView != null) {
            themeHintView.setText(Sprites.isAnimated()
                    ? R.string.theme_animated : R.string.theme_static);
        }
        int animVisibility = Sprites.isAnimated() ? View.VISIBLE : View.GONE;
        if (animRow != null) animRow.setVisibility(animVisibility);
        if (animDivider != null) animDivider.setVisibility(animVisibility);
        if (speedRow != null) speedRow.setVisibility(animVisibility);
        if (speedDivider != null) speedDivider.setVisibility(animVisibility);
        if (speedValue != null) speedValue.setText(speedLabel(Prefs.speed(this)));
        if (scaleValue != null) scaleValue.setText(scaleLabel());
        if (notifValue != null) notifValue.setText(notifLabel());
        if (batteryValue != null) batteryValue.setText(batteryLabel());
        updateLanguage();
        updateStatus();
        updatePreviewInfo();
    }

    private void updateStatus() {
        if (statusText == null) return;
        int count = widgetCount();
        if (count > 0) {
            statusText.setText(count > 1
                    ? getString(R.string.widget_on_screen_count, count)
                    : getString(R.string.widget_on_screen));
            if (statusDot != null) statusDot.setBackground(shape(C_PRIMARY, 4));
        } else {
            statusText.setText(R.string.widget_missing);
            if (statusDot != null) statusDot.setBackground(shape(C_OUTLINE, 4));
        }
    }

    private void updatePreviewInfo() {
        if (previewInfo == null) return;
        Calendar cal = Calendar.getInstance();
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        if (Prefs.amPm(this)) {
            hour = hour % 12;
            if (hour == 0) hour = 12;
        }
        String time = String.format(Locale.US, "%02d:%02d", hour, cal.get(Calendar.MINUTE));
        String info = time + " · " + scaleLabel();
        if (!info.equals(lastInfo)) {
            lastInfo = info;
            previewInfo.setText(info);
        }
    }

    private String scaleLabel() {
        int s = Prefs.scale(this);
        return s == 0 ? getString(R.string.scale_auto) : (s + "×");
    }

    private String speedLabel(int s) {
        Locale loc = getResources().getConfiguration().getLocales().get(0);
        String v = String.format(loc, "%.2f", s / 100f);
        while (v.endsWith("0")) v = v.substring(0, v.length() - 1);
        if (v.endsWith(".") || v.endsWith(",")) v = v.substring(0, v.length() - 1);
        return v + "×";
    }

    private String notifLabel() {
        return Prefs.hideNotif(this) ? getString(R.string.state_hidden) : getString(R.string.state_visible);
    }

    private String batteryLabel() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())
                    ? getString(R.string.state_allowed) : getString(R.string.state_restricted);
        } catch (Throwable t) {
            return getString(R.string.state_restricted);
        }
    }

    private boolean hasNotifPermission() {
        if (Build.VERSION.SDK_INT < 33) return true;
        try {
            return checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private void applyNotifMode() {
        boolean hide = Prefs.hideNotif(this);
        if (hide) {
            if (hasNotifPermission() && Build.VERSION.SDK_INT >= 33) {
                toast(getString(R.string.toast_notifications_off));
                try {
                    Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                    i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                    startActivity(i);
                } catch (Throwable t) {
                    Log.w(TAG, "notification settings failed", t);
                }
            }
        } else if (Build.VERSION.SDK_INT >= 33 && !hasNotifPermission()) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7);
        }
        refreshUi();
        rebuild();
    }

    private void rebuild() {
        ClockService.start(this, ClockService.ACTION_REBUILD);
    }

    /** Pixel art must stay sharp: no bilinear filtering when the preview is resized. */
    private BitmapDrawable previewFrame() {
        BitmapDrawable d = new BitmapDrawable(getResources(), renderClock());
        d.setFilterBitmap(false);
        return d;
    }

    private Bitmap renderClock() {
        Sprites.load(this);
        Calendar cal = Calendar.getInstance();
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int minute = cal.get(Calendar.MINUTE);
        if (Prefs.amPm(this)) {
            hour = hour % 12;
            if (hour == 0) hour = 12;
        }
        String digits = String.format(Locale.US, "%02d%02d", hour, minute);
        boolean colon = Prefs.colon(this);
        boolean anim = Prefs.anim(this) && Sprites.isAnimated();
        long el = SystemClock.elapsedRealtime();

        int seps = colon ? (digits.length() > 4 ? 2 : 1) : 0;
        int w = (digits.length() * Sprites.W + seps * Sprites.COLON_W) * PREVIEW_SCALE;
        int h = Sprites.H * PREVIEW_SCALE;
        if (previewBitmap == null || previewBitmap.getWidth() != w || previewBitmap.getHeight() != h) {
            previewBitmap = Bitmap.createBitmap(Math.max(1, w), h, Bitmap.Config.ARGB_8888);
            previewCanvas = new Canvas(previewBitmap);
        }
        Canvas cv = previewCanvas;
        cv.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);
        int x = 0;
        for (int i = 0; i < digits.length(); i++) {
            int d = digits.charAt(i) - '0';
            int f = anim ? Sprites.frameAt(d, el, Prefs.speed(this)) : 0;
            Sprites.draw(cv, d, f, PREVIEW_SCALE, x, 0);
            x += Sprites.W * PREVIEW_SCALE;
            if (colon && (i == 1 || (i == 3 && digits.length() > 4))) {
                Bitmap c = Sprites.colon(PREVIEW_SCALE);
                if (c != null) cv.drawBitmap(c, x, 0, null);
                x += Sprites.COLON_W * PREVIEW_SCALE;
            }
        }
        return previewBitmap;
    }

    private int widgetCount() {
        try {
            return AppWidgetManager.getInstance(this)
                    .getAppWidgetIds(new ComponentName(this, ClockWidget.class)).length;
        } catch (Throwable t) {
            return 0;
        }
    }

    private void pinWidget() {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(this);
            if (Build.VERSION.SDK_INT >= 26 && m.isRequestPinAppWidgetSupported()) {
                m.requestPinAppWidget(new ComponentName(this, ClockWidget.class), null, null);
                toast(getString(R.string.toast_pin_confirm));
            } else {
                toast(getString(R.string.toast_pin_manual));
            }
        } catch (Throwable t) {
            Log.w(TAG, "pin failed", t);
            toast(getString(R.string.toast_pin_failed));
        }
    }

    private void batteryExempt() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
                toast(getString(R.string.toast_background_allowed));
                return;
            }
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            toast(getString(R.string.toast_battery_settings));
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            toast(getString(R.string.toast_link_failed));
        }
    }

    private void toast(String t) {
        Toast.makeText(this, t, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler = new Handler(Looper.getMainLooper());
        lastInfo = "";
        handler.post(previewTick);
        refreshUi();
        // Keeps the widget flow alive while the user is in the app (see ClockService).
        ClockService.start(this, null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (handler != null) {
            handler.removeCallbacksAndMessages(null);
            handler = null;
        }
    }

    // -------------------------------------------------------------- the switch

    /** Material-ish track+thumb switch, drawn by hand: no AndroidX in this project. */
    private static final class ToggleView extends View {
        private static final int TRACK_W = 52;
        private static final int TRACK_H = 32;
        private static final int INSET = 4;
        private static final int THUMB = 24;

        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;
        private boolean on;
        private float pos;
        private ValueAnimator anim;

        ToggleView(Context c) {
            super(c);
            density = c.getResources().getDisplayMetrics().density;
            setMinimumWidth(d(TRACK_W));
            setMinimumHeight(d(TRACK_H));
            setLayoutParams(new LinearLayout.LayoutParams(d(TRACK_W), d(TRACK_H)));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            // Fixed size no matter what LayoutParams the row hands us.
            setMeasuredDimension(d(TRACK_W), d(TRACK_H));
        }

        private int d(float v) {
            return Math.round(v * density);
        }

        void setOn(boolean value, boolean animate) {
            float target = value ? 1f : 0f;
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
            on = value;
            if (!animate) {
                pos = target;
                invalidate();
                return;
            }
            if (Math.abs(pos - target) < 0.001f) {
                pos = target;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(pos, target);
            anim.setDuration(160);
            anim.setInterpolator(new DecelerateInterpolator(1.6f));
            anim.addUpdateListener(a -> {
                pos = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth();
            float h = getHeight();
            float r = h / 2f;

            trackPaint.setStyle(Paint.Style.FILL);
            trackPaint.setColor(blend(C_SURFACE_CONTAINER_HIGHEST, C_PRIMARY, pos));
            cv.drawRoundRect(0, 0, w, h, r, r, trackPaint);

            float thumbR = d(THUMB) / 2f;
            float x = d(INSET) + thumbR + pos * (w - 2f * d(INSET) - 2f * thumbR);
            thumbPaint.setColor(blend(C_OUTLINE, C_ON_PRIMARY, pos));
            cv.drawCircle(x, h / 2f, thumbR, thumbPaint);
        }

        private static int blend(int from, int to, float t) {
            float k = Math.max(0f, Math.min(1f, t));
            int aa = from >>> 24, ar = (from >> 16) & 0xFF, ag = (from >> 8) & 0xFF, ab = from & 0xFF;
            int ba = to >>> 24, br = (to >> 16) & 0xFF, bg = (to >> 8) & 0xFF, bb = to & 0xFF;
            int a = (int) (aa + (ba - aa) * k);
            int r = (int) (ar + (br - ar) * k);
            int g = (int) (ag + (bg - ag) * k);
            int b = (int) (ab + (bb - ab) * k);
            return (a << 24) | (r << 16) | (g << 8) | b;
        }
    }
}
