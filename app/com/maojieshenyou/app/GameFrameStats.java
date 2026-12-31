package com.maojieshenyou.app;

import android.content.Context;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 游戏模式实测：通过 root/Shizuku 读取 gfxinfo 的帧统计，用于 UI 显示。 */
public final class GameFrameStats {
  private static volatile String activePkg = "";
  private static volatile int lastTotal = -1;
  private static volatile long lastAt = 0L;

  private GameFrameStats() {}

  private static String capture(String out, String regex) {
    try {
      Matcher m = Pattern.compile(regex).matcher(out);
      if (m.find()) return m.group(1);
    } catch (Throwable ignored) {
    }
    return "";
  }

  public static String sample(Context c, String pkg) {
    if (c == null || pkg == null || pkg.isEmpty()) return "";
    try {
      if (!Shell.available()) return "";
      String out = Shell.run("dumpsys gfxinfo " + pkg + " 2>/dev/null");
      if (out == null || out.isEmpty()) return "无帧数据";
      String total = capture(out, "Total frames rendered:\\s*(\\d+)");
      String jank = capture(out, "Janky frames:\\s*\\d+\\s*\\(([0-9.]+)%\\)");
      try {
        if (!total.isEmpty()) {
          int t = Integer.parseInt(total);
          long now = System.currentTimeMillis();
          if (lastTotal >= 0 && now > lastAt) {
            double fps = (t - lastTotal) * 1000.0 / (now - lastAt);
            if (fps >= 0.0 && fps < 1000.0) {
              c.getSharedPreferences("lk_prefs", 0)
                  .edit()
                  .putString("game_frame_fps", String.format(java.util.Locale.US, "%.1f", fps))
                  .apply();
            }
          }
          lastTotal = t;
          lastAt = now;
        }
      } catch (Throwable ignored) {
      }
      String p50 = capture(out, "50th percentile:\\s*([0-9.]+)ms");
      String p90 = capture(out, "90th percentile:\\s*([0-9.]+)ms");
      String p95 = capture(out, "95th percentile:\\s*([0-9.]+)ms");
      String p99 = capture(out, "99th percentile:\\s*([0-9.]+)ms");
      if (total.isEmpty() && p95.isEmpty()) return "无帧数据";
      StringBuilder sb = new StringBuilder();
      if (!total.isEmpty()) sb.append("总帧 ").append(total);
      if (!jank.isEmpty()) sb.append(" · Jank ").append(jank).append("%");
      if (!p95.isEmpty()) sb.append(" · p95 ").append(p95).append("ms");
      if (!p50.isEmpty()) sb.append(" · p50 ").append(p50).append("ms");
      if (!p90.isEmpty()) sb.append(" · p90 ").append(p90).append("ms");
      if (!p99.isEmpty()) sb.append(" · p99 ").append(p99).append("ms");
      return sb.toString();
    } catch (Throwable t) {
      return "";
    }
  }

  public static String last(Context c) {
    try {
      return c.getSharedPreferences("lk_prefs", 0).getString("game_frame_text", "");
    } catch (Throwable t) {
      return "";
    }
  }

  public static void start(final Context c, final String pkg) {
    if (c == null || pkg == null || pkg.isEmpty()) return;
    if (!pkg.equals(activePkg)) {
      activePkg = pkg;
      lastTotal = -1;
      lastAt = 0L;
    }
    final String wanted = pkg;
    Thread t =
        new Thread(
            new Runnable() {
              public void run() {
                while (wanted.equals(activePkg)) {
                  String s = sample(c, wanted);
                  if (s != null && !s.isEmpty()) {
                    try { GameAdaptive.onSample(c, wanted, s); } catch (Throwable ignored) {}
                    try {
                      c.getSharedPreferences("lk_prefs", 0)
                          .edit()
                          .putString("game_frame_pkg", wanted)
                          .putString("game_frame_text", s)
                          .putLong("game_frame_at", System.currentTimeMillis())
                          .apply();
                    } catch (Throwable ignored) {
                    }
                  }
                  try {
                    Thread.sleep(5000L);
                  } catch (InterruptedException e) {
                    return;
                  }
                }
              }
            },
            "game-frame-stats");
    t.setDaemon(true);
    t.start();
  }

  public static void stop() {
    activePkg = "";
  }
}
