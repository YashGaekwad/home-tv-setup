package com.yashg.wellbeing;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Screen time from Android's own app usage records (UsageStatsManager): how long each app was in front, per day.
 * The home screen and system screens are not counted as watching. Days are also kept in the app's own storage,
 * because Android keeps the detailed records only for a few days.
 */
final class Usage {
    /** Not "watching": launchers, settings, this app, system UI. */
    private static final Set<String> NOT_WATCHING = new HashSet<>(java.util.Arrays.asList(
            "com.gathin.tvhome", "com.google.android.leanbacklauncher", "com.google.android.tvlauncher",
            "com.mitv.tvhome.atv", "com.android.tv.settings", "com.android.settings", "com.android.systemui",
            "com.yashg.wellbeing", "com.yashg.electricity", "android"));

    /** TV power while on, for the cost of time it was left on: an assumption for a mid-size LED TV. */
    static final double TV_KW = 0.08;
    /** All-in price of a unit (MGVCL, past the first slab). */
    static final double RUPEES_PER_KWH = 7.0;

    private Usage() {}

    static final class Day {
        long totalMs;
        /** package -> ms, largest first via sorted(). */
        final Map<String, Long> apps = new HashMap<>();

        List<Map.Entry<String, Long>> sorted() {
            List<Map.Entry<String, Long>> l = new ArrayList<>(apps.entrySet());
            Collections.sort(l, (a, b) -> Long.compare(b.getValue(), a.getValue()));
            return l;
        }
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("wellbeing", Context.MODE_PRIVATE);
    }

    static String key(long t) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(t));
    }

    static long startOfDay(long t) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static boolean allowed(Context c) {
        try {
            UsageStatsManager m = c.getSystemService(UsageStatsManager.class);
            long now = System.currentTimeMillis();
            return m != null && !m.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 86_400_000L, now).isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    /** One day's screen time, worked out from the usage events between from and to. */
    static Day measure(Context c, long from, long to) {
        Day d = new Day();
        UsageStatsManager m = c.getSystemService(UsageStatsManager.class);
        if (m == null) return d;
        UsageEvents ev;
        try {
            ev = m.queryEvents(from, to);
        } catch (Exception e) {
            return d;
        }
        String fg = null;
        long since = from;
        UsageEvents.Event e = new UsageEvents.Event();
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e);
            int type = e.getEventType();
            long t = e.getTimeStamp();
            if (type == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                if (fg != null) add(d, fg, t - since);
                fg = e.getPackageName();
                since = t;
            } else if (type == UsageEvents.Event.MOVE_TO_BACKGROUND) {
                if (fg != null && fg.equals(e.getPackageName())) {
                    add(d, fg, t - since);
                    fg = null;
                }
            } else if (type == UsageEvents.Event.SCREEN_NON_INTERACTIVE) {
                if (fg != null) add(d, fg, t - since);
                fg = null;
            }
        }
        // Still on screen: count up to now (or the end of that day).
        if (fg != null && to > since && to - since < 12 * 3_600_000L) add(d, fg, to - since);
        return d;
    }

    private static void add(Day d, String pkg, long ms) {
        if (ms <= 0 || pkg == null || NOT_WATCHING.contains(pkg)) return;
        d.apps.put(pkg, d.apps.getOrDefault(pkg, 0L) + ms);
        d.totalMs += ms;
    }

    /** Today so far; also saved, so the week chart keeps days Android has dropped. */
    static Day today(Context c) {
        long now = System.currentTimeMillis();
        Day d = measure(c, startOfDay(now), now);
        save(c, key(now), d);
        return d;
    }

    /** A past day: from Android's records while it still has them (the larger total wins), else what was saved. */
    static Day day(Context c, long dayStart) {
        Day live = measure(c, dayStart, dayStart + 86_400_000L);
        Day kept = load(c, key(dayStart));
        if (live.totalMs >= kept.totalMs && live.totalMs > 0) {
            save(c, key(dayStart), live);
            return live;
        }
        return kept;
    }

    private static void save(Context c, String k, Day d) {
        try {
            JSONObject o = new JSONObject();
            o.put("total", d.totalMs);
            JSONObject a = new JSONObject();
            for (Map.Entry<String, Long> en : d.apps.entrySet()) a.put(en.getKey(), en.getValue());
            o.put("apps", a);
            prefs(c).edit().putString("day_" + k, o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private static Day load(Context c, String k) {
        Day d = new Day();
        try {
            String s = prefs(c).getString("day_" + k, null);
            if (s == null) return d;
            JSONObject o = new JSONObject(s);
            d.totalMs = o.optLong("total");
            JSONObject a = o.optJSONObject("apps");
            if (a != null) {
                java.util.Iterator<String> it = a.keys();
                while (it.hasNext()) {
                    String p = it.next();
                    d.apps.put(p, a.optLong(p));
                }
            }
        } catch (Exception ignored) {
        }
        return d;
    }

    // ---- "wasted": on, but nobody touching the remote for a long while ----

    static long wastedMs(Context c, long dayStart) {
        return prefs(c).getLong("wasted_" + key(dayStart), 0);
    }

    static void addWasted(Context c, long ms) {
        String k = "wasted_" + key(System.currentTimeMillis());
        SharedPreferences p = prefs(c);
        p.edit().putLong(k, p.getLong(k, 0) + ms).apply();
    }

    static double rupees(long ms) {
        return ms / 3_600_000.0 * TV_KW * RUPEES_PER_KWH;
    }

    // ---- formatting ----

    static String label(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    static String hm(long ms) {
        long min = Math.round(ms / 60_000.0);
        if (min < 60) return min + "m";
        return (min / 60) + "h " + (min % 60) + "m";
    }

    static String rs(double v) {
        return v < 1 && v > 0 ? "<₹1" : "₹" + Math.round(v);
    }
}
