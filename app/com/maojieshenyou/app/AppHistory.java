package com.maojieshenyou.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 处置历史：卸载/冻结/降级记录，供“已处置”页展示。 */
public final class AppHistory {
  private static final String P = "lk_history";
  private static final String K = "items";
  private static final String S = "suppressed";

  public static class Item {
    public long time;
    public String action;
    public String pkg;
    public String label;
  }

  private AppHistory() {}

  public static synchronized void record(Context c, String pkg, String label, String action) {
    if (c == null || pkg == null) return;
    try {
      SharedPreferences sp = c.getSharedPreferences(P, 0);
      Set<String> old = new HashSet<>(sp.getStringSet(K, new HashSet<String>()));
      Set<String> out = new HashSet<>();
      for (String s : old) {
        if (s == null) continue;
        String[] a = s.split("\\|", 4);
        if (a.length >= 3 && pkg.equals(a[2])) continue;
        out.add(s);
      }
      out.add(
          System.currentTimeMillis()
              + "|"
              + action
              + "|"
              + pkg
              + "|"
              + (label == null ? pkg : label.replace("|", " ")));
      Set<String> sup = new HashSet<>(sp.getStringSet(S, new HashSet<String>()));
      sup.remove(pkg);
      sp.edit().putStringSet(K, out).putStringSet(S, sup).apply();
    } catch (Throwable ignored) {
    }
  }

  /** 一个应用只记一次：已存在同包名记录就不刷新时间/条目 */
  public static synchronized void recordOnce(Context c, String pkg, String label, String action) {
    if (c == null || pkg == null) return;
    try {
      for (Item it : list(c)) {
        if (pkg.equals(it.pkg)) return;
      }
    } catch (Throwable ignored) {
    }
    record(c, pkg, label, action);
  }

  public static synchronized List<Item> list(Context c) {
    List<Item> out = new ArrayList<>();
    try {
      Set<String> suppressed = c.getSharedPreferences(P, 0).getStringSet(S, new HashSet<String>());
      Set<String> old = c.getSharedPreferences(P, 0).getStringSet(K, new HashSet<String>());
      for (String s : old) {
        if (s == null) continue;
        String[] a = s.split("\\|", 4);
        if (a.length < 3 || suppressed.contains(a[2])) continue;
        Item it = new Item();
        try {
          it.time = Long.parseLong(a[0]);
        } catch (Throwable t) {
          it.time = 0;
        }
        it.action = a[1];
        it.pkg = a[2];
        it.label = a.length > 3 ? a[3] : a[2];
        out.add(it);
      }
    } catch (Throwable ignored) {
    }
    Collections.sort(
        out,
        new Comparator<Item>() {
          public int compare(Item a, Item b) {
            return Long.compare(b.time, a.time);
          }
        });
    return out;
  }

  /** 同步系统层的卸载/冻结状态（不只记录神游自己的动作）。 */
  public static synchronized void syncFromSystem(Context c) {
    if (c == null || !Shell.available()) return;
    try {
      java.util.HashSet<String> installed = pkgs(Shell.run("pm list packages -3 2>/dev/null"));
      java.util.HashSet<String> all = pkgs(Shell.run("pm list packages -u -3 2>/dev/null"));
      java.util.HashSet<String> disabled = pkgs(Shell.run("pm list packages -3 -d 2>/dev/null"));
      Set<String> suppressed = c.getSharedPreferences(P, 0).getStringSet(S, new HashSet<String>());
      for (String p : disabled) {
        if (suppressed.contains(p)) continue;
        if (!p.equals(c.getPackageName())) recordOnce(c, p, label(c, p), "已冻结（系统/其他）");
      }
      all.removeAll(installed);
      for (String p : all) {
        if (suppressed.contains(p)) continue;
        if (!p.equals(c.getPackageName())) recordOnce(c, p, label(c, p), "已卸载（系统/其他）");
      }
    } catch (Throwable ignored) {
    }
  }

  private static java.util.HashSet<String> pkgs(String s) {
    java.util.HashSet<String> out = new java.util.HashSet<>();
    if (s == null) return out;
    for (String line : s.split("\n")) {
      line = line.trim();
      if (line.startsWith("package:")) out.add(line.substring(8).trim());
    }
    return out;
  }

  private static final String L = "labels";

  /** 应用名缓存：卸载后就查不到 label 了，先把见过的名字存下来 */
  public static synchronized void cacheLabel(Context c, String pkg, String label) {
    if (c == null || pkg == null || label == null || label.equals(pkg)) return;
    try {
      SharedPreferences sp = c.getSharedPreferences(P, 0);
      Set<String> old = new HashSet<>(sp.getStringSet(L, new HashSet<String>()));
      Set<String> out = new HashSet<>();
      for (String s : old) {
        if (s == null) continue;
        if (s.startsWith(pkg + "|")) continue;
        out.add(s);
      }
      out.add(pkg + "|" + label.replace("|", " "));
      sp.edit().putStringSet(L, out).apply();
    } catch (Throwable ignored) {
    }
  }

  public static synchronized String cachedLabel(Context c, String pkg) {
    try {
      for (String s : c.getSharedPreferences(P, 0).getStringSet(L, new HashSet<String>())) {
        if (s != null && s.startsWith(pkg + "|")) return s.substring(pkg.length() + 1);
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  private static String label(Context c, String pkg) {
    try {
      String l =
          c.getPackageManager()
              .getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0))
              .toString();
      cacheLabel(c, pkg, l);
      return l;
    } catch (Throwable t) {
      String cached = cachedLabel(c, pkg);
      return cached == null ? pkg : cached;
    }
  }

  public static synchronized void remove(Context c, String pkg) {
    if (c == null || pkg == null) return;
    try {
      SharedPreferences sp = c.getSharedPreferences(P, 0);
      Set<String> old = new HashSet<>(sp.getStringSet(K, new HashSet<String>()));
      Set<String> out = new HashSet<>();
      for (String s : old) {
        if (s == null) continue;
        String[] a = s.split("\\|", 4);
        if (a.length >= 3 && pkg.equals(a[2])) continue;
        out.add(s);
      }
      Set<String> sup = new HashSet<>(sp.getStringSet(S, new HashSet<String>()));
      sup.add(pkg);
      sp.edit().putStringSet(K, out).putStringSet(S, sup).apply();
    } catch (Throwable ignored) {
    }
  }

  public static synchronized void clear(Context c) {
    try {
      c.getSharedPreferences(P, 0).edit().remove(K).apply();
    } catch (Throwable ignored) {
    }
  }
}
