package com.dreamscape.deenfocus;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Foreground service: watches the foreground app and enforces two locks.
 *
 * 1. Salah Focus (prayer): from a prayer's start until it is marked done,
 *    every app except the productive whitelist is blocked. Unlock in Honor
 *    Mode ("Namaz parh li") or Proof Mode (QR scan of the prayer spot).
 * 2. Brick Mode: per-app rules (all day / night schedule / daily limit /
 *    presets). Unlock one bricked app by completing dhikr, a verse, a quiz,
 *    a reflection, or a du'a — or take a 15-minute break.
 */
public class WatchService extends Service {

    private static final String CHANNEL_ID = "deenfocus_watch";
    private static final int NOTIF_ID = 1;
    private static final long POLL_MS = 2000;

    // Own wording — not copied from any other app.
    private static final String LOCK_LINE = "Pause for prayer — the apps can wait.";
    private static final String UNLOCK_TOAST = "Prayer marked done — apps unlocked.";
    private static final long BRICK_UNLOCK_MS = 30 * 60 * 1000; // act unlock lasts 30 min
    private static final long BRICK_BREAK_MS = 15 * 60 * 1000;  // break lasts 15 min
    private static final int REFLECTION_SECONDS = 60;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private View overlayView;
    private LinearLayout overlayContent;
    private TextView countdownView;
    private Runnable reflectionRunnable;

    private String currentOverlayKind = ""; // "" | "prayer" | "brick"
    private String currentOverlayId = "";
    private int overlayPrayerPos = -1;
    private long overlayWindowEndMs = 0;
    private boolean overlayIsTest = false;
    private String overlayDateKey = "";

    private int[] todayTimes;
    private String todayDate = "";
    private JSONArray adhkar;
    private JSONArray verses;
    private final Random random = new Random();

    private Set<String> prayerBlockCache = null;
    private int prayerCacheAge = 0;
    private String lastFgPkg = null;
    private long lastFgTime = 0;

    private static final String[][] QUIZ = {
        {"How many obligatory prayers are there each day?", "3", "4", "5", "6", "2"},
        {"Which prayer is offered at dawn?", "Dhuhr", "Fajr", "Asr", "Isha", "1"},
        {"How many chapters (surahs) are in the Quran?", "110", "114", "116", "120", "1"},
        {"In which month do Muslims fast?", "Shawwal", "Ramadan", "Muharram", "Dhul-Hijjah", "1"},
        {"What is the first surah of the Quran?", "Al-Baqara", "Ya-Sin", "Al-Fatiha", "An-Nas", "2"},
        {"Which prayer comes after sunset?", "Fajr", "Dhuhr", "Maghrib", "Asr", "2"},
    };

