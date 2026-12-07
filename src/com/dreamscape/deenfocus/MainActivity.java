package com.dreamscape.deenfocus;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.MobileAds;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deen Focus launcher home: next prayer countdown, daily Deen patience score,
 * today's prayer times, and a grid of allowed apps.
 */
public class MainActivity extends Activity {

    // GOOGLE TEST ad unit ID (try-out build only). Banner only — the
    // full-screen interstitial was removed in v1.2: a pop-up ad every few
    // minutes does not belong in a prayer app.
    private static final String BANNER_AD_ID = "ca-app-pub-3940256099942544/6300978111";

    private static final int GREEN_BG = 0xFF0B3D2E;
    private static final int GREEN_CARD = 0xFF114E3B;
    private static final int GOLD = 0xFFD4AF37;
    private static final int GOLD_LIGHT = 0xFFFFE9A8;
    private static final int MINT = 0xFF9FD8B4;

    private TextView countdownView;
    private TextView nextPrayerView;
    private TextView scoreView;
    private ProgressBar scoreBar;
    private LinearLayout prayerList;
    private GridLayout appsGrid;
    private Button setLauncherBtn;
    private Button permBtn;
    private final Handler handler = new Handler();
    private int[] todayTimes;
    private String todayDate = "";

    // Icons for the prayer list rows (Fajr, Dhuhr, Asr, Maghrib, Isha).
    private static final int[] PRAYER_ICONS = {
        R.drawable.ic_moon, R.drawable.ic_sun, R.drawable.ic_sun,
        R.drawable.ic_sunset, R.drawable.ic_moon };

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            refreshTimes();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(GREEN_BG);

