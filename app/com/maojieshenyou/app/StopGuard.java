package com.maojieshenyou.app;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import com.maojieshenyou.app.defense.CounterStrike;
import com.maojieshenyou.app.defense.EvidenceLog;
import com.maojieshenyou.app.defense.SelfHeal;
import java.util.List;

/**
 * v4.40：自保哨兵。 1) 无障碍层监听"卸载/强制停止本应用"的系统界面 → 自动点取消 + 立即弹面板； 2) 启动时读取
 * ApplicationExitInfo，检测"被外部停止/强杀"的历史； 3) 无障碍被解绑 → 证据 + 自愈 + 下次连接弹面板； 4) 有 shell 时对可疑前台执行即时反击（通过
 * CounterStrike）。
 */
public final class StopGuard {
  private static final String TAG = "LKKiller";
  private static final String PREFS = "lk_defense";
  private static final String KEY_PENDING = "pending_stop_alert";
  private static final String KEY_PENDING_AT = "pending_stop_alert_at";
  private static final String KEY_EXIT_TS = "last_exit_ts";
  private static final String KEY_BASELINE = "exit_baseline_done";

  private static volatile long lastAlertAt = 0L;
  private static volatile String lastAlertKey = null;

  private StopGuard() {}

  // ===================== 1. 系统界面拦截 =====================

