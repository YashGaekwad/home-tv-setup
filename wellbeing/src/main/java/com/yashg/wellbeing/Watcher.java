package com.yashg.wellbeing;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Runs in the background while the TV is on (an accessibility service, so Android keeps it alive and it can see
 * remote presses; it never reads what is on screen and never blocks a key).
 *  - Wasted time: the TV on with nobody pressing a button for IDLE_QUIET (nothing playing) or IDLE_PLAYING
 *    (a video playing: long enough for a film) - from then on each minute counts as left on.
 *  - Rest reminder: after BREAK_MS of watching in one go, a small note in the corner for 15 seconds, again every
 *    BREAK_MS. Turning the TV off for 5 minutes or more starts a new stretch.
 */
public class Watcher extends AccessibilityService {
    static final long TICK = 60_000L;
    static final long IDLE_QUIET = 45 * 60_000L, IDLE_PLAYING = 3 * 3_600_000L;
    static final long BREAK_MS = 2 * 3_600_000L;
    static final long NEW_STRETCH_OFF_MS = 5 * 60_000L;
    static final String KEY_SESSION = "session_start", KEY_NEXT_BREAK = "next_break";

    private final Handler main = new Handler(Looper.getMainLooper());
    private long lastKey, offSince, sessionStart, nextBreak;
    private int ticks;
    private View note;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            onTick();
            main.postDelayed(this, TICK);
        }
    };

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            long now = System.currentTimeMillis();
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                offSince = now;
                hideNote();
            } else if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                lastKey = now;
                if (offSince == 0 || now - offSince >= NEW_STRETCH_OFF_MS) startStretch(now);
                offSince = 0;
            }
        }
    };

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        long now = System.currentTimeMillis();
        lastKey = now;
        // Carry the stretch over a restart of the service (an app update), unless it is from long ago.
        sessionStart = Usage.prefs(this).getLong(KEY_SESSION, 0);
        nextBreak = Usage.prefs(this).getLong(KEY_NEXT_BREAK, 0);
        if (sessionStart == 0 || now - sessionStart > 12 * 3_600_000L) startStretch(now);
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(screen, f);
        main.removeCallbacks(tick);
        main.postDelayed(tick, TICK);
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(tick);
        try {
            unregisterReceiver(screen);
        } catch (Exception ignored) {
        }
        hideNote();
        super.onDestroy();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        lastKey = System.currentTimeMillis();
        if (note != null && event.getAction() == KeyEvent.ACTION_DOWN) main.post(this::hideNote);
        return false;   // never take the key away from the TV
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}

    private void startStretch(long now) {
        sessionStart = now;
        nextBreak = now + BREAK_MS;
        Usage.prefs(this).edit().putLong(KEY_SESSION, sessionStart).putLong(KEY_NEXT_BREAK, nextBreak).apply();
    }

    private void onTick() {
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm == null || !pm.isInteractive()) return;
        long now = System.currentTimeMillis();
        AudioManager am = getSystemService(AudioManager.class);
        boolean playing = am != null && am.isMusicActive();
        long idle = now - lastKey;
        boolean leftOn = idle >= (playing ? IDLE_PLAYING : IDLE_QUIET);
        if (leftOn) Usage.addWasted(this, TICK);
        else if (now >= nextBreak) {
            showNote(Usage.hm(now - sessionStart));
            nextBreak = now + BREAK_MS;
            Usage.prefs(this).edit().putLong(KEY_NEXT_BREAK, nextBreak).apply();
        }
        // Keep the home card's figures moving (every 5 minutes).
        if (++ticks % 5 == 0) getContentResolver().notifyChange(CardProvider.ROWS, null);
    }

    /** Minutes until the next rest reminder, for the card and the app; -1 when unknown. */
    static long minutesToBreak(Context c) {
        long next = Usage.prefs(c).getLong(KEY_NEXT_BREAK, 0);
        if (next == 0) return -1;
        return Math.max(0, (next - System.currentTimeMillis()) / 60_000L);
    }

    static long stretchMs(Context c) {
        long s = Usage.prefs(c).getLong(KEY_SESSION, 0);
        return s == 0 ? 0 : System.currentTimeMillis() - s;
    }

    // ---- the reminder ----

    private void showNote(String watched) {
        hideNote();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF5141822);
        bg.setCornerRadius(dp(24));
        bg.setStroke(Math.max(1, dp(1)), 0x330A84FF);
        box.setBackground(bg);
        box.setPadding(dp(28), dp(20), dp(28), dp(22));
        TextView t = new TextView(this);
        t.setText("👀  Time for a short break");
        t.setTextColor(Color.WHITE);
        t.setTextSize(22);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        box.addView(t);
        TextView s = new TextView(this);
        s.setText("You've been watching for " + watched + ". Rest your eyes for a few minutes.");
        s.setTextColor(0xCCFFFFFF);
        s.setTextSize(16);
        s.setPadding(0, dp(6), 0, 0);
        box.addView(s);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.END;
        lp.x = dp(48);
        lp.y = dp(48);
        try {
            getSystemService(WindowManager.class).addView(box, lp);
            note = box;
            box.setAlpha(0f);
            box.animate().alpha(1f).setDuration(300).start();
            main.postDelayed(this::hideNote, 15_000L);
        } catch (Exception ignored) {
        }
    }

    private void hideNote() {
        if (note == null) return;
        try {
            getSystemService(WindowManager.class).removeView(note);
        } catch (Exception ignored) {
        }
        note = null;
    }

    /** Test from the PC: adb shell am broadcast is not exported, so the app's screen has a "Show reminder" button. */
    void preview() {
        main.post(() -> showNote(Usage.hm(Math.max(60_000L, System.currentTimeMillis() - sessionStart))));
    }

    static Watcher instance;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