    // ---- lifecycle ----

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        createChannel();
        Notification notif = buildNotification();
        startForeground(NOTIF_ID, notif);
        loadData();
        handler.post(pollRunnable);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(pollRunnable);
        cancelReflection();
        hideOverlay();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    public static void start(Context c) {
        Intent i = new Intent(c, WatchService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    public static boolean hasUsageAccess(Context c) {
        AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
        if (ops == null) return false;
        int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                android.os.Process.myUid(), c.getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    public static boolean hasOverlayPermission(Context c) {
        return Settings.canDrawOverlays(c);
    }

    // ---- polling ----

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            try { pollOnce(); } catch (Exception ignored) {}
            handler.postDelayed(this, POLL_MS);
        }
    };

    private void pollOnce() {
        Calendar now = Calendar.getInstance();
        String dateKey = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now.getTime());
        if (!dateKey.equals(todayDate)) {
            todayDate = dateKey;
            PrayerTimes.City city = Prefs.getActiveCity(this);
            todayTimes = PrayerTimes.compute(now, city.lat, city.lng, Prefs.getAsrFactor(this));
            prayerBlockCache = null;
        }
        int nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        int windowMinutes = Prefs.getWindowMinutes(this);
        long nowMs = System.currentTimeMillis();

        String fg = getForegroundPackage();
        trackUsage(fg, nowMs);

        // ---- Deen Score: count elapsed prayers once each ----
        int latestStarted = -1;
        for (int i = 0; i < PrayerTimes.PRAYER_IDX.length; i++) {
            if (todayTimes[PrayerTimes.PRAYER_IDX[i]] <= nowMin) latestStarted = i;
        }
        Set<Integer> done = Prefs.getDonePrayers(this, dateKey);
        for (int i = 0; i < latestStarted; i++) {
            Prefs.countPrayer(this, dateKey, i, done.contains(i));
        }
        if (latestStarted >= 0 && done.contains(latestStarted)) {
            Prefs.countPrayer(this, dateKey, latestStarted, true);
        }
        int activePrayer = (latestStarted >= 0 && !done.contains(latestStarted)) ? latestStarted : -1;

        // While a camera scan is open, never re-block.
        if (nowMs < Prefs.getScanUntil(this)) {
            if (!currentOverlayKind.isEmpty()) hideOverlay();
            return;
        }

        boolean testLock = nowMs < Prefs.getTestLockUntil(this);
        String desiredKind = "";
        String desiredId = "";
        int desiredPrayer = -1;
        long desiredEndMs = 0;
        boolean desiredTest = false;

        if (testLock && !Prefs.getUnlockedWindowKey(this).equals(dateKey + "-test")) {
            desiredKind = "prayer";
            desiredId = dateKey + "-test";
            desiredPrayer = -1;
            desiredEndMs = Prefs.getTestLockUntil(this);
            desiredTest = true;
        } else if (activePrayer >= 0) {
            String key = dateKey + "-p" + activePrayer;
            if (!Prefs.getUnlockedWindowKey(this).equals(key)) {
                desiredKind = "prayer";
                desiredId = key;
                desiredPrayer = activePrayer;
                int endMin = todayTimes[PrayerTimes.PRAYER_IDX[activePrayer]] + windowMinutes;
                desiredEndMs = millisForMinute(now, endMin);
            }
        }

        // A prayer overlay only engages when a blocked app is in front.
        if (desiredKind.equals("prayer")) {
            if (fg == null || !getPrayerBlockedSet().contains(fg)) {
                desiredKind = "";
                desiredId = "";
            }
        }

        // Brick Mode only applies when no prayer lock is showing.
        if (desiredKind.isEmpty() && fg != null
                && isBrickedNow(fg, nowMin, now.get(Calendar.DAY_OF_WEEK), dateKey, nowMs)) {
            desiredKind = "brick";
            desiredId = fg;
        }

        if (!desiredKind.equals(currentOverlayKind) || !desiredId.equals(currentOverlayId)) {
            hideOverlay();
            if (desiredKind.equals("prayer")) {
                showPrayerOverlay(desiredPrayer, desiredEndMs, desiredTest, dateKey, desiredId);
            } else if (desiredKind.equals("brick")) {
                showBrickOverlay(desiredId);
            }
        } else if (currentOverlayKind.equals("prayer")) {
            updatePrayerCountdown(now, nowMin, windowMinutes);
        }
    }

