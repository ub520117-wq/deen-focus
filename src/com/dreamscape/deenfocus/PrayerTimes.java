package com.dreamscape.deenfocus;

import java.util.Calendar;
import java.util.TimeZone;

/**
 * Offline prayer-time calculation (standard solar-position method, no network).
 * Convention: Fajr 18 deg, Isha 17 deg (Muslim World League), Asr shadow factor 1.
 * All times are minutes from local midnight.
 */
public final class PrayerTimes {

    public static final String[] NAMES = {"Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"};
    // Display list for prayer windows (Sunrise is not a prayer, excluded from windows)
    public static final int[] PRAYER_IDX = {0, 2, 3, 4, 5};

    public static final class City {
        public final String name;
        public final double lat, lng;
        public City(String name, double lat, double lng) { this.name = name; this.lat = lat; this.lng = lng; }
    }

    public static final City[] CITIES = {
        new City("Gujranwala", 32.1877, 74.1945),
        new City("Lahore", 31.5204, 74.3587),
        new City("Karachi", 24.8607, 67.0011),
        new City("Islamabad", 33.6844, 73.0479),
        new City("Faisalabad", 31.4504, 73.1350),
        new City("Multan", 30.1575, 71.5249),
        new City("Rawalpindi", 33.5651, 73.0169),
        new City("Peshawar", 34.0151, 71.5249),
        new City("Quetta", 30.1798, 66.9750),
        new City("Sialkot", 32.4945, 74.5229),
        new City("Hyderabad", 25.3960, 68.3578),
        new City("Makkah", 21.3891, 39.8579),
        new City("Madinah", 24.5247, 39.5692),
        new City("Dubai", 25.2048, 55.2708),
        new City("Istanbul", 41.0082, 28.9784),
        new City("Cairo", 30.0444, 31.2357),
        new City("Delhi", 28.6139, 77.2090),
        new City("Mumbai", 19.0760, 72.8777),
        new City("Dhaka", 23.8103, 90.4125),
        new City("Jakarta", -6.2088, 106.8456),
        new City("Kuala Lumpur", 3.1390, 101.6869),
        new City("London", 51.5074, -0.1278),
        new City("Paris", 48.8566, 2.3522),
        new City("Berlin", 52.5200, 13.4050),
        new City("Toronto", 43.6532, -79.3832),
        new City("New York", 40.7128, -74.0060),
        new City("Los Angeles", 34.0522, -118.2437),
        new City("Chicago", 41.8781, -87.6298),
    };

    private PrayerTimes() {}

    private static double fixAngle(double a) {
        a = a - 360.0 * Math.floor(a / 360.0);
        return a < 0 ? a + 360.0 : a;
    }

    private static double fixHour(double h) {
        h = h - 24.0 * Math.floor(h / 24.0);
        return h < 0 ? h + 24.0 : h;
    }

    private static double dsin(double d) { return Math.sin(Math.toRadians(d)); }
    private static double dcos(double d) { return Math.cos(Math.toRadians(d)); }
    private static double dtan(double d) { return Math.tan(Math.toRadians(d)); }
    private static double darcsin(double x) { return Math.toDegrees(Math.asin(x)); }
    private static double darccos(double x) { return Math.toDegrees(Math.acos(x)); }
    private static double darccot(double x) { return Math.toDegrees(Math.atan(1.0 / x)); }

