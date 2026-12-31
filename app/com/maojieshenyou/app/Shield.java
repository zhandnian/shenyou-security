package com.maojieshenyou.app;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.provider.Settings;
import android.util.Log;
import com.maojieshenyou.app.defense.EvidenceLog;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

/** 神游安全 · Shield。 */
public final class Shield {
  private static final String KEY_ISOLATED = "isolated";
  private static final String PREFS = "lk_prefs";
  private static final String TAG = "LKKiller";
  private static final HashMap<String, Long> OK_CACHE = new HashMap<>();
  private static final HashMap<String, Long> HIT_CACHE = new HashMap<>();
  public static volatile String pendingRevokePkg = null;
  public static volatile long pendingRevokeAt = 0;
  public static volatile String pendingRevokeLabel = null;

  public interface Callback {
    void done(int i);
  }

  private Shield() {}

  public static void addWhitelist(Context context, String str) {
    try {
      SharedPreferences sharedPreferences = context.getSharedPreferences("lk_prefs", 0);
      HashSet hashSet = new HashSet(sharedPreferences.getStringSet("whitelist", new HashSet()));
      hashSet.add(str);
      sharedPreferences.edit().putStringSet("whitelist", hashSet).apply();
      setIsolated(context, str, false);
    } catch (Throwable unused) {
    }
  }

  public static void clearRevoke() {
    pendingRevokePkg = null;
    pendingRevokeLabel = null;
    pendingRevokeAt = 0L;
  }

  public static int engageAll(Context context, LockKillerService lockKillerService) {
    int i = 0;
    try {
      HashSet<String> hashSet = new HashSet(isolated(context));
      try {
        hashSet.addAll(Risks.accessibilityCapable(context));
        hashSet.addAll(Risks.accessibilityPackages(context));
      } catch (Throwable unused) {
      }
      try {
        for (VirusDb.Hit hit : VirusDb.scan(context)) {
          if (hit != null && hit.pkg != null) {
            hashSet.add(hit.pkg);
          }
        }
      } catch (Throwable unused2) {
      }
      for (String str : hashSet) {
        if (shouldShield(context, lockKillerService, str)) {
          strike(context, lockKillerService, str);
          i++;
          if (i >= 12) {
            break;
          }
        }
      }
      if (i > 0 && lockKillerService != null) {
        lockKillerService.showShieldOverlay(null);
      }
    } catch (Throwable th) {
      Log.w(TAG, "engageAll 异常: " + th);
    }
    if (i > 0) {
      LockKillerService.addLog("一键压制：处理 " + i + " 个应用");
    }
    return i;
  }

  public static void engageAllAsync(
      final Context context,
      final LockKillerService lockKillerService,
      final Handler handler,
      final Callback callback) {
    Bg.run(
            new Runnable() {
              @Override // java.lang.Runnable
              public void run() {
                final int iEngageAll = Shield.engageAll(context, lockKillerService);
                Handler handler2 = handler;
                if (handler2 == null || callback == null) {
                  return;
                }
                handler2.post(
                    new Runnable() {
                      @Override // java.lang.Runnable
                      public void run() {
                        callback.done(iEngageAll);
                      }
                    });
              }
            });
  }

  public static boolean isIsolated(Context context, String str) {
    return isolated(context).contains(str);
  }

  public static Set<String> isolated(Context context) {
    return new HashSet(
        context.getSharedPreferences("lk_prefs", 0).getStringSet(KEY_ISOLATED, new HashSet()));
  }

  public static void requestUninstall(Context context, String str) {
    // v4.37：纯无障碍模式 → 无障碍代点系统卸载框；有特权通道仍走普通卸载 Intent
    try {
      if (LockKillerService.instance != null && Cap.mustUseA11y(context)) {
        A11yUninstaller.request(context, str);
        return;
      }
    } catch (Throwable ignored) {
    }
    try {
      try {
        Intent intent = new Intent("android.intent.action.DELETE", Uri.parse("package:" + str));
        intent.addFlags(268435456);
        context.startActivity(intent);
      } catch (Throwable unused) {
        Intent intent2 =
            new Intent(
                "android.settings.APPLICATION_DETAILS_SETTINGS", Uri.parse("package:" + str));
        intent2.addFlags(268435456);
        context.startActivity(intent2);
      }
    } catch (Throwable unused2) {
    }
  }

