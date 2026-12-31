package com.maojieshenyou.app;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** v4.95：实时监控非白名单应用的特权使用；先观察 3 秒，再对未授权攻击者强杀一次并封窗口 */
public final class PrivilegeMonitor {
  private static final String TAG = "LKKiller";
  private static final long OBSERVE_MS = 3000L;
  private static final long STRIKE_COOLDOWN_MS = 60000L;
  private static volatile boolean started = false;
  private static volatile boolean scanning = false;
  private static Handler handler;
  private static final Map<String, Long> OBSERVING = new HashMap<>();
  private static final Map<String, Long> LAST_STRIKE = new HashMap<>();
  private static final Set<String> BLOCKED = new HashSet<>();
  private static final Map<String, Long> LEGIT_CACHE = new HashMap<>();
  private static final Map<String, Long> LEGIT_LOGGED = new HashMap<>();
  private static final Map<String, Long> LOCK_LOGGED = new HashMap<>();

  private PrivilegeMonitor() {}

  public static void start(Context c) {
    if (started) return;
    started = true;
    final Context app = c.getApplicationContext();
    handler = new Handler(Looper.getMainLooper());
    handler.post(
        new Runnable() {
          @Override
          public void run() {
            Bg.run("lk-privilege-scan", 
                    new Runnable() {
                      @Override
                      public void run() {
                        if (scanning) return;
                        scanning = true;
                        try {
                          if (Master.isOn(app)) {
                            scan(app);
                          }
                        } catch (Throwable t) {
                          Log.w(TAG, "PrivilegeMonitor scan error: " + t);
                        } finally {
                          scanning = false;
                        }
                      }
                    });
            handler.postDelayed(this, 15000L);
          }
        });
    Log.i(TAG, "PrivilegeMonitor started");
  }

  /** 强制立即扫两轮：第一轮发现，第二轮 3 秒后处置；不依赖常驻 handler。 */
  public static void scanNow(final Context c) {
    if (c == null) return;
    final Context app = c.getApplicationContext();
    Bg.run("lk-privilege-now", 
            new Runnable() {
              public void run() {
                try {
                  if (Master.isOn(app)) scan(app);
                  Thread.sleep(3500L);
                  if (Master.isOn(app)) scan(app);
                } catch (Throwable t) {
                  Log.w(TAG, "scanNow: " + t);
                }
              }
            });
  }

  public static boolean isBlocked(String pkg) {
    if (pkg == null) return false;
    synchronized (BLOCKED) {
      return BLOCKED.contains(pkg);
    }
  }

  private static Set<String> allowed(Context c) {
    Set<String> set = new HashSet<>();
    try {
      set.addAll(Whitelist.userWhitelist(c));
      for (String s : Whitelist.ESSENTIALS) set.add(s);
      set.add(c.getPackageName());
    } catch (Throwable ignored) {
    }
    return set;
  }

  private static volatile List<PackageInfo> PKG_CACHE = null;
  private static volatile long PKG_CACHE_AT = 0L;
  private static volatile int scanCount = 0;

