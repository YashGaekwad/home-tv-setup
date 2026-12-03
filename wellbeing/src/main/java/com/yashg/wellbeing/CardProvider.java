package com.yashg.wellbeing;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import java.util.List;
import java.util.Map;

/** The home card's row (same columns as the Electricity card: see com.yashg.electricity.UtilitiesProvider). */
public class CardProvider extends ContentProvider {
    static final Uri ROWS = Uri.parse("content://com.yashg.wellbeing.card/rows");
    static final String[] COLUMNS = {"_id", "title", "accent", "primary", "detail", "updated", "package", "level", "alert",
            "primary_label", "stat1", "stat1_label", "stat2", "stat2_label", "stat3", "stat3_label", "spark", "chip"};
    static final String BLUE = "#0A84FF", AMBER = "#F5B700";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        MatrixCursor c = new MatrixCursor(COLUMNS);
        android.content.Context ctx = getContext();
        long now = System.currentTimeMillis();
        String pkg = ctx.getPackageName();
        if (!Usage.allowed(ctx)) {
            c.addRow(new Object[] {1, "Screen time", BLUE, "–", "Needs usage access (one adb command)", now, pkg, "ok", "",
                    "setup needed", "", "", "", "", "", "", "", "Setup"});
        } else {
            Usage.Day d = Usage.today(ctx);
            long wasted = Usage.wastedMs(ctx, Usage.startOfDay(now));
            List<Map.Entry<String, Long>> top = d.sorted();
            String s1 = "", s1l = "", s2 = "", s2l = "";
            if (top.size() > 0 && top.get(0).getValue() >= 60_000L) {
                s1 = Usage.hm(top.get(0).getValue());
                s1l = Usage.label(ctx, top.get(0).getKey());
            }
            // Second figure: the next rest break, which changes through the evening (the second app adds little).
            long next = Watcher.minutesToBreak(ctx);
            if (next >= 0) {
                s2 = Usage.hm(next * 60_000L);
                s2l = "to a break";
            }
            // Last 7 days, in hours, oldest first.
            StringBuilder spark = new StringBuilder();
            long today = Usage.startOfDay(now);
            for (int i = 6; i >= 0; i--) {
                long ms = i == 0 ? d.totalMs : Usage.day(ctx, today - i * 86_400_000L).totalMs;
                if (spark.length() > 0) spark.append(',');
                spark.append(String.format(java.util.Locale.US, "%.2f", ms / 3_600_000.0));
            }
            long toBreak = Watcher.minutesToBreak(ctx);
            boolean heavy = d.totalMs >= 5 * 3_600_000L;
            String chip = wasted >= 30 * 60_000L ? "Left on " + Usage.hm(wasted)
                    : heavy ? "Lots of TV today"
                    : toBreak == 0 ? "Time for a break" : "Balanced day";
            String accent = heavy || wasted >= 30 * 60_000L ? AMBER : BLUE;
            c.addRow(new Object[] {1, "Screen time", accent, Usage.hm(d.totalMs),
                    "Today " + Usage.hm(d.totalMs) + (s1.isEmpty() ? "" : "  ·  " + s1l + " " + s1), now, pkg,
                    heavy ? "warn" : "ok", "",
                    "watched today",
                    s1, s1l, s2, s2l,
                    Usage.hm(wasted), "left on · " + Usage.rs(Usage.rupees(wasted)),
                    spark.toString(), chip});
        }
        c.setNotificationUri(ctx.getContentResolver(), ROWS);
        return c;
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.dir/vnd.com.gathin.tvhome.utility";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        return 0;
    }
}