  public static boolean revokeActive() {
    return pendingRevokePkg != null && System.currentTimeMillis() - pendingRevokeAt < 25000;
  }

  /** @deprecated 旧遮蔽层标记；新隔离一律走 Quarantine.apply/release，不再把 legacy 标记当隔离。 */
  public static void setIsolated(Context context, String str, boolean z) {
    Set<String> iso = isolated(context);
    if (z) {
      iso.add(str);
    } else {
      iso.remove(str);
    }
    context
        .getSharedPreferences("lk_prefs", 0)
        .edit()
        .putStringSet(KEY_ISOLATED, iso)
        .apply();
  }

  public static boolean shouldShield(
      Context context, LockKillerService lockKillerService, String str) {
    if (Whitelist.isProtected(context, str)) return false; // v11.2：白名单/内置放行一律不处置
    long jCurrentTimeMillis = System.currentTimeMillis();
    HashMap<String, Long> map = OK_CACHE;
    synchronized (map) {
      Long l = map.get(str);
      if (l != null && jCurrentTimeMillis - l.longValue() < 3000) {
        return false;
      }
      HashMap<String, Long> map2 = HIT_CACHE;
      Long l2 = map2.get(str);
      if (l2 != null && jCurrentTimeMillis - l2.longValue() < 3000) {
        return true;
      }
      boolean zShouldShield0 = shouldShield0(context, lockKillerService, str);
      synchronized (map) {
        try {
          if (zShouldShield0) {
            map2.put(str, Long.valueOf(jCurrentTimeMillis));
          } else {
            map.put(str, Long.valueOf(jCurrentTimeMillis));
          }
          if (map.size() > 200) {
            map.clear();
            map2.clear();
          }
        } catch (Throwable th) {
          throw th;
        }
      }
      return zShouldShield0;
    }
  }

  private static boolean shouldShield0(
      Context context, LockKillerService lockKillerService, String str) {
    if (str == null
        || str.equals(context.getPackageName())
        || "com.dsh.client".equals(str)
        || str.equals("com.android.systemui")
        || str.equals("com.miui.home")
        || VirusDb.isTrusted(str)
        || MutualPeers.isPeer(str)
        || CriticalApps.isCritical(context, str)) {
      return false;
    }
    if (lockKillerService != null && lockKillerService.isSafePackage(str)) {
      return false;
    }
    if (isIsolated(context, str) || VirusDb.isKnownVirus(str)) {
      return true;
    }
    try {
      PackageManager packageManager = context.getPackageManager();
      Set<String> setAccessibilityPackages = Risks.accessibilityPackages(context);
      boolean zHasOverlay = Risks.hasOverlay(context, str, Risks.uid(packageManager, str));
      boolean zHasPermission =
          Risks.hasPermission(packageManager, str, "android.permission.REQUEST_INSTALL_PACKAGES");
      if (setAccessibilityPackages.contains(str)) {
        return zHasOverlay || zHasPermission;
      }
      return false;
    } catch (Throwable unused) {
      return false;
    }
  }

  public static void startRevoke(Context context, String str, String str2) {
    try {
      pendingRevokePkg = str;
      pendingRevokeLabel = str2;
      pendingRevokeAt = System.currentTimeMillis();
      Intent intent = new Intent("android.settings.ACCESSIBILITY_SETTINGS");
      intent.addFlags(268435456);
      context.startActivity(intent);
      LockKillerService.addLog("正在自动关闭 " + str + " 的无障碍…");
    } catch (Throwable th) {
      Log.w(TAG, "startRevoke 失败: " + th);
    }
  }

