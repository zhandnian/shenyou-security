package com.maojieshenyou.app;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.os.Build;

/** v11.3：Android 版本适配（PendingIntent 可变性 / 动态广播导出标记）。 */
public final class Compat {
  private Compat() {}

  public static int piFlags(int base) {
    if (Build.VERSION.SDK_INT >= 23) base |= PendingIntent.FLAG_IMMUTABLE;
    return base;
  }

  public static void registerInternal(Context c, BroadcastReceiver r, IntentFilter f) {
    if (c == null || r == null || f == null) return;
    try {
      if (Build.VERSION.SDK_INT >= 33) {
        c.registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED);
      } else {
        c.registerReceiver(r, f);
      }
    } catch (Throwable ignored) {
    }
  }

  public static void registerSystem(Context c, BroadcastReceiver r, IntentFilter f) {
    if (c == null || r == null || f == null) return;
    try {
      if (Build.VERSION.SDK_INT >= 33) {
        c.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
      } else {
        c.registerReceiver(r, f);
      }
    } catch (Throwable ignored) {
    }
  }
}
