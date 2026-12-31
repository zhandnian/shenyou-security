package com.maojieshenyou.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/** 多点连点序列：按记录顺序循环点击；点位用编号标靶显示。 */
public final class ClickSequenceOverlay {
  private static final Handler H = new Handler(Looper.getMainLooper());
  private static ClickSequenceOverlay current;

  private final Context app;
  private final WindowManager wm;
  private final PowerManager power;
  private final List<int[]> points;
  private final int intervalMs;
  private final int repeatCount;
  private final List<View> markers = new ArrayList<>();

  private LinearLayout bar;
  private WindowManager.LayoutParams barLp;
  private TextView toggle;
  private TextView info;

  private int index;
  private int cycle;
  private boolean running;
  private boolean stopped;
  private long nextTickAt;
  private long lastInfoAt;

  private final Runnable tick =
      new Runnable() {
        public void run() {
          if (!running || stopped) return;
          try {
            if (power != null && !power.isInteractive()) {
              finish("屏幕已关闭，序列已停止");
              return;
            }
            if (!LockKillerService.tapReady()) {
              finish("无障碍服务不可用，序列已停止");
              return;
            }
            if (points.isEmpty()) {
              finish("没有点位");
              return;
            }
            int[] p = points.get(index);
            if (LockKillerService.tapAt(p[0], p[1])) {
              index++;
              if (index >= points.size()) {
                index = 0;
                cycle++;
                if (repeatCount > 0 && cycle >= repeatCount) {
                  updateInfo();
                  finish("连点序列完成 · " + cycle + " 轮");
                  return;
                }
              }
              long now = SystemClock.uptimeMillis();
              if (now - lastInfoAt >= 120L) {
                lastInfoAt = now;
                updateInfo();
              }
            }
            scheduleNext();
          } catch (Throwable t) {
            finish("连点序列异常，已停止");
          }
        }
      };

  private void scheduleNext() {
    long now = SystemClock.uptimeMillis();
    if (nextTickAt == 0L) nextTickAt = now;
    nextTickAt += Math.max(1, intervalMs);
    long delay = nextTickAt - SystemClock.uptimeMillis();
    if (delay < 0L) {
      nextTickAt = SystemClock.uptimeMillis() + Math.max(1, intervalMs);
      delay = Math.max(1, intervalMs);
    }
    H.postDelayed(tick, Math.max(1L, delay));
  }

  private ClickSequenceOverlay(Context c, List<int[]> pts, int interval, int repeat) {
    app = c.getApplicationContext();
    wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
    points = new ArrayList<>();
    for (int[] p : pts) {
      if (p != null && p.length >= 2) points.add(new int[] {p[0], p[1]});
    }
    power = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
    intervalMs = Math.max(1, Math.min(interval, 2000));
    repeatCount = Math.max(0, repeat);
  }

  public static void start(final Context c, final List<int[]> pts, final int interval, final int repeat) {
    if (c == null || pts == null || pts.isEmpty()) return;
    if (Looper.myLooper() != Looper.getMainLooper()) {
      H.post(new Runnable() { public void run() { start(c, pts, interval, repeat); }});
      return;
    }
    if (!Settings.canDrawOverlays(c)) {
      Toast.makeText(c, "需要悬浮窗权限", Toast.LENGTH_SHORT).show();
      return;
    }
    if (!LockKillerService.tapReady()) {
      Toast.makeText(c, "请先开启无障碍服务", Toast.LENGTH_SHORT).show();
      return;
    }
    ClickerOverlay.stop();
    if (current != null) current.shutdown();
    current = new ClickSequenceOverlay(c, pts, interval, repeat);
    current.show();
  }

