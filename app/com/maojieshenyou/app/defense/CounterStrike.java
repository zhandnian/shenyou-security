package com.maojieshenyou.app.defense;

import com.maojieshenyou.app.Platform;
import com.maojieshenyou.app.Bg;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import com.maojieshenyou.app.LockKillerService;
import com.maojieshenyou.app.PunishJudge;
import com.maojieshenyou.app.ResponseMode;
import com.maojieshenyou.app.Shell;
import com.maojieshenyou.app.Shield;
import com.maojieshenyou.app.Quarantine;
import com.maojieshenyou.app.SelfGuard;

/**
 * 反打执行器（Counter-Strike v2）。
 *
 * <p>设计目标：被攻击时“不解释、先出手”，并且只打有证据的对手。
 *
 * <p>分级（自动链只走到 L3，卸载永远交给用户确认）： L1 止血（免权限，同步，<200ms）：踢前台 + 全屏遮蔽 + 杀后台 —— 防止对方继续盖住屏幕 L2
 * 缴械（root/Shizuku）：撤对方无障碍 + 撤悬浮窗 + force-stop —— 断掉对方继续打我们的能力 L3 关停（root/Shizuku）：pm disable-user（第
 * 2 次证据后升级，可 enable 回滚） L4 拔除：引导用户卸载（不在自动链里）
 *
 * <p>另外提供： muzzle() 只缴械不关停 —— 用于“高能力对手还没动手”的预防性处置 undo() 撤销 L2/L3，被误伤的应用可以一键恢复 escalate() 证据累计：第一次
 * L2，第二次起 L3（有冷却，防止刷动作）
 *
 * <p>铁律： 1) 系统应用、桌面、SystemUI、自己、Shizuku/Root 宿主 ID 永不处置； 2) 白名单在“攻击我们”时不豁免（先移出白名单再处置，沿用 AttackGuard
 * 原则）； 3) 每个动作都写 EvidenceLog，可追溯、可回滚； 4) 不删对方数据、不做破坏性操作，最多 disable（可 enable 恢复）。
 */
public final class CounterStrike {

  private static final String TAG = "LKKiller";
  private static final String PREFS = "lk_defense";
  private static final String CHANNEL = "lk_defense";

  public static final int L0 = 0;
  public static final int L1 = 1;
  public static final int L2 = 2; // 缴械
  public static final int L3 = 3; // 关停
  public static final int L4 = 4; // 拔除（需用户确认）

  /** 单包动作冷却（毫秒），防止 a11y 事件风暴时刷动作 */
  private static final long COOLDOWN = 4000L;

  private CounterStrike() {}

  // ===================== 对外 API =====================

  /**
   * 主入口：按级别反打。
   *
   * @param level 建议直接传 L2；L1 会先同步执行
   */
  public static void respond(
      final Context c, final String pkg, final int level, final String reason) {
    strike(c, pkg, level, reason);
  }

  /** 包名合法性：只允许标准 Android 包名字符，防止 logcat/ps 内容注入 shell 命令 */
  public static boolean validPkg(String pkg) {
    if (pkg == null) {
      return false;
    }
    String p = pkg.trim();
    return p.length() > 1
        && p.length() <= 180
        && p.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");
  }

  private static String sq(String pkg) {
    return "'" + pkg + "'";
  }

