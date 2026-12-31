package com.maojieshenyou.app;

import android.content.Context;
import java.io.FileInputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 根据电池温度、gfxinfo Jank 和 p95 做保守的单步降档/回升。 */
public final class GameAdaptive {
  private static String pkg = "";
  private static int target = 2;
  private static int current = 2;
  private static int highStreak = 0;
  private static int lowStreak = 0;
  private static long nextChangeAt = 0L;
  private static String text = "";
  private static final Pattern JANK = Pattern.compile("Jank\\s+([0-9.]+)%");
  private static final Pattern P95 = Pattern.compile("p95\\s+([0-9.]+)ms");

  private GameAdaptive() {}

  public static synchronized void begin(Context c, String p, int prof) {
    pkg = p == null ? "" : p;
    target = prof;
    current = prof;
    highStreak = 0;
    lowStreak = 0;
    nextChangeAt = 0L;
    text = "";
    save(c);
  }

  public static synchronized void stop() {
    pkg = "";
    text = "";
    highStreak = 0;
    lowStreak = 0;
  }

  private static double parse(String sample, Pattern pattern) {
    try {
      Matcher m = pattern.matcher(sample == null ? "" : sample);
      if (m.find()) return Double.parseDouble(m.group(1));
    } catch (Throwable ignored) {
    }
    return -1.0;
  }

  private static double temperature() {
    try {
      FileInputStream in = new FileInputStream("/sys/class/power_supply/battery/temp");
      byte[] b = new byte[32];
      int n = in.read(b);
      in.close();
      if (n > 0) {
        double t = Double.parseDouble(new String(b, 0, n).trim());
        if (t > 200) t = t / 10.0;
        return t;
      }
    } catch (Throwable ignored) {
    }
    return -1.0;
  }

  private static void save(Context c) {
    if (c == null) return;
    try {
      c.getSharedPreferences("lk_prefs", 0)
          .edit()
          .putString("game_adaptive_text", text == null ? "" : text)
          .apply();
    } catch (Throwable ignored) {
    }
  }

  private static int down(int p) {
    if (p == 3) return 4;
    if (p == 4) return 2;
    if (p == 2) return 1;
    return p;
  }

  private static int up(int p, int t) {
    if (t == 3) {
      if (p == 1) return 2;
      if (p == 2) return 4;
      if (p == 4) return 3;
    } else if (t == 4) {
      if (p == 1) return 2;
      if (p == 2) return 4;
    } else if (t == 2) {
      if (p == 1) return 2;
    }
    return p;
  }

  public static synchronized void onSample(Context c, String p, String sample) {
    if (!pkg.equals(p == null ? "" : p)) return;
    double temp = temperature();
    double jank = parse(sample, JANK);
    double p95 = parse(sample, P95);
    long now = System.currentTimeMillis();
    boolean hasFrame = jank >= 0.0 || p95 >= 0.0;
    boolean high = (temp > 0.0 && temp >= 42.0)
        || (jank >= 0.0 && jank >= 15.0)
        || (p95 >= 0.0 && p95 >= 33.0);
    boolean low = (temp <= 0.0 || temp <= 37.0)
        && (!hasFrame || ((jank < 0.0 || jank <= 5.0) && (p95 < 0.0 || p95 <= 20.0)));
    if (high) {
      highStreak++;
      lowStreak = 0;
    } else if (low) {
      lowStreak++;
      highStreak = 0;
    } else {
      highStreak = 0;
      lowStreak = 0;
    }

    if (now >= nextChangeAt) {
      if (high && (temp >= 42.0 || highStreak >= 2)) {
        int next = down(current);
        if (next != current) {
          current = next;
          nextChangeAt = now + 20000L;
          highStreak = 0;
          text = "目标" + target + "→当前" + current + (temp > 0 ? " · " + temp + "℃" : "")
              + (hasFrame ? " · Jank " + jank + "% · p95 " + p95 + "ms" : "")
              + " · 降档";
          try { GameAuto.apply(c, current); } catch (Throwable ignored) {}
          LockKillerService.addLog("游戏自适应：降档到 " + current + "（" + text + "）");
          save(c);
          return;
        }
      } else if (low && hasFrame && lowStreak >= 3 && current != target) {
        int next = up(current, target);
        if (next != current) {
          current = next;
          nextChangeAt = now + 60000L;
          lowStreak = 0;
          text = "目标" + target + "→当前" + current + (temp > 0 ? " · " + temp + "℃" : "")
              + (hasFrame ? " · Jank " + jank + "% · p95 " + p95 + "ms" : "")
              + " · 回升";
          try { GameAuto.apply(c, current); } catch (Throwable ignored) {}
          LockKillerService.addLog("游戏自适应：回升到 " + current + "（" + text + "）");
          save(c);
          return;
        }
      }
    }
    text = "目标" + target + "/当前" + current + (temp > 0 ? " · " + temp + "℃" : "")
        + (hasFrame ? " · Jank " + jank + "% · p95 " + p95 + "ms" : " · 无帧统计");
    save(c);
  }
}