        ScrollView scroll = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(18), dp(24), dp(18), dp(90));
        scroll.addView(col);
        root.addView(scroll);

        // Hero header: generated mosque artwork with the brand overlaid.
        FrameLayout hero = new FrameLayout(this);
        hero.setBackground(roundedBg(GREEN_BG, 18));
        if (android.os.Build.VERSION.SDK_INT >= 21) hero.setClipToOutline(true);
        ImageView heroImg = new ImageView(this);
        heroImg.setImageResource(R.drawable.hero_bg);
        heroImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(heroImg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout heroText = new LinearLayout(this);
        heroText.setOrientation(LinearLayout.VERTICAL);
        heroText.setGravity(Gravity.CENTER);
        heroText.setBackgroundColor(0x660B3D2E);
        TextView brand = new TextView(this);
        brand.setText("DEEN FOCUS");
        brand.setTextColor(GOLD);
        brand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        brand.setTypeface(null, Typeface.BOLD);
        brand.setGravity(Gravity.CENTER);
        if (android.os.Build.VERSION.SDK_INT >= 21) brand.setLetterSpacing(0.18f);
        heroText.addView(brand);
        TextView sub = new TextView(this);
        sub.setText("Patience, one prayer at a time");
        sub.setTextColor(GOLD_LIGHT);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(4), 0, 0);
        heroText.addView(sub);
        hero.addView(heroText, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220));
        heroLp.setMargins(0, 0, 0, dp(14));
        col.addView(hero, heroLp);

        // Next prayer card
        LinearLayout card = cardLayout();
        nextPrayerView = new TextView(this);
        nextPrayerView.setTextColor(Color.WHITE);
        nextPrayerView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        nextPrayerView.setTypeface(null, Typeface.BOLD);
        nextPrayerView.setGravity(Gravity.CENTER);
        card.addView(nextPrayerView);
        countdownView = new TextView(this);
        countdownView.setTextColor(GOLD);
        countdownView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34);
        countdownView.setTypeface(null, Typeface.BOLD);
        countdownView.setGravity(Gravity.CENTER);
        card.addView(countdownView);
        col.addView(card);

        // Deen Score card
        LinearLayout scoreCard = cardLayout();
        scoreView = new TextView(this);
        scoreView.setTextColor(Color.WHITE);
        scoreView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        scoreView.setGravity(Gravity.CENTER);
        scoreCard.addView(scoreView);
        scoreBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        scoreBar.setMax(100);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        blp.setMargins(0, dp(10), 0, 0);
        scoreCard.addView(scoreBar, blp);
        col.addView(scoreCard);

        // Prayer list
        TextView plTitle = sectionTitle("Today's prayers");
        col.addView(plTitle);
        prayerList = new LinearLayout(this);
        prayerList.setOrientation(LinearLayout.VERTICAL);
        col.addView(prayerList);

        // Apps grid
        TextView appsTitle = sectionTitle("Your apps");
        col.addView(appsTitle);
        appsGrid = new GridLayout(this);
        appsGrid.setColumnCount(4);
        col.addView(appsGrid);

        // Action buttons
        Button settingsBtn = goldButton("Settings — city, locks, Brick Mode");
        settingsBtn.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        col.addView(settingsBtn, btnParams());

        Button testBtn = goldButton("Test the prayer lock (2 minutes)");
        testBtn.setOnClickListener(v -> {
            Prefs.setTestLockUntil(this, System.currentTimeMillis() + 120000);
            Toast.makeText(this, "Test lock on for 2 minutes — open a blocked app to see it.",
                    Toast.LENGTH_LONG).show();
        });
        col.addView(testBtn, btnParams());

        setLauncherBtn = goldButton("Set Deen Focus as your default launcher");
        setLauncherBtn.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
            } catch (Exception e) {
                Toast.makeText(this, "Open Settings > Apps > Default apps > Home app, and pick Deen Focus.",
                        Toast.LENGTH_LONG).show();
            }
        });
        col.addView(setLauncherBtn, btnParams());

        permBtn = goldButton("Grant permissions (usage access + overlay)");
        permBtn.setOnClickListener(v -> openPermissionSettings());
        col.addView(permBtn, btnParams());

        setContentView(root);

        MobileAds.initialize(this, s -> {});
        setupBanner(root);
        handler.post(ticker);
        refreshAll();
    }

    /** Rounded-corner background used for cards and buttons. */
    private android.graphics.drawable.GradientDrawable roundedBg(int color, int radiusDp) {
        android.graphics.drawable.GradientDrawable d =
                new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private LinearLayout cardLayout() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(roundedBg(GREEN_CARD, 18));
        if (android.os.Build.VERSION.SDK_INT >= 21) c.setElevation(dp(4));
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(12));
        c.setLayoutParams(lp);
        return c;
    }

    private TextView sectionTitle(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(GOLD);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        v.setTypeface(null, Typeface.BOLD);
        v.setPadding(0, dp(8), 0, dp(8));
        return v;
    }

    private Button goldButton(String t) {
        Button b = new Button(this);
        b.setText(t);
        b.setTextColor(GREEN_BG);
        b.setBackground(roundedBg(GOLD, 14));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout.LayoutParams btnParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        return lp;
    }

    private void openPermissionSettings() {
        if (!WatchService.hasUsageAccess(this)) {
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            Toast.makeText(this, "Find Deen Focus and allow usage access, then come back.",
                    Toast.LENGTH_LONG).show();
        } else if (!WatchService.hasOverlayPermission(this)) {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
            Toast.makeText(this, "Allow Deen Focus to draw over other apps, then come back.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void refreshAll() {
        refreshTimes();
        refreshScore();
        refreshPrayerList();
        refreshApps();
        refreshButtons();
        maybeStartService();
    }

    private void maybeStartService() {
        if (WatchService.hasUsageAccess(this) && WatchService.hasOverlayPermission(this)) {
            WatchService.start(this);
        }
    }

    private void refreshTimes() {
        Calendar now = Calendar.getInstance();
        String dateKey = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now.getTime());
        if (!dateKey.equals(todayDate) || todayTimes == null) {
            todayDate = dateKey;
            PrayerTimes.City city = Prefs.getActiveCity(this);
            todayTimes = PrayerTimes.compute(now, city.lat, city.lng, Prefs.getAsrFactor(this));
        }
        int nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int winIdx = PrayerTimes.windowPrayerIndex(nowMin, todayTimes, Prefs.getWindowMinutes(this));
        if (winIdx >= 0) {
            int prayerMin = todayTimes[PrayerTimes.PRAYER_IDX[winIdx]];
            int endMin = prayerMin + Prefs.getWindowMinutes(this);
            long endMs = millisForMinute(now, endMin);
            nextPrayerView.setText(PrayerTimes.NAMES[PrayerTimes.PRAYER_IDX[winIdx]] + " — now");
            countdownView.setText(PrayerTimes.formatCountdown(endMs - System.currentTimeMillis()));
            return;
        }
        int nextIdx = PrayerTimes.nextPrayerIndex(nowMin, todayTimes);
        int prayerMin = todayTimes[PrayerTimes.PRAYER_IDX[nextIdx]];
        long targetMs;
        if (nextIdx == 0 && prayerMin <= nowMin) {
            // tomorrow's Fajr
            Calendar t = (Calendar) now.clone();
            t.add(Calendar.DAY_OF_MONTH, 1);
            targetMs = millisForMinute(t, prayerMin);
        } else {
            targetMs = millisForMinute(now, prayerMin);
        }
        nextPrayerView.setText("Next prayer: " + PrayerTimes.NAMES[PrayerTimes.PRAYER_IDX[nextIdx]]
                + " at " + PrayerTimes.formatTime(prayerMin));
        countdownView.setText(PrayerTimes.formatCountdown(targetMs - System.currentTimeMillis()));
    }

    private long millisForMinute(Calendar base, int minute) {
        Calendar c = (Calendar) base.clone();
        c.set(Calendar.HOUR_OF_DAY, minute / 60);
        c.set(Calendar.MINUTE, minute % 60);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private void refreshScore() {
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        int[] s = Prefs.getScore(this, today);
        int pct = s[1] == 0 ? 100 : Math.round(100f * s[0] / s[1]);
        scoreView.setText("Today's Deen Score: " + pct + "%  (" + s[0] + " of " + s[1] + " prayers kept)");
        scoreBar.setProgress(pct);
    }

    private void refreshPrayerList() {
        prayerList.removeAllViews();
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        Set<Integer> done = Prefs.getDonePrayers(this, today);
        for (int pos = 0; pos < PrayerTimes.PRAYER_IDX.length; pos++) {
            int idx = PrayerTimes.PRAYER_IDX[pos];
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(5), 0, dp(5));
            ImageView icon = new ImageView(this);
            icon.setImageResource(PRAYER_ICONS[pos]);
            icon.setColorFilter(GOLD);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(22), dp(22));
            ip.setMargins(0, 0, dp(10), 0);
            row.addView(icon, ip);
            TextView label = new TextView(this);
            String state = done.contains(pos) ? "  ✓ done" : "";
            label.setText(PrayerTimes.NAMES[idx] + "  —  " + PrayerTimes.formatTime(todayTimes[idx]) + state);
            label.setTextColor(done.contains(pos) ? MINT : Color.WHITE);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            row.addView(label);
            prayerList.addView(row);
        }
    }

    private void refreshApps() {
        appsGrid.removeAllViews();
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(launcher, 0);
        Set<String> blocked = Prefs.getBlocked(this);
        List<ResolveInfo> allowed = new ArrayList<>();
        for (ResolveInfo ri : infos) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            if (blocked.contains(pkg)) continue;
            allowed.add(ri);
        }
        Collections.sort(allowed, Comparator.comparing(a ->
                String.valueOf(a.loadLabel(pm)).toLowerCase(Locale.US)));
        int shown = 0;
        for (ResolveInfo ri : allowed) {
            if (shown >= 32) break;
            String pkg = ri.activityInfo.packageName;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setBackground(roundedBg(GREEN_CARD, 12));
            cell.setPadding(dp(6), dp(8), dp(6), dp(8));
            ImageView icon = new ImageView(this);
            Drawable d = ri.loadIcon(pm);
            icon.setImageDrawable(d);
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(48), dp(48));
            cell.addView(icon, ip);
            TextView label = new TextView(this);
            label.setText(ri.loadLabel(pm));
            label.setTextColor(Color.WHITE);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            cell.addView(label);
            final Intent launch = pm.getLaunchIntentForPackage(pkg);
            cell.setOnClickListener(v -> {
                if (launch != null) startActivity(launch);
            });
            GridLayout.LayoutParams gp = new GridLayout.LayoutParams();
            gp.width = 0;
            gp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            appsGrid.addView(cell, gp);
            shown++;
        }
    }

    private void refreshButtons() {
        boolean isDefault = isDefaultLauncher();
        setLauncherBtn.setVisibility(isDefault ? android.view.View.GONE : android.view.View.VISIBLE);
        boolean permsOk = WatchService.hasUsageAccess(this) && WatchService.hasOverlayPermission(this);
        permBtn.setVisibility(permsOk ? android.view.View.GONE : android.view.View.VISIBLE);
    }

    private boolean isDefaultLauncher() {
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null
                && getPackageName().equals(ri.activityInfo.packageName);
    }

    private void setupBanner(FrameLayout root) {
        AdView adView = new AdView(this);
        adView.setAdSize(AdSize.BANNER);
        adView.setAdUnitId(BANNER_AD_ID);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        root.addView(adView, params);
        adView.setAdListener(new AdListener() {
            @Override public void onAdLoaded() {}
        });
        adView.loadAd(new AdRequest.Builder().build());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshAll();
    }

    @Override
    public void onBackPressed() {
        // As a launcher, Back on the home screen does nothing.
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(ticker);
        super.onDestroy();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
