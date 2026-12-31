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
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** 轻量悬浮连点器：一个可拖动的标靶 + 一条开始/停止控制条。 */
public final class ClickerOverlay {
  private static final Handler H = new Handler(Looper.getMainLooper());
  private static ClickerOverlay current;

  private final Context app;
  private final WindowManager wm;
  private final PowerManager power;
  private final int intervalMs;
  private final int totalCount;

  private View target;
  private WindowManager.LayoutParams targetLp;
  private LinearLayout control;
  private WindowManager.LayoutParams controlLp;
  private TextView toggle;
  private TextView info;

  private int done;
  private boolean running;
  private boolean stopped;
  private float downX;
  private float downY;
  private float centerX;
  private float centerY;
  private long nextTickAt;
  private long lastInfoAt;

  private final Runnable tick =
      new Runnable() {
        @Override
        public void run() {
          if (!running || stopped) return;
          try {
            if (totalCount > 0 && done >= totalCount) {
              updateInfo();
              finish("连点完成 · " + done + " 次");
              return;
            }
            if (power != null && !power.isInteractive()) {
              finish("屏幕已关闭，连点已停止");
              return;
            }
            if (!LockKillerService.tapReady()) {
              finish("无障碍服务不可用，连点已停止");
              return;
            }
            if (target == null) {
              finish("标靶已关闭");
              return;
            }
            if (LockKillerService.tapAt(centerX, centerY)) {
              done++;
              if (totalCount > 0 && done >= totalCount) {
                updateInfo();
                finish("连点完成 · " + done + " 次");
                return;
              }
              long now = SystemClock.uptimeMillis();
              if (now - lastInfoAt >= 120L) {
                lastInfoAt = now;
                updateInfo();
              }
            }
            scheduleNext();
          } catch (Throwable t) {
            finish("连点异常，已停止");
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

  private ClickerOverlay(Context c, int interval, int count) {
    app = c.getApplicationContext();
    wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
    power = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
    intervalMs = Math.max(1, Math.min(interval, 2000));
    totalCount = Math.max(0, count);
  }

  public static void start(final Context c, final int interval, final int count) {
    if (c == null) return;
    if (Looper.myLooper() != Looper.getMainLooper()) {
      H.post(new Runnable() {
        public void run() {
          start(c, interval, count);
        }
      });
      return;
    }
    if (!Settings.canDrawOverlays(c)) {
      Toast.makeText(c, "需要悬浮窗权限", Toast.LENGTH_SHORT).show();
      return;
    }
    ClickSequenceOverlay.stop();
    try {
      if (current != null) current.shutdown();
    } catch (Throwable ignored) {
    }
    try {
      current = new ClickerOverlay(c, interval, count);
      current.show();
    } catch (Throwable t) {
      Toast.makeText(c, "连点器启动失败: " + t, Toast.LENGTH_SHORT).show();
      try {
        if (current != null) current.shutdown();
      } catch (Throwable ignored) {
      }
    }
  }

  public static void stop() {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      H.post(new Runnable() {
        public void run() {
          stop();
        }
      });
      return;
    }
    ClickerOverlay c = current;
    current = null;
    if (c != null) c.shutdown();
  }

  public static boolean isRunning() {
    return current != null && current.running;
  }

  private void show() {
    if (wm == null) throw new IllegalStateException("无 WindowManager");
    H.removeCallbacks(tick);
    stopped = false;

    target = new TextView(app);
    ((TextView) target).setText("◎");
    ((TextView) target).setTextSize(26);
    ((TextView) target).setTextColor(Color.WHITE);
    ((TextView) target).setGravity(Gravity.CENTER);
    GradientDrawable tb = new GradientDrawable();
    tb.setShape(GradientDrawable.OVAL);
    tb.setColor(0xCC2563EB);
    tb.setStroke(dp(2), 0xFFFFFFFF);
    target.setBackground(tb);
    target.setElevation(dp(8));
    targetLp = new WindowManager.LayoutParams(
        dp(62),
        dp(62),
        overlayType(),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        android.graphics.PixelFormat.TRANSLUCENT);
    targetLp.gravity = Gravity.TOP | Gravity.START;
    Point screen = screenSize();
    targetLp.x = Math.max(0, screen.x / 2 - dp(31));
    targetLp.y = Math.max(dp(100), screen.y / 2 - dp(31));
    target.setOnTouchListener(
        new View.OnTouchListener() {
          public boolean onTouch(View v, MotionEvent e) {
            if (running) return false;
            switch (e.getActionMasked()) {
              case MotionEvent.ACTION_DOWN:
                downX = e.getRawX() - targetLp.x;
                downY = e.getRawY() - targetLp.y;
                return true;
              case MotionEvent.ACTION_MOVE:
                Point s = screenSize();
                targetLp.x = Math.max(0, Math.min(s.x - dp(62), (int) (e.getRawX() - downX)));
                targetLp.y = Math.max(0, Math.min(s.y - dp(62), (int) (e.getRawY() - downY)));
                try {
                  wm.updateViewLayout(target, targetLp);
                } catch (Throwable ignored) {
                }
                return true;
              case MotionEvent.ACTION_UP:
              case MotionEvent.ACTION_CANCEL:
                return true;
              default:
                return false;
            }
          }
        });

    control = new LinearLayout(app);
    control.setOrientation(LinearLayout.HORIZONTAL);
    control.setGravity(Gravity.CENTER_VERTICAL);
    control.setPadding(dp(10), dp(6), dp(8), dp(6));
    GradientDrawable cb = new GradientDrawable();
    cb.setColor(0xF20F172A);
    cb.setCornerRadius(dp(22));
    cb.setStroke(dp(1), 0x335B9BFF);
    control.setBackground(cb);
    control.setElevation(dp(8));

    TextView title = new TextView(app);
    title.setText("👆 连点器");
    title.setTextColor(0xFFFFFFFF);
    title.setTextSize(12);
    title.setPadding(0, 0, dp(8), 0);
    control.addView(title);

    info = new TextView(app);
    info.setTextColor(0xFF93C5FD);
    info.setTextSize(11);
    info.setPadding(0, 0, dp(8), 0);
    control.addView(info);

    toggle = new TextView(app);
    toggle.setText("▶");
    toggle.setTextColor(0xFFFFFFFF);
    toggle.setTextSize(18);
    toggle.setGravity(Gravity.CENTER);
    toggle.setPadding(dp(8), 0, dp(8), 0);
    toggle.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            if (running) {
              stopLoop();
            } else {
              startLoop();
            }
          }
        });
    control.addView(toggle);

