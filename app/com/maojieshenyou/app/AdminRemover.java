package com.maojieshenyou.app;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

/** v9.3：接管设备管理员——先移除锁机应用的设备管理员，再允许卸载。 */
public final class AdminRemover {
  private static final Handler H = new Handler(Looper.getMainLooper());
  private static volatile String pendingPkg;
  private static volatile String label;
  private static volatile long startedAt;
  private static volatile int stage;
  private static volatile boolean clicking;
  private static volatile int adminGen;
  private static volatile long lastStepAt;
  private static volatile long confirmAt;
  private static volatile Context pendingCtx;
  private static volatile boolean pendingContinue;
  private static volatile boolean pendingManual;
  private static final java.util.ArrayDeque<String> ADMIN_QUEUE = new java.util.ArrayDeque<>();
  private static final java.util.Set<String> MANUAL_PKGS = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());
  private static final java.util.Map<String, Long> RECENT_REMOVED =
      new java.util.concurrent.ConcurrentHashMap<>();

  private AdminRemover() {}

  /** 刚刚通过系统页面停用过管理员的包，PM 仍可能短暂保留 protected 标记。 */
  public static boolean wasAdminRecently(String pkg) {
    try {
      Long at = RECENT_REMOVED.get(pkg);
      return at != null && System.currentTimeMillis() - at.longValue() < 600000L;
    } catch (Throwable ignored) {
      return false;
    }
  }

  public static boolean isAdminActive(Context c, String pkg) {
    try {
      DevicePolicyManager dpm =
          (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
      if (dpm == null) return false;
      for (ComponentName cn : dpm.getActiveAdmins()) {
        if (cn != null && pkg.equals(cn.getPackageName())) return true;
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  /**
   * 用目标包自己的 UID 启动 app_process，执行 DevicePolicyManager.removeActiveAdmin。
   * 非 testOnly 管理员不能被 shell 的 forceRemoveActiveAdmin 删除，但管理员应用自己
   * 调用 removeActiveAdmin 是系统允许的。root 只负责切换 UID，不伪造权限。
   */
  public static boolean removeByTargetUid(Context c, String pkg) {
    // 允许本机任意 root 通道（root 引擎 / 直连 su / mjsu）；纯 Shell 无 root 时禁止 su/切换目标 UID
    if (!RootEnv.rootAvailable()) return false;
    try {
      if (c == null || pkg == null) return false;
      DevicePolicyManager dpm =
          (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
      if (dpm == null) return false;
      ComponentName admin = null;
      for (ComponentName cn : dpm.getActiveAdmins()) {
        if (cn != null && pkg.equals(cn.getPackageName())) {
          admin = cn;
          break;
        }
      }
      if (admin == null) return true;
      int uid = c.getPackageManager().getApplicationInfo(pkg, 0).uid;
      String src = c.getApplicationInfo().sourceDir;
      String helper = "/data/local/tmp/rmadmin.apk";
      RootEnv.runRoot(
          "cp -f '" + src + "' " + helper + " 2>/dev/null; chmod 644 " + helper + " 2>/dev/null");
      String su = RootEnv.suBin();
      String cls = admin.getClassName();
      String inner =
          "CLASSPATH="
              + helper
              + " app_process /system/bin com.maojieshenyou.app.AdminUidRemover "
              + pkg
              + " "
              + cls;
      // 不同 root 管理器/第三方 su 对目标 UID 语法支持不一：依次尝试并验证结果。
      String[] cmds = {
        su + " " + uid + " -c '" + inner + "'",
        su + " -u " + uid + " -c '" + inner + "'",
        su + " --user " + uid + " -c '" + inner + "'"
      };
      String out = "";
      boolean gone = false;
      for (String cmd : cmds) {
        out = RootEnv.runRoot(cmd);
        gone = !isAdminActive(c, pkg);
        if (gone) break;
      }
      LockKillerService.addLog(
          "UID 管理员移除: " + pkg + " uid=" + uid + " adminGone=" + gone
              + (out == null ? "" : " " + out.trim()));
      return gone;
    } catch (Throwable t) {
      LockKillerService.addLog("UID 管理员移除失败: " + pkg + " " + t);
      return false;
    }
  }

  /**
   * 卸载前的高速管理员移除：root/mjsu 用目标 UID 自移除，或 dpm 移除 testOnly 管理员；
   * 纯 shell 只尝试 dpm（testOnly），失败则回退到系统停用页代点。
   */
  public static boolean tryFastRemove(Context c, String pkg) {
    if (c == null || pkg == null) return false;
    if (!isAdminActive(c, pkg)) return true;
    try {
      DevicePolicyManager dpm =
          (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
      java.util.List<ComponentName> comps = new java.util.ArrayList<>();
      if (dpm != null) {
        for (ComponentName cn : dpm.getActiveAdmins()) {
          if (cn != null && pkg.equals(cn.getPackageName())) comps.add(cn);
        }
      }
      if (RootEnv.rootAvailable() || MjSu.isAvailable() || RootShell.isAvailable()) {
        if (removeByTargetUid(c, pkg)) {
          RECENT_REMOVED.put(pkg, Long.valueOf(System.currentTimeMillis()));
          return true;
        }
        for (ComponentName cn : comps) {
          String comp = cn.flattenToString();
          RootEnv.runRoot("dpm remove-active-admin " + Platform.userArg() + " '" + comp
              + "' 2>/dev/null; pm disable " + Platform.userArg() + " '" + comp + "' 2>/dev/null; echo ok");
          if (!isAdminActive(c, pkg)) {
            RECENT_REMOVED.put(pkg, Long.valueOf(System.currentTimeMillis()));
            return true;
          }
        }
      }
      if (Shell.available()) {
        for (ComponentName cn : comps) {
          String comp = cn.flattenToString();
          Shell.run("dpm remove-active-admin " + Platform.userArg() + " '" + comp + "' 2>/dev/null");
          if (!isAdminActive(c, pkg)) {
            RECENT_REMOVED.put(pkg, Long.valueOf(System.currentTimeMillis()));
            return true;
          }
        }
      }
    } catch (Throwable t) {
      LockKillerService.addLog("管理员快速移除异常: " + pkg + " " + t);
    }
    return !isAdminActive(c, pkg);
  }

  private static void afterAdminRemoved(Context ctx, String pkg) {
    boolean manual = pendingManual;
    boolean cont = pendingContinue;
    boolean autoOk = false;
    if (!manual && cont && DefenseMode.canAutoUninstall(ctx)) {
      try { autoOk = PunishJudge.judge(ctx, pkg, "admin").allow; } catch (Throwable ignored) {}
    }
    if (manual || autoOk) {
      LockKillerService.addLog("设备管理员已移除 → 继续通用卸载: " + pkg);
      ForceUninstall.run(ctx, pkg, pkg);
    } else {
      LockKillerService.addLog("设备管理员已移除；非神罚/识别未确认 → 仅隔离: " + pkg);
      IsolationEngine.isolate(ctx, pkg, "管理员已移除");
    }
  }

  public static void request(final Context c, final String pkg) {
    request(c, pkg, false);
  }

  public static void request(final Context c, final String pkg, final boolean manual) {
    if (c == null || pkg == null || !isAdminActive(c, pkg)) return;
    boolean cont = manual || DefenseMode.canAutoUninstall(c);
    if (manual) MANUAL_PKGS.add(pkg);
    synchronized (ADMIN_QUEUE) {
      if (pendingPkg != null) {
        if (ADMIN_QUEUE.size() < 20 && !ADMIN_QUEUE.contains(pkg)) ADMIN_QUEUE.addLast(pkg);
        if (manual) MANUAL_PKGS.add(pkg);
        return;
      }
      // 先占位，准备/打开页面的 Shell 命令全部放到后台线程执行：
      // 如果在无障碍事件主线程直接调 Shell.run，会被转后台并立即返回，
      // 导致目标还没被禁用/停掉就打开了系统页，目标继续抢前台，面板点不到“停用”。
      pendingPkg = pkg;
      pendingCtx = c.getApplicationContext();
      pendingContinue = cont;
      pendingManual = manual;
      label = pkg;
      startedAt = System.currentTimeMillis();
      lastStepAt = 0L;
      confirmAt = 0L;
      stage = 3;
    }
    final int myGen = ++adminGen;
    final Context app = pendingCtx;
    Thread t = new Thread(new Runnable() {
      public void run() {
        try {
          // 1) 先削掉目标的无障碍/悬浮窗能力
          try {
            String cur = Shell.run("settings get secure enabled_accessibility_services 2>/dev/null");
            if (cur != null && cur.contains(pkg + "/")) {
              StringBuilder sb = new StringBuilder();
              for (String comp : cur.trim().split(":")) {
                if (comp == null || comp.isEmpty() || comp.startsWith(pkg + "/")) continue;
                if (sb.length() > 0) sb.append(':');
                sb.append(comp);
              }
              Shell.run("settings put secure enabled_accessibility_services '" + sb + "'");
            }
          } catch (Throwable ignored) {
          }
          try {
            Shell.run("appops set '" + pkg + "' SYSTEM_ALERT_WINDOW deny 2>/dev/null");
          } catch (Throwable ignored) {
          }
          try {
            String lbl =
                app.getPackageManager()
                    .getApplicationLabel(app.getPackageManager().getApplicationInfo(pkg, 0))
                    .toString();
            if (lbl != null && lbl.length() > 0) label = lbl;
          } catch (Throwable ignored) {
          }
          // 2) 先尝试高速移除（root/mjsu 目标 UID 或 dpm testOnly）
          if (tryFastRemove(app, pkg)) {
            afterAdminRemoved(app, pkg);
            finishAdmin();
            return;
          }
          if (!RootEnv.rootAvailable()) {
            LockKillerService.addLog("管理员移除：纯 Shell 模式，改用系统停用页（不调用 root）");
          }
          // 3) 纯 Shell：先禁用并强停目标，防止它反复自启覆盖/抢走系统停用页
          try {
            Shell.run(
                "pm disable-user "
                    + Platform.userArg()
                    + " '"
                    + pkg
                    + "' 2>/dev/null; am force-stop '"
                    + pkg
                    + "' 2>/dev/null; echo admin-prepped");
          } catch (Throwable ignored) {
          }
          if (!isAdminActive(app, pkg)) {
            afterAdminRemoved(app, pkg);
            finishAdmin();
            return;
          }
          // 4) 打开系统设备管理员详情页；启动动作回主线程
          ComponentName admin = null;
          DevicePolicyManager dpm =
              (DevicePolicyManager) app.getSystemService(Context.DEVICE_POLICY_SERVICE);
          if (dpm != null) {
            for (ComponentName cn : dpm.getActiveAdmins()) {
              if (cn != null && pkg.equals(cn.getPackageName())) {
                admin = cn;
                break;
              }
            }
          }
          if (admin == null) {
            finishAdmin();
            return;
          }
          LockKillerService.addLog("接管设备管理员: " + pkg + "，打开管理员停用页");
          final Intent launch = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
          launch.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin);
          launch.putExtra(
              DevicePolicyManager.EXTRA_ADD_EXPLANATION,
              "神游安全正在停用该设备管理员以完成卸载");
          // 不写死设置页类名：Android 7 是 com.android.settings.DeviceAdminAdd，新系统/厂商路径也不同。
          // 先按标准 ACTION_ADD_DEVICE_ADMIN 解析，再由系统/厂商设置接手；失败再逐级回退。
          launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
          final String[] adminAddClasses = {
            "com.android.settings.applications.specialaccess.deviceadmin.DeviceAdminAdd",
            "com.android.settings.DeviceAdminAdd",
            "com.android.settings.deviceadmin.DeviceAdminAdd"
          };
          H.post(
              new Runnable() {
                public void run() {
                  if (myGen != adminGen || !pkg.equals(pendingPkg)) return;
                  boolean opened = false;
                  try {
                    app.startActivity(launch);
                    opened = true;
                  } catch (Throwable ignored) {
                  }
                  for (String cls : adminAddClasses) {
                    if (opened) break;
                    try {
                      Intent i2 = new Intent(launch);
                      i2.setClassName("com.android.settings", cls);
                      app.startActivity(i2);
                      opened = true;
                    } catch (Throwable ignored) {
                    }
                  }
                  if (!opened) {
                    try {
                      Intent fb = new Intent("android.settings.DEVICE_ADMIN_SETTINGS");
                      fb.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                      app.startActivity(fb);
                      opened = true;
                    } catch (Throwable ignored) {
                    }
                  }
                  if (!opened) {
                    try {
                      Intent fb = new Intent(Settings.ACTION_SECURITY_SETTINGS);
                      fb.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                      app.startActivity(fb);
                      opened = true;
                    } catch (Throwable ignored) {
                    }
                  }
                  if (opened) {
                    startedAt = System.currentTimeMillis();
                    startMonitor(myGen, pkg);
                  } else {
                    Toast.makeText(app, "打开设备管理员设置失败，请手动到系统设置停用管理员", Toast.LENGTH_LONG).show();
                    finishAdmin();
                  }
                }
              });
        } catch (Throwable t) {
          try {
            LockKillerService.addLog("管理员移除准备失败: " + pkg + " " + t);
          } catch (Throwable ignored) {
          }
          H.post(
              new Runnable() {
                public void run() {
                  if (myGen == adminGen && pkg.equals(pendingPkg)) finishAdmin();
                }
              });
        }
      }
    }, "lk-admin-prep");
    t.start();
  }

  public static boolean isHandling(String pkg) {
    return pkg != null && pkg.equals(pendingPkg);
  }

  private static void startMonitor(final int myGen, final String pkg) {
    H.postDelayed(
        new Runnable() {
          public void run() {
            if (myGen != adminGen || !pkg.equals(pendingPkg)) return;
            LockKillerService svc = LockKillerService.instance;
            long now = System.currentTimeMillis();
            if (now - startedAt > 12000L) {
              LockKillerService.addLog("接管设备管理员超时，已取消: " + pkg);
              finishAdmin();
              return;
            }
            Context ctx = pendingCtx;
            if (ctx == null) {
              H.postDelayed(this, 280L);
              return;
            }
            if (!isAdminActive(ctx, pkg)) {
              RECENT_REMOVED.put(pkg, Long.valueOf(now));
              LockKillerService.addLog("设备管理员已接管: " + pkg);
              try { afterAdminRemoved(ctx, pkg); } catch (Throwable ignored) {}
              finishAdmin();
              return;
            }
            if (svc != null) tryStep(svc, pkg);
            if (myGen == adminGen && pkg.equals(pendingPkg)) H.postDelayed(this, 280L);
          }
        },
        250L);
  }

  private static boolean isTargetWindowPkg(CharSequence pn) {
    if (pn == null) return false;
    String p = pn.toString();
    return p.equals("com.android.settings")
        || p.contains("securitycenter")
        || p.contains("appmanager")
        || p.contains("packageinstaller");
  }

  private static AccessibilityNodeInfo targetRoot(LockKillerService svc) {
    try {
      AccessibilityNodeInfo root = svc.getRootInActiveWindow();
      if (root != null && isTargetWindowPkg(root.getPackageName())) return root;
    } catch (Throwable ignored) {
    }
    try {
      java.util.List<android.view.accessibility.AccessibilityWindowInfo> ws = svc.getWindows();
      if (ws != null) {
        for (android.view.accessibility.AccessibilityWindowInfo w : ws) {
          if (w == null) continue;
          AccessibilityNodeInfo r = w.getRoot();
          if (r != null && isTargetWindowPkg(r.getPackageName())) return r;
        }
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  private static void tryStep(LockKillerService svc, String pkg) {
    long now = System.currentTimeMillis();
    if (now - lastStepAt < 250L) return;
    lastStepAt = now;
    try {
      AccessibilityNodeInfo root = targetRoot(svc);
      if (root == null) return;
      boolean ok = false;
      if (stage == 0) {
        ok = click(root, "更多安全设置", "设备管理员", "设备管理", "Device admin", "Device administrators");
        if (ok) stage = 1;
      } else if (stage == 1) {
        ok = click(root, "设备管理员", "设备管理", "Device admin", "Device administrators");
        if (ok) stage = 2;
      } else if (stage == 2) {
        ok = click(root, label, "皆成", "Admin");
        if (ok) stage = 3;
        else scrollForward(root);
      } else if (stage == 3) {
        ok =
            click(
                root,
                "停用此设备管理应用",
                "停用此设备管理员",
                "取消激活",
                "停用",
                "Deactivate",
                "Remove");
        if (ok) {
          stage = 4;
          confirmAt = 0L;
          LockKillerService.addLog("管理员停用页：已点击停用按钮");
        } else {
          scrollForward(root);
        }
      } else if (stage >= 4) {
        if (now - confirmAt > 900L) {
          ok = click(root, "停用", "确定", "确认", "OK", "Deactivate");
          if (ok) {
            confirmAt = now;
            LockKillerService.addLog("管理员停用页：已点击确认");
          } else {
            scrollForward(root);
          }
        }
      }
    } catch (Throwable ignored) {
    }
  }

  private static void finishAdmin() {
    adminGen++;
    Context c = pendingCtx;
    pendingPkg = null;
    pendingCtx = null;
    pendingContinue = false;
    pendingManual = false;
    String next = null;
    synchronized (ADMIN_QUEUE) { next = ADMIN_QUEUE.pollFirst(); }
    boolean man = next != null && MANUAL_PKGS.remove(next);
    if (next != null && c != null) request(c, next, man);
  }

  public static boolean handleEvent(LockKillerService svc, AccessibilityEvent e) {
    final String pkg = pendingPkg;
    if (pkg == null || svc == null || e == null) return false;
    if (System.currentTimeMillis() - startedAt > 12000L) return false;
    CharSequence pn = e.getPackageName();
    if (!isTargetWindowPkg(pn)) return false;
    final int myGen = adminGen;
    H.post(
        new Runnable() {
          public void run() {
            if (myGen == adminGen && pkg.equals(pendingPkg)) {
              LockKillerService s = LockKillerService.instance;
              if (s != null) tryStep(s, pkg);
            }
          }
        });
    return true;
  }

  private static boolean scrollForward(AccessibilityNodeInfo root) {
    try {
      if (root == null) return false;
      if (root.isScrollable()
          && root.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
      java.util.ArrayDeque<AccessibilityNodeInfo> q = new java.util.ArrayDeque<>();
      q.add(root);
      int n = 0;
      while (!q.isEmpty() && n++ < 800) {
        AccessibilityNodeInfo x = q.removeFirst();
        if (x == null) continue;
        if (x.isScrollable()
            && x.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
        for (int i = 0; i < x.getChildCount(); i++) {
          AccessibilityNodeInfo ch = x.getChild(i);
          if (ch != null) q.add(ch);
        }
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  private static boolean clickInner(AccessibilityNodeInfo root, String... texts) {
    try {
      for (String t : texts) {
        java.util.List<AccessibilityNodeInfo> ns = root.findAccessibilityNodeInfosByText(t);
        if (ns == null) continue;
        for (AccessibilityNodeInfo n : ns) {
          if (n == null) continue;
          AccessibilityNodeInfo c = n;
          while (c != null && !c.isClickable()) c = c.getParent();
          if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
          if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  /** 与 A11yUninstaller 共用一把锁 */
  private static boolean click(AccessibilityNodeInfo root, String... texts) {
    synchronized (A11yUninstaller.CLICK_LOCK) {
      return clickInner(root, texts);
    }
  }
}
