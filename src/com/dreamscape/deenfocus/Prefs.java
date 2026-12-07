package com.dreamscape.deenfocus;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;

/**
 * All persisted settings + daily Deen Score state.
 *
 * Two locking systems:
 *  - Salah Focus (prayer time): blocks everything except the whitelist while a
 *    prayer is pending (until it is marked done or the next prayer starts).
 *  - Brick Mode: per-app rules (all day / night schedule / daily limit / presets).
 */
public final class Prefs {

    private static final String FILE = "sabr_prefs";
    private static final String KEY_CITY = "city_idx";
    private static final String KEY_WINDOW = "window_min";
    private static final String KEY_BLOCKED = "blocked_pkgs";
    private static final String KEY_SCORE_DATE = "score_date";
    private static final String KEY_SCORE_DONE = "score_done";
    private static final String KEY_SCORE_TOTAL = "score_total";
    private static final String KEY_TEST_LOCK_UNTIL = "test_lock_until";
    private static final String KEY_UNLOCKED_WINDOW = "unlocked_window_key";

    // Asr method: 0 = Hanafi (default for the Pakistani audience — shadow
    // factor 2), 1 = Shafi (shadow factor 1)
    private static final String KEY_ASR_MODE = "asr_mode";
    public static final int ASR_HANAFI = 0;
    public static final int ASR_SHAFI = 1;

    // Custom city (no GPS — the user enters latitude/longitude by hand)
    private static final String KEY_CUSTOM_ON = "custom_city_on";
    private static final String KEY_CUSTOM_NAME = "custom_city_name";
    private static final String KEY_CUSTOM_LAT = "custom_city_lat";
    private static final String KEY_CUSTOM_LNG = "custom_city_lng";

    // Salah Focus unlock mode
    private static final String KEY_LOCK_MODE = "lock_mode"; // 0 = Honor, 1 = Proof (QR scan)
    private static final String KEY_SPOT_CODE = "spot_qr_code";
    private static final String KEY_SCAN_UNTIL = "scan_until";
    public static final int LOCK_HONOR = 0;
    public static final int LOCK_PROOF = 1;

    // Guardian Mode: optional PIN lock on Settings, so the lock cannot be
    // switched off in the moment. NOTE: no app can block force-stop or
    // uninstall — those are Android-level actions and always stay possible.
    private static final String KEY_GUARDIAN_ON = "guardian_on";
    private static final String KEY_GUARDIAN_PIN = "guardian_pin_hash";

    // Productive apps: stay open during prayer (whitelist)
    private static final String KEY_WHITELIST = "whitelist_pkgs";

    // Prayers marked done, per date: "yyyy-MM-dd" -> set of PRAYER_IDX positions
    private static final String KEY_DONE_PREFIX = "done_";
    // Prayers already counted into the score, per date
    private static final String KEY_COUNTED_PREFIX = "counted_";

    // Brick Mode: JSON {"pkg": {"t":"allday"|"sched"|"limit"|"preset",
    // "s":startMin, "e":endMin, "l":limitMin, "p":"tahajjud"|"jummah"|"taraweeh"}}
    private static final String KEY_BRICK_RULES = "brick_rules";
    // Daily foreground minutes per bricked app: JSON {"date": {"pkg": minutes}}
    private static final String KEY_BRICK_USAGE = "brick_usage";
    // 15-minute breaks: JSON {"pkg": untilMs}
    private static final String KEY_BRICK_BREAK = "brick_break";
    // Act-unlocks (30 min each): JSON {"pkg": untilMs}
    private static final String KEY_BRICK_UNLOCK = "brick_unlock";

    /** Sensible defaults: well-known social / video / game packages. */
    public static final String[] DEFAULT_BLOCKED = {
        "com.facebook.katana", "com.instagram.android", "com.google.android.youtube",
        "com.zhiliaoapp.musically", "com.twitter.android", "com.snapchat.android",
        "com.reddit.frontpage", "com.vimeo.android.videoapp", "com.twitch.android.app",
        "com.discord", "com.pinterest", "com.linkedin.android",
        "com.king.candycrushsaga", "com.roblox.client", "com.pubg.imobile",
        "com.activision.callofduty.shooter", "com.dts.freefireth", "com.supercell.clashofclans",
        "com.mojang.minecraftpe", "com.miniclip.eightballpool", "com.zeptolab.ctr.ads",
        "com.netflix.mediaclient", "com.amazon.avod.thirdpartyclient", "com.disney.disneyplus",
        "com.spotify.music", "com.google.android.apps.youtube.music"
    };