  public static void strike(final Context c, final String pkg, int level, final String reason) {
    if (c == null || pkg == null || pkg.isEmpty() || !validPkg(pkg) || isExempt(c, pkg)) {
      return;
    }
    if (!allow(pkg)) {
      return;
    }
    // v4.27 响应策略：0=仅记录；1=防守（最多 L2 撤权/强停，不 disable/卸载）；2=反制（允许 L3/L4）
    int rmode = ResponseMode.mode(c);
    boolean autoUninstall = com.maojieshenyou.app.DefenseMode.canAutoUninstall(c);
    if (!autoUninstall && rmode >= ResponseMode.AUTO_UNINSTALL) rmode = ResponseMode.COUNTER;
    if (rmode == ResponseMode.RECORD) {
      EvidenceLog.action(c, pkg, L0, "仅记录模式：跳过自动处置（" + reason + "）", "report-only", false);
      return;
    }
    if (rmode < ResponseMode.COUNTER) {
      level = Math.min(level, L2);
    } else if (rmode >= ResponseMode.AUTO_UNINSTALL) {
      level = L4;
    }
    // 神罚模式：先过识别系统（防误伤）；未确认的降级为隔离/缴械，不自动卸载
    if (rmode >= ResponseMode.AUTO_UNINSTALL) {
      PunishJudge.Decision pj = PunishJudge.judge(c, pkg, reason == null ? "counter" : reason);
      if (!pj.allow) {
        LockKillerService.addLog(
            "神罚识别[" + reason + "]：" + pj.reason + " → 先隔离/缴械，不自动卸载: " + pkg);
        autoUninstall = false;
        rmode = ResponseMode.COUNTER;
        level = Math.min(level, L3);
      }
    }
    // 神罚模式：识别通过后第一动作就是卸载，不再先撤无障碍/悬浮窗
    if (rmode >= ResponseMode.AUTO_UNINSTALL) {
      final String why = reason;
      Bg.run("lk-auto-uninstall", 
              new Runnable() {
                public void run() {
                  try {
                    StringBuilder done = new StringBuilder();
                    int ur = uninstallNow(c, pkg, done);
                    boolean ok = ur == com.maojieshenyou.app.UninstallFlow.UNINSTALLED
                        || ur == com.maojieshenyou.app.UninstallFlow.PENDING_REBOOT;
                    EvidenceLog.action(c, pkg, L4, why, done.toString(), ok);
                    if (ur == com.maojieshenyou.app.UninstallFlow.UNINSTALLED
                        || ur == com.maojieshenyou.app.UninstallFlow.PENDING_REBOOT) {
                      EvidenceLog.snapshotApk(c, pkg);
                    }
                    if (ur == com.maojieshenyou.app.UninstallFlow.UNINSTALLED) {
                      notifyUser(c, "已自动卸载危险应用：" + pkg, done.toString());
                    } else if (ur == com.maojieshenyou.app.UninstallFlow.PENDING_REBOOT) {
                      notifyUser(c, "已清除危险应用，待重启完成：" + pkg, done.toString());
                    } else if (ur == com.maojieshenyou.app.UninstallFlow.ISOLATED) {
                      notifyUser(c, "危险应用无法卸载，已隔离/停用：" + pkg, done.toString());
                    } else if (ur == com.maojieshenyou.app.UninstallFlow.FROZEN) {
                      notifyUser(c, "危险应用无法卸载，已冻结/停用：" + pkg, done.toString());
                    } else {
                      notifyUser(c, "自动卸载未完成：" + pkg, done.toString());
                    }
                  } catch (Throwable t) {
                    EvidenceLog.action(c, pkg, L4, why, "auto-uninstall 异常: " + t, false);
                  }
                }
              });
      return;
    }
    // ① L1 必须在事件回调线程里同步做，不能等后台线程
    if (level >= L1) {
      quickContain(c, pkg);
    }
    // 只要求止血（L1）时，不升级到缴械
    if (level <= L1) {
      EvidenceLog.action(c, pkg, L1, reason, "contain-only", true);
      return;
    }
    final int lv = Math.max(level, L2);
    final boolean doAutoUninstall = autoUninstall;
    Bg.run("lk-counter", 
            new Runnable() {
              public void run() {
                try {
                  StringBuilder done = new StringBuilder();
                  boolean ok = lv >= L2 && disarm(c, pkg, done);
                  if (lv >= L3) {
                    ok |= disable(c, pkg, done);
                  }
                  if (lv >= L4) {
                    if (doAutoUninstall) {
                      int ur = uninstallNow(c, pkg, done);
                      ok |= (ur == com.maojieshenyou.app.UninstallFlow.UNINSTALLED
                          || ur == com.maojieshenyou.app.UninstallFlow.PENDING_REBOOT);
                    } else if (com.maojieshenyou.app.DefenseMode.get(c) != com.maojieshenyou.app.DefenseMode.DEATH) {
                      com.maojieshenyou.app.Quarantine.apply(c, pkg, "自动反制");
                      done.append("quarantine;");
                    } else {
                      promptUninstall(c, pkg, done);
                    }
                  }
                  EvidenceLog.action(c, pkg, lv, reason, done.toString(), ok);
                  LockKillerService.addLog("反制 L" + lv + " " + pkg + "：" + done);
                  if (lv >= L2) {
                    EvidenceLog.snapshotApk(c, pkg);
                  }
                  notifyUser(c, "已反制攻击应用：" + pkg, "L" + lv + " " + done + "（可在日志页撤销）");
                } catch (Throwable t) {
                  EvidenceLog.action(c, pkg, lv, reason, "异常: " + t, false);
                }
              }
            });
  }

