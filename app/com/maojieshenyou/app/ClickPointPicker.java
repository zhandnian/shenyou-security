package com.maojieshenyou.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** 连点序列的点位选择器：拖动标靶，点“＋”按当前顺序添加。 */
public final class ClickPointPicker {
  public interface Callback {
    void onAdd(int x, int y);
    void onFinish();
  }

  private static final Handler H = new Handler(Looper.getMainLooper());
  private static ClickPointPicker current;

  private final Context app;
  private final WindowManager wm;
  private final Callback callback;
  private View target;
  private WindowManager.LayoutParams targetLp;
  private LinearLayout bar;
  private WindowManager.LayoutParams barLp;
  private TextView countText;
  private int count;

  private final View.OnTouchListener drag =
      new View.OnTouchListener() {
        float downX, downY;

        public boolean onTouch(View v, MotionEvent e) {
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
          }
          return false;
        }
      };

  private ClickPointPicker(Context c, Callback cb) {
    app = c.getApplicationContext();
    wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
    callback = cb;
  }

  public static void start(final Context c, final Callback cb) {
    if (c == null || cb == null) return;
    if (Looper.myLooper() != Looper.getMainLooper()) {
      H.post(new Runnable() { public void run() { start(c, cb); }});
      return;
    }
    if (!Settings.canDrawOverlays(c)) {
      Toast.makeText(c, "需要悬浮窗权限", Toast.LENGTH_SHORT).show();
      return;
    }
    if (current != null) current.shutdown();
    current = new ClickPointPicker(c, cb);
    current.show();
  }

  public static void stop() {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      H.post(new Runnable() { public void run() { stop(); }});
      return;
    }
    ClickPointPicker p = current;
    current = null;
    if (p != null) p.shutdown();
  }

  private void show() {
    if (wm == null) throw new IllegalStateException("无 WindowManager");
    target = new TextView(app);
    ((TextView) target).setText("＋");
    ((TextView) target).setTextSize(25);
    ((TextView) target).setTextColor(Color.WHITE);
    ((TextView) target).setGravity(Gravity.CENTER);
    GradientDrawable bg = new GradientDrawable();
    bg.setShape(GradientDrawable.OVAL);
    bg.setColor(0xCC0EA5E9);
    bg.setStroke(dp(2), 0xFFFFFFFF);
    target.setBackground(bg);
    target.setElevation(dp(8));
    targetLp = new WindowManager.LayoutParams(
        dp(62), dp(62), overlayType(),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        android.graphics.PixelFormat.TRANSLUCENT);
    targetLp.gravity = Gravity.TOP | Gravity.START;
    Point s = screenSize();
    targetLp.x = Math.max(0, s.x / 2 - dp(31));
    targetLp.y = Math.max(dp(180), s.y / 2 - dp(31));
    target.setOnTouchListener(drag);

    bar = new LinearLayout(app);
    bar.setOrientation(LinearLayout.HORIZONTAL);
    bar.setGravity(Gravity.CENTER_VERTICAL);
    bar.setPadding(dp(10), dp(6), dp(8), dp(6));
    GradientDrawable bbg = new GradientDrawable();
    bbg.setColor(0xF20F172A);
    bbg.setCornerRadius(dp(22));
    bbg.setStroke(dp(1), 0x330EA5E9);
    bar.setBackground(bbg);
    bar.setElevation(dp(8));

    TextView title = new TextView(app);
    title.setText("🎯 添加点位");
    title.setTextColor(Color.WHITE);
    title.setTextSize(12);
    title.setPadding(0, 0, dp(8), 0);
    bar.addView(title);

    countText = new TextView(app);
    countText.setTextColor(0xFF7DD3FC);
    countText.setTextSize(11);
    countText.setPadding(0, 0, dp(8), 0);
    countText.setText("已添加 0");
    bar.addView(countText);

    TextView add = new TextView(app);
    add.setText("＋");
    add.setTextColor(Color.WHITE);
    add.setTextSize(20);
    add.setGravity(Gravity.CENTER);
    add.setPadding(dp(9), 0, dp(9), 0);
    add.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        int[] loc = new int[2];
        target.getLocationOnScreen(loc);
        int x = loc[0] + target.getWidth() / 2;
        int y = loc[1] + target.getHeight() / 2;
        count++;
        countText.setText("已添加 " + count);
        if (callback != null) callback.onAdd(x, y);
      }
    });
    bar.addView(add);

    TextView done = new TextView(app);
    done.setText("完成");
    done.setTextColor(0xFF86EFAC);
    done.setTextSize(12);
    done.setPadding(dp(7), 0, dp(6), 0);
    done.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v) {
        try {
          if (callback != null) callback.onFinish();
        } catch (Throwable ignored) {
        }
        stop();
      }
    });
    bar.addView(done);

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

    wm.addView(target, targetLp);
    wm.addView(bar, barLp);
  }

  private void shutdown() {
    try {
      if (target != null && wm != null) wm.removeViewImmediate(target);
    } catch (Throwable ignored) {
    }
    try {
      if (bar != null && wm != null) wm.removeViewImmediate(bar);
    } catch (Throwable ignored) {
    }
    target = null;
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
