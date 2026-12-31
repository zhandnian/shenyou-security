package com.maojieshenyou.app;

import android.content.Context;
import android.util.Log;
import java.io.PrintWriter;
import java.io.StringWriter;

/** v11.3：崩溃上报——未捕获异常写进操作日志，便于定位。 */
public final class CrashHandler {
  private static volatile boolean installed = false;

  private CrashHandler() {}

  public static void install(final Context c) {
    if (installed) return;
    installed = true;
    final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler(
        new Thread.UncaughtExceptionHandler() {
          @Override
          public void uncaughtException(Thread t, Throwable e) {
            try {
              StringWriter sw = new StringWriter();
              e.printStackTrace(new PrintWriter(sw));
              String stack = sw.toString();
              if (stack.length() > 3000) stack = stack.substring(0, 3000);
              LockKillerService.addLog("崩溃[" + t.getName() + "]: " + e + "\n" + stack);
              Log.e("LKKiller", "崩溃", e);
            } catch (Throwable ignored) {
            }
            if (prev != null) prev.uncaughtException(t, e);
          }
        });
  }
}
