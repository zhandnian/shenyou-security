package com.maojieshenyou.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/** v11.3：主线程看门狗——卡住超过 1.2s 就把堆栈写进日志，便于定位"无响应"。 */
public final class UiWatchdog {
  private static volatile long lastPing = System.currentTimeMillis();
  private static volatile String lastMark = "";

  /** 主线程关键路径打点：卡住时直接报"最后在做什么"，不再抓堆栈 */
  public static void mark(String what) {
    lastMark = what == null ? "" : what;
  }

  private static volatile long lastReport = 0L;
  private static volatile long lastKill = 0L;
  private static volatile boolean started = false;
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static final Runnable PING =
      new Runnable() {
        @Override
        public void run() {
          lastPing = System.currentTimeMillis();
        }
      };

  private UiWatchdog() {}

  public static void start(final Context c) {
    if (started) return;
    started = true;
    Thread t =
        new Thread(
            new Runnable() {
              public void run() {
                while (true) {
                  try {
                    MAIN.post(PING);
                    Thread.sleep(400L);
                    long gap = System.currentTimeMillis() - lastPing;
                    if (gap > 2500L && System.currentTimeMillis() - lastReport > 60000L) {
                      lastReport = System.currentTimeMillis();
                      String top = "";
                      try {
                        for (java.util.Map.Entry<Thread, StackTraceElement[]> en :
                            Thread.getAllStackTraces().entrySet()) {
                          if (en.getKey() == Looper.getMainLooper().getThread()) {
                            StackTraceElement[] st = en.getValue();
                            StringBuilder sb = new StringBuilder();
                            for (int i = 0; i < st.length && i < 8; i++) {
                              sb.append(st[i].toString()).append(" <- ");
                            }
                            top = sb.toString();
                          }
                        }
                      } catch (Throwable ignored) {}
                      LockKillerService.addLog(
                          "卡顿自检：主线程阻塞约 "
                              + gap
                              + "ms，最后动作："
                              + lastMark
                              + " | 栈："
                              + top);
                      // 卡死超过 12 秒时自杀，让 MainKeep/Guard/Sentinel 重新拉起进程。
                      if (gap > 12000L
                          && System.currentTimeMillis() - lastKill > 60000L) {
                        lastKill = System.currentTimeMillis();
                        LockKillerService.addLog(
                            "看门狗：主线程卡死 " + gap + "ms，自杀重启进程");
                        android.os.Process.killProcess(android.os.Process.myPid());
                      }
                    }
                  } catch (Throwable ignored) {
                  }
                }
              }
            },
            "lk-ui-watchdog");
    t.setDaemon(true);
    t.start();
  }
}