  /** v4.82：锁机/霸屏攻击 —— 先撤能撤的权限，强停，再全屏霸屏并询问是否卸载 */
  public static void lockdownAndShield(final Context c, final String pkg, final String reason) {
    if (c == null || pkg == null || pkg.length() == 0) {
      return;
    }
    new Thread(
            new Runnable() {
              public void run() {
                StringBuilder note = new StringBuilder();
                try {
                  if (Shell.available()) {
                    // 1) 撤销无障碍组件
                    try {
                      String cur =
                          Settings.Secure.getString(
                              c.getContentResolver(),
                              Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
                      if (cur != null && cur.length() > 0) {
                        StringBuilder next = new StringBuilder();
                        for (String comp : cur.split(":")) {
                          if (comp == null || comp.length() == 0) {
                            continue;
                          }
                          if (comp.startsWith(pkg + "/") || comp.equals(pkg)) {
                            continue;
                          }
                          if (next.length() > 0) {
                            next.append(':');
                          }
                          next.append(comp);
                        }
                        if (next.length() != cur.length()) {
                          com.maojieshenyou.app.defense.A11yList.write(c, next.toString());
                          note.append("已撤销无障碍；");
                        }
                      }
                    } catch (Throwable ignored) {
                    }
                    // 2) 撤销悬浮窗/安装/使用统计
                    Shell.run("appops set '" + pkg + "' SYSTEM_ALERT_WINDOW deny");
                    Shell.run("appops set '" + pkg + "' REQUEST_INSTALL_PACKAGES deny");
                    Shell.run("appops set '" + pkg + "' GET_USAGE_STATS deny");
                    note.append("已撤销悬浮窗/安装/使用统计；");
                    // 3) 撤销设备管理器
                    try {
                      String admins =
                          Shell.run(
                              "dumpsys device_policy | grep -E '^    "
                                  + pkg
                                  + "/' | head -1 | sed 's/^ *//;s/:$//'");
                      if (admins != null && admins.trim().length() > 0) {
                        Shell.run("dpm remove-active-admin " + admins.trim());
                        note.append("已撤销设备管理器；");
                      }
                    } catch (Throwable ignored) {
                    }
                    // 4) 强停
                    Shell.run("am force-stop '" + pkg + "'");
                    note.append("已强停。");
                  } else {
                    note.append("无特权通道，已遮挡，请手动卸载。");
                  }
                } catch (Throwable t) {
                  note.append("撤权部分失败，已遮挡。");
                }
                try {
                  EvidenceLog.action(
                      c, pkg, 2, "锁屏劫持处置：" + reason + " → " + note, "lockscreen-lockdown", true);
                } catch (Throwable ignored) {
                }
                final String text = note.toString();
                final LockKillerService svc = LockKillerService.instance;
                if (svc != null) {
                  svc.postShieldOverlay(pkg, "已自动处理：" + text + "\n\n要卸载它吗？");
                }
                LockKillerService.addLog("锁屏劫持：先撤权+霸屏 " + pkg);
              }
            },
            "lk-lockdown")
        .start();
  }

  public static boolean strike(Context context, LockKillerService lockKillerService, String str) {
    try {
      if (Whitelist.isProtected(context, str)) {
        LockKillerService.addLog("白名单硬保护，跳过自动压制/强杀: " + str);
        return false;
      }
    } catch (Throwable ignored) {}
    boolean z = false;
    if (str == null) {
      return false;
    }
    boolean z2 = true;
    if (lockKillerService != null) {
      if (lockKillerService.performGlobalActionHome()) {
        z = true;
      }
    }
    try {
      ActivityManager activityManager = (ActivityManager) context.getSystemService("activity");
      if (activityManager != null) {
        // v4.43：纯无障碍/未授予 KILL_BACKGROUND_PROCESSES 时跳过，避免刷无意义 SecurityException
        boolean canKill;
        try {
          canKill =
              context.checkSelfPermission("android.permission.KILL_BACKGROUND_PROCESSES")
                  == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
          canKill = false;
        }
        if (canKill) {
          activityManager.killBackgroundProcesses(str);
          z = true;
        } else {
          Log.i(TAG, "无 KILL_BACKGROUND_PROCESSES：跳过强杀 " + str + "（纯无障碍模式）");
        }
      }
    } catch (Throwable th) {
      Log.w(TAG, "killBackgroundProcesses 失败: " + th);
    }
    if (lockKillerService != null) {
      try {
        lockKillerService.showShieldOverlay(str);
      } catch (Throwable unused) {
      }
    } else {
      z2 = z;
    }
    z = z2;
    if (z) {
      LockKillerService.addLog("纯无障碍压制：" + str + " 已踢出并遮蔽");
    }
    return z;
  }
}