    /** Always allowed during prayer (calls must keep working). */
    public static final String[] ALWAYS_ALLOWED = {
        "com.google.android.dialer", "com.android.dialer",
        "com.samsung.android.dialer", "com.android.contacts"
    };

    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static int getCityIdx(Context c) { return sp(c).getInt(KEY_CITY, 0); }
    public static void setCityIdx(Context c, int i) { sp(c).edit().putInt(KEY_CITY, i).apply(); }

    public static int getWindowMinutes(Context c) { return sp(c).getInt(KEY_WINDOW, 20); }
    public static void setWindowMinutes(Context c, int m) { sp(c).edit().putInt(KEY_WINDOW, m).apply(); }

    // ---- Asr method ----

    public static int getAsrMode(Context c) { return sp(c).getInt(KEY_ASR_MODE, ASR_HANAFI); }
    public static void setAsrMode(Context c, int m) { sp(c).edit().putInt(KEY_ASR_MODE, m).apply(); }
    /** Shadow factor for the Asr calculation: 2 = Hanafi, 1 = Shafi. */
    public static int getAsrFactor(Context c) { return getAsrMode(c) == ASR_SHAFI ? 1 : 2; }

    // ---- Salah Focus unlock mode ----

    public static int getLockMode(Context c) { return sp(c).getInt(KEY_LOCK_MODE, LOCK_HONOR); }
    public static void setLockMode(Context c, int m) { sp(c).edit().putInt(KEY_LOCK_MODE, m).apply(); }

    // ---- city (preset or custom) ----

    /** The city whose coordinates drive the prayer-time math. */
    public static PrayerTimes.City getActiveCity(Context c) {
        if (sp(c).getBoolean(KEY_CUSTOM_ON, false)) {
            String name = sp(c).getString(KEY_CUSTOM_NAME, "My city");
            double lat = Double.longBitsToDouble(sp(c).getLong(KEY_CUSTOM_LAT, Double.doubleToLongBits(32.1877)));
            double lng = Double.longBitsToDouble(sp(c).getLong(KEY_CUSTOM_LNG, Double.doubleToLongBits(74.1945)));
            return new PrayerTimes.City(name == null || name.isEmpty() ? "My city" : name, lat, lng);
        }
        int idx = getCityIdx(c);
        if (idx < 0 || idx >= PrayerTimes.CITIES.length) idx = 0;
        return PrayerTimes.CITIES[idx];
    }

    public static boolean isCustomCity(Context c) { return sp(c).getBoolean(KEY_CUSTOM_ON, false); }

    public static void setCustomCity(Context c, boolean on, String name, double lat, double lng) {
        SharedPreferences.Editor e = sp(c).edit();
        e.putBoolean(KEY_CUSTOM_ON, on);
        e.putString(KEY_CUSTOM_NAME, name == null ? "" : name);
        e.putLong(KEY_CUSTOM_LAT, Double.doubleToLongBits(lat));
        e.putLong(KEY_CUSTOM_LNG, Double.doubleToLongBits(lng));
        e.apply();
    }

    public static String getCustomName(Context c) { return sp(c).getString(KEY_CUSTOM_NAME, ""); }
    public static double getCustomLat(Context c) {
        return Double.longBitsToDouble(sp(c).getLong(KEY_CUSTOM_LAT, Double.doubleToLongBits(32.1877)));
    }
    public static double getCustomLng(Context c) {
        return Double.longBitsToDouble(sp(c).getLong(KEY_CUSTOM_LNG, Double.doubleToLongBits(74.1945)));
    }

    // ---- Guardian Mode (PIN lock on Settings) ----

    public static boolean isGuardianOn(Context c) { return sp(c).getBoolean(KEY_GUARDIAN_ON, false); }

    /** Stores only a SHA-256 hash of the PIN, never the PIN itself. */
    public static void setGuardianPin(Context c, String pin) {
        sp(c).edit().putString(KEY_GUARDIAN_PIN, sha256(pin)).apply();
    }

    public static void setGuardianOn(Context c, boolean on) {
        sp(c).edit().putBoolean(KEY_GUARDIAN_ON, on).apply();
    }

    public static boolean checkGuardianPin(Context c, String pin) {
        String stored = sp(c).getString(KEY_GUARDIAN_PIN, "");
        return stored != null && !stored.isEmpty() && stored.equals(sha256(pin));
    }