  /** 预防性缴械：只撤对方 a11y + 悬浮窗 + force-stop，不禁用、不卸载。 用于“高能力对手（root/Stellar/ADB/KPM）还没动手，但已经进入高危名单”。 */
  public static void muzzle(final Context c, final String pkg) {
    if (c == null || pkg == null || !validPkg(pkg) || isExempt(c, pkg)) {
      return;
    }
    if (ResponseMode.mode(c) == ResponseMode.RECORD) {
      EvidenceLog.action(c, pkg, L0, "仅记录模式：跳过预防性缴械", "report-only", false);
      return;
    }
    Bg.run("lk-muzzle", 
            new Runnable() {
              public void run() {
                try {
                  StringBuilder done = new StringBuilder();
                  boolean ok = disarm(c, pkg, done);
                  EvidenceLog.action(c, pkg, L2, "预防性缴械（高能力对手）", done.toString(), ok);
                } catch (Throwable ignored) {
                }
              }
            });
  }

  /** 证据累计式反打：第一次缴械，第二次起关停。 供 AttackGuard2 / SentinelV3 的 Java 侧轮询调用。 */
  public static void escalate(Context c, String pkg, String evidence) {
    if (c == null || pkg == null || pkg.isEmpty() || !validPkg(pkg) || isExempt(c, pkg)) {
      return;
    }
    int rmode = ResponseMode.mode(c);
    if (rmode == ResponseMode.RECORD) {
      EvidenceLog.signal(c, new Signal(Signal.Type.LOG_KILL_US, pkg, evidence));
      EvidenceLog.action(c, pkg, L0, "仅记录模式：跳过升级处置", "report-only", false);
      return;
    }
    int n = bumpStrike(c, pkg);
    int level = (rmode >= ResponseMode.COUNTER && n >= 2) ? L3 : L2;
    EvidenceLog.signal(c, new Signal(Signal.Type.LOG_KILL_US, pkg, evidence));
    strike(c, pkg, level, "第 " + n + " 次证据：" + evidence);
  }

  /** 仅上报：写证据 + 通知用户，不执行任何自动处置。 用于 logcat 这类“任何应用都能写”的证据源（pid / 包名映射均可被伪造）。 */
  public static void report(Context c, String pkg, String evidence) {
    if (c == null || pkg == null || pkg.isEmpty() || !validPkg(pkg) || isExempt(c, pkg)) {
      return;
    }
    EvidenceLog.signal(c, new Signal(Signal.Type.LOG_KILL_US, pkg, evidence));
    EvidenceLog.action(c, pkg, L0, "检测到可疑攻击证据（仅上报，需用户确认处置）", "report-only", false);
    notifyUser(c, "疑似攻击应用：" + pkg, "已记录证据，未自动处置；请打开 App 查看并决定");
  }

  /** 用户一键撤销（通知/日志页调用）：把 disable/a11y/overlay 恢复 */
  public static void undo(final Context c, final String pkg) {
    if (c == null || pkg == null || !validPkg(pkg)) {
      return;
    }
    Bg.run("lk-undo", 
            new Runnable() {
              public void run() {
                try {
                  if (Shell.available()) {
                    Shell.run(
                        "pm enable " + com.maojieshenyou.app.Platform.userArg() + " "
                            + sq(pkg)
                            + "; pm unsuspend " + com.maojieshenyou.app.Platform.userArg() + " "
                            + sq(pkg)
                            + "; appops set "
                            + sq(pkg)
                            + " SYSTEM_ALERT_WINDOW allow");
                    // 撤销 L2 的断网限制，否则“撤销处置”后对方永久没有后台网络
                    String uid = Shell.run("stat -c %u " + sq(Platform.appDataDir(pkg))).trim();
                    if (!uid.isEmpty()) {
                      Shell.run("cmd netpolicy remove restrict-background " + uid);
                    }
                  }
                  Quarantine.release(c, pkg);
                  Shield.setIsolated(c, pkg, false);
                  try {
                    SelfGuard.unmarkFrozen(c, pkg);
                  } catch (Throwable ignored) {
                  }
                  clearStrike(c, pkg);
                  EvidenceLog.action(c, pkg, L0, "用户撤销处置", "undo", true);
                } catch (Throwable ignored) {
                }
              }
            });
  }

