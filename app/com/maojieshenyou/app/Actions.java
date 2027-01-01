package com.maojieshenyou.app;

import android.content.Context;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** 神游安全 · Actions。 */
public final class Actions {
  public static final String DEFAULT =
      "disable_acc,stop,revoke_overlay,remove_home,hammer,disable,uninstall";
  public static final String[] KEYS = {
    "disable_acc",
    "stop",
    "revoke_overlay",
    "remove_home",
    "hammer",
    "disable",
    "clear_data",
    "suspend",
    "enable",
    "uninstall"
  };
  public static final String[] NAMES = {
    "撤销无障碍权限",
    "强制停止",
    "撤销悬浮窗权限",
    "解除桌面(HOME)角色",
    "连续强杀×3（压制守护）",
    "冻结应用（disable-user，可解冻）",
    "清除数据",
    "挂起应用（pm suspend，非冻结）",
    "解冻应用（enable）",
    "卸载应用"
  };
  public static final String[] DESCS = {
    "把它的无障碍服务从系统列表移除，防止它继续锁屏/自动点击",
    "am force-stop，立即杀进程",
    "appops 撤销「显示在其他应用上层」，防止它盖住你的屏幕",
    "如果它把桌面劫持成自己，这步能解掉",
    "连杀 3 次，对付双进程互相拉起的 watchdog",
    "pm disable-user，病毒再也起不来",
    "pm clear，清空它的数据（不可恢复）",
    "pm suspend，系统级挂起（隔离/关停用；不等于冻结）",
    "pm enable，把冻结的应用恢复可用",
    "pm uninstall " + Platform.userArg() + "，彻底移除"
  };

  public static String cmdFor(Context context, String str, String str2) {
    String string;
    str.hashCode();
    switch (str) {
      case "suspend":
        return "pm suspend " + Platform.userArg() + " " + str2;
      case "revoke_overlay":
        return "appops set " + str2 + " SYSTEM_ALERT_WINDOW deny";
      case "enable":
        return "pm enable " + Platform.userArg() + " " + str2;
      case "hammer":
        return "for i in 1 2 3; do am force-stop "
            + str2
            + " 2>/dev/null; for x in $(pidof "
            + str2
            + " 2>/dev/null); do kill -9 $x 2>/dev/null; done; cmd activity force-stop "
            + str2
            + " 2>/dev/null; sleep 0.15; done";
      case "clear_data":
        return "pm clear " + str2;
      case "uninstall":
        return "pm uninstall " + Platform.userArg() + " " + str2;
      case "remove_home":
        return "cmd role remove-role-holder android.app.role.HOME " + str2;
      case "stop":
        return "am force-stop "
            + str2
            + " 2>/dev/null; for x in $(pidof "
            + str2
            + " 2>/dev/null); do kill -9 $x 2>/dev/null; done; cmd activity stop-app "
            + str2
            + " 2>/dev/null";
      case "disable_acc":
        try {
          string =
              Settings.Secure.getString(
                  context.getContentResolver(), "enabled_accessibility_services");
        } catch (Throwable unused) {
          string = null;
        }
        if (string == null || !string.contains(str2)) {
          return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String str3 : string.split(":")) {
          if (!str3.isEmpty()) {
            if (!str3.startsWith(str2 + "/")) {
              if (sb.length() > 0) {
                sb.append(':');
              }
              sb.append(str3);
            }
          }
        }
        return "settings put secure enabled_accessibility_services \"" + ((Object) sb) + "\"";
      case "disable":
        return "pm disable-user " + Platform.userArg() + " " + str2;
      default:
        return null;
    }
  }

  public static String descOf(String str) {
    int i = 0;
    while (true) {
      String[] strArr = KEYS;
      if (i >= strArr.length) {
        return "";
      }
      if (strArr[i].equals(str)) {
        return DESCS[i];
      }
      i++;
    }
  }

  public static List<String> getPipeline(Context context) {
    String string = context.getSharedPreferences("lk_prefs", 0).getString("pipeline", DEFAULT);
    ArrayList arrayList = new ArrayList();
    HashSet hashSet = new HashSet(Arrays.asList(KEYS));
    for (String str : string.split(",")) {
      String strTrim = str.trim();
      if (hashSet.contains(strTrim) && !arrayList.contains(strTrim)) {
        arrayList.add(strTrim);
      }
    }
    if (arrayList.isEmpty()) {
      arrayList.addAll(Arrays.asList(DEFAULT.split(",")));
    }
    return arrayList;
  }

  public static String nameOf(String str) {
    int i = 0;
    while (true) {
      String[] strArr = KEYS;
      if (i >= strArr.length) {
        return str;
      }
      if (strArr[i].equals(str)) {
        return NAMES[i];
      }
      i++;
    }
  }

