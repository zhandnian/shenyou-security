package com.maojieshenyou.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * v4.58：死亡守护（彻底守护/拒绝入侵）的特殊权限门控。 其他应用新获得 无障碍 / Root(Shizuku/KernelSU) 授权时先询问； 默认拒绝；内置、白名单、已授权 Root
 * 的软件除外。
 */
public final class PermissionGate {
  private static final String TAG = "LKKiller";
  private static final Handler H = new Handler(Looper.getMainLooper());
  private static volatile boolean running;
  private static volatile boolean ticking;
  private static LockKillerService svc;
  private static final long TICK_MS = 30000L;

  private PermissionGate() {}

  public static void start(LockKillerService s) {
    if (s == null) {
      return;
    }
    svc = s;
    running = true;
    initBaseline(s);
    H.removeCallbacks(TICK);
    H.postDelayed(TICK, 3000L);
  }

  public static void stop() {
    running = false;
    H.removeCallbacks(TICK);
    svc = null;
  }

  private static final Runnable TICK =
      new Runnable() {
        @Override
        public void run() {
          if (ticking) {
            if (running) {
              H.postDelayed(this, TICK_MS);
            }
            return;
          }
          ticking = true;
          // v5.51：tick() 里有 Root/Shizuku/dumpsys 查询，全部挪到后台线程。
          Bg.run("lk-permgate", 
                  new Runnable() {
                    @Override
                    public void run() {
                      try {
                        tick();
                      } catch (Throwable t) {
                        Log.w(TAG, "PermissionGate: " + t);
                      } finally {
                        ticking = false;
                        if (running) {
                          H.postDelayed(TICK, TICK_MS);
                        }
                      }
                    }
                  });
        }
      };

  private static void initBaseline(LockKillerService s) {
    try {
      android.content.SharedPreferences sp = s.getSharedPreferences("lk_prefs", 0);
      if (sp.getBoolean("pg_reinit", true)) {
        // v4.65：只放行内置与白名单；存量无障碍/存量 Root 都重新询问。
        sp.edit()
            .remove("pg_special_root")
            .remove("pg_baseline_a11y")
            .remove("pg_baseline_root")
            .remove("pg_handled")
            .putBoolean("pg_reinit", false)
            .apply();
      }
    } catch (Throwable ignored) {
    }
  }

  private static Set<String> rootPkgs(Context c) {
    Set<String> set = new LinkedHashSet<>();
    try {
      set.addAll(RootWatch.grantedPackages(c));
    } catch (Throwable ignored) {
    }
    return set;
  }

  /** v11.3：新装高危/病毒库命中 → 授权动作计数到阈值直接卸载 */
  private static boolean highRisk(LockKillerService s, String pkg) {
    try {
      if (VirusDb.isKnownVirus(pkg)) return true;
      if (s.isAutoProtectTarget(pkg)) return true;
    } catch (Throwable ignored) {
    }
    return false;
  }

  private static int bump(Context c, String key, String pkg) {
    try {
      String k = "pg_cnt_" + key + "_" + pkg;
      int v = c.getSharedPreferences("lk_prefs", 0).getInt(k, 0) + 1;
      c.getSharedPreferences("lk_prefs", 0).edit().putInt(k, v).apply();
      return v;
    } catch (Throwable ignored) {
      return 0;
    }
  }

  private static void escalate(final LockKillerService s, final String pkg, String why, int n) {
    int limit = 1;
    try {
      limit =
          s.getSharedPreferences("lk_prefs", 0)
              .getInt(
                  "deny".equals(why) ? "pg_deny_limit" : "pg_allow_limit",
                  "deny".equals(why) ? 1 : 3);
    } catch (Throwable ignored) {
    }
    s.addLog("权限门控计数[" + why + "] " + pkg + " = " + n + " / " + limit);
    if (n < limit || !highRisk(s, pkg)) return;
    s.addLog("权限门控：高危应用达到阈值，转统一卸载 " + pkg);
    UninstallFlow.run(s, pkg, pkg);
  }

  private static boolean isRootManagerPkg(String pkg) {
    for (String p : RootEnv.managerPackages()) if (p.equals(pkg)) return true;
    return false;
  }