  /** 是否永不处置（系统/桌面/自身/宿主） */
  public static boolean isExempt(Context c, String pkg) {
    if (pkg == null || pkg.isEmpty() || c == null) {
      return true;
    }
    if (pkg.equals(c.getPackageName())) {
      return true;
    }
    // v4.28：系统/日常应用永不自动处置（Google/MIUI/厂商/基础组件），避免误冻结/误杀
    if (com.maojieshenyou.app.Risks.isDailyProtected(c, pkg)) {
      return true;
    }
    // v11.3：豁免判定与检测侧统一，避免“检测放行、处置照打”
    try {
      if (com.maojieshenyou.app.defense.Detectors.isExempt(c, pkg)) return true;
    } catch (Throwable ignored) {}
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
      if (c.getSharedPreferences("lk_prefs", 0)
          .getStringSet("whitelist", new java.util.HashSet<String>())
          .contains(pkg)) {
        return true;
      }
    } catch (Throwable ignored) {
    }
    // 动态豁免：当前桌面 / 默认输入法 / 已激活的设备管理器 —— 误禁用等于让手机没法用
    if (isUserCritical(c, pkg)) {
      return true;
    }
    // 系统应用不处置（可更新的系统应用除外）
    try {
      android.content.pm.ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
      return (ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
          && (ai.flags & android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
    } catch (Throwable ignored) {
    }
    return false;
  }

  /**
   * 动态判定“用户关键应用”：当前桌面、默认输入法、已激活的设备管理器。 这些一旦被 pm disable-user / force-stop，用户会失去桌面、输入法或无法卸载我们，
   * 属于不可接受的误伤（静态包名白名单永远列不全）。
   */
  private static boolean isUserCritical(Context c, String pkg) {
    try {
      android.content.Intent home = new android.content.Intent(android.content.Intent.ACTION_MAIN);
      home.addCategory(android.content.Intent.CATEGORY_HOME);
      android.content.pm.ResolveInfo ri = c.getPackageManager().resolveActivity(home, 0);
      if (ri != null && ri.activityInfo != null && pkg.equals(ri.activityInfo.packageName)) {
        return true;
      }
    } catch (Throwable ignored) {
    }
    try {
      String ime =
          android.provider.Settings.Secure.getString(
              c.getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
      if (ime != null && ime.startsWith(pkg + "/")) {
        return true;
      }
    } catch (Throwable ignored) {
    }
    try {
      android.app.admin.DevicePolicyManager dpm =
          (android.app.admin.DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
      java.util.List<android.content.ComponentName> admins =
          dpm == null ? null : dpm.getActiveAdmins();
      if (admins != null) {
        for (android.content.ComponentName cn : admins) {
          if (cn != null && pkg.equals(cn.getPackageName())) {
            return true;
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  // ===================== L1 止血（免权限） =====================

  private static void quickContain(Context c, String pkg) {
    try {
      LockKillerService svc = LockKillerService.instance;
      Shield.strike(c, svc, pkg); // HOME + killBackgroundProcesses + 全屏遮蔽
      Log.i(TAG, "L1 contain: " + pkg);
    } catch (Throwable t) {
      Log.w(TAG, "L1 失败 " + pkg + ": " + t);
    }
  }

  // ===================== L2 缴械 =====================

  private static boolean disarm(Context c, String pkg, StringBuilder done) {
    if (!Shell.available()) {
      done.append("no-shell(仅L1)；");
      return false;
    }
    boolean ok = true;
    // ① 撤对方无障碍（只摘它的组件，保留其它；写回前归一化，保证我们的组件唯一且为 canonical）
    try {
      String cur = Shell.run("settings get secure enabled_accessibility_services").trim();
      String next = A11yList.ensureOurs(c, A11yList.removePackage(cur, pkg));
      if (next != null && !next.equals(cur)) {
        // next 混入的是 settings 里的原始值，写回统一走 A11yList 的转义
        Shell.run("settings put secure enabled_accessibility_services " + A11yList.esc(next));
        done.append("a11y-revoke;");
      }
    } catch (Throwable t) {
      ok = false;
    }
    // ② 撤悬浮窗
    try {
      Shell.run("appops set " + sq(pkg) + " SYSTEM_ALERT_WINDOW deny");
      done.append("overlay-deny;");
    } catch (Throwable t) {
      ok = false;
    }
    // ③ 停止其前台服务/接收器（能停多少停多少，不依赖包内组件名）
    try {
      Shell.run("am force-stop " + sq(pkg));
      Shell.run("for p in $(pidof " + sq(pkg) + " 2>/dev/null); do kill -9 $p; done");
      done.append("force-stop;");
    } catch (Throwable t) {
      ok = false;
    }
    // ④ 断掉它的网络（可选，失败不致命）——防它上报/远程复活
    try {
      String uid = Shell.run("stat -c %u " + sq(Platform.appDataDir(pkg))).trim();
      if (!uid.isEmpty()) {
        Shell.run("cmd netpolicy add restrict-background " + uid);
        done.append("net-restrict;");
      }
    } catch (Throwable ignored) {
    }
    return ok;
  }

  // ===================== L3 关停 =====================

  private static boolean disable(Context c, String pkg, StringBuilder done) {
    if (!Shell.available()) {
      return false;
    }
    if (com.maojieshenyou.app.Risks.isDailyProtected(c, pkg)) {
      done.append("skip-daily;");
      return false;
    }
    try {
      Shell.run("pm disable-user " + com.maojieshenyou.app.Platform.userArg() + " " + sq(pkg));
      try {
        SelfGuard.markFrozen(c, pkg);
      } catch (Throwable ignored) {
      }
      done.append("disable-user;");
      return true;
    } catch (Throwable t) {
      return false;
    }
  }

  // ===================== L4 拔除（用户确认） =====================

  private static int uninstallNow(Context c, String pkg, StringBuilder done) {
    if (isExempt(c, pkg) || com.maojieshenyou.app.Risks.isDailyProtected(c, pkg)) {
      done.append("skip-protected;");
      return com.maojieshenyou.app.UninstallFlow.BLOCKED;
    }
    // 同步拿真实结果，不再“flow-started”就向用户报已卸载
    int r = com.maojieshenyou.app.UninstallFlow.runSync(c, pkg, pkg);
    done.append("uninstall:").append(com.maojieshenyou.app.UninstallFlow.resultLabel(r)).append(";");
    LockKillerService.addLog("自动卸载：" + pkg + " → " + com.maojieshenyou.app.UninstallFlow.resultLabel(r));
    return r;
  }

  /** 卸载失败后的降级链：禁 admin 组件 -> suspend -> disable-user -> 断网。 */
  public static void degrade(Context c, String pkg) {
    if (c == null || pkg == null || isExempt(c, pkg)) return;
    try {
      Shell.run(
          "for C in $(dumpsys device_policy 2>/dev/null | grep -oE '"
              + pkg
              + "/[A-Za-z0-9_.$]+' | sort -u); do pm disable " + com.maojieshenyou.app.Platform.userArg() + " \"$C\" 2>/dev/null; done");
      Shell.run("pm suspend " + com.maojieshenyou.app.Platform.userArg() + " " + sq(pkg) + " 2>/dev/null");
      Shell.run("pm disable-user " + com.maojieshenyou.app.Platform.userArg() + " " + sq(pkg) + " 2>/dev/null");
      try {
        SelfGuard.markFrozen(c, pkg);
      } catch (Throwable ignored) {
      }
      String uid =
          Shell.run(
                  "pm list packages -U 2>/dev/null | sed -n 's/^package:"
                      + pkg
                      + " uid:\\([0-9]*\\).*/\\1/p' | head -1")
              .trim();
      if (uid != null && uid.matches("[0-9]+")) {
        Shell.run("iptables -I OUTPUT -m owner --uid-owner " + uid + " -j DROP 2>/dev/null");
      }
      LockKillerService.addLog("降级链执行: " + pkg + " (admin/ suspend/ disable/ net)");
    } catch (Throwable t) {
      LockKillerService.addLog("降级链异常: " + pkg + " " + t);
    }
  }

  private static void removeDeviceAdmins(String pkg) {
    try {
      String prefix = pkg;
      int cut = pkg.lastIndexOf('.');
      if (cut > 0) cut = pkg.lastIndexOf('.', cut - 1);
      if (cut > 0) prefix = pkg.substring(0, cut);
      String cmd =
          "for c in $(dumpsys device_policy 2>/dev/null | grep -oE '[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+'"
              + " | grep -E '^("
              + pkg
              + "|"
              + prefix
              + "\\.)' | sort -u); do dpm remove-active-admin \"$c\" 2>/dev/null; done; echo ok";
      Shell.run(cmd);
      LockKillerService.addLog("尝试移除设备管理员: " + pkg);
    } catch (Throwable ignored) {
    }
  }

  private static void promptUninstall(Context c, String pkg, StringBuilder done) {
    try {
      Shield.requestUninstall(c, pkg);
      done.append("uninstall-prompt;");
    } catch (Throwable ignored) {
    }
  }

  // ===================== 节流 / 白名单 / 计数 =====================

  private static boolean allow(String pkg) {
    long now = System.currentTimeMillis();
    synchronized (CounterStrike.class) {
      if (sApp == null) {
        return true; // 还没注入 Context 时不做冷却（首次调用极易发生在 init 前）
      }
      SharedPreferences sp = sApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
      long last = sp.getLong("cd:" + pkg, 0L);
      if (now - last < COOLDOWN) {
        return false;
      }
      sp.edit().putLong("cd:" + pkg, now).apply();
      return true;
    }
  }

  public static int strikes(Context c, String pkg) {
    if (c == null || pkg == null) return 0;
    try {
      return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("strike:" + pkg, 0);
    } catch (Throwable t) {
      return 0;
    }
  }

  private static int bumpStrike(Context c, String pkg) {
    try {
      SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
      int n = sp.getInt("strike:" + pkg, 0) + 1;
      sp.edit().putInt("strike:" + pkg, n).apply();
      return n;
    } catch (Throwable t) {
      return 1;
    }
  }

  private static void clearStrike(Context c, String pkg) {
    try {
      c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("strike:" + pkg).apply();
    } catch (Throwable ignored) {
    }
  }

  /** 由 CounterBootstrap.init(c) 注入，供无 Context 的 allow() 使用 */
  private static Context sApp;

  public static void init(Context c) {
    sApp = c.getApplicationContext();
  }

  // ===================== 通知 =====================

  private static void notifyUser(Context c, String title, String text) {
    try {
      NotificationManager nm =
          (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm == null) {
        return;
      }
      if (android.os.Build.VERSION.SDK_INT >= 26) {
        NotificationChannel ch =
            new NotificationChannel(CHANNEL, "攻击拦截", NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(ch);
      }
      Notification.Builder b;
      if (android.os.Build.VERSION.SDK_INT >= 26) {
        b = new Notification.Builder(c, CHANNEL);
      } else {
        b = new Notification.Builder(c);
      }
      IntentHolder holder = new IntentHolder(c);
      b.setSmallIcon(android.R.drawable.stat_sys_warning)
          .setContentTitle(title)
          .setContentText(text)
          .setContentIntent(holder.pi())
          .setAutoCancel(true);
      nm.notify(("counter:" + title).hashCode() & 0x7fffffff, b.build());
    } catch (Throwable ignored) {
    }
  }

  /** 避免在多个方法里重复写 PendingIntent 逻辑的小工具 */
  private static final class IntentHolder {
    private final Context c;

    IntentHolder(Context c) {
      this.c = c;
    }

    PendingIntent pi() {
      try {
        android.content.Intent i = new android.content.Intent();
        i.setClassName(c, "com.maojieshenyou.app.MainActivity");
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 7, i, PendingIntent.FLAG_IMMUTABLE);
      } catch (Throwable t) {
        return null;
      }
    }
  }
}