  public static void stop() {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      H.post(new Runnable() { public void run() { stop(); }});
      return;
    }
    ClickSequenceOverlay s = current;
    current = null;
    if (s != null) s.shutdown();
  }

  public static boolean isRunning() {
    return current != null && current.running;
  }

  private void show() {
    if (wm == null) throw new IllegalStateException("无 WindowManager");
    stopped = false;
    index = 0;
    cycle = 0;
    Point screen = screenSize();
    for (int i = 0; i < points.size(); i++) {
      final int[] p = points.get(i);
      TextView m = new TextView(app);
      m.setText(String.valueOf(i + 1));
      m.setTextSize(11);
      m.setTextColor(Color.WHITE);
      m.setGravity(Gravity.CENTER);
      GradientDrawable bg = new GradientDrawable();
      bg.setShape(GradientDrawable.OVAL);
      bg.setColor(0xCC2563EB);
      bg.setStroke(dp(1), 0xFFFFFFFF);
      m.setBackground(bg);
      m.setElevation(dp(5));
      WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
          dp(28), dp(28), overlayType(),
          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
              | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
              | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
              | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
              | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
          android.graphics.PixelFormat.TRANSLUCENT);
      lp.gravity = Gravity.TOP | Gravity.START;
      lp.x = Math.max(0, Math.min(screen.x - dp(28), p[0] - dp(14)));
      lp.y = Math.max(0, Math.min(screen.y - dp(28), p[1] - dp(14)));
      wm.addView(m, lp);
      markers.add(m);
    }

    bar = new LinearLayout(app);
    bar.setOrientation(LinearLayout.HORIZONTAL);
    bar.setGravity(Gravity.CENTER_VERTICAL);
    bar.setPadding(dp(10), dp(6), dp(8), dp(6));
    GradientDrawable bbg = new GradientDrawable();
    bbg.setColor(0xF20F172A);
    bbg.setCornerRadius(dp(22));
    bbg.setStroke(dp(1), 0x332563EB);
    bar.setBackground(bbg);
    bar.setElevation(dp(8));

    TextView title = new TextView(app);
    title.setText("🎯 连点序列");
    title.setTextColor(Color.WHITE);
    title.setTextSize(12);
    title.setPadding(0, 0, dp(8), 0);
    bar.addView(title);

    info = new TextView(app);
    info.setTextColor(0xFF93C5FD);
    info.setTextSize(11);
    info.setPadding(0, 0, dp(8), 0);
    bar.addView(info);

    toggle = new TextView(app);
    toggle.setText("▶");
    toggle.setTextColor(Color.WHITE);
    toggle.setTextSize(18);
    toggle.setGravity(Gravity.CENTER);
    toggle.setPadding(dp(8), 0, dp(8), 0);
    toggle.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        if (running) stopLoop();
        else startLoop();
      }
    });
    bar.addView(toggle);

    TextView close = new TextView(app);
    close.setText("✕");
    close.setTextColor(0xFFFFB4AB);
    close.setTextSize(15);
    close.setGravity(Gravity.CENTER);
    close.setPadding(dp(8), 0, dp(4), 0);
    close.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) { stop(); }
    });
    bar.addView(close);

    barLp = new WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        overlayType(),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        android.graphics.PixelFormat.TRANSLUCENT);
    barLp.gravity = Gravity.TOP | Gravity.START;
    barLp.x = dp(12);
    barLp.y = dp(74);
    wm.addView(bar, barLp);
    updateInfo();
  }

  private void startLoop() {
    if (stopped) return;
    if (!LockKillerService.tapReady()) {
      Toast.makeText(app, "请先开启无障碍服务", Toast.LENGTH_SHORT).show();
      return;
    }
    if (points.isEmpty()) return;
    running = true;
    index = 0;
    cycle = 0;
    toggle.setText("■");
    updateInfo();
    H.removeCallbacks(tick);
    nextTickAt = SystemClock.uptimeMillis() + 50L;
    H.postDelayed(tick, 50L);
  }

  private void stopLoop() {
    running = false;
    H.removeCallbacks(tick);
    if (toggle != null) toggle.setText("▶");
    updateInfo();
  }

  private void finish(String message) {
    stopLoop();
    if (!TextUtils.isEmpty(message)) Toast.makeText(app, message, Toast.LENGTH_SHORT).show();
  }

  private void updateInfo() {
    if (info == null) return;
    String progress = points.isEmpty() ? "0/0" : (index + 1) + "/" + points.size();
    String rounds = repeatCount > 0 ? "轮 " + (cycle + 1) + "/" + repeatCount : "轮 ∞";
    info.setText(progress + " · " + rounds + " · " + intervalMs + "ms");
  }

  private void shutdown() {
    stopped = true;
    running = false;
    H.removeCallbacks(tick);
    for (View v : markers) {
      try {
        wm.removeViewImmediate(v);
      } catch (Throwable ignored) {
      }
    }
    markers.clear();
    try {
      if (bar != null && wm != null) wm.removeViewImmediate(bar);
    } catch (Throwable ignored) {
    }
    bar = null;
  }

  private int overlayType() {
    return Build.VERSION.SDK_INT >= 26
        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        : WindowManager.LayoutParams.TYPE_PHONE;
  }

  private Point screenSize() {
    Point p = new Point();
    try {
      wm.getDefaultDisplay().getRealSize(p);
    } catch (Throwable ignored) {
      p.set(1080, 2400);
    }
    return p;
  }

  private int dp(int v) {
    return Math.round(v * app.getResources().getDisplayMetrics().density);
  }
}
