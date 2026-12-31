package com.maojieshenyou.app;

import android.content.Context;
import android.graphics.Point;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.Toast;

/** v5.28：不依赖无障碍的悬浮球；点击直接打开新处置面板 */
public final class BallOverlay {
  private static View ball;
  private static WindowManager wm;
  private static final java.util.ArrayList<View> ALL = new java.util.ArrayList<>();
  private static boolean enabled = true;
  private static final Handler H = new Handler(Looper.getMainLooper());
  private static long lastLayoutAt = 0L;

  private BallOverlay() {}

  public static boolean isShown() {
    try {
      java.io.File f = new java.io.File(Shell.appCtx().getFilesDir(), "ball_on");
      if (!f.exists()) return false;
      return ball != null;
    } catch (Throwable ignored) {
      return ball != null;
    }
  }

  private static void markShown(boolean on) {
    try {
      java.io.File f = new java.io.File(Shell.appCtx().getFilesDir(), "ball_on");
      if (on) {
        if (!f.exists()) f.createNewFile();
      } else {
        f.delete();
      }
    } catch (Throwable ignored) {}
  }

  public static boolean isEnabled() {
    return enabled;
  }

  /** v11.2：确保球真的在窗口上；窗口还在但没 attach（被系统收回 surface）就重建。 */
  public static synchronized void ensure(final Context c) {
    try {
      if (!enabled) return;
      if (ball != null && ball.isAttachedToWindow() && ball.getWindowToken() != null) return;
      hide();
      show(c);
    } catch (Throwable ignored) {
    }
  }

  public static synchronized void show(final Context c) {
    if (!enabled) return;
    if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
      H.post(new Runnable() { public void run() { show(c); }});
      return;
    }
    try {
      if (!c.getSharedPreferences("lk_prefs", 0).getBoolean("ball", true)) return;
    } catch (Throwable ignored) {
    }
    if (!Settings.canDrawOverlays(c)) return;
    if (ball != null || !ALL.isEmpty()) return;
    markShown(true);
    try {
      wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
      if (wm == null) return;
      final ImageView v = new ImageView(c);
      // v5.30：恢复旧版蓝色闪电悬浮球图标
      v.setImageResource(R.drawable.ic_ball);
      v.setScaleType(ImageView.ScaleType.FIT_CENTER);
      final WindowManager.LayoutParams lp =
          new WindowManager.LayoutParams(
              dp(c, 58),
              dp(c, 58),
              Build.VERSION.SDK_INT >= 26
                  ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                  : WindowManager.LayoutParams.TYPE_PHONE,
              WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                  | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                  | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                  | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                  | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
              -3);
      lp.gravity = Gravity.TOP | Gravity.START;
      lp.x = dp(c, 12);
      lp.y = dp(c, 300);
      Point screen = new Point();
      try {
        wm.getDefaultDisplay().getRealSize(screen);
      } catch (Throwable ignored) {
        screen.set(1080, 2400);
      }
      final int maxX = Math.max(0, screen.x - dp(c, 58));
      final int maxY = Math.max(0, screen.y - dp(c, 58) - dp(c, 36));
      final float[] down = new float[2];
      final int[] start = new int[2];
      final boolean[] moved = {false};
      v.setOnTouchListener(
          new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent e) {
              switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                  down[0] = e.getRawX();
                  down[1] = e.getRawY();
                  start[0] = lp.x;
                  start[1] = lp.y;
                  moved[0] = false;
                  v.setTranslationX(0);
                  v.setTranslationY(0);
                  H.postDelayed(
                      new Runnable() {
                        public void run() {
                          moved[0] = true;
                        }
                      },
                      700L);
                  return true;
                case MotionEvent.ACTION_MOVE:
                  int dx = (int) (e.getRawX() - down[0]);
                  int dy = (int) (e.getRawY() - down[1]);
                  if (Math.abs(dx) > 8 || Math.abs(dy) > 8) moved[0] = true;
                  final int nx = Math.max(0, Math.min(maxX, start[0] + dx));
                  final int ny = Math.max(0, Math.min(maxY, start[1] + dy));
                  long now = System.currentTimeMillis();
                  if (now - lastLayoutAt >= 16L && (nx != lp.x || ny != lp.y)) {
                    lastLayoutAt = now;
                    lp.x = nx;
                    lp.y = ny;
                    try {
                      wm.updateViewLayout(v, lp);
                    } catch (Throwable ignored) {
                    }
                  }
                  return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                  int fdx = (int) (e.getRawX() - down[0]);
                  int fdy = (int) (e.getRawY() - down[1]);
                  final int fx = Math.max(0, Math.min(maxX, start[0] + fdx));
                  final int fy = Math.max(0, Math.min(maxY, start[1] + fdy));
                  if (!moved[0]) {
                    try {
                      PanelOverlay.openInApp(c);
                    } catch (Throwable t) {
                      Toast.makeText(c, "面板失败: " + t, Toast.LENGTH_SHORT).show();
                    }
                  } else {
                    lp.x = fx;
                    lp.y = fy;
                    try {
                      wm.updateViewLayout(v, lp);
                    } catch (Throwable ignored) {
                    }
                  }
                  return true;
              }
              return false;
            }
          });
      wm.addView(v, lp);
      ball = v;
      ALL.add(v);
      Log.i("LKKiller", "BallOverlay shown (no a11y)");
    } catch (Throwable t) {
      Log.w("LKKiller", "BallOverlay show failed: " + t);
    }
  }

  /** 只切显隐，不销毁窗口：避免反复 add/remove 产生孤儿球。 */
  public static synchronized void setVisible(final boolean on) {
    if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
      H.post(new Runnable() { public void run() { setVisible(on); }});
      return;
    }
    try {
      if (ball == null) {
        if (on) show(Shell.appCtx());
        return;
      }
      ball.setVisibility(on ? View.VISIBLE : View.GONE);
    } catch (Throwable ignored) {}
  }

  public static synchronized void hide() {
    if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
      H.post(new Runnable() { public void run() { hide(); }});
      return;
    }
    try {
      if (wm != null) {
        for (View v : new java.util.ArrayList<>(ALL)) {
          try { wm.removeViewImmediate(v); } catch (Throwable ignored) {}
        }
      }
      ALL.clear();
      ball = null;
    } catch (Throwable ignored) {
    }
    ball = null;
  }

  private static int dp(Context c, int v) {
    return (int) (v * c.getResources().getDisplayMetrics().density);
  }
}