  public static void onA11yEvent(final LockKillerService svc, AccessibilityEvent e) {
    try {
      if (svc == null || e == null) {
        return;
      }
      int type = e.getEventType();
      if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
          && type != AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
        return;
      }
      CharSequence pn = e.getPackageName();
      if (pn == null) {
        return;
      }
      String p = pn.toString();
      boolean sys =
          p.equals("com.android.settings")
              || p.equals("com.miui.securitycenter")
              || p.equals("com.google.android.packageinstaller")
              || p.contains("packageinstaller");
      if (!sys) {
        return;
      }
      AccessibilityNodeInfo root = svc.getRootInActiveWindow();
      if (root == null) {
        return;
      }
      AccessibilityNodeInfo dialog = findDialogRoot(root);
      AccessibilityNodeInfo scope = dialog != null ? dialog : root;
      String flat = flatten(scope, 0);
      if (flat == null || flat.isEmpty()) {
        return;
      }
      String me = svc.getPackageName();
      String label = appLabel(svc);
      // v4.48：有对话框时必须在对话框内出现我方包名/名称；无对话框的整页匹配只认包名（避免设置页列表误判）
      boolean mentionsUs =
          flat.contains(me)
              || (dialog != null
                  && (flat.contains("神游安全") || (label != null && flat.contains(label))));
      if (!mentionsUs) {
        return;
      }
      boolean stopAction =
          flat.contains("卸载")
              || flat.contains("强制停止")
              || flat.contains("停用")
              || flat.contains("清除数据")
              || flat.contains("Uninstall")
              || flat.contains("Force stop");
      if (!stopAction) {
        return;
      }
      boolean hasCancel =
          flat.contains("取消")
              || flat.contains("Cancel")
              || flat.contains("button2")
              || flat.contains("关闭");
      boolean cancelled = hasCancel && clickCancel(scope);
      String suspect = svc.lastForegroundPkg();
      if (suspect != null && (suspect.equals(me) || CounterStrike.isExempt(svc, suspect))) {
        suspect = null;
      }
      long now = System.currentTimeMillis();
      String key = p + "|" + cancelled + "|" + (flat.length() > 80 ? flat.substring(0, 80) : flat);
      if (now - lastAlertAt < 2500L && key.equals(lastAlertKey)) {
        return;
      }
      lastAlertAt = now;
      lastAlertKey = key;
      String body =
          (cancelled ? "已自动取消系统卸载/强停确认框。" : "系统界面出现卸载/强制停止操作，但未发现可点的取消按钮。")
              + (suspect == null ? "" : "\n可疑前台：" + suspect);
      svc.showStopGuardPanel("检测到有人正在停止神游安全", body, suspect);
      EvidenceLog.action(
          svc,
          me,
          CounterStrike.L1,
          "拦截停止本应用的行为（cancelled=" + cancelled + "）",
          "stop-guard",
          cancelled);
      if (suspect != null && Shell.available() && ResponseMode.mode(svc) >= ResponseMode.DEFEND) {
        try {
          CounterStrike.respond(svc, suspect, CounterStrike.L2, "检测到其试图停止神游安全（stop-guard）");
        } catch (Throwable ignored) {
        }
      }
    } catch (Throwable t) {
      Log.w(TAG, "StopGuard.onA11yEvent: " + t);
    }
  }

  // ===================== 2. 进程异常退出 =====================

  public static void checkExitReasons(Context c) {
    if (c == null || Build.VERSION.SDK_INT < 30) {
      return;
    }
    try {
      ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
      if (am == null) {
        return;
      }
      List<ApplicationExitInfo> list =
          am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 10);
      if (list == null || list.isEmpty()) {
        return;
      }
      SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
      boolean baselineDone = sp.getBoolean(KEY_BASELINE, false);
      long lastTs = sp.getLong(KEY_EXIT_TS, 0L);
      long newest = lastTs;
      String bad = null;
      long badTs = 0L;
      for (ApplicationExitInfo info : list) {
        long ts = info.getTimestamp();
        if (ts > newest) {
          newest = ts;
        }
        if (ts <= lastTs || ts <= 0) {
          continue;
        }
        int reason = info.getReason();
        String desc = info.getDescription() == null ? "" : info.getDescription();
        // v4.86：只有“带 from process 的 FORCE STOP”才视为外部攻击；
        // 系统清后台/低内存/用户停止/崩溃/ANR 只记日志，不再弹“被外部停止”。
        // 外部 force-stop 通常上报 REASON_USER_REQUESTED(10)，描述里带 from process
        boolean suspicious =
            reason == ApplicationExitInfo.REASON_USER_REQUESTED && desc.contains("from process:");
        String lower = desc.toLowerCase();
        if (lower.contains("package") || lower.contains("install") || lower.contains("update")) {
          suspicious = false;
        }
        if (suspicious && bad == null) {
          bad = "reason=" + reason + " desc=" + desc;
          badTs = ts;
        }
      }
      sp.edit().putLong(KEY_EXIT_TS, newest).apply();
      if (!baselineDone) {
        // 第一次运行只建立基线，避免把历史旧账当成本次攻击
        sp.edit().putBoolean(KEY_BASELINE, true).apply();
        return;
      }
      if (bad != null) {
        Log.i(TAG, "检测到外部停止: " + bad + " ts=" + badTs);
        EvidenceLog.action(c, c.getPackageName(), CounterStrike.L1, "检测到本应用被外部停止/强杀", bad, true);
        sp.edit()
            .putString(KEY_PENDING, "时间：" + bad)
            .putLong(KEY_PENDING_AT, System.currentTimeMillis())
            .apply();
      }
    } catch (Throwable t) {
      Log.w(TAG, "checkExitReasons: " + t);
    }
  }

  public static String consumePendingExitAlert(Context c) {
    try {
      SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
      String s = sp.getString(KEY_PENDING, null);
      if (s == null) {
        return null;
      }
      long at = sp.getLong(KEY_PENDING_AT, 0L);
      sp.edit().remove(KEY_PENDING).remove(KEY_PENDING_AT).apply();
      // v4.86：超过 10 分钟或旧版本没有时间戳的残留，不再弹面板
      if (at <= 0L || System.currentTimeMillis() - at > 600000L) {
        return null;
      }
      return s;
    } catch (Throwable t) {
      return null;
    }
  }

  // ===================== 3. 无障碍被解绑 =====================

  public static void onA11yUnbind(final LockKillerService svc) {
    try {
      final Context c = svc.getApplicationContext();
      String suspect = null;
      try {
        suspect = svc.lastForegroundPkg();
      } catch (Throwable ignored) {
      }
      boolean external =
          suspect != null
              && !svc.isSafe(suspect)
              && !CounterStrike.isExempt(svc, suspect)
              && (VirusDb.isKnownVirus(suspect) || Risks.accessibilityCapable(c).contains(suspect));
      EvidenceLog.action(
          c,
          c.getPackageName(),
          CounterStrike.L1,
          external ? "无障碍被解绑，可疑前台=" + suspect : "无障碍被系统解绑（非外部攻击）",
          "a11y-unbind",
          false);
      if (external) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PENDING, "无障碍服务被外部解绑，可疑应用：" + suspect)
            .putLong(KEY_PENDING_AT, System.currentTimeMillis())
            .apply();
      }
      Bg.run("lk-stopguard-heal", 
              new Runnable() {
                public void run() {
                  try {
                    Thread.sleep(1500L);
                    SelfHeal.heal(c);
                  } catch (Throwable ignored) {
                  }
                }
              });
    } catch (Throwable ignored) {
    }
  }

  // ===================== 工具 =====================

  /** v4.48：找到真正的对话框容器（从取消按钮向上爬 3 层），避免把整页列表当成停止操作 */
  private static AccessibilityNodeInfo findDialogRoot(AccessibilityNodeInfo root) {
    if (root == null) {
      return null;
    }
    AccessibilityNodeInfo btn = null;
    try {
      List<AccessibilityNodeInfo> list = root.findAccessibilityNodeInfosByText("取消");
      if (list != null && !list.isEmpty()) {
        btn = list.get(0);
      }
    } catch (Throwable ignored) {
    }
    if (btn == null) {
      try {
        List<AccessibilityNodeInfo> list =
            root.findAccessibilityNodeInfosByViewId("android:id/button2");
        if (list != null && !list.isEmpty()) {
          btn = list.get(0);
        }
      } catch (Throwable ignored) {
      }
    }
    if (btn == null) {
      return null;
    }
    AccessibilityNodeInfo p = btn;
    for (int i = 0; i < 3 && p.getParent() != null; i++) {
      p = p.getParent();
    }
    return p;
  }

  private static boolean clickCancel(AccessibilityNodeInfo root) {
    String[] texts = {"取消", "Cancel", "否", "关闭"};
    for (String t : texts) {
      try {
        List<AccessibilityNodeInfo> list = root.findAccessibilityNodeInfosByText(t);
        if (list == null) {
          continue;
        }
        for (AccessibilityNodeInfo n : list) {
          CharSequence tx = n.getText();
          if (tx == null || !t.equals(tx.toString())) {
            continue;
          }
          AccessibilityNodeInfo c = n;
          while (c != null && !c.isClickable()) {
            c = c.getParent();
          }
          if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true;
          }
          if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true;
          }
        }
      } catch (Throwable ignored) {
      }
    }
    try {
      List<AccessibilityNodeInfo> list =
          root.findAccessibilityNodeInfosByViewId("android:id/button2");
      if (list != null) {
        for (AccessibilityNodeInfo n : list) {
          if (n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true;
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  private static String flatten(AccessibilityNodeInfo n, int depth) {
    if (n == null || depth > 12) {
      return "";
    }
    StringBuilder sb = new StringBuilder();
    CharSequence t = n.getText();
    if (t != null) {
      sb.append(t).append('\n');
    }
    CharSequence d = n.getContentDescription();
    if (d != null) {
      sb.append(d).append('\n');
    }
    for (int i = 0; i < n.getChildCount(); i++) {
      sb.append(flatten(n.getChild(i), depth + 1));
    }
    return sb.toString();
  }

  private static String appLabel(Context c) {
    try {
      return c.getPackageManager()
          .getApplicationLabel(c.getPackageManager().getApplicationInfo(c.getPackageName(), 0))
          .toString();
    } catch (Throwable t) {
      return "神游安全";
    }
  }
}