  private static boolean trusted(Context c, String pkg, String allowKey) {
    try {
      if (pkg == null || pkg.length() == 0) {
        return true;
      }
      if (pkg.equals(c.getPackageName())
          || pkg.equals("com.dsharnessmobile.shell")
          || pkg.equals("com.local.deepseekshell.offline")
          || pkg.equals("com.ds.dspet")
          || pkg.equals("moe.shizuku.privileged.api")
          || isRootManagerPkg(pkg)) {
        return true;
      }
      Set<String> wl =
          c.getSharedPreferences("lk_prefs", 0).getStringSet("whitelist", new HashSet<String>());
      if (wl != null && wl.contains(pkg)) {
        return true;
      }
      if (allowKey != null) {
        Set<String> allow =
            c.getSharedPreferences("lk_prefs", 0)
                .getStringSet("special_allow_" + allowKey, new HashSet<String>());
        if (allow != null && allow.contains(pkg)) {
          return true;
        }
      }
      return false;
    } catch (Throwable t) {
      return true;
    }
  }

  /** 第三方悬浮窗授权（一次 appops 查询，返回包名） */
  private static Set<String> overlayPkgs(Context c) {
    Set<String> set = new LinkedHashSet<>();
    try {
      if (!Shell.available()) {
        return set;
      }
      String out =
          Shell.runCached(
              "pg_overlay", 30000L, "appops query-op SYSTEM_ALERT_WINDOW allow 2>/dev/null");
      if (out != null) {
        for (String line : out.split("\n")) {
          String t = line.trim();
          if (t.length() > 0 && t.indexOf('.') > 0 && !t.contains(":") && !t.contains(" ")) {
            set.add(t);
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return set;
  }

  /** 已激活的设备管理器：pkg -> Component 字符串 */
  private static java.util.Map<String, String> adminMap(Context c) {
    java.util.Map<String, String> map = new java.util.LinkedHashMap<>();
    try {
      if (!Shell.available()) {
        return map;
      }
      String out =
          Shell.runCached(
              "pg_admins",
              30000L,
              "dumpsys device_policy 2>/dev/null | sed -n '/Enabled Device Admins/,/^ *$/p'");
      if (out != null) {
        for (String line : out.split("\n")) {
          String t = line.trim();
          int slash = t.indexOf('/');
          if (slash <= 0 || !t.endsWith(":")) {
            continue;
          }
          String comp = t.substring(0, t.length() - 1).trim();
          String pkg = comp.substring(0, slash);
          if (pkg.indexOf('.') > 0) {
            map.put(pkg, comp);
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return map;
  }

  private static boolean isSystemPkg(Context c, String pkg) {
    try {
      return (c.getPackageManager().getApplicationInfo(pkg, 0).flags
              & android.content.pm.ApplicationInfo.FLAG_SYSTEM)
          != 0;
    } catch (Throwable t) {
      return true;
    }
  }

  /** Shizuku 授权列表：/data/user_de/0/com.android.shell/shizuku.json（root/Shizuku shell 可读） */
  private static Set<String> shizukuPkgs(Context c) {
    Set<String> set = new LinkedHashSet<>();
    try {
      if (!Shell.available()) {
        return set;
      }
      String out =
          Shell.runCached(
              "pg_shizuku",
              30000L,
              "cat /data/user_de/"
                  + Platform.userId()
                  + "/com.android.shell/shizuku.json /data/user_de/0/com.android.shell/shizuku.json 2>/dev/null");
      if (out == null || out.trim().length() == 0) {
        // 回退：从 dumpsys 枚举已授予 Shizuku API 权限的应用（存量授权也包含）
        String dump =
            Shell.runCached(
                "pg_shizuku_grants",
                30000L,
                "dumpsys package 2>/dev/null | awk '/Package \\[/{pkg=$2; gsub(/\\[|\\]/,\"\",pkg)}"
                    + " /moe\\.shizuku\\.manager\\.permission\\.API_V23: granted=true/{print pkg}'"
                    + " | sort -u");
        if (dump != null) {
          for (String line : dump.split("\n")) {
            String t = line.trim();
            if (t.indexOf('.') > 0) {
              set.add(t);
            }
          }
        }
        return set;
      }
      org.json.JSONObject root = new org.json.JSONObject(out);
      org.json.JSONArray arr = root.optJSONArray("packages");
      if (arr != null) {
        for (int i = 0; i < arr.length(); i++) {
          org.json.JSONObject item = arr.optJSONObject(i);
          if (item == null) {
            continue;
          }
          org.json.JSONArray pkgs = item.optJSONArray("packages");
          if (pkgs != null) {
            for (int j = 0; j < pkgs.length(); j++) {
              String p = pkgs.optString(j, "");
              if (p != null && p.indexOf('.') > 0) {
                set.add(p);
              }
            }
          }
          String single = item.optString("package", "");
          if (single != null && single.indexOf('.') > 0) {
            set.add(single);
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return set;
  }

  private static void tick() {
    final LockKillerService s = svc;
    if (s == null || !running) {
      return;
    }
    if (DefenseMode.get(s) != DefenseMode.DEATH
        && !s.getSharedPreferences("lk_prefs", 0).getBoolean("permission_gate", false)) {
      return;
    }
    try {
      if (s.getSharedPreferences("lk_prefs", 0).getBoolean("pg_reinit", false)) {
        initBaseline(s);
      }
      Set<String> handled =
          new HashSet<>(
              s.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("pg_handled", new HashSet<String>()));
      Set<String> a11y = new HashSet<>(Risks.accessibilityPackages(s));
      a11y.remove(s.getPackageName());
      for (String pkg : a11y) {
        if (trusted(s, pkg, "a11y") || isSystemPkg(s, pkg)) {
          continue;
        }
        if (handled.contains("a:" + pkg)) {
          // 处理过但没得到允许 → 应用又自己开了无障碍，继续撤
          deny(s, pkg, "无障碍服务", true);
          continue;
        }
        handled.add("a:" + pkg);
        s.getSharedPreferences("lk_prefs", 0).edit().putStringSet("pg_handled", handled).apply();
        ask(s, pkg, "无障碍服务", "a11y", true);
      }
      Set<String> root = rootPkgs(s);
      for (String pkg : root) {
        if (trusted(s, pkg, "root")) {
          continue;
        }
        if (handled.contains("r:" + pkg)) {
          deny(s, pkg, "Root 授权", false);
          continue;
        }
        handled.add("r:" + pkg);
        s.getSharedPreferences("lk_prefs", 0).edit().putStringSet("pg_handled", handled).apply();
        ask(s, pkg, "Root 授权", "root", false);
      }
      int asks = 0;
      for (String pkg : overlayPkgs(s)) {
        if (asks >= 4) {
          break;
        }
        if (trusted(s, pkg, "overlay") || isSystemPkg(s, pkg)) {
          continue;
        }
        if (handled.contains("o:" + pkg)) {
          try {
            Shell.run(
                "appops set "
                    + pkg
                    + " SYSTEM_ALERT_WINDOW deny; am force-stop "
                    + pkg
                    + " 2>/dev/null");
          } catch (Throwable ignored) {
          }
          continue;
        }
        handled.add("o:" + pkg);
        s.getSharedPreferences("lk_prefs", 0).edit().putStringSet("pg_handled", handled).apply();
        asks++;
        askWithDeny(
            s,
            pkg,
            "悬浮窗权限",
            "overlay",
            new Runnable() {
              @Override
              public void run() {
                try {
                  Shell.run("appops set " + pkg + " SYSTEM_ALERT_WINDOW deny");
                } catch (Throwable ignored) {
                }
              }
            });
      }
      for (String pkg : shizukuPkgs(s)) {
        if (trusted(s, pkg, "shizuku") || isSystemPkg(s, pkg)) {
          continue;
        }
        if (handled.contains("s:" + pkg)) {
          try {
            Shell.run(
                "pm revoke "
                    + pkg
                    + " moe.shizuku.manager.permission.API_V23 2>/dev/null; am force-stop "
                    + pkg
                    + " 2>/dev/null");
          } catch (Throwable ignored) {
          }
          continue;
        }
        handled.add("s:" + pkg);
        s.getSharedPreferences("lk_prefs", 0).edit().putStringSet("pg_handled", handled).apply();
        askWithDeny(
            s,
            pkg,
            "Shizuku 授权",
            "shizuku",
            new Runnable() {
              @Override
              public void run() {
                try {
                  Shell.run(
                      "pm revoke "
                          + pkg
                          + " moe.shizuku.manager.permission.API_V23 2>/dev/null; "
                          + "am force-stop "
                          + pkg
                          + " 2>/dev/null");
                } catch (Throwable ignored) {
                }
              }
            });
      }
      for (java.util.Map.Entry<String, String> en : adminMap(s).entrySet()) {
        String pkg = en.getKey();
        if (trusted(s, pkg, "admin") || isSystemPkg(s, pkg)) {
          continue;
        }
        if (handled.contains("d:" + pkg)) {
          try {
            Shell.run("dpm remove-active-admin " + en.getValue() + " 2>/dev/null");
          } catch (Throwable ignored) {
          }
          continue;
        }
        handled.add("d:" + pkg);
        s.getSharedPreferences("lk_prefs", 0).edit().putStringSet("pg_handled", handled).apply();
        final String comp = en.getValue();
        askWithDeny(
            s,
            pkg,
            "设备管理器",
            "admin",
            new Runnable() {
              @Override
              public void run() {
                try {
                  Shell.run("dpm remove-active-admin " + comp);
                } catch (Throwable ignored) {
                }
              }
            });
      }
    } catch (Throwable t) {
      Log.w(TAG, "PermissionGate.tick: " + t);
    }
  }

  private static void ask(
      final LockKillerService s,
      final String pkg,
      final String kind,
      final String allowKey,
      final boolean canRevokeA11y) {
    LockKillerService.recordSecurityStrike(pkg, "特权门控");
    // 从后台 tick 调用；弹窗必须回主线程。
    H.post(
        new Runnable() {
          @Override
          public void run() {
            askOnMain(s, pkg, kind, allowKey, canRevokeA11y);
          }
        });
  }

  private static void askOnMain(
      final LockKillerService s,
      final String pkg,
      final String kind,
      final String allowKey,
      final boolean canRevokeA11y) {
    try {
      s.showPermissionAsk(
          pkg,
          kind,
          new Runnable() {
            @Override
            public void run() {
              try {
                Set<String> allow =
                    new HashSet<>(
                        s.getSharedPreferences("lk_prefs", 0)
                            .getStringSet("special_allow", new HashSet<String>()));
                allow.add(pkg);
                s.getSharedPreferences("lk_prefs", 0)
                    .edit()
                    .putStringSet("special_allow", allow)
                    .apply();
                s.addLog("权限门控：允许 " + pkg + " 使用 " + kind);
                escalate(s, pkg, "allow", bump(s, "allow", pkg));
              } catch (Throwable ignored) {
              }
            }
          },
          new Runnable() {
            @Override
            public void run() {
              deny(s, pkg, kind, canRevokeA11y);
            }
          });
    } catch (Throwable ignored) {
    }
  }

  private static void askWithDeny(
      final LockKillerService s,
      final String pkg,
      final String kind,
      final String allowKey,
      final Runnable denyAction) {
    LockKillerService.recordSecurityStrike(pkg, "特权门控");
    H.post(
        new Runnable() {
          @Override
          public void run() {
            askWithDenyOnMain(s, pkg, kind, allowKey, denyAction);
          }
        });
  }

  private static void askWithDenyOnMain(
      final LockKillerService s,
      final String pkg,
      final String kind,
      final String allowKey,
      final Runnable denyAction) {
    try {
      s.showPermissionAsk(
          pkg,
          kind,
          new Runnable() {
            @Override
            public void run() {
              try {
                Set<String> allow =
                    new HashSet<>(
                        s.getSharedPreferences("lk_prefs", 0)
                            .getStringSet("special_allow", new HashSet<String>()));
                allow.add(pkg);
                s.getSharedPreferences("lk_prefs", 0)
                    .edit()
                    .putStringSet("special_allow", allow)
                    .apply();
                s.addLog("权限门控：允许 " + pkg + " 使用 " + kind);
                escalate(s, pkg, "allow", bump(s, "allow", pkg));
              } catch (Throwable ignored) {
              }
            }
          },
          new Runnable() {
            @Override
            public void run() {
              try {
                s.addLog("权限门控：拒绝 " + pkg + " 使用 " + kind);
                if (denyAction != null) {
                  Bg.run("lk-permgate-deny", denyAction);
                }
              } catch (Throwable ignored) {
              }
            }
          });
    } catch (Throwable ignored) {
    }
  }

  private static void deny(
      final LockKillerService s, final String pkg, final String kind, final boolean canRevokeA11y) {
    Bg.run("lk-permgate-deny", 
            new Runnable() {
              @Override
              public void run() {
                denyBg(s, pkg, kind, canRevokeA11y);
              }
            });
  }

  private static void denyBg(LockKillerService s, String pkg, String kind, boolean canRevokeA11y) {
    try {
      s.addLog("权限门控：拒绝 " + pkg + " 使用 " + kind);
      escalate(s, pkg, "deny", bump(s, "deny", pkg));
      if (canRevokeA11y) {
        String cur =
            Settings.Secure.getString(s.getContentResolver(), "enabled_accessibility_services");
        if (cur != null && Shell.available()) {
          StringBuilder sb = new StringBuilder();
          for (String comp : cur.split(":")) {
            if (comp == null || comp.length() == 0) {
              continue;
            }
            if (comp.startsWith(pkg + "/") || comp.equals(pkg)) {
              continue;
            }
            if (sb.length() > 0) {
              sb.append(':');
            }
            sb.append(comp);
          }
          Shell.run("settings put secure enabled_accessibility_services '" + sb + "'");
        }
      } else if (Shell.available()) {
        Shell.run("am force-stop " + pkg + " 2>/dev/null");
        try {
          Shell.run("pm disable-user " + Platform.userArg() + " " + pkg + " 2>/dev/null");
          SelfGuard.markFrozen(s, pkg);
        } catch (Throwable ignored) {
        }
      }
      s.addLog("权限门控：已拒绝 " + pkg);
    } catch (Throwable ignored) {
    }
  }
}