  /** 以真实系统 flag 判定系统/核心包；不再按 com.android./com.miui. 等前缀放行。 */
  private static boolean isSystemOrCore(Context c, String pkg) {
    if (pkg == null || pkg.isEmpty()) return true;
    if ("android".equals(pkg) || pkg.startsWith("android:")) return true;
    try {
      ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
      return ai != null
          && (ai.flags
                  & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))
              != 0;
    } catch (Throwable ignored) {
      return false;
    }
  }

  private static void scan(Context c) {
    scanCount++;
    Set<String> allow = allowed(c);
    Set<String> suspects = new HashSet<>();
    List<String> evidence = new ArrayList<>();
    // 无 Shell 的神陨模式也要能识别商店下载的锁机/无障碍/设备管理员应用
    try {
      PackageManager pm = c.getPackageManager();
      // v11.2：安装列表缓存 60 秒，避免每次扫描都做一次重 binder 调用
      List<PackageInfo> packs = PKG_CACHE;
      if (packs == null || System.currentTimeMillis() - PKG_CACHE_AT > 60000L) {
        packs = pm.getInstalledPackages(0);
        PKG_CACHE = packs;
        PKG_CACHE_AT = System.currentTimeMillis();
      }
      for (PackageInfo pi : packs) {
        if (pi == null || pi.applicationInfo == null) continue;
        String pkg = pi.packageName;
        if (pkg == null || pkg.equals(c.getPackageName()) || allow.contains(pkg)) continue;
        if (isSystemOrCore(c, pkg)) continue;
        if (hasLockAbility(c, pm, pkg, pi)) {
          suspects.add(pkg);
          evidence.add("锁机能力/无障碍/设备管理员");
          long ll = LOCK_LOGGED.containsKey(pkg) ? LOCK_LOGGED.get(pkg) : 0L;
          if (System.currentTimeMillis() - ll > 600000L) {
            LOCK_LOGGED.put(pkg, System.currentTimeMillis());
            LockKillerService.addLog("锁机风险识别：" + pkg);
            Log.w(TAG, "lock risk detected: " + pkg);
          }
        }
      }
    } catch (Throwable ignored) {
    }

    // 1) 进程树：非白名单应用派生出 su/sh → 视为特权使用
    String ps = Shell.run("ps -A -o PID,PPID,NAME,ARGS 2>/dev/null");
    if (ps == null || ps.trim().isEmpty()) {
      ps = Shell.run("ps -A -o PID,PPID,ARGS 2>/dev/null");
    }
    Map<Integer, String[]> procs = new HashMap<>();
    for (String line : ps.split("\n")) {
      line = line.trim();
      if (line.isEmpty() || line.startsWith("PID")) continue;
      String[] p = line.split("\\s+", 4);
      if (p.length < 3) continue;
      try {
        int pid = Integer.parseInt(p[0]);
        int ppid = Integer.parseInt(p[1]);
        String name = p[2];
        String args = p.length > 3 ? p[3] : "";
        procs.put(pid, new String[] {String.valueOf(ppid), name, args});
      } catch (Throwable ignored) {
      }
    }
    for (Map.Entry<Integer, String[]> e : procs.entrySet()) {
      String[] v = e.getValue();
      String name = v[1] == null ? "" : v[1];
      String args = v[2] == null ? "" : v[2];
      boolean priv =
          name.equals("su")
              || name.equals("sh")
              || args.contains("su -c")
              || args.contains("sh -c");
      if (!priv) continue;
      try {
        int ppid = Integer.parseInt(v[0]);
        String[] parent = procs.get(ppid);
        if (parent == null) continue;
        String pkg = parent[1] == null ? "" : parent[1];
        if (!pkg.startsWith("com.") && !pkg.contains(".")) continue;
        if (pkg.equals(c.getPackageName())
            || pkg.startsWith(c.getPackageName() + ":")
            || allow.contains(pkg)
            || isSystemOrCore(c, pkg)) continue;
        suspects.add(pkg);
        evidence.add("进程 " + name + " pid=" + e.getKey() + " 由 " + pkg + " 派生; args=" + args);
      } catch (Throwable ignored) {
      }
    }

    // 2) 非白名单应用出现悬浮窗/无障碍 → 视为未授权特权
    // v11.2：dumpsys window 是全系统最重的 dump 之一，改成每 3 轮扫一次；解析也不做尾部 substring 复制
    if (scanCount % 3 == 1) {
      String win = Shell.run("dumpsys window windows 2>/dev/null | grep -E 'Window #|ty=|pkg ='");
      if (win != null) {
        int idx = 0;
        while (true) {
          int start = win.indexOf("Window #", idx);
          if (start < 0) break;
          int next = win.indexOf("Window #", start + 1);
          String block = win.substring(start, next > 0 ? next : win.length());
          idx = next > 0 ? next : win.length();
          boolean overlay =
              block.contains("ty=APPLICATION_OVERLAY")
                  || block.contains("ty=ACCESSIBILITY_OVERLAY")
                  || block.contains("ty=SYSTEM_ALERT")
                  || block.contains("ty=PHONE");
          if (!overlay) {
            if (next < 0) break;
            continue;
          }
          int pi = block.indexOf("pkg = ");
          if (pi >= 0) {
            int end = block.indexOf(' ', pi + 6);
            if (end < 0) end = block.length();
            String pkg = block.substring(pi + 6, end).trim();
            if (!pkg.isEmpty()
                && !pkg.equals(c.getPackageName())
                && !pkg.startsWith(c.getPackageName() + ":")
                && !allow.contains(pkg)
                && !isSystemOrCore(c, pkg)) {
              suspects.add(pkg);
              evidence.add("窗口 ty=overlay pkg=" + pkg);
            }
          }
          if (next < 0) break;
        }
      }
    }

    String a11y = Shell.run("settings get secure enabled_accessibility_services 2>/dev/null");
    if (a11y != null) {
      for (String comp : a11y.trim().split(":")) {
        if (comp.isEmpty() || !comp.contains("/")) continue;
        String pkg = comp.substring(0, comp.indexOf('/'));
        if (pkg.equals(c.getPackageName())
            || pkg.startsWith(c.getPackageName() + ":")
            || allow.contains(pkg)) continue;
        if (isSystemOrCore(c, pkg)) continue;
        suspects.add(pkg);
        evidence.add("无障碍 " + comp);
      }
    }

    long now = System.currentTimeMillis();
    synchronized (OBSERVING) {
      for (String pkg : suspects) {
        if (isLikelyLegit(c, pkg)) {
          long lastLog = LEGIT_LOGGED.containsKey(pkg) ? LEGIT_LOGGED.get(pkg) : 0L;
          if (now - lastLog > 600000L) {
            LEGIT_LOGGED.put(pkg, now);
            LockKillerService.addLog("疑似合法应用，仅观察不处决：" + pkg);
          }
          continue;
        }
        Long last = LAST_STRIKE.get(pkg);
        if (last != null && now - last < STRIKE_COOLDOWN_MS) continue;
        Long since = OBSERVING.get(pkg);
        if (since == null) {
          OBSERVING.put(pkg, now);
          LockKillerService.addLog("特权观察：" + pkg + "，先看 3 秒");
          LockKillerService.recordSecurityObserve(pkg, "特权观察");
          Log.w(TAG, "PrivilegeMonitor observing " + pkg + " evidence=" + evidence);
        } else if (now - since >= OBSERVE_MS) {
          OBSERVING.remove(pkg);
          LAST_STRIKE.put(pkg, now);
          strike(c, pkg, evidence.toString());
        }
      }
      // 清理已经不再可疑的观察项
      Iterator<Map.Entry<String, Long>> it = OBSERVING.entrySet().iterator();
      while (it.hasNext()) {
        Map.Entry<String, Long> e = it.next();
        if (!suspects.contains(e.getKey()) && now - e.getValue() > 10000L) it.remove();
      }
    }
  }

  /** 区分合法应用：可信安装来源 + 安装较久 / 输入法 / 桌面，视为合法，仅观察不杀 */
  private static boolean isLikelyLegit(Context c, String pkg) {
    Long cached = LEGIT_CACHE.get(pkg);
    if (cached != null && System.currentTimeMillis() - cached < 600000L) {
      return cached == 1L;
    }
    boolean legit = false;
    try {
      PackageManager pm = c.getPackageManager();
      PackageInfo pi = pm.getPackageInfo(pkg, 0);
      long now = System.currentTimeMillis();
      long age = now - pi.firstInstallTime;
      String installer = null;
      try {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
          installer = pm.getInstallSourceInfo(pkg).getInstallingPackageName();
        } else {
          installer = pm.getInstallerPackageName(pkg);
        }
      } catch (Throwable ignored) {
      }
      boolean trustedInstaller =
          installer != null
              && (installer.contains("com.android.vending")
                  || installer.contains("com.miui.packageinstaller")
                  || installer.contains("com.xiaomi.market")
                  || installer.contains("com.android.packageinstaller")
                  || installer.contains("com.google.android.packageinstaller")
                  || installer.contains("com.miui.securitycenter"));
      // 锁机能力优先：应用商店/安装时长不能把锁机、无障碍、悬浮窗、设备管理员洗白
      boolean lockRisk = hasLockAbility(c, pm, pkg, pi);
      if (!lockRisk && trustedInstaller && age > 24L * 3600L * 1000L) legit = true;
      if (!lockRisk && age > 7L * 24L * 3600L * 1000L) legit = true;
      // 输入法 / 桌面本身就是合法悬浮/无障碍使用者
      if (!legit && isInputMethod(c, pkg)) legit = true;
      if (!legit && isLauncher(c, pkg)) legit = true;
    } catch (Throwable ignored) {
    }
    LEGIT_CACHE.put(pkg, legit ? 1L : 0L);
    return legit;
  }

  public static boolean isLockApp(Context c, String pkg) {
    try {
      PackageManager pm = c.getPackageManager();
      PackageInfo pi = pm.getPackageInfo(pkg, 0);
      return hasLockAbility(c, pm, pkg, pi);
    } catch (Throwable t) {
      return false;
    }
  }

  /** 是否是锁机/强制遮挡/设备管理员类应用：绝不能用“商店来源/安装久”直接放行。 */
  private static boolean hasLockAbility(Context c, PackageManager pm, String pkg, PackageInfo pi) {
    String[] dangerous = {
      "android.permission.DISABLE_KEYGUARD",
      "android.permission.DEVICE_POWER",
      "android.permission.BIND_DEVICE_ADMIN",
      "android.permission.BIND_ACCESSIBILITY_SERVICE"
    };
    try {
      if (pi.requestedPermissions != null) {
        for (String p : pi.requestedPermissions) {
          for (String d : dangerous) if (d.equals(p)) return true;
        }
      }
    } catch (Throwable ignored) {
    }
    try {
      DevicePolicyManager dpm =
          (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
      if (dpm != null) {
        for (ComponentName cn : dpm.getActiveAdmins()) {
          if (cn != null && pkg.equals(cn.getPackageName())) return true;
        }
      }
    } catch (Throwable ignored) {
    }
    // 普通应用也可能安装无障碍/悬浮窗；只有“锁屏类权限”才升级为锁机风险
    boolean lockPerm = false;
    boolean overlay = false;
    try {
      if (pi.requestedPermissions != null) {
        for (String p : pi.requestedPermissions) {
          if ("android.permission.SYSTEM_ALERT_WINDOW".equals(p)) overlay = true;
          if ("android.permission.DISABLE_KEYGUARD".equals(p)
              || "android.permission.DEVICE_POWER".equals(p)
              || "android.permission.BIND_DEVICE_ADMIN".equals(p)) lockPerm = true;
        }
      }
    } catch (Throwable ignored) {
    }
    if (!lockPerm) return false;
    try {
      String enabled =
          android.provider.Settings.Secure.getString(
              c.getContentResolver(),
              android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
      if (enabled != null && enabled.contains(pkg + "/")) return true;
    } catch (Throwable ignored) {
    }
    return overlay;
  }

  private static boolean isInputMethod(Context c, String pkg) {
    try {
      InputMethodManager imm =
          (InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
      if (imm != null) {
        for (InputMethodInfo imi : imm.getEnabledInputMethodList()) {
          if (pkg.equals(imi.getPackageName())) return true;
        }
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  private static boolean isLauncher(Context c, String pkg) {
    try {
      Intent home = new Intent(Intent.ACTION_MAIN);
      home.addCategory(Intent.CATEGORY_HOME);
      List<ResolveInfo> list = c.getPackageManager().queryIntentActivities(home, 0);
      for (ResolveInfo ri : list) {
        if (ri.activityInfo != null && pkg.equals(ri.activityInfo.packageName)) return true;
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  private static void strike(Context c, String pkg, String evidence) {
    try {
      if (Whitelist.userWhitelist(c).contains(pkg) || Whitelist.isProtected(c, pkg)) {
        LockKillerService.addLog("白名单硬保护，跳过特权处决: " + pkg);
        return;
      }
    } catch (Throwable ignored) {}
    Log.w(TAG, "PrivilegeMonitor STRIKE " + pkg + " evidence=" + evidence);
    LockKillerService.addLog("特权处决：" + pkg + "（" + evidence + "）");
    LockKillerService.recordSecurityStrike(pkg, "特权处决");
    synchronized (BLOCKED) {
      BLOCKED.add(pkg);
    }
    // 神罚模式：直接卸载，不再先摘无障碍/悬浮窗
    if (DefenseMode.canAutoUninstall(c)) {
      com.maojieshenyou.app.defense.CounterStrike.strike(
          c, pkg, com.maojieshenyou.app.defense.CounterStrike.L4, "特权处决：" + evidence);
      return;
    }
    try {
      // 先阻断提示窗口：悬浮窗/Toast/通知
      Shell.run("appops set '" + pkg + "' SYSTEM_ALERT_WINDOW deny 2>/dev/null");
      Shell.run("appops set '" + pkg + "' TOAST_WINDOW deny 2>/dev/null");
      Shell.run("pm revoke '" + pkg + "' android.permission.POST_NOTIFICATIONS 2>/dev/null");
      Shell.run("am force-stop '" + pkg + "' 2>/dev/null");
      Shell.run("for pid in $(pidof '" + pkg + "'); do kill -9 $pid 2>/dev/null; done");
      // 撤无障碍
      String cur = Shell.run("settings get secure enabled_accessibility_services 2>/dev/null");
      if (cur != null && cur.contains(pkg + "/")) {
        StringBuilder sb = new StringBuilder();
        for (String comp : cur.trim().split(":")) {
          if (comp.startsWith(pkg + "/")) continue;
          if (sb.length() > 0) sb.append(':');
          sb.append(comp);
        }
        Shell.run("settings put secure enabled_accessibility_services '" + sb + "'");
      }
      // 撤设备管理员
      String adm =
          Shell.run("dumpsys device_policy 2>/dev/null | grep -oE '" + pkg + "/[^ ]+' | head -1");
      if (adm != null && adm.trim().length() > 0) {
        Shell.run("dpm remove-active-admin " + adm.trim() + " 2>/dev/null");
      }
    } catch (Throwable ignored) {
    }
  }
}
