package com.yashg.wellbeing;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Today's screen time by app, the last 7 days, time the TV was left on, and the rest reminder. */
public class MainActivity extends Activity {
    private static final int BLUE = 0xFF0A84FF, AMBER = 0xFFF5B700;
    private LinearLayout col;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0B0D12);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(64), dp(40), dp(64), dp(40));
        scroll.addView(col);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        col.removeAllViews();
        col.addView(text("⏳  TV Wellbeing", 32, Color.WHITE, Typeface.create("sans-serif-light", Typeface.NORMAL)));
        if (!Usage.allowed(this)) {
            col.addView(text("Needs usage access. From the PC, once:\n"
                    + "adb shell appops set com.yashg.wellbeing GET_USAGE_STATS allow", 18, AMBER, Typeface.DEFAULT));
            return;
        }
        long now = System.currentTimeMillis(), today = Usage.startOfDay(now);
        Usage.Day d = Usage.today(this);
        long wasted = Usage.wastedMs(this, today);

        LinearLayout top = new LinearLayout(this);
        top.setPadding(0, dp(18), 0, dp(10));
        top.addView(stat(Usage.hm(d.totalMs), "watched today", BLUE));
        top.addView(stat(Usage.hm(wasted), "left on with nobody using it · " + Usage.rs(Usage.rupees(wasted)), AMBER));
        long stretch = Watcher.stretchMs(this), toBreak = Watcher.minutesToBreak(this);
        top.addView(stat(stretch > 0 ? Usage.hm(stretch) : "–",
                toBreak >= 0 ? "on since last break · reminder in " + Usage.hm(toBreak * 60_000L) : "rest reminder not running",
                0xFF34C759));
        col.addView(top);

        // Today by app.
        col.addView(head("Today by app"));
        List<Map.Entry<String, Long>> apps = d.sorted();
        long max = apps.isEmpty() ? 1 : apps.get(0).getValue();
        int shown = 0;
        for (Map.Entry<String, Long> e : apps) {
            if (shown++ >= 8) break;
            col.addView(bar(Usage.label(this, e.getKey()), Usage.hm(e.getValue()), e.getValue() / (float) max, BLUE));
        }
        if (apps.isEmpty()) col.addView(text("Nothing watched yet today.", 16, 0x99FFFFFF, Typeface.DEFAULT));

        // Last 7 days.
        col.addView(head("Last 7 days"));
        long[] totals = new long[7], left = new long[7];
        long weekMax = 1, weekSum = 0, weekLeft = 0;
        for (int i = 0; i < 7; i++) {
            long day = today - (6 - i) * 86_400_000L;
            totals[i] = i == 6 ? d.totalMs : Usage.day(this, day).totalMs;
            left[i] = Usage.wastedMs(this, day);
            weekMax = Math.max(weekMax, totals[i]);
            weekSum += totals[i];
            weekLeft += left[i];
        }
        SimpleDateFormat dn = new SimpleDateFormat("EEE d", Locale.US);
        for (int i = 0; i < 7; i++) {
            long day = today - (6 - i) * 86_400_000L;
            String extra = left[i] > 0 ? "   (left on " + Usage.hm(left[i]) + ")" : "";
            col.addView(bar(i == 6 ? "Today" : dn.format(day), Usage.hm(totals[i]) + extra, totals[i] / (float) weekMax,
                    i == 6 ? BLUE : 0xFF5E6B85));
        }
        col.addView(text("Week: " + Usage.hm(weekSum) + " watched, about " + Usage.hm(weekSum / 7) + " a day  ·  left on "
                + Usage.hm(weekLeft) + " (" + Usage.rs(Usage.rupees(weekLeft)) + ")", 16, 0xCCFFFFFF, Typeface.DEFAULT));

        col.addView(head("How it works"));
        col.addView(text("Watched: time an app was on screen (the home screen doesn't count).\n"
                + "Left on: the TV on with no remote press for 45 min while nothing plays, or 3 hours while a video plays. "
                + "Cost assumes the TV draws about 80 W at ₹7 a unit.\n"
                + "Rest reminder: after 2 hours of watching in one go, a short note appears in the corner for 15 seconds. "
                + "Turning the TV off for 5 minutes starts a new stretch.\n"
                + "Everything stays on this TV: the app has no internet access.", 16, 0x99FFFFFF, Typeface.DEFAULT));
        Button test = new Button(this);
        test.setText("Show the rest reminder now");
        test.setAllCaps(false);
        test.setTextColor(Color.WHITE);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF232838);
        bg.setCornerRadius(dp(24));
        test.setBackground(bg);
        test.setPadding(dp(28), dp(12), dp(28), dp(12));
        test.setOnFocusChangeListener((v, has) -> bg.setStroke(dp(has ? 3 : 0), BLUE));
        test.setOnClickListener(v -> {
            if (Watcher.instance != null) Watcher.instance.preview();
        });
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tl.topMargin = dp(18);
        col.addView(test, tl);
        test.requestFocus();
    }

    private View stat(String value, String label, int color) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.addView(text(value, 40, color, Typeface.create("sans-serif-light", Typeface.NORMAL)));
        c.addView(text(label, 15, 0x99FFFFFF, Typeface.DEFAULT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        c.setLayoutParams(lp);
        return c;
    }

    private View head(String s) {
        TextView t = text(s, 20, Color.WHITE, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(22), 0, dp(8));
        return t;
    }

    private View bar(String name, String value, float frac, int color) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(3), 0, dp(3));
        TextView n = text(name, 16, 0xE6FFFFFF, Typeface.DEFAULT);
        n.setSingleLine(true);
        row.addView(n, new LinearLayout.LayoutParams(dp(200), LinearLayout.LayoutParams.WRAP_CONTENT));
        row.addView(new Bar(this, frac, color), new LinearLayout.LayoutParams(dp(420), dp(14)));
        TextView v = text(value, 16, 0xCCFFFFFF, Typeface.DEFAULT);
        v.setPadding(dp(16), 0, 0, 0);
        row.addView(v);
        return row;
    }

    private TextView text(String s, int sp, int color, Typeface tf) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setTypeface(tf);
        v.setLineSpacing(0, 1.25f);
        return v;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** A rounded bar, filled to frac. */
    static final class Bar extends View {
        private final float frac;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;

        Bar(Context c, float frac, int color) {
            super(c);
            this.frac = Math.max(0f, Math.min(1f, frac));
            this.color = color;
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), r = h / 2;
            p.setColor(0x1AFFFFFF);
            c.drawRoundRect(new RectF(0, 0, getWidth(), h), r, r, p);
            if (frac <= 0) return;
            p.setColor(color);
            c.drawRoundRect(new RectF(0, 0, Math.max(h, getWidth() * frac), h), r, r, p);
        }
    }
}
