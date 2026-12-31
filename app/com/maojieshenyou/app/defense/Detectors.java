package com.maojieshenyou.app.defense;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.text.TextUtils;
import com.maojieshenyou.app.LockKillerService;
import com.maojieshenyou.app.Risks;
import com.maojieshenyou.app.Shell;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 检测器集合：负责“把世界翻译成 Signal”，不负责决策与动手。
 *
 * <p>分工： - 硬证据类（A）：logcat 取证、我们的无障碍/悬浮窗是否被动过； - 行为类（B）：新装包画像、可疑无障碍服务新增、悬浮窗/前台劫持； - 环境类（C）：settings
 * 篡改、锁屏异常； - 健康类（D）：心跳断、签名校验失败。
 *
 * <p>所有采集都跑在后台线程（DefenseRuntime 调度），不要在主线程里做 shell/IO。
 */
public final class Detectors {

  private static final String TAG = "LKKiller";

  private Detectors() {}

  // ===================== A. 硬证据：logcat =====================

  /** 扫最近日志，找“谁在动我们”。 参考现有 AttackGuard.scanAndStrike 的 grep，但这里只产出信号，不动手。 */
  public static List<Signal> fromLogcat(Context c) {
    List<Signal> out = new ArrayList<Signal>();
    if (!Shell.available()) {
      return out;
    }
    String me = c.getPackageName();
    try {
      String logs =
          Shell.run(
              "logcat -d -t 2000 2>/dev/null | grep -E "
                  + "'Force stopping "
                  + me
                  + "|Killing [0-9]+:"
                  + me
                  + "|pm disable.*"
                  + me
                  + "|disabled.*"
                  + me
                  + "' | tail -20");
      if (logs == null || logs.trim().isEmpty()) {
        return out;
      }
      Set<String> pids = new HashSet<String>();
      for (String line : logs.split("\n")) {
        if (line.trim().isEmpty()) {
          continue;
        }
        // 记一下原始证据（截断，避免隐私）
        String ev = line.length() > 160 ? line.substring(0, 160) : line;
        int idx = line.indexOf("from process:");
        if (idx > 0) {
          String num =
              line.substring(idx + "from process:".length()).replaceAll("[^0-9].*$", "").trim();
          if (!num.isEmpty()) {
            pids.add(num);
          }
        }
        // 先按“未知行为”占位，等 pid 翻译成包名后再精确归属
        if (!pids.isEmpty()) {
          continue;
        }
        out.add(new Signal(Signal.Type.LOG_FORCE_STOP_US, null, ev));
      }
      if (pids.isEmpty()) {
        return out;
      }
      String ps = Shell.run("ps -A -o PID,NAME");
      if (ps != null) {
        for (String pid : pids) {
          String pkg = pidToPackage(ps, pid);
          if (!TextUtils.isEmpty(pkg) && !isExempt(c, pkg)) {
            out.add(
                new Signal(Signal.Type.LOG_KILL_US, pkg, "pid=" + pid + " 对我们执行了 kill/force-stop"));
          }
        }
      }
    } catch (Throwable t) {
      android.util.Log.w(TAG, "fromLogcat 失败: " + t);
    }
    return out;
  }

  private static String pidToPackage(String ps, String pid) {
    for (String line : ps.split("\n")) {
      String t = line.trim();
      if (t.startsWith(pid + " ") || t.startsWith(pid + "\t")) {
        String[] parts = t.split("\\s+");
        if (parts.length >= 2) {
          return parts[1];
        }
      }
    }
    return null;
  }

  // ===================== A. 硬证据：我们的组件被动 =====================