  public static String preview(Context context) {
    StringBuilder sb = new StringBuilder();
    for (String str : getPipeline(context)) {
      if (sb.length() > 0) {
        sb.append(" → ");
      }
      sb.append(nameOf(str));
    }
    return sb.toString();
  }

  private static boolean isProtectedTarget(Context context, String pkg) {
    if (pkg == null) return true;
    if (com.maojieshenyou.app.Risks.isDailyProtected(context, pkg)) return true;
    try {
      return context
          .getSharedPreferences("lk_prefs", 0)
          .getStringSet("whitelist", new HashSet<String>())
          .contains(pkg);
    } catch (Throwable t) {
      return false;
    }
  }

    /** 按“处置流程编排”依次执行：撤销无障碍 → 强停 → 撤悬浮窗 → 解 HOME → 连杀 → 冻结 → 卸载。 */
public static String runPipeline(Context context, String str) {
    String strCmdFor;
    StringBuilder sb = new StringBuilder();
    for (String str2 : getPipeline(context)) {
      try {
        strCmdFor = cmdFor(context, str2, str);
      } catch (Throwable unused) {
        strCmdFor = null;
      }
      if (strCmdFor == null) {
        LockKillerService.addLog("强杀步骤[" + nameOf(str2) + "]跳过：无适用命令: " + str);
      }
      if (strCmdFor != null) {
        if (isProtectedTarget(context, str)
            && ("uninstall".equals(str2)
                || "clear_data".equals(str2)
                || "disable".equals(str2)
                || "suspend".equals(str2))) {
          LockKillerService.addLog("强杀步骤[" + nameOf(str2) + "]跳过：白名单/系统保护目标 " + str);
          continue;
        }
        if ("uninstall".equals(str2) && !Cap.mustUseA11y(context)) {
          if (!DefenseMode.canAutoUninstall(context)) {
            LockKillerService.addLog("神游/非神罚模式：强杀步骤不自动卸载，转为隔离: " + str);
            IsolationEngine.isolate(context, str, "神游模式隔离");
            sb.append("· 卸载 → 神游模式改为隔离/冻结（不自动卸载）\n");
            continue;
          }
          UninstallFlow.run(context, str, str);
          LockKillerService.addLog("强杀步骤[卸载]交给神罚通用卸载: " + str);
          sb.append("· 卸载 → 已交给神罚通用卸载（正门→L1→L2）\n");
          continue;
        }
        if ("uninstall".equals(str2) && Cap.mustUseA11y(context)) {
          A11yUninstaller.request(context, str);
          LockKillerService.addLog("神陨模式：打开系统卸载框 " + str);
          sb.append("· 卸载 → 已打开系统卸载框（无障碍代点）\n");
          continue;
        }
        LockKillerService.addLog("强杀步骤[" + nameOf(str2) + "]开始: " + str);
        if ("disable".equals(str2)) {
          if (com.maojieshenyou.app.Risks.isDailyProtected(context, str)) {
            sb.append("· 冻结 → 已跳过（系统/日常应用受保护）\n");
            continue;
          }
          SelfGuard.markFrozen(context, str);
        } else if ("enable".equals(str2)) {
          SelfGuard.unmarkFrozen(context, str);
        }
        if ("disable_acc".equals(str2)) {
          try {
            String cur = com.maojieshenyou.app.defense.A11yList.read(context);
            boolean ok =
                com.maojieshenyou.app.defense.A11yList.write(
                    context, com.maojieshenyou.app.defense.A11yList.removePackage(cur, str));
            LockKillerService.addLog(
                "强杀步骤[撤销无障碍]结果: " + (ok ? "已写回" : "无 shell 通道") + " " + str);
            sb.append("· 撤销无障碍 → ").append(ok ? "已写回" : "无 shell 通道").append('\n');
          } catch (Throwable ignored) {}
          continue;
        }
        String strRun = Shell.run(strCmdFor);
        String stepResult = strRun == null ? "" : strRun.trim();
        LockKillerService.addLog(
            "强杀步骤[" + nameOf(str2) + "]结果: " + (stepResult.isEmpty() ? "完成" : stepResult));
        sb.append("· ");
        sb.append(nameOf(str2));
        sb.append(" → ");
        sb.append(stepResult.isEmpty() ? "完成" : stepResult);
        sb.append('\n');
        try {
          Thread.sleep(160L);
        } catch (InterruptedException unused2) {
        }
      }
    }
    if (sb.length() == 0) {
      sb.append("（流程为空或该目标无适用步骤）");
    }
    return sb.toString();
  }

  public static void setPipeline(Context context, List<String> list) {
    StringBuilder sb = new StringBuilder();
    for (String str : list) {
      if (sb.length() > 0) {
        sb.append(',');
      }
      sb.append(str);
    }
    context.getSharedPreferences("lk_prefs", 0).edit().putString("pipeline", sb.toString()).apply();
  }
}