    private long millisForMinute(Calendar base, int minute) {
        Calendar c = (Calendar) base.clone();
        c.set(Calendar.HOUR_OF_DAY, minute / 60);
        c.set(Calendar.MINUTE, minute % 60);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Accumulate foreground minutes for apps with a daily-limit brick rule. */
    private void trackUsage(String fg, long nowMs) {
        if (fg != null && fg.equals(lastFgPkg) && lastFgTime > 0) {
            JSONObject rule = Prefs.getBrickRule(this, fg);
            if (rule != null && "limit".equals(rule.optString("t", ""))) {
                float mins = (nowMs - lastFgTime) / 60000f;
                if (mins > 0) Prefs.addBrickUsage(this, todayDate, fg, mins);
            }
        }
        if (fg != null) {
            lastFgPkg = fg;
            lastFgTime = nowMs;
        }
    }

    private boolean inWindow(int nowMin, int start, int end) {
        if (start <= end) return nowMin >= start && nowMin < end;
        return nowMin >= start || nowMin < end; // wraps midnight
    }

    private boolean isBrickedNow(String pkg, int nowMin, int dayOfWeek, String dateKey, long nowMs) {
        JSONObject rule = Prefs.getBrickRule(this, pkg);
        if (rule == null) return false;
        if (Prefs.getBrickBreakUntil(this, pkg) > nowMs) return false;
        if (Prefs.getBrickUnlockUntil(this, pkg) > nowMs) return false;
        String t = rule.optString("t", "allday");
        if (t.equals("allday")) return true;
        if (t.equals("sched")) {
            return inWindow(nowMin, rule.optInt("s", 1260), rule.optInt("e", 420));
        }
        if (t.equals("limit")) {
            int lim = rule.optInt("l", 60);
            return Prefs.getBrickUsage(this, dateKey, pkg) >= lim;
        }
        if (t.equals("preset")) {
            String p = rule.optString("p", "");
            if (p.equals("tahajjud")) return nowMin >= 120 && nowMin < 300;
            if (p.equals("jummah")) return dayOfWeek == Calendar.FRIDAY && nowMin >= 690 && nowMin < 870;
            if (p.equals("taraweeh")) return nowMin >= 1170 && nowMin < 1350;
        }
        return false;
    }

    private Set<String> getPrayerBlockedSet() {
        if (prayerBlockCache != null && prayerCacheAge++ < 60) return prayerBlockCache;
        prayerCacheAge = 0;
        Set<String> all = new HashSet<>();
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(launcher, 0);
        for (ResolveInfo ri : infos) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            all.add(pkg);
        }
        all.removeAll(Prefs.getWhitelist(this));
        for (String a : Prefs.ALWAYS_ALLOWED) all.remove(a);
        prayerBlockCache = all;
        return all;
    }

    private String getForegroundPackage() {
        UsageStatsManager usm = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
        if (usm == null) return null;
        long end = System.currentTimeMillis();
        UsageEvents events = usm.queryEvents(end - 4000, end);
        UsageEvents.Event ev = new UsageEvents.Event();
        String last = null;
        while (events.hasNextEvent()) {
            events.getNextEvent(ev);
            if (ev.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                last = ev.getPackageName();
            }
        }
        return last;
    }

    private void updatePrayerCountdown(Calendar now, int nowMin, int windowMinutes) {
        if (countdownView == null || !currentOverlayKind.equals("prayer")) return;
        if (overlayIsTest) {
            countdownView.setText("Ends in " + PrayerTimes.formatCountdown(overlayWindowEndMs - System.currentTimeMillis()));
            return;
        }
        if (overlayPrayerPos >= 0) {
            int startMin = todayTimes[PrayerTimes.PRAYER_IDX[overlayPrayerPos]];
            if (nowMin < startMin + windowMinutes) {
                countdownView.setText("Ends in " + PrayerTimes.formatCountdown(overlayWindowEndMs - System.currentTimeMillis()));
                return;
            }
            int nextIdx = PrayerTimes.nextPrayerIndex(nowMin, todayTimes);
            String nextName = PrayerTimes.NAMES[PrayerTimes.PRAYER_IDX[nextIdx]];
            String when = nextIdx == 0 && overlayPrayerPos == 4 ? "tomorrow" : "today";
            countdownView.setText("Next prayer: " + nextName + " " + when + " at "
                    + PrayerTimes.formatTime(todayTimes[PrayerTimes.PRAYER_IDX[nextIdx]]));
        }
    }