    TextView close = new TextView(app);
    close.setText("✕");
    close.setTextColor(0xFFFFB4AB);
    close.setTextSize(15);
    close.setGravity(Gravity.CENTER);
    close.setPadding(dp(8), 0, dp(4), 0);
    close.setOnClickListener(
        new View.OnClickListener() {
          public void onClick(View v) {
            ClickerOverlay.stop();
          }
        });
    control.addView(close);

    controlLp = new WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        overlayType(),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        android.graphics.PixelFormat.TRANSLUCENT);
    controlLp.gravity = Gravity.TOP | Gravity.START;
    controlLp.x = dp(12);
    controlLp.y = dp(74);

    wm.addView(target, targetLp);
    wm.addView(control, controlLp);
    updateInfo();
  }

  private void startLoop() {
    if (stopped) return;
    if (!LockKillerService.tapReady()) {
      Toast.makeText(app, "请先开启无障碍服务", Toast.LENGTH_SHORT).show();
      return;
    }
    if (totalCount > 0 && done >= totalCount) done = 0;
    running = true;
    try {
      targetLp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
      wm.updateViewLayout(target, targetLp);
      int[] loc = new int[2];
      target.getLocationOnScreen(loc);
      centerX = loc[0] + target.getWidth() / 2.0f;
      centerY = loc[1] + target.getHeight() / 2.0f;
    } catch (Throwable ignored) {
      centerX = targetLp.x + dp(31);
      centerY = targetLp.y + dp(31);
    }
    toggle.setText("■");
    updateInfo();
    H.removeCallbacks(tick);
    nextTickAt = SystemClock.uptimeMillis() + 50L;
    H.postDelayed(tick, 50L);
  }

  private void stopLoop() {
    running = false;
    H.removeCallbacks(tick);
    try {
      targetLp.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
      if (target != null) wm.updateViewLayout(target, targetLp);
    } catch (Throwable ignored) {
    }
    if (toggle != null) toggle.setText("▶");
    updateInfo();
  }

  private void finish(String message) {
    stopLoop();
    if (!TextUtils.isEmpty(message)) Toast.makeText(app, message, Toast.LENGTH_SHORT).show();
  }

  private void updateInfo() {
    if (info == null) return;
    String count = totalCount > 0 ? (done + "/" + totalCount) : "∞";
    info.setText(intervalMs + "ms · " + count);
  }

  private void shutdown() {
    stopped = true;
    running = false;
    H.removeCallbacks(tick);
    try {
      if (target != null && wm != null) wm.removeViewImmediate(target);
    } catch (Throwable ignored) {
    }
    try {
      if (control != null && wm != null) wm.removeViewImmediate(control);
    } catch (Throwable ignored) {
    }
    target = null;
    control = null;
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