    /** Minutes from midnight for Fajr, Sunrise, Dhuhr, Asr, Maghrib, Isha.
     *  asrFactor: 1 = Shafi (shadow = object height), 2 = Hanafi
     *  (shadow = twice the object height). */
    public static int[] compute(Calendar day, double lat, double lng, int asrFactor) {
        int year = day.get(Calendar.YEAR);
        int month = day.get(Calendar.MONTH) + 1;
        int dom = day.get(Calendar.DAY_OF_MONTH);
        double tz = TimeZone.getDefault().getOffset(day.getTimeInMillis()) / 3600000.0;

        // Julian day number (at noon UT convention folded into the standard formula)
        double jd = julianDay(year, month, dom) - 2451545.0;
        double g = fixAngle(357.529 + 0.98560028 * jd);
        double q = fixAngle(280.459 + 0.98564736 * jd);
        double L = fixAngle(q + 1.915 * dsin(g) + 0.020 * dsin(2 * g));
        double e = 23.439 - 0.00000036 * jd;
        double ra = fixHour(Math.toDegrees(Math.atan2(dcos(e) * Math.sin(Math.toRadians(L)), Math.cos(Math.toRadians(L)))) / 15.0);
        double decl = darcsin(dsin(e) * dsin(L));
        double eqt = fixHour(q / 15.0 - ra);

        double dhuhr = fixHour(12.0 + tz - lng / 15.0 - eqt);
        // Altitude angles are negative below the horizon (Fajr/Isha/sunrise/sunset),
        // positive for Asr (sun still above the horizon).
        double tSun = hourAngle(-0.833, lat, decl);
        double tFajr = hourAngle(-18.0, lat, decl);
        double tIsha = hourAngle(-17.0, lat, decl);
        double asrAlt = darccot(asrFactor + dtan(Math.abs(lat - decl)));
        double tAsr = hourAngle(asrAlt, lat, decl);

        double[] h = new double[6];
        h[0] = fixHour(dhuhr - tFajr);   // Fajr
        h[1] = fixHour(dhuhr - tSun);    // Sunrise
        h[2] = dhuhr;                    // Dhuhr
        h[3] = fixHour(dhuhr + tAsr);    // Asr
        h[4] = fixHour(dhuhr + tSun);    // Maghrib (sunset)
        h[5] = fixHour(dhuhr + tIsha);   // Isha
        int[] mins = new int[6];
        for (int i = 0; i < 6; i++) mins[i] = (int) Math.round(h[i] * 60.0);
        return mins;
    }

    /** Shafi default (factor 1) for callers that do not pass a factor. */
    public static int[] compute(Calendar day, double lat, double lng) {
        return compute(day, lat, lng, 1);
    }

    private static double hourAngle(double angleDeg, double lat, double decl) {
        double num = dsin(angleDeg) - dsin(lat) * dsin(decl);
        double den = dcos(lat) * dcos(decl);
        double v = Math.max(-1.0, Math.min(1.0, num / den));
        return darccos(v) / 15.0;
    }

    private static double julianDay(int y, int m, int d) {
        if (m <= 2) { y -= 1; m += 12; }
        double a = Math.floor(y / 100.0);
        double b = 2 - a + Math.floor(a / 4.0);
        return Math.floor(365.25 * (y + 4716)) + Math.floor(30.6001 * (m + 1)) + d + b - 1524.5;
    }

    /** Index (into PRAYER_IDX order) of the prayer window containing now, or -1. */
    public static int windowPrayerIndex(int nowMin, int[] times, int windowMinutes) {
        for (int i = 0; i < PRAYER_IDX.length; i++) {
            int t = times[PRAYER_IDX[i]];
            if (nowMin >= t && nowMin < t + windowMinutes) return i;
        }
        return -1;
    }

    /** Next upcoming prayer index (into PRAYER_IDX order); wraps to tomorrow's Fajr. */
    public static int nextPrayerIndex(int nowMin, int[] times) {
        for (int i = 0; i < PRAYER_IDX.length; i++) {
            if (times[PRAYER_IDX[i]] > nowMin) return i;
        }
        return 0; // tomorrow Fajr
    }

    public static String formatTime(int minutes) {
        int h = (minutes / 60) % 24;
        int m = minutes % 60;
        int h12 = h % 12;
        if (h12 == 0) h12 = 12;
        return String.format("%d:%02d %s", h12, m, h < 12 ? "AM" : "PM");
    }

    public static String formatCountdown(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return String.format("%02d:%02d:%02d", h, m, sec);
    }
}
