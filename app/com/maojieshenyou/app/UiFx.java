package com.maojieshenyou.app;

import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/** v11.3：点击反馈——按压缩放 + 轻微震动（可关）。 */
public final class UiFx {
  private UiFx() {}

  /** 点击反馈恒定开启（不提供开关） */
  public static boolean enabled(Context c) {
    return true;
  }

  /** 打了这个 tag 的控件及其子树不加反馈（日志区不需要） */
  public static final int NO_FEEDBACK_TAG = 0x7F0F0002;

  /** 递归给所有可点击控件加反馈（不吞点击事件） */
  public static void attachAll(View root) {
    if (root == null) return;
    try {
      if (root.getTag(NO_FEEDBACK_TAG) != null) return;
    } catch (Throwable ignored) {
    }
    try {
      if (root.isClickable() && root.getTag(0x7F0F0001) == null) {
        root.setTag(0x7F0F0001, Boolean.TRUE);
        root.setOnTouchListener(
            new View.OnTouchListener() {
              @Override
              public boolean onTouch(View v, MotionEvent e) {
                try {
                  switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                      v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(70).start();
                      haptic(v.getContext());
                      break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                      v.animate().scaleX(1f).scaleY(1f).setDuration(90).start();
                      break;
                  }
                } catch (Throwable ignored) {
                }
                return false; // 不拦截，原点击逻辑继续
              }
            });
      }
    } catch (Throwable ignored) {
    }
    if (root instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) root;
      for (int i = 0; i < g.getChildCount(); i++) attachAll(g.getChildAt(i));
    }
  }

  public static void haptic(Context c) {
    try {
      if (c == null || !enabled(c)) return;
      Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
      if (v == null || !v.hasVibrator()) return;
      // 默认幅度（-1/DEFAULT_AMPLITUDE）比 60/255 更容易感知；HyperOS 部分机型会静默忽略低幅度短震。
      if (Build.VERSION.SDK_INT >= 26) {
        v.vibrate(VibrationEffect.createOneShot(28L, VibrationEffect.DEFAULT_AMPLITUDE));
      } else {
        v.vibrate(28L);
      }
    } catch (Throwable ignored) {
    }
  }
}