    // ---- overlay shell ----

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Deen Focus prayer watch",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Keeps prayer-time locking active");
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private Notification buildNotification() {
        Intent i = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL_ID);
        else b = new Notification.Builder(this);
        return b.setContentTitle("Deen Focus is watching prayer time")
                .setContentText("Tap to open Deen Focus")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentIntent(pi)
                .build();
    }

    private LinearLayout buildOverlayRoot(String titleText, String lineText) {
        // Full-screen hero artwork with a dark scrim, content on top.
        FrameLayout frame = new FrameLayout(this);
        ImageView bg = new ImageView(this);
        bg.setImageResource(R.drawable.hero_bg);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(bg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View scrim = new View(this);
        scrim.setBackgroundColor(Color.parseColor("#E60B3D2E"));
        frame.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(32), dp(24), dp(24));
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView brand = new TextView(this);
        brand.setText("DEEN FOCUS");
        brand.setTextColor(Color.parseColor("#D4AF37"));
        brand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        brand.setTypeface(null, Typeface.BOLD);
        brand.setGravity(Gravity.CENTER);
        root.addView(brand);

        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(16), 0, dp(8));
        root.addView(title);

        TextView line = new TextView(this);
        line.setText(lineText);
        line.setTextColor(Color.parseColor("#FFE9A8"));
        line.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        line.setGravity(Gravity.CENTER);
        root.addView(line);

        countdownView = new TextView(this);
        countdownView.setTextColor(Color.parseColor("#9FD8B4"));
        countdownView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        countdownView.setGravity(Gravity.CENTER);
        countdownView.setPadding(0, dp(10), 0, dp(18));
        root.addView(countdownView);

        ScrollView scroll = new ScrollView(this);
        overlayContent = new LinearLayout(this);
        overlayContent.setOrientation(LinearLayout.VERTICAL);
        overlayContent.setGravity(Gravity.CENTER_HORIZONTAL);
        scroll.addView(overlayContent, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        frame.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT);
        try {
            wm.addView(frame, params);
            overlayView = frame;
        } catch (Exception e) {
            overlayView = null;
        }
        return root;
    }

    private void hideOverlay() {
        cancelReflection();
        if (overlayView != null) {
            try { wm.removeView(overlayView); } catch (Exception ignored) {}
            overlayView = null;
            overlayContent = null;
            countdownView = null;
        }
        currentOverlayKind = "";
        currentOverlayId = "";
    }

    private void cancelReflection() {
        if (reflectionRunnable != null) {
            handler.removeCallbacks(reflectionRunnable);
            reflectionRunnable = null;
        }
    }

    // ---- Salah Focus overlay ----

    private void showPrayerOverlay(int prayerPos, long windowEndMs, boolean isTest,
                                   String dateKey, String windowKey) {
        if (!hasOverlayPermission(this)) return;
        String prayerName = prayerPos >= 0
                ? PrayerTimes.NAMES[PrayerTimes.PRAYER_IDX[prayerPos]] : "Prayer";
        LinearLayout root = buildOverlayRoot(
                isTest ? "Test lock" : "Time for " + prayerName, LOCK_LINE);
        if (overlayView == null) return;
        currentOverlayKind = "prayer";
        currentOverlayId = windowKey;
        overlayPrayerPos = prayerPos;
        overlayWindowEndMs = windowEndMs;
        overlayIsTest = isTest;
        overlayDateKey = dateKey;

        int mode = Prefs.getLockMode(this);
        boolean hasCamera = getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY);
        if (isTest || mode == Prefs.LOCK_HONOR || !hasCamera) {
            if (!isTest && mode == Prefs.LOCK_PROOF && !hasCamera) {
                TextView note = new TextView(this);
                note.setText("No camera on this device — using Honor Mode.");
                note.setTextColor(Color.parseColor("#B9CFC2"));
                note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                note.setGravity(Gravity.CENTER);
                note.setPadding(0, 0, 0, dp(8));
                overlayContent.addView(note);
            }
            Button done = styledButton("Namaz parh li");
            done.setOnClickListener(v -> {
                if (!isTest && prayerPos >= 0) {
                    Prefs.markPrayerDone(WatchService.this, dateKey, prayerPos);
                }
                Prefs.setUnlockedWindowKey(WatchService.this, windowKey);
                hideOverlay();
                Toast.makeText(WatchService.this, UNLOCK_TOAST, Toast.LENGTH_LONG).show();
            });
            overlayContent.addView(done);
        } else {
            // Proof Mode — QR code scan
            if (Prefs.hasSpotCode(this)) {
                Button scan = styledButton("Scan your prayer-spot QR");
                scan.setOnClickListener(v -> launchScan("verify", dateKey, prayerPos, windowKey, false));
                overlayContent.addView(scan);
                TextView note = new TextView(this);
                note.setText("Point the camera at the printed QR code at your prayer spot.");
                note.setTextColor(Color.parseColor("#B9CFC2"));
                note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                note.setGravity(Gravity.CENTER);
                note.setPadding(0, dp(12), 0, 0);
                overlayContent.addView(note);
            } else {
                Button gen = styledButton("Show my prayer-spot QR");
                gen.setOnClickListener(v -> launchScan("show", dateKey, prayerPos, windowKey, false));
                overlayContent.addView(gen);
                TextView note = new TextView(this);
                note.setText("Your QR code will be shown — print it and stick it where you pray, then scan it at prayer time to unlock.");
                note.setTextColor(Color.parseColor("#B9CFC2"));
                note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                note.setGravity(Gravity.CENTER);
                note.setPadding(0, dp(12), 0, 0);
                overlayContent.addView(note);
            }
            TextView switchNote = new TextView(this);
            switchNote.setText("You can switch to Honor Mode in Settings.");
            switchNote.setTextColor(Color.parseColor("#B9CFC2"));
            switchNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            switchNote.setGravity(Gravity.CENTER);
            switchNote.setPadding(0, dp(10), 0, 0);
            overlayContent.addView(switchNote);
        }
        updatePrayerCountdown(Calendar.getInstance(),
                Calendar.getInstance().get(Calendar.HOUR_OF_DAY) * 60
                        + Calendar.getInstance().get(Calendar.MINUTE),
                Prefs.getWindowMinutes(this));
    }

    private void launchScan(String scanMode, String dateKey, int prayerPos, String windowKey, boolean isTest) {
        // Keep the lock off only for a short scan window (60s), and drop the
        // overlay so it does not cover the camera screen. The moment the
        // scan screen closes, the lock re-engages.
        Prefs.setScanUntil(this, System.currentTimeMillis() + 60000);
        hideOverlay();
        Intent i = new Intent(this, SpotScanActivity.class);
        i.putExtra("mode", scanMode);
        i.putExtra("date", dateKey);
        i.putExtra("prayer_pos", prayerPos);
        i.putExtra("window_key", windowKey);
        i.putExtra("test", isTest);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception ignored) {}
    }

    // ---- Brick Mode overlay ----

    private void showBrickOverlay(String pkg) {
        if (!hasOverlayPermission(this)) return;
        String label = appLabel(pkg);
        JSONObject rule = Prefs.getBrickRule(this, pkg);
        String ruleText = brickRuleText(rule);
        LinearLayout root = buildOverlayRoot(label + " is locked", ruleText);
        if (overlayView == null) return;
        currentOverlayKind = "brick";
        currentOverlayId = pkg;
        showBrickMenu(pkg, label);
    }

    private String brickRuleText(JSONObject rule) {
        if (rule == null) return "Locked by Brick Mode.";
        String t = rule.optString("t", "allday");
        if (t.equals("allday")) return "Locked all day by Brick Mode.";
        if (t.equals("sched")) return "Locked at night (9 PM – 7 AM) by Brick Mode.";
        if (t.equals("limit")) return "Daily limit of " + rule.optInt("l", 60) + " minutes reached.";
        if (t.equals("preset")) {
            String p = rule.optString("p", "");
            if (p.equals("tahajjud")) return "Locked for Tahajjud (2 – 5 AM).";
            if (p.equals("jummah")) return "Locked for Jummah (Friday 11:30 AM – 2:30 PM).";
            if (p.equals("taraweeh")) return "Locked for Taraweeh (7:30 – 10:30 PM).";
        }
        return "Locked by Brick Mode.";
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationInfo(pkg, 0).loadLabel(pm));
        } catch (Exception e) {
            return pkg;
        }
    }

    private void showBrickMenu(String pkg, String label) {
        if (overlayContent == null) return;
        cancelReflection();
        overlayContent.removeAllViews();
        Runnable onActDone = () -> {
            Prefs.setBrickUnlockUntil(WatchService.this, pkg,
                    System.currentTimeMillis() + BRICK_UNLOCK_MS);
            hideOverlay();
            Toast.makeText(WatchService.this, label + " unlocked for 30 minutes.",
                    Toast.LENGTH_LONG).show();
        };
        addMenuButton("Dhikr — count 33", v -> showDhikr(onActDone));
        addMenuButton("Read a verse", v -> showVerse(onActDone));
        addMenuButton("Short quiz", v -> showQuiz(onActDone));
        addMenuButton("Reflection — 1 minute", v -> showReflection(onActDone));
        addMenuButton("Du'a", v -> showDua(onActDone));

        Button brk = styledButton("Take a 15 minute break");
        brk.setOnClickListener(v -> {
            Prefs.setBrickBreakUntil(WatchService.this, pkg,
                    System.currentTimeMillis() + BRICK_BREAK_MS);
            hideOverlay();
            Toast.makeText(WatchService.this, "15 minute break — " + label + " is open.",
                    Toast.LENGTH_LONG).show();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(8), 0, dp(8));
        overlayContent.addView(brk, lp);

        TextView hint = new TextView(this);
        hint.setText("Complete any one act to unlock for 30 minutes.");
        hint.setTextColor(Color.parseColor("#B9CFC2"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(14), 0, 0);
        overlayContent.addView(hint);
    }

    // ---- shared overlay widgets ----

    private void addMenuButton(String text, View.OnClickListener l) {
        Button b = styledButton(text);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(8), 0, dp(8));
        overlayContent.addView(b, lp);
    }

    /** Rounded-corner background used for overlay buttons. */
    private android.graphics.drawable.GradientDrawable roundedBg(int color, int radiusDp) {
        android.graphics.drawable.GradientDrawable d =
                new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private Button styledButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.parseColor("#0B3D2E"));
        b.setBackground(roundedBg(Color.parseColor("#D4AF37"), 14));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setAllCaps(false);
        b.setPadding(dp(16), dp(14), dp(16), dp(14));
        return b;
    }

    private TextView bodyText(String text, int sp) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void addBackButton(String pkg, String label) {
        Button b = new Button(this);
        b.setText("← Back");
        b.setTextColor(Color.parseColor("#D4AF37"));
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setAllCaps(false);
        b.setOnClickListener(v -> showBrickMenu(pkg, label));
        overlayContent.addView(b);
    }

    private String currentBrickPkg() {
        return currentOverlayKind.equals("brick") ? currentOverlayId : "";
    }

    // ---- unlock acts (Brick Mode) ----

    private void showDhikr(Runnable onDone) {
        if (overlayContent == null) return;
        cancelReflection();
        overlayContent.removeAllViews();
        JSONObject d = pickDhikr();
        String ar = d.optString("ar", "سُبْحَانَ الله");
        String trans = d.optString("trans", "SubhanAllah");
        String meaning = d.optString("meaning", "");
        overlayContent.addView(bodyText(ar, 28));
        TextView tr = bodyText(trans + (meaning.isEmpty() ? "" : " — " + meaning), 15);
        tr.setPadding(0, dp(8), 0, dp(16));
        overlayContent.addView(tr);

        final int[] count = {0};
        final int target = 33;
        TextView counter = bodyText("0 / " + target, 44);
        counter.setTypeface(null, Typeface.BOLD);
        counter.setTextColor(Color.parseColor("#D4AF37"));
        overlayContent.addView(counter);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(target);
        bar.setProgress(0);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10));
        blp.setMargins(0, dp(12), 0, dp(12));
        overlayContent.addView(bar, blp);

        Button tap = styledButton("Tap to count");
        tap.setOnClickListener(v -> {
            count[0]++;
            counter.setText(count[0] + " / " + target);
            bar.setProgress(count[0]);
            if (count[0] >= target) onDone.run();
        });
        overlayContent.addView(tap);
        String pkg = currentBrickPkg();
        if (!pkg.isEmpty()) addBackButton(pkg, appLabel(pkg));
    }

    private JSONObject pickDhikr() {
        try {
            if (adhkar != null && adhkar.length() > 0) {
                return adhkar.getJSONObject(random.nextInt(adhkar.length()));
            }
        } catch (Exception ignored) {}
        return new JSONObject();
    }

    private void showVerse(Runnable onDone) {
        if (overlayContent == null) return;
        cancelReflection();
        overlayContent.removeAllViews();
        JSONObject v = pickVerse();
        TextView ref = bodyText("Surah " + v.optString("surah", "") + " — Ayah " + v.optInt("n", 0), 14);
        ref.setTextColor(Color.parseColor("#D4AF37"));
        overlayContent.addView(ref);
        TextView ar = bodyText(v.optString("ar", ""), 24);
        ar.setPadding(0, dp(14), 0, dp(12));
        overlayContent.addView(ar);
        TextView en = bodyText(v.optString("en", ""), 15);
        en.setPadding(0, 0, 0, dp(18));
        overlayContent.addView(en);
        Button done = styledButton("I have read this verse");
        done.setOnClickListener(x -> onDone.run());
        overlayContent.addView(done);
        String pkg = currentBrickPkg();
        if (!pkg.isEmpty()) addBackButton(pkg, appLabel(pkg));
    }

    private JSONObject pickVerse() {
        try {
            if (verses != null && verses.length() > 0) {
                return verses.getJSONObject(random.nextInt(verses.length()));
            }
        } catch (Exception ignored) {}
        return new JSONObject();
    }

    private void showQuiz(Runnable onDone) {
        if (overlayContent == null) return;
        cancelReflection();
        overlayContent.removeAllViews();
        List<String[]> qs = new ArrayList<>();
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < QUIZ.length; i++) idx.add(i);
        Collections.shuffle(idx, random);
        for (int i = 0; i < 3; i++) qs.add(QUIZ[idx.get(i)]);

        final int[] qi = {0};
        final int[] correct = {0};
        final Runnable[] showQ = new Runnable[1];
        showQ[0] = () -> {
            if (overlayContent == null) return;
            cancelReflection();
            overlayContent.removeAllViews();
            if (qi[0] >= qs.size()) {
                TextView res = bodyText(correct[0] >= 2
                        ? "Well done — " + correct[0] + " of 3 correct."
                        : "Only " + correct[0] + " of 3 correct — try again.", 18);
                res.setPadding(0, dp(12), 0, dp(16));
                overlayContent.addView(res);
                if (correct[0] >= 2) {
                    Button ok = styledButton("Unlock my apps");
                    ok.setOnClickListener(v -> onDone.run());
                    overlayContent.addView(ok);
                } else {
                    Button retry = styledButton("Try again");
                    retry.setOnClickListener(v -> { qi[0] = 0; correct[0] = 0; showQ[0].run(); });
                    overlayContent.addView(retry);
                }
                String pkg = currentBrickPkg();
                if (!pkg.isEmpty()) addBackButton(pkg, appLabel(pkg));
                return;
            }
            String[] q = qs.get(qi[0]);
            TextView qv = bodyText("Question " + (qi[0] + 1) + " of 3", 14);
            qv.setTextColor(Color.parseColor("#D4AF37"));
            overlayContent.addView(qv);
            TextView qt = bodyText(q[0], 18);
            qt.setPadding(0, dp(10), 0, dp(16));
            overlayContent.addView(qt);
            int answerIdx = Integer.parseInt(q[5]);
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < 4; i++) order.add(i);
            Collections.shuffle(order, random);
            for (int oi : order) {
                final int choice = oi;
                Button b = styledButton(q[1 + choice]);
                b.setOnClickListener(v -> {
                    if (choice == answerIdx) correct[0]++;
                    qi[0]++;
                    showQ[0].run();
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, dp(6), 0, dp(6));
                overlayContent.addView(b, lp);
            }
            String pkg = currentBrickPkg();
            if (!pkg.isEmpty()) addBackButton(pkg, appLabel(pkg));
        };
        showQ[0].run();
    }

    private void showReflection(Runnable onDone) {
        if (overlayContent == null) return;
        cancelReflection();
        overlayContent.removeAllViews();
        overlayContent.addView(bodyText("One minute of reflection", 20));
        TextView prompt = bodyText("Think of one blessing from today — and one thing you will do better tomorrow.", 16);
        prompt.setPadding(0, dp(12), 0, dp(16));
        overlayContent.addView(prompt);

        final int[] left = {REFLECTION_SECONDS};
        TextView timer = bodyText("1:00", 44);
        timer.setTypeface(null, Typeface.BOLD);
        timer.setTextColor(Color.parseColor("#D4AF37"));
        overlayContent.addView(timer);

        Button done = styledButton("I reflected — unlock");
        done.setEnabled(false);
        done.setAlpha(0.5f);
        done.setOnClickListener(v -> onDone.run());
        overlayContent.addView(done);

        reflectionRunnable = new Runnable() {
            @Override public void run() {
                if (overlayContent == null) return;
                left[0]--;
                if (left[0] <= 0) {
                    timer.setText("0:00");
                    done.setEnabled(true);
                    done.setAlpha(1f);
                    reflectionRunnable = null;
                } else {
                    timer.setText(String.format(Locale.US, "%d:%02d", left[0] / 60, left[0] % 60));
                    handler.postDelayed(this, 1000);
                }
            }
        };
        handler.postDelayed(reflectionRunnable, 1000);
        String pkg = currentBrickPkg();
        if (!pkg.isEmpty()) addBackButton(pkg, appLabel(pkg));
    }

    private void showDua(Runnable onDone) {
        if (overlayContent == null) return;
        cancelReflection();
        overlayContent.removeAllViews();
        overlayContent.addView(bodyText("Du'a", 20));
        TextView ar = bodyText("رَبَّنَا آتِنَا فِي الدُّنْيَا حَسَنَةً وَفِي الْآخِرَةِ حَسَنَةً وَقِنَا عَذَابَ النَّارِ", 24);
        ar.setPadding(0, dp(14), 0, dp(12));
        overlayContent.addView(ar);
        TextView en = bodyText("“Our Lord, give us good in this world and good in the Hereafter, and protect us from the punishment of the Fire.” (Quran 2:201)", 15);
        en.setPadding(0, 0, 0, dp(18));
        overlayContent.addView(en);
        Button done = styledButton("Ameen — unlock");
        done.setOnClickListener(v -> onDone.run());
        overlayContent.addView(done);
        String pkg = currentBrickPkg();
        if (!pkg.isEmpty()) addBackButton(pkg, appLabel(pkg));
    }

    // ---- data ----

    private void loadData() {
        adhkar = readAssetJson("adhkar.json");
        verses = readAssetJson("verses.json");
    }

    private JSONArray readAssetJson(String name) {
        try {
            InputStream is = getAssets().open(name);
            byte[] buf = new byte[is.available()];
            int n = is.read(buf);
            is.close();
            return new JSONArray(new String(buf, 0, n, "UTF-8"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
