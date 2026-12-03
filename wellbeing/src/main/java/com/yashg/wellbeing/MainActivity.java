package com.yashg.wellbeing;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One glanceable screen in the launcher's glass style: today's total with a coloured split by app, the week as
 * bars, the most used apps with their icons, time the TV was left on, and the rest reminder. No scrolling.
 */
public class MainActivity extends Activity {
    private static final int BLUE = 0xFF0A84FF, AMBER = 0xFFFFB340, GREEN = 0xFF30D158, SLATE = 0xFF3A4458;
    private static final int TEXT = 0xFFFFFFFF, SUB = 0x99FFFFFF, FAINT = 0x59FFFFFF;
    private Typeface light, regular, medium;
    private FrameLayout root;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        regular = Typeface.create("sans-serif", Typeface.NORMAL);
        medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        root = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {0xFF0E1030, 0xFF0B1424, 0xFF0D2230});
        root.setBackground(bg);
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        root.removeAllViews();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(56), dp(30), dp(56), dp(30));
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));

        long now = System.currentTimeMillis(), today = Usage.startOfDay(now);
        boolean allowed = Usage.allowed(this);
        Usage.Day d = allowed ? Usage.today(this) : new Usage.Day();
        long toBreak = Watcher.minutesToBreak(this);

        // ---- header ----
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(eyebrow("Screen time", BLUE));
        titles.addView(text(new SimpleDateFormat("EEEE, d MMMM", Locale.US).format(new Date(now)), 26, TEXT, light));
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        if (toBreak == 0) header.addView(pill("Time for a short break", GREEN));
        else header.addView(text("Stays on this TV", 14, FAINT, regular));
        page.addView(header);

        if (!allowed) {
            LinearLayout c = card();
            c.addView(text("One step left", 26, TEXT, medium));
            c.addView(spaced(text("Allow usage access from the PC, once:\n"
                    + "adb shell appops set com.yashg.wellbeing GET_USAGE_STATS allow", 17, SUB, regular), 10));
            page.addView(c, rowParams(18, -2, 0));
            return;
        }

        // History for the week and the average.
        long[] week = new long[7];
        int daysWithData = 0;
        long weekSum = 0, weekLeft = 0;
        for (int i = 0; i < 7; i++) {
            long day = today - (6 - i) * 86_400_000L;
            week[i] = i == 6 ? d.totalMs : Usage.day(this, day).totalMs;
            weekLeft += Usage.wastedMs(this, day);
            weekSum += week[i];
            if (week[i] > 0) daysWithData++;
        }
        long avg = daysWithData > 0 ? weekSum / daysWithData : 0;

        // ---- row 1: today | week ----
        LinearLayout row1 = new LinearLayout(this);
        page.addView(row1, rowParams(18, dp(200), 0));

        LinearLayout todayCard = card();
        todayCard.addView(eyebrow("Today", SUB));
        LinearLayout heroRow = new LinearLayout(this);
        heroRow.setGravity(Gravity.BOTTOM);
        TextView hero = text(d.totalMs > 0 ? Usage.hm(d.totalMs) : "0m", 52, TEXT, light);
        heroRow.addView(hero);
        String compare;
        if (daysWithData < 3) compare = "Your week fills in as you watch";
        else if (d.totalMs > avg * 1.15) compare = Usage.hm(d.totalMs - avg) + " more than your daily average";
        else if (d.totalMs < avg * 0.85) compare = Usage.hm(avg - d.totalMs) + " less than your daily average";
        else compare = "About your daily average of " + Usage.hm(avg);
        TextView cmp = text(compare, 16, SUB, regular);
        cmp.setPadding(dp(18), 0, 0, dp(8));
        heroRow.addView(cmp, new LinearLayout.LayoutParams(0, -2, 1));
        todayCard.addView(spaced(heroRow, 2));

        List<Map.Entry<String, Long>> apps = new ArrayList<>();
        for (Map.Entry<String, Long> e : d.sorted()) if (e.getValue() >= 60_000L) apps.add(e);
        List<Seg> segs = new ArrayList<>();
        long rest = d.totalMs;
        for (int i = 0; i < apps.size() && i < 3; i++) {
            Map.Entry<String, Long> e = apps.get(i);
            segs.add(new Seg(Usage.label(this, e.getKey()), e.getValue(), appColor(e.getKey(), i)));
            rest -= e.getValue();
        }
        if (rest > 60_000L) segs.add(new Seg("Other", rest, SLATE));
        todayCard.addView(new SplitBar(this, segs, d.totalMs), rowParams(10, dp(12), 0));
        LinearLayout legend = new LinearLayout(this);
        legend.setGravity(Gravity.CENTER_VERTICAL);
        if (segs.isEmpty()) legend.addView(text("Nothing watched yet today", 15, FAINT, regular));
        for (Seg s : segs) legend.addView(legendItem(s));
        todayCard.addView(spaced(legend, 10));
        row1.addView(todayCard, new LinearLayout.LayoutParams(0, -1, 1.3f));

        LinearLayout weekCard = card();
        LinearLayout weekHead = new LinearLayout(this);
        weekHead.addView(eyebrow("Last 7 days", SUB), new LinearLayout.LayoutParams(0, -2, 1));
        weekHead.addView(text(Usage.hm(weekSum), 15, TEXT, medium));
        weekCard.addView(weekHead);
        String[] labels = new String[7];
        SimpleDateFormat dn = new SimpleDateFormat("EEEEE", Locale.US);
        for (int i = 0; i < 7; i++) labels[i] = i == 6 ? "Today" : dn.format(new Date(today - (6 - i) * 86_400_000L));
        weekCard.addView(new WeekChart(this, week, labels, daysWithData >= 3 ? avg : 0), rowParams(12, 0, 1));
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(0, -1, 1f);
        wl.leftMargin = dp(18);
        row1.addView(weekCard, wl);

        // ---- row 2: most used | left on + reminder ----
        LinearLayout row2 = new LinearLayout(this);
        page.addView(row2, rowParams(18, 0, 1));

        LinearLayout most = card();
        most.addView(eyebrow("Most used today", SUB));
        if (apps.isEmpty()) {
            most.addView(spaced(text("Your apps will show here once you watch something.", 16, FAINT, regular), 14));
        }
        long top = apps.isEmpty() ? 1 : apps.get(0).getValue();
        for (int i = 0; i < apps.size() && i < 4; i++) {
            Map.Entry<String, Long> e = apps.get(i);
            most.addView(appRow(e.getKey(), e.getValue(), e.getValue() / (float) top, appColor(e.getKey(), i)),
                    rowParams(i == 0 ? 12 : 8, -2, 0));
        }
        row2.addView(most, new LinearLayout.LayoutParams(0, -1, 1.3f));

        long leftToday = Usage.wastedMs(this, today);
        LinearLayout left = card();
        left.addView(eyebrow("Left on", AMBER));
        left.addView(spaced(text(leftToday > 0 ? Usage.hm(leftToday) : "None", 32, TEXT, light), 6));
        left.addView(spaced(text(leftToday > 0 ? "today, with nobody using it" : "today, nicely done", 14, SUB, regular), 2));
        if (weekLeft > 0) left.addView(spaced(text(Usage.hm(weekLeft) + " this week · about "
                + Usage.rs(Usage.rupees(weekLeft)), 14, SUB, regular), 8));
        left.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        left.addView(text("On with no button pressed for 45 min, or 3 h during a video", 13, FAINT, regular));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, -1, 0.85f);
        ll.leftMargin = dp(18);
        row2.addView(left, ll);

        LinearLayout rem = card();
        rem.addView(eyebrow("Next break", GREEN));
        rem.addView(spaced(text(toBreak >= 0 ? Usage.hm(toBreak * 60_000L) : "Off", 32, TEXT, light), 6));
        rem.addView(spaced(text("a reminder every 2 hours of watching", 14, SUB, regular), 2));
        rem.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        TextView preview = button("See the reminder");
        preview.setOnClickListener(v -> {
            if (Watcher.instance != null) Watcher.instance.preview();
        });
        rem.addView(preview, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -1, 0.85f);
        rl.leftMargin = dp(18);
        row2.addView(rem, rl);

        preview.requestFocus();
    }

    // ---- building blocks ----

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x59141822);
        g.setCornerRadius(dp(28));
        g.setStroke(Math.max(1, dp(1)), 0x24FFFFFF);
        c.setBackground(g);
        c.setPadding(dp(28), dp(18), dp(28), dp(18));
        return c;
    }

    private View eyebrow(String s, int dotColor) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(dotColor);
        dot.setBackground(g);
        r.addView(dot, new LinearLayout.LayoutParams(dp(7), dp(7)));
        TextView t = text(s.toUpperCase(Locale.US), 13, 0xB3FFFFFF, medium);
        t.setLetterSpacing(0.16f);
        t.setPadding(dp(10), 0, 0, 0);
        r.addView(t);
        return r;
    }

    private View pill(String s, int color) {
        TextView t = text(s, 15, color, medium);
        GradientDrawable g = new GradientDrawable();
        g.setColor((color & 0x00FFFFFF) | 0x2E000000);
        g.setCornerRadius(dp(18));
        t.setBackground(g);
        t.setPadding(dp(18), dp(8), dp(18), dp(9));
        return t;
    }

    private TextView button(String s) {
        TextView b = text(s, 14, TEXT, medium);
        b.setFocusable(true);
        b.setClickable(true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x33FFFFFF);
        g.setCornerRadius(dp(22));
        b.setBackground(g);
        b.setPadding(dp(20), dp(8), dp(20), dp(9));
        b.setPivotX(0);   // grow to the right when focused, not past the card's edge
        b.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> v.setPivotY((bt - t) / 2f));
        b.setOnFocusChangeListener((v, has) -> {
            g.setColor(has ? 0xFFFFFFFF : 0x33FFFFFF);
            b.setTextColor(has ? 0xFF0B1020 : TEXT);
            v.animate().scaleX(has ? 1.06f : 1f).scaleY(has ? 1.06f : 1f).setDuration(150).start();
        });
        return b;
    }

    private View legendItem(Seg s) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, 0, dp(22), 0);
        View dot = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(s.color);
        dot.setBackground(g);
        r.addView(dot, new LinearLayout.LayoutParams(dp(9), dp(9)));
        TextView n = text(s.name, 15, 0xD9FFFFFF, regular);
        n.setPadding(dp(8), 0, dp(6), 0);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        n.setMaxWidth(dp(130));
        r.addView(n);
        r.addView(text(Usage.hm(s.ms), 15, SUB, regular));
        return r;
    }

    private View appRow(String pkg, long ms, float frac, int color) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        try {
            icon.setImageDrawable(getPackageManager().getApplicationIcon(pkg));
        } catch (Exception ignored) {
        }
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(dp(9));
        icon.setBackground(mask);
        icon.setClipToOutline(true);
        r.addView(icon, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(dp(14), 0, dp(14), 0);
        TextView name = text(Usage.label(this, pkg), 16, TEXT, regular);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(name);
        List<Seg> one = new ArrayList<>();
        one.add(new Seg("", Math.round(frac * 1000), color));
        mid.addView(new SplitBar(this, one, 1000), rowParams(6, dp(5), 0));
        r.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(text(Usage.hm(ms), 16, SUB, regular));
        return r;
    }

    private TextView text(String s, int sp, int color, Typeface tf) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setTypeface(tf);
        return v;
    }

    private <T extends View> T spaced(T v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(topDp);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout.LayoutParams rowParams(int topDp, int height, float weight) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, height, weight);
        lp.topMargin = dp(topDp);
        return lp;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** The app's own colour, from its icon (the average of its vivid pixels); a calm palette when it has none. */
    private int appColor(String pkg, int index) {
        int[] palette = {BLUE, 0xFFBF5AF2, 0xFF64D2FF, GREEN};
        try {
            Drawable dr = getPackageManager().getApplicationIcon(pkg);
            Bitmap b = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            dr.setBounds(0, 0, 24, 24);
            dr.draw(c);
            long r = 0, g = 0, bl = 0, n = 0;
            float[] hsv = new float[3];
            for (int y = 0; y < 24; y++) {
                for (int x = 0; x < 24; x++) {
                    int p = b.getPixel(x, y);
                    if (Color.alpha(p) < 160) continue;
                    Color.colorToHSV(p, hsv);
                    if (hsv[1] < 0.35f || hsv[2] < 0.35f) continue;
                    r += Color.red(p);
                    g += Color.green(p);
                    bl += Color.blue(p);
                    n++;
                }
            }
            if (n >= 20) {
                int avg = Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
                Color.colorToHSV(avg, hsv);
                hsv[1] = Math.max(hsv[1], 0.55f);
                hsv[2] = Math.max(hsv[2], 0.85f);
                return Color.HSVToColor(hsv);
            }
        } catch (Exception ignored) {
        }
        return palette[index % palette.length];
    }

    static final class Seg {
        final String name;
        final long ms;
        final int color;

        Seg(String name, long ms, int color) {
            this.name = name;
            this.ms = ms;
            this.color = color;
        }
    }

    /** A rounded track split into coloured parts. */
    static final class SplitBar extends View {
        private final List<Seg> segs;
        private final long total;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        SplitBar(Context c, List<Seg> segs, long total) {
            super(c);
            this.segs = segs;
            this.total = Math.max(1, total);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2;
            p.setColor(0x1AFFFFFF);
            c.drawRoundRect(new RectF(0, 0, w, h), r, r, p);
            if (segs.isEmpty()) return;
            c.save();
            android.graphics.Path clip = new android.graphics.Path();
            clip.addRoundRect(new RectF(0, 0, w, h), r, r, android.graphics.Path.Direction.CW);
            c.clipPath(clip);
            float x = 0, gap = h * 0.35f;
            for (int i = 0; i < segs.size(); i++) {
                Seg s = segs.get(i);
                float sw = Math.max(h, w * s.ms / total);
                p.setColor(s.color);
                c.drawRect(x, 0, Math.min(w, x + sw - (i < segs.size() - 1 ? gap : 0)), h, p);
                x += sw;
            }
            c.restore();
        }
    }

    /** Seven rounded columns with day labels, today in blue, and a dashed line at the daily average. */
    static final class WeekChart extends View {
        private final long[] v;
        private final String[] labels;
        private final long avg;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), t = new Paint(Paint.ANTI_ALIAS_FLAG),
                dash = new Paint(Paint.ANTI_ALIAS_FLAG);

        WeekChart(Context c, long[] v, String[] labels, long avg) {
            super(c);
            this.v = v;
            this.labels = labels;
            this.avg = avg;
            float d = c.getResources().getDisplayMetrics().density;
            t.setTextSize(13 * d);
            t.setTextAlign(Paint.Align.CENTER);
            dash.setColor(0x66FFFFFF);
            dash.setStrokeWidth(1.5f * d);
            dash.setStyle(Paint.Style.STROKE);
            dash.setPathEffect(new DashPathEffect(new float[] {6 * d, 6 * d}, 0));
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight(), labelH = 22 * d, chartH = h - labelH;
            long max = Math.max(avg, 1);
            for (long x : v) max = Math.max(max, x);
            float slot = w / v.length, bw = Math.min(26 * d, slot * 0.5f);
            for (int i = 0; i < v.length; i++) {
                float cx = slot * i + slot / 2;
                boolean today = i == v.length - 1;
                float bh = v[i] > 0 ? Math.max(6 * d, chartH * v[i] / max) : 4 * d;
                p.setColor(v[i] == 0 ? 0x1AFFFFFF : today ? BLUE : 0xFF4A5672);
                c.drawRoundRect(new RectF(cx - bw / 2, chartH - bh, cx + bw / 2, chartH), bw / 2, bw / 2, p);
                t.setColor(today ? 0xFFFFFFFF : 0x80FFFFFF);
                t.setTypeface(today ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.DEFAULT);
                c.drawText(labels[i], cx, h - 4 * d, t);
            }
            if (avg > 0) {
                float y = chartH - chartH * avg / max;
                android.graphics.Path line = new android.graphics.Path();
                line.moveTo(0, y);
                line.lineTo(w, y);
                c.drawPath(line, dash);
            }
        }
    }
}