    private static String sha256(String s) {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            byte[] h = d.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    // ---- prayer-spot QR code (Proof Mode) ----

    /** Unique code for this device; shown as a QR the user prints and sticks
     *  at the prayer spot. Generated once, kept on-device. */
    public static String getSpotCode(Context c) {
        String code = sp(c).getString(KEY_SPOT_CODE, "");
        if (code == null || code.isEmpty()) {
            code = "DEENFOCUS-SPOT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            sp(c).edit().putString(KEY_SPOT_CODE, code).apply();
        }
        return code;
    }

    public static boolean hasSpotCode(Context c) {
        String code = sp(c).getString(KEY_SPOT_CODE, "");
        return code != null && !code.isEmpty();
    }

    public static void regenerateSpotCode(Context c) {
        String code = "DEENFOCUS-SPOT-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        sp(c).edit().putString(KEY_SPOT_CODE, code).apply();
    }

    /** While a QR scan is in progress, the watch service must not re-block. */
    public static long getScanUntil(Context c) { return sp(c).getLong(KEY_SCAN_UNTIL, 0); }
    public static void setScanUntil(Context c, long until) { sp(c).edit().putLong(KEY_SCAN_UNTIL, until).apply(); }

    // ---- whitelist (productive apps) ----

    public static Set<String> getWhitelist(Context c) {
        Set<String> s = sp(c).getStringSet(KEY_WHITELIST, null);
        return s == null ? new HashSet<String>() : new HashSet<>(s);
    }
    public static void setWhitelist(Context c, Set<String> s) {
        sp(c).edit().putStringSet(KEY_WHITELIST, new HashSet<>(s)).apply();
    }

    // ---- legacy blocked set (v1.0) — kept only to seed Brick Mode rules ----

    public static Set<String> getBlocked(Context c) {
        Set<String> s = sp(c).getStringSet(KEY_BLOCKED, null);
        if (s == null) {
            s = new HashSet<>(Arrays.asList(DEFAULT_BLOCKED));
            setBlocked(c, s);
        }
        return new HashSet<>(s);
    }
    public static void setBlocked(Context c, Set<String> s) {
        sp(c).edit().putStringSet(KEY_BLOCKED, new HashSet<>(s)).apply();
    }

    // ---- prayers done / counted (Deen Score) ----

    private static Set<String> getStringSetForDate(Context c, String prefix, String date) {
        Set<String> s = sp(c).getStringSet(prefix + date, null);
        return s == null ? new HashSet<String>() : new HashSet<>(s);
    }

    public static Set<Integer> getDonePrayers(Context c, String date) {
        Set<Integer> out = new HashSet<>();
        for (String s : getStringSetForDate(c, KEY_DONE_PREFIX, date)) {
            try { out.add(Integer.parseInt(s)); } catch (Exception ignored) {}
        }
        return out;
    }

    public static void markPrayerDone(Context c, String date, int prayerPos) {
        Set<String> s = getStringSetForDate(c, KEY_DONE_PREFIX, date);
        s.add(String.valueOf(prayerPos));
        sp(c).edit().putStringSet(KEY_DONE_PREFIX + date, s).apply();
    }

    public static boolean isPrayerDone(Context c, String date, int prayerPos) {
        return getDonePrayers(c, date).contains(prayerPos);
    }

    /** Count one prayer window into the daily Deen Score, once per prayer per day. */
    public static void countPrayer(Context c, String date, int prayerPos, boolean done) {
        Set<String> counted = getStringSetForDate(c, KEY_COUNTED_PREFIX, date);
        String key = String.valueOf(prayerPos);
        if (counted.contains(key)) return;
        counted.add(key);
        SharedPreferences.Editor e = sp(c).edit();
        e.putStringSet(KEY_COUNTED_PREFIX + date, counted);
        int[] s = getScore(c, date);
        e.putInt(KEY_SCORE_DONE, s[0] + (done ? 1 : 0));
        e.putInt(KEY_SCORE_TOTAL, s[1] + 1);
        e.apply();
    }

    /** Daily Deen Score: completed prayers / elapsed prayers. */
    public static int[] getScore(Context c, String today) {
        SharedPreferences p = sp(c);
        if (!today.equals(p.getString(KEY_SCORE_DATE, ""))) {
            p.edit().putString(KEY_SCORE_DATE, today).putInt(KEY_SCORE_DONE, 0).putInt(KEY_SCORE_TOTAL, 0).apply();
            return new int[]{0, 0};
        }
        return new int[]{p.getInt(KEY_SCORE_DONE, 0), p.getInt(KEY_SCORE_TOTAL, 0)};
    }

    /** Legacy v1.0 counter (kept for compatibility; new code uses countPrayer). */
    public static void countWindow(Context c, String today, boolean done) {
        int[] s = getScore(c, today);
        sp(c).edit().putInt(KEY_SCORE_DONE, s[0] + (done ? 1 : 0)).putInt(KEY_SCORE_TOTAL, s[1] + 1).apply();
    }

    public static long getTestLockUntil(Context c) { return sp(c).getLong(KEY_TEST_LOCK_UNTIL, 0); }
    public static void setTestLockUntil(Context c, long until) { sp(c).edit().putLong(KEY_TEST_LOCK_UNTIL, until).apply(); }

    public static String getUnlockedWindowKey(Context c) { return sp(c).getString(KEY_UNLOCKED_WINDOW, ""); }
    public static void setUnlockedWindowKey(Context c, String key) { sp(c).edit().putString(KEY_UNLOCKED_WINDOW, key).apply(); }

    // ---- Brick Mode ----

    private static JSONObject readJson(Context c, String key) {
        try {
            String s = sp(c).getString(key, "");
            if (s == null || s.isEmpty()) return new JSONObject();
            return new JSONObject(s);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static void writeJson(Context c, String key, JSONObject o) {
        sp(c).edit().putString(key, o.toString()).apply();
    }

    /** Brick rules, seeded once from the v1.0 blocked list (all-day rules). */
    public static JSONObject getBrickRules(Context c) {
        JSONObject rules = readJson(c, KEY_BRICK_RULES);
        if (rules.length() == 0 && !sp(c).contains(KEY_BRICK_RULES)) {
            try {
                for (String pkg : getBlocked(c)) {
                    JSONObject r = new JSONObject();
                    r.put("t", "allday");
                    rules.put(pkg, r);
                }
                writeJson(c, KEY_BRICK_RULES, rules);
            } catch (Exception ignored) {}
        }
        return rules;
    }

    public static void setBrickRule(Context c, String pkg, JSONObject rule) {
        JSONObject rules = getBrickRules(c);
        try {
            if (rule == null) rules.remove(pkg);
            else rules.put(pkg, rule);
            writeJson(c, KEY_BRICK_RULES, rules);
        } catch (Exception ignored) {}
    }

    public static JSONObject getBrickRule(Context c, String pkg) {
        JSONObject rules = getBrickRules(c);
        JSONObject r = rules.optJSONObject(pkg);
        return r;
    }

    /** Add foreground minutes for one app today (daily-limit rules). */
    public static void addBrickUsage(Context c, String date, String pkg, float minutes) {
        if (minutes <= 0) return;
        try {
            JSONObject all = readJson(c, KEY_BRICK_USAGE);
            JSONObject day = all.optJSONObject(date);
            if (day == null) { day = new JSONObject(); all.put(date, day); }
            day.put(pkg, day.optDouble(pkg, 0) + minutes);
            writeJson(c, KEY_BRICK_USAGE, all);
        } catch (Exception ignored) {}
    }

    public static float getBrickUsage(Context c, String date, String pkg) {
        try {
            JSONObject all = readJson(c, KEY_BRICK_USAGE);
            JSONObject day = all.optJSONObject(date);
            if (day == null) return 0;
            return (float) day.optDouble(pkg, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    public static long getBrickBreakUntil(Context c, String pkg) {
        try { return readJson(c, KEY_BRICK_BREAK).optLong(pkg, 0); }
        catch (Exception e) { return 0; }
    }

    public static void setBrickBreakUntil(Context c, String pkg, long until) {
        try {
            JSONObject m = readJson(c, KEY_BRICK_BREAK);
            m.put(pkg, until);
            writeJson(c, KEY_BRICK_BREAK, m);
        } catch (Exception ignored) {}
    }

    public static long getBrickUnlockUntil(Context c, String pkg) {
        try { return readJson(c, KEY_BRICK_UNLOCK).optLong(pkg, 0); }
        catch (Exception e) { return 0; }
    }

    public static void setBrickUnlockUntil(Context c, String pkg, long until) {
        try {
            JSONObject m = readJson(c, KEY_BRICK_UNLOCK);
            m.put(pkg, until);
            writeJson(c, KEY_BRICK_UNLOCK, m);
        } catch (Exception ignored) {}
    }
}
