package com.maojieshenyou.app;

import android.content.Context;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** v4.27：对手 root 监测（KernelSU/APatch 白名单 + CommandInterceptor 日志）。 */
public final class RootWatch {
  private RootWatch() {}

  /** v4.73：只读 allowlist 包名（不跑 logcat，供权限门控高频调用） */
  public static java.util.Set<String> grantedPackages(Context c) {
    java.util.Set<String> set = new LinkedHashSet<>();
    try {
      if (Shell.available()) {
        String s =
            Shell.runCached(
                "root_allowlist",
                30000L,
                "grep -aoE '[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+' "
                    + RootEnv.allowlistGlobs()
                    + " 2>/dev/null");
        if (s != null) {
          for (String line : s.split("\n")) {
            String t = line.trim();
            if (t.length() > 0
                && t.indexOf('.') > 0
                && !t.contains("android.permission")
                && !t.contains("u:r:")
                && !t.contains("/")) {
              set.add(t);
            }
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return set;
  }

  public static List<String> granted(Context c) {
    Set<String> set = new LinkedHashSet<>();
    try {
      if (Shell.available()) {
        String s =
            Shell.run(
                "grep -aoE '[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+' "
                    + RootEnv.allowlistGlobs()
                    + " 2>/dev/null; ls -d "
                    + android.text.TextUtils.join(" ", RootEnv.frameworkDirs())
                    + " 2>/dev/null");
        if (s != null) {
          for (String line : s.split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) {
              continue;
            }
            if (t.startsWith("/data/adb/")) {
              set.add("root框架: " + t);
              continue;
            }
            if (t.contains("android.permission") || t.contains("u:r:") || t.contains("/")) {
              continue;
            }
            if (t.indexOf('.') > 0 && t.indexOf('.') < t.length() - 1) {
              set.add(t);
            }
          }
        }
        String ci =
            Shell.run(
                "logcat -d -t 300 -s CommandInterceptor 2>/dev/null | grep -o"
                    + " 'caller=[A-Za-z0-9_.]*' | sort -u");
        if (ci != null) {
          for (String line : ci.split("\n")) {
            String t = line.trim();
            if (t.startsWith("caller=") && t.length() > 8) {
              set.add(t.substring(7) + "（近期调用过 root shell）");
            }
          }
        }
      }
    } catch (Throwable ignored) {
    }
    List<String> out = new ArrayList<>(set);
    java.util.Collections.sort(out);
    return out;
  }

  public static boolean openManager(Context c) {
    if (c == null) return false;
    try {
      java.util.ArrayList<String> pkgs = new java.util.ArrayList<>();
      String first = RootEnv.managerPackage();
      if (first != null && first.length() > 0) pkgs.add(first);
      for (String mp : RootEnv.managerPackages()) if (!pkgs.contains(mp)) pkgs.add(mp);
      for (String p : pkgs) {
        try {
          android.content.Intent i = c.getPackageManager().getLaunchIntentForPackage(p);
          if (i != null) {
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
          }
        } catch (Throwable ignored) {
        }
      }
      if (Shell.available()) {
        StringBuilder names = new StringBuilder();
        for (String p : pkgs) names.append(p).append(' ');
        Shell.run(
            "for p in " + names + "; do monkey -p $p -c android.intent.category.LAUNCHER 1"
                + " >/dev/null 2>&1 && break; done");
        return true;
      }
    } catch (Throwable ignored) {
    }
    return false;
  }
}