  /** 我们的无障碍服务还在吗？ */
  public static Signal checkOurA11y(Context c) {
    String me = c.getPackageName();
    String comp = A11yList.canonical(c);
    try {
      String enabled = A11yList.read(c);
      // v4.18：两种写法都认（全限定 / 简称），避免把系统规范化后的值当成“被摘”
      boolean ours = A11yList.containsOurs(c, enabled);
      if (!ours && SelfFlag.recentRepair(c)) {
        return null; // 我们自己在重配，别自己打自己
      }
      if (!ours) {
        return new Signal(
            Signal.Type.A11Y_DISABLED_US,
            null,
            "enabled_accessibility_services 中已无 " + comp + "（原始值=" + enabled + "）");
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  /** 悬浮窗权限被撤了吗？（可能被 appops 干掉） */
  public static Signal checkOurOverlay(Context c) {
    try {
      if (android.os.Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(c)) {
        return new Signal(Signal.Type.OVERLAY_REVOKED_US, null, "SYSTEM_ALERT_WINDOW 被拒绝");
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  /** 我们是不是被杀过（心跳断档）/被 suspend */
  public static List<Signal> checkSelfState(Context c) {
    List<Signal> out = new ArrayList<Signal>();
    try {
      long now = System.currentTimeMillis();
      android.content.SharedPreferences sp =
          c.getSharedPreferences("lk_defense", Context.MODE_PRIVATE);
      long last = sp.getLong("heartbeat", 0L);
      long gap = now - last;
      if (last > 0 && gap > 10 * 60 * 1000L) {
        out.add(
            new Signal(
                Signal.Type.PROCESS_KILLED_US, null, "心跳中断 " + (gap / 1000) + "s（疑似被强杀/冻结）"));
      }
      sp.edit().putLong("heartbeat", now).apply();
    } catch (Throwable ignored) {
    }
    return out;
  }

  // ===================== B. 行为：新装包画像 =====================

  public enum PkgKind {
    ADDED,
    REPLACED,
    REMOVED
  }

  public static Signal onPackageChanged(Context c, String pkg, PkgKind kind) {
    if (kind == PkgKind.REMOVED || isExempt(c, pkg)) {
      return null;
    }
    try {
      PackageManager pm = c.getPackageManager();
      Set<String> acc = Risks.accessibilityPackages(c);
      int uid = Risks.uid(pm, pkg);
      boolean a11y = acc.contains(pkg);
      boolean overlay = Risks.hasOverlay(c, pkg, uid);
      boolean install = Risks.hasPermission(pm, pkg, "android.permission.REQUEST_INSTALL_PACKAGES");
      boolean admin = Risks.hasPermission(pm, pkg, "android.permission.BIND_DEVICE_ADMIN");
      // 锁机病毒核心组合：无障碍 + 悬浮窗/安装包（±设备管理器）
      int hits = 0;
      if (a11y) hits++;
      if (overlay) hits++;
      if (install) hits++;
      if (admin) hits++;
      if (hits >= 2 && (a11y || admin)) {
        return new Signal(
            Signal.Type.NEW_SUSPICIOUS_PKG,
            pkg,
            "权限组合异常 a11y="
                + a11y
                + " overlay="
                + overlay
                + " install="
                + install
                + " admin="
                + admin);
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  /** 有没有“新的、不认识的无障碍服务”被开启（可能的锁机病毒/监控木马） */
  public static List<Signal> scanEnabledA11y(Context c) {
    List<Signal> out = new ArrayList<Signal>();
    try {
      String enabled =
          Settings.Secure.getString(
              c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
      if (enabled == null) {
        return out;
      }
      Set<String> known =
          c.getSharedPreferences("lk_defense", Context.MODE_PRIVATE)
              .getStringSet("known_a11y", new HashSet<String>());
      Set<String> now = new HashSet<String>();
      for (String s : enabled.split(":")) {
        if (s.trim().isEmpty()) {
          continue;
        }
        now.add(s.trim());
        if (!known.contains(s.trim()) && !s.contains(c.getPackageName())) {
          out.add(new Signal(Signal.Type.A11Y_SERVICE_ADDED_UNKNOWN, null, "新启用的无障碍服务: " + s));
        }
      }
      c.getSharedPreferences("lk_defense", Context.MODE_PRIVATE)
          .edit()
          .putStringSet("known_a11y", now)
          .apply();
    } catch (Throwable ignored) {
    }
    return out;
  }

  // ===================== B. 行为：悬浮窗/前台/锁屏 =====================

  /** 从无障碍窗口快照里找“全屏遮盖型悬浮窗”。 注意：Android 11+ 只能看到本身可交互的窗口，属尽力而为的启发式。 */
  public static Signal probeOverlayAttack(LockKillerService svc) {
    try {
      if (svc == null || android.os.Build.VERSION.SDK_INT < 21) {
        return null;
      }
      //       且 bounds 接近全屏、且包名不是自己/系统 UI 的窗口
    } catch (Throwable ignored) {
    }
    return null;
  }

  /** 锁屏劫持：屏幕已锁，但前台包不是系统 UI/桌面 */
  public static Signal probeLockscreenHijack(Context c, String fgPkg, boolean keyguardLocked) {
    if (!keyguardLocked || TextUtils.isEmpty(fgPkg)) {
      return null;
    }
    if (fgPkg.equals("com.android.systemui")
        || fgPkg.equals("com.miui.home")
        || fgPkg.equals(c.getPackageName())
        || isExempt(c, fgPkg)) {
      return null;
    }
    return new Signal(Signal.Type.LOCKSCREEN_HIJACK, fgPkg, "屏幕已锁定但前台是 " + fgPkg + "（疑似锁屏伪装/锁机）");
  }

  // ===================== C. 环境：settings 篡改 =====================

  public static List<Signal> checkSettingsTamper(Context c) {
    List<Signal> out = new ArrayList<Signal>();
    try {
      android.content.SharedPreferences sp =
          c.getSharedPreferences("lk_defense", Context.MODE_PRIVATE);
      android.content.SharedPreferences.Editor ed = sp.edit();

      String a11y =
          Settings.Secure.getString(
              c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
      String baseA11y = sp.getString("base_a11y", null);
      // 只有当“我方组件从列表里消失”才算篡改；用户开关其它无障碍属正常操作
      if (baseA11y != null
          && a11y != null
          && A11yList.containsOurs(c, baseA11y)
          && !A11yList.containsOurs(c, a11y)
          && !SelfFlag.recentRepair(c)) {
        out.add(new Signal(Signal.Type.SETTINGS_TAMPER, null, "我方无障碍组件被摘除（可能与攻击有关）"));
      }
      if (a11y != null && A11yList.containsOurs(c, a11y)) {
        ed.putString("base_a11y", a11y);
      }

      int adb = Settings.Global.getInt(c.getContentResolver(), Settings.Global.ADB_ENABLED, 0);
      Integer baseAdb = sp.getInt("base_adb", -1);
      if (baseAdb == -1) {
        ed.putInt("base_adb", adb);
      } else if (baseAdb != adb && !SelfFlag.recentRepair(c)) {
        out.add(
            new Signal(Signal.Type.ROOT_ENV_CHANGED, null, "ADB 开关被改动: " + baseAdb + " -> " + adb));
      }

      ed.apply();
    } catch (Throwable ignored) {
    }
    return out;
  }

  // ===================== D. 自身完整性 =====================

  public static Signal checkIntegrity(Context c) {
    try {
      //       不一致说明被重打包（应直接进入高等级处置：锁界面+提示）
      String expect = SelfFlag.expectedSignature(c);
      if (expect == null) {
        return null;
      }
      String actual = SelfFlag.currentSignature(c);
      if (actual != null && !expect.equalsIgnoreCase(actual)) {
        return new Signal(Signal.Type.SELF_INTEGRITY_FAIL, null, "签名不一致，疑似被重打包");
      }
    } catch (Throwable ignored) {
    }
    return null;
  }

  // ===================== 公共判定 =====================

  /** 永不处置：自己、系统应用、桌面、Root/Shizuku 桥 */
  public static boolean isExempt(Context c, String pkg) {
    if (pkg == null || pkg.isEmpty()) {
      return true;
    }
    if (pkg.equals(c.getPackageName())) {
      return true;
    }
    String[] always = {
      "android",
      "com.android.systemui",
      "com.android.settings",
      "com.android.shell",
      "com.android.providers.settings",
      "com.miui.home",
      "com.android.phone",
      "com.google.android.gms",
      "com.dsh.client",
      "com.dsharnessmobile.shell",
      "com.local.deepseekshell.offline",
      "com.deepseek.chat",
      "moe.shizuku.privileged.api",
      "me.weishu.kernelsu"
    };
    for (String s : always) {
      if (s.equals(pkg)) {
        return true;
      }
    }
    for (String s : com.maojieshenyou.app.RootEnv.managerPackages()) {
      if (s.equals(pkg)) {
        return true;
      }
    }
    try {
      if (com.maojieshenyou.app.Whitelist.isProtected(c, pkg)) return true;
    } catch (Throwable ignored) {}
    try {
      ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
      // 系统应用不处置（误伤会直接让手机不可用）；但可更新的系统应用除外
      return (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
          && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
    } catch (Throwable ignored) {
    }
    return false;
  }
}
