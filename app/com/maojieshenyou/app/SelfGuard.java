package com.maojieshenyou.app;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/** 神游安全 · SelfGuard。 */
public final class SelfGuard {
  private static final String DAEMON = "/data/local/tmp/mk_guard.sh";
  private static final String KEY_FROZEN_BY_US = "frozen_by_us";
  private static final String KEY_ON = "self_guard";
  private static final String PREFS = "lk_prefs";

  public static boolean contFreeze(Context context) {
    return context.getSharedPreferences("lk_prefs", 0).getBoolean("continuous_freeze", false);
  }

  public static int contInterval(Context context) {
    int i = context.getSharedPreferences("lk_prefs", 0).getInt("continuous_interval", 30);
    if (i < 10) {
      return 10;
    }
    return i;
  }

  public static boolean contOn(Context context) {
    return context.getSharedPreferences("lk_prefs", 0).getBoolean("continuous_kill", false);
  }

  public static boolean deployRootDaemon(Context context) {
    if (context == null || !RootShell.isAvailable()) {
      return false;
    }
    try {
      // v4.18：旧版 /data/local/tmp/mk_guard.sh root 守护进程已停用（它按旧写法抢写无障碍，
      // 会和 V3 哨兵打架）；统一交给 SentinelV3 部署/重启 a.sh + b.sh 双哨兵。
      com.maojieshenyou.app.defense.SentinelV3.redeploy(context.getApplicationContext());
      return true;
    } catch (Throwable unused) {
      return false;
    }
  }

  public static boolean isAdminActive(Context context) {
    try {
      DevicePolicyManager devicePolicyManager =
          (DevicePolicyManager) context.getSystemService("device_policy");
      return devicePolicyManager != null
          && devicePolicyManager.isAdminActive(
              new ComponentName(context, (Class<?>) AdminReceiver.class));
    } catch (Throwable unused) {
      return false;
    }
  }

  public static boolean isOn(Context context) {
    return GuardPrefs.getBoolean(context, KEY_ON, false);
  }

  public static boolean isRootDaemonRunning() {
    String strRun;
    try {
      return (!RootShell.isAvailable()
              || (strRun = RootShell.run("ps -A 2>/dev/null | grep -c mk_guard")) == null
              || strRun.trim().isEmpty()
              || strRun.trim().equals("0"))
          ? false
          : true;
    } catch (Throwable unused) {
      return false;
    }
  }

  /** v11.2：面板期间"反复自启"统计 → 冻结 → 再自启则卸载 */
  private static final java.util.Map<String, Integer> RESTART =
      new java.util.concurrent.ConcurrentHashMap<>();

  private static final java.util.Set<String> FROZEN =
      java.util.Collections.newSetFromMap(
          new java.util.concurrent.ConcurrentHashMap<String, Boolean>());

  private static boolean isRunning(String pkg) {
    try {
      String out = Shell.run("pidof " + pkg + " 2>/dev/null");
      return out != null && out.trim().length() > 0;
    } catch (Throwable ignored) {
      return false;
    }
  }

  private static boolean validPkg(String pkg) {
    return pkg != null && pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+");
  }

  private static boolean pkgDisabled(String pkg) {
    try {
      String d = Shell.run("pm list packages -d 2>/dev/null");
      if (d != null) {
        for (String l : d.split("\n")) {
          if (l.trim().equals("package:" + pkg)) return true;
        }
      }
    } catch (Throwable ignored) {
    }
    return false;
  }

  public static void freeze(Context c, String pkg) {
    if (!validPkg(pkg) || Whitelist.isProtected(c, pkg)) return;
    try {
      if (!Shell.available()) {
        LockKillerService.addLog("冻结失败（无 Shell），未记入已冻结: " + pkg);
        return;
      }
      Shell.run("pm disable-user " + Platform.userArg() + " " + pkg + " 2>/dev/null; echo ok");
      // 结果校验：只有确认 disabled 才落库，避免"假冻结"丢失恢复线索
      if (!pkgDisabled(pkg)) {
        LockKillerService.addLog("冻结未生效，不记入已冻结: " + pkg);
        return;
      }
      java.util.Set<String> set =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet(KEY_FROZEN_BY_US, new java.util.HashSet<String>()));
      set.add(pkg);
      c.getSharedPreferences("lk_prefs", 0).edit().putStringSet(KEY_FROZEN_BY_US, set).apply();
      Log.i("LKKiller", "freeze restarter: " + pkg);
    } catch (Throwable ignored) {
    }
  }

  public static void uninstall(Context c, String pkg) {
    if (pkg == null || Whitelist.isProtected(c, pkg)) return;
    try {
      Shell.run("pm uninstall " + Platform.userArg() + " " + pkg + " 2>/dev/null; echo ok");
      Log.i("LKKiller", "uninstall restarter: " + pkg);
    } catch (Throwable ignored) {
    }
  }

  /** 被强杀过的包再次出现 → 计数；第 2 次冻结，冻结后仍运行 → 卸载 */
  public static void noteKilled(Context c, java.util.List<String> pkgs) {
    if (pkgs == null) return;
    // collectAll 只做一次，避免 N 个被杀包 × M 个已装应用的 O(N×M) 重建
    java.util.Set<String> riskySet = new java.util.HashSet<>();
    try {
      for (LockKillerService.Entry e : LockKillerService.collectAll(c)) {
        if (e != null && e.pkg != null && (e.accessibility || e.score > 0)) riskySet.add(e.pkg);
      }
    } catch (Throwable ignored) {
    }
    for (String p : pkgs) {
      if (p == null || Whitelist.isProtected(c, p)) continue;
      Integer old = RESTART.get(p);
      int n = (old == null ? 0 : old) + 1;
      RESTART.put(p, n);
      boolean risky = riskySet.contains(p);
      boolean freezeOn = false;
      try {
        freezeOn = c.getSharedPreferences("lk_prefs", 0).getBoolean("panel_freeze", false);
      } catch (Throwable ignored) {
      }
      if (freezeOn && risky && n >= 3 && FROZEN.add(p)) {
        freeze(c, p);
        try {
          LockKillerService.addLog("持续强杀：反复自启，已冻结 " + p);
        } catch (Throwable ignored) {
        }
      }
    }
  }

  /** 已冻结的包如果又跑起来 → 直接卸载 */
  public static int enforceFrozen(Context c) {
    boolean autoUninstall = false;
    try {
      autoUninstall =
          c.getSharedPreferences("lk_prefs", 0).getBoolean("panel_auto_uninstall", false);
    } catch (Throwable ignored) {
    }
    if (!autoUninstall) return 0;
    // 进程重启后内存 FROZEN 为空：从持久化 frozen_by_us 恢复，保证冻结后自启卸载机制生效
    try {
      FROZEN.addAll(
          c.getSharedPreferences("lk_prefs", 0)
              .getStringSet(KEY_FROZEN_BY_US, new java.util.HashSet<String>()));
    } catch (Throwable ignored) {
    }
    int n = 0;
    for (String p : new java.util.ArrayList<>(FROZEN)) {
      try {
        if (!isRunning(p)) continue;
        uninstall(c, p);
        FROZEN.remove(p);
        RESTART.remove(p);
        try {
          LockKillerService.addLog("持续强杀：冻结后仍自启，已卸载 " + p);
        } catch (Throwable ignored) {
        }
        n++;
      } catch (Throwable ignored) {
      }
    }
    return n;
  }

  /** v11.2：面板只打"高危目标"——前台 + 声明高危权限/病毒命中的包，不再全量杀，降低误伤 */
  public static int panelStrike(Context c) {
    java.util.ArrayList<String> targets = new java.util.ArrayList<>();
    try {
      String fg = LockKillerService.currentAppForeground();
      if (fg != null && !Whitelist.isProtected(c, fg)) targets.add(fg);
      java.util.Set<String> risky = new java.util.HashSet<>();
      try {
        for (LockKillerService.Entry e : LockKillerService.collectAll(c)) {
          if (e == null || e.pkg == null) continue;
          if (e.accessibility || e.score > 0) risky.add(e.pkg);
        }
      } catch (Throwable ignored) {
      }
      for (String p : risky) {
        if (Whitelist.isProtected(c, p)) continue;
        if (!targets.contains(p)) targets.add(p);
      }
      // 不再每轮 pm list packages（1.5 秒一次太贵）；目标来自 collectAll 缓存
    } catch (Throwable ignored) {
    }
    if (targets.isEmpty()) return 0;
    try {
      // Root 与 shell(Shizuku/ADB) 同步强杀，避免单通道被拦截
      Shell.forceStopDual(targets);
      noteKilled(c, targets);
    } catch (Throwable ignored) {
    }
    return targets.size();
  }

  /** 展开面板前：强杀 3 轮（仅高危目标） */
  /** v11.3：面板出现前的极速清场——只打前台 + 少量高危，200ms 级 */
  public static int preKillFast(Context c) {
    java.util.ArrayList<String> list = new java.util.ArrayList<>();
    try {
      String fg = LockKillerService.currentAppForeground();
      if (fg == null) fg = LockKillerService.getPanelTargetFallback();
      if (fg != null && !Whitelist.isProtected(c, fg)) list.add(fg);
      // v11.3：不再为开面板全量扫应用，只打前台目标
      String fg2 = LockKillerService.getPanelTargetFallback();
      if (fg2 != null && !Whitelist.isProtected(c, fg2) && !list.contains(fg2)) list.add(fg2);
    } catch (Throwable ignored) {
    }
    if (list.isEmpty()) return 0;
    try {
      Shell.forceStopAll(list);
    } catch (Throwable ignored) {
    }
    return list.size();
  }

  /** 面板出现前只做一轮清场：preKillFast 已处理前台，避免 3 轮重复扫应用。 */
  public static int tripleKillBlocking(Context c) {
    int total = 0;
    try {
      total = panelStrike(c);
    } catch (Throwable ignored) {
    }
    LockKillerService.addLog("展开前强杀：单轮完成，共 " + total + " 个目标");
    return total;
  }

  public static void tripleKill(final Context c) {
    Bg.run("lk-panel-strike",
            new Runnable() {
              public void run() {
                int total = 0;
                try {
                  total = panelStrike(c);
                } catch (Throwable ignored) {
                }
                LockKillerService.addLog("面板展开前清场：单轮 " + total + " 个目标");
              }
            });
  }

  public static int killRunningNow(Context context) {
    if (!Shell.available()) {
      return 0;
    }
    try {
      HashSet hashSet =
          new HashSet(
              context.getSharedPreferences("lk_prefs", 0).getStringSet("whitelist", new HashSet()));
      for (String e : Whitelist.ESSENTIALS) hashSet.add(e);
      hashSet.add(context.getPackageName());
      Set<String> stringSet =
          context.getSharedPreferences("lk_prefs", 0).getStringSet(KEY_FROZEN_BY_US, new HashSet());
      HashSet hashSet2 = new HashSet();
      for (String str : Shell.run("pm list packages -3").split("\n")) {
        String strTrim = str.trim();
        if (strTrim.startsWith("package:")) {
          hashSet2.add(strTrim.substring(8).trim());
        }
      }
      if (hashSet2.isEmpty()) {
        return 0;
      }
      HashSet hashSet3 = new HashSet();
      for (String str2 : Shell.run("ps -A -o NAME").split("\n")) {
        String strTrim2 = str2.trim();
        if (hashSet2.contains(strTrim2)
            && !hashSet.contains(strTrim2)
            && !stringSet.contains(strTrim2)
            && !Whitelist.isProtected(context, strTrim2)) {
          hashSet3.add(strTrim2);
        }
      }
      if (hashSet3.isEmpty()) {
        return 0;
      }
      ArrayList<String> arrayList = new ArrayList(hashSet3);
      Shell.forceStopAll(arrayList);
      StringBuilder sb = new StringBuilder();
      for (String str3 : arrayList) {
        sb.append("for p in $(pidof ");
        sb.append(str3);
        sb.append("); do kill -9 $p 2>/dev/null; done; ");
      }
      Shell.run(((Object) sb) + "echo ok");
      noteKilled(context, arrayList);
      Log.i("LKKiller", "killRunningNow: " + arrayList.size() + " 个 " + arrayList);
      return arrayList.size();
    } catch (Throwable unused) {
      return 0;
    }
  }

  /** v5.50：区分“神游冻结”和“系统/其他工具本来已禁用”。 */
  public static Set<String> frozenByUs(Context context) {
    try {
      return new HashSet<>(
          context
              .getSharedPreferences("lk_prefs", 0)
              .getStringSet(KEY_FROZEN_BY_US, new HashSet()));
    } catch (Throwable t) {
      return new HashSet<>();
    }
  }

  public static void markFrozen(Context context, String str) {
    SharedPreferences sharedPreferences = context.getSharedPreferences("lk_prefs", 0);
    HashSet hashSet = new HashSet(sharedPreferences.getStringSet(KEY_FROZEN_BY_US, new HashSet()));
    hashSet.add(str);
    sharedPreferences.edit().putStringSet(KEY_FROZEN_BY_US, hashSet).apply();
  }

  public static int maybePurge(Context context) {
    if (contOn(context) && Shell.available()) {
      try {
        SharedPreferences sharedPreferences = context.getSharedPreferences("lk_guard_state", 0);
        long jCurrentTimeMillis = System.currentTimeMillis();
        if (jCurrentTimeMillis - sharedPreferences.getLong("last_purge", 0L)
            < ((long) contInterval(context)) * 1000) {
          return 0;
        }
        sharedPreferences.edit().putLong("last_purge", jCurrentTimeMillis).apply();
        int iPurgeOnce = purgeOnce(context, contFreeze(context));
        if (iPurgeOnce > 0) {
          StringBuilder sb = new StringBuilder("循环清场：已压制 ");
          sb.append(iPurgeOnce);
          sb.append(" 个非白名单应用");
          sb.append(contFreeze(context) ? "（含冻结）" : "");
          LockKillerService.addLog(sb.toString());
        }
        return iPurgeOnce;
      } catch (Throwable unused) {
      }
    }
    return 0;
  }

  private static Set<String> protectedSet(Context context) {
    HashSet hashSet = new HashSet();
    hashSet.add(context.getPackageName());
    hashSet.add("com.android.settings");
    try {
      // 系统关键应用（Google 服务、桌面、输入法、安装器等）被攻击者禁用后要自动补回。
      hashSet.addAll(CriticalApps.set(context));
    } catch (Throwable ignored) {
    }
    HashSet<String> hashSet2 =
        new HashSet(GuardPrefs.getStringSet(context, "whitelist", new HashSet<String>()));
    Set<String> stringSet =
        GuardPrefs.getStringSet(context, KEY_FROZEN_BY_US, new HashSet<String>());
    for (String str : hashSet2) {
      if (!stringSet.contains(str) && !VirusDb.isKnownVirus(str)) {
        hashSet.add(str);
      }
    }
    return hashSet;
  }

  /** v11.2：对指定应用做"连续强杀"——一次 su 里连续 force-stop + kill -9 多轮， 专门对付杀完立刻自启的前台应用；白名单直接跳过。 */
  public static int killForegroundHard(Context context, String pkg, int rounds) {
    if (pkg == null || pkg.isEmpty() || rounds <= 0) return 0;
    if (Whitelist.isProtected(context, pkg)) return 0;
    if (!Shell.available()) return 0;
    try {
      StringBuilder sb = new StringBuilder();
      for (int i = 0; i < rounds; i++) {
        sb.append("am force-stop ").append(pkg).append(" 2>/dev/null; ");
        sb.append("for p in $(pidof ")
            .append(pkg)
            .append(" 2>/dev/null); do kill -9 $p 2>/dev/null; done; ");
        sb.append("am stop-service ").append(pkg).append(" 2>/dev/null; ");
        sb.append("sleep 0.15; ");
      }
      Shell.run(sb.toString() + "echo ok");
      LockKillerService.noteAction(pkg, "强杀");
      return rounds;
    } catch (Throwable ignored) {
      return 0;
    }
  }

  /** 面板期间停用（disable-user），比 force-stop 更能挡住锁机类应用自启。 */
  public static void disableForPanel(Context context, String pkg) {
    if (!validPkg(pkg) || Whitelist.isProtected(context, pkg)) return;
    try {
      if (!Shell.available()) {
        LockKillerService.addLog("面板冻结失败（无 Shell），未记入: " + pkg);
        return;
      }
      Shell.run("pm disable-user " + Platform.userArg() + " " + pkg + " 2>/dev/null; echo ok");
      if (!pkgDisabled(pkg)) {
        LockKillerService.addLog("面板冻结未生效，未记入: " + pkg);
        return;
      }
      LockKillerService.noteAction(pkg, "冻结");
      markFrozen(context, pkg);
      java.util.Set<String> set =
          new java.util.HashSet<>(
              context
                  .getSharedPreferences("lk_prefs", 0)
                  .getStringSet("panel_disabled", new java.util.HashSet<String>()));
      set.add(pkg);
      context
          .getSharedPreferences("lk_prefs", 0)
          .edit()
          .putStringSet("panel_disabled", set)
          .apply();
    } catch (Throwable ignored) {
    }
  }

  /** 面板关闭后恢复。 */
  public static void enableAfterPanel(Context context, String pkg) {
    if (!validPkg(pkg)) return;
    try {
      Shell.run("pm enable " + Platform.userArg() + " " + pkg + " 2>/dev/null; echo ok");
      if (pkgDisabled(pkg)) {
        LockKillerService.addLog("面板解冻未生效，保留记录: " + pkg);
        return;
      }
      unmarkFrozen(context, pkg);
      java.util.Set<String> set =
          new java.util.HashSet<>(
              context
                  .getSharedPreferences("lk_prefs", 0)
                  .getStringSet("panel_disabled", new java.util.HashSet<String>()));
      set.remove(pkg);
      context
          .getSharedPreferences("lk_prefs", 0)
          .edit()
          .putStringSet("panel_disabled", set)
          .apply();
    } catch (Throwable ignored) {
    }
  }

  /** 崩溃/被杀后遗留的 disable 状态，下次启动统一恢复。 */
  public static void restorePanelDisabled(Context context) {
    try {
      java.util.Set<String> set =
          new java.util.HashSet<>(
              context
                  .getSharedPreferences("lk_prefs", 0)
                  .getStringSet("panel_disabled", new java.util.HashSet<String>()));
      if (set.isEmpty()) return;
      if (!Shell.available()) {
        LockKillerService.addLog("恢复面板冻结失败（无 Shell），保留记录 " + set.size());
        return;
      }
      StringBuilder sb = new StringBuilder();
      for (String p : set) {
        if (validPkg(p)) sb.append("pm enable " + Platform.userArg() + " ").append(p).append(" 2>/dev/null; ");
      }
      Shell.run(sb.append("echo ok").toString());
      java.util.Set<String> remain = new java.util.HashSet<>();
      for (String p : set) {
        if (pkgDisabled(p)) remain.add(p);
        else unmarkFrozen(context, p);
      }
      context
          .getSharedPreferences("lk_prefs", 0)
          .edit()
          .putStringSet("panel_disabled", remain)
          .apply();
      if (!remain.isEmpty()) {
        LockKillerService.addLog("面板解冻部分失败，保留 " + remain.size() + " 个记录");
      }
    } catch (Throwable ignored) {
    }
  }

  /** 连续强杀的非白名单目标集合（不含前台）。 */
  public static int strongKillOthers(Context context) {
    int a = killRunningNow(context);
    int b = purgeOnce(context, false);
    return a + b;
  }

  public static int purgeOnce(Context context, boolean z) {
    String strForceStopAll;
    if (!Shell.available()) {
      return 0;
    }
    HashSet hashSet =
        new HashSet(
            context.getSharedPreferences("lk_prefs", 0).getStringSet("whitelist", new HashSet()));
    for (String e : Whitelist.ESSENTIALS) hashSet.add(e);
    hashSet.add(context.getPackageName());
    Set<String> stringSet =
        context.getSharedPreferences("lk_prefs", 0).getStringSet(KEY_FROZEN_BY_US, new HashSet());
    ArrayList arrayList = new ArrayList();
    ArrayList arrayList2 = new ArrayList();
    String strCurrentAppForeground = LockKillerService.currentAppForeground();
    Set<String> critical = CriticalApps.set(context);
    int i = 0;
    for (String str : Shell.run("pm list packages -3").split("\n")) {
      String strTrim = str.trim();
      if (strTrim.startsWith("package:")) {
        String strTrim2 = strTrim.substring(8).trim();
        if (!hashSet.contains(strTrim2)
            && !stringSet.contains(strTrim2)
            && !Whitelist.isProtected(context, strTrim2)
            && (LockKillerService.isPanelOpen() || !strTrim2.equals(strCurrentAppForeground))) {
          arrayList.add(strTrim2);
          if (z) {
            arrayList2.add(strTrim2);
          }
          i++;
        }
      }
    }
    if (i > 0) {
      noteKilled(context, arrayList);
      strForceStopAll = Shell.forceStopAll(arrayList);
      // v11.3：批量清场只 kill，绝不批量 disable-user（曾把用户几十个应用禁用）
      if (!arrayList2.isEmpty()) {
        LockKillerService.addLog("批量清场：仅强杀，不冻结（" + arrayList2.size() + " 个）");
      }
    } else {
      strForceStopAll = "";
    }
    StringBuilder sb2 = new StringBuilder("purgeOnce: shell=");
    sb2.append(Shell.mode());
    sb2.append(" targets=");
    sb2.append(i);
    sb2.append(" outLen=");
    sb2.append(strForceStopAll != null ? strForceStopAll.length() : 0);
    Log.i("LKKiller", sb2.toString());
    return i;
  }

  /** v11.3：恢复被我们冻结过的应用（面板异常退出/升级后兜底） */
  public static void restoreFrozenByUs(Context c) {
    try {
      java.util.Set<String> set =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet(KEY_FROZEN_BY_US, new java.util.HashSet<String>()));
      java.util.Set<String> panel =
          new java.util.HashSet<>(
              c.getSharedPreferences("lk_prefs", 0)
                  .getStringSet("panel_disabled", new java.util.HashSet<String>()));
      if (set.isEmpty() && panel.isEmpty()) return;
      if (!Shell.available()) {
        LockKillerService.addLog("恢复冻结失败（无 Shell），保留记录 " + (set.size() + panel.size()));
        return;
      }
      StringBuilder sb = new StringBuilder();
      for (String p : set) {
        if (!validPkg(p)) continue;
        sb.append("pm enable " + Platform.userArg() + " ")
            .append(p)
            .append(" 2>/dev/null; pm unsuspend " + Platform.userArg() + " ")
            .append(p)
            .append(" 2>/dev/null; ");
      }
      for (String p : panel) {
        if (validPkg(p)) sb.append("pm enable " + Platform.userArg() + " ").append(p).append(" 2>/dev/null; ");
      }
      Shell.run(sb.append("echo ok").toString());
      // 校验：仍 disabled 的保留记录，只有真正恢复的才清除，允许下次重试/提示
      java.util.Set<String> stillFrozen = new java.util.HashSet<>();
      for (String p : set) {
        if (validPkg(p) && pkgDisabled(p)) stillFrozen.add(p);
      }
      java.util.Set<String> stillPanel = new java.util.HashSet<>();
      for (String p : panel) {
        if (validPkg(p) && pkgDisabled(p)) stillPanel.add(p);
      }
      c.getSharedPreferences("lk_prefs", 0)
          .edit()
          .putStringSet(KEY_FROZEN_BY_US, stillFrozen)
          .putStringSet("panel_disabled", stillPanel)
          .apply();
      int done = (set.size() - stillFrozen.size()) + (panel.size() - stillPanel.size());
      LockKillerService.addLog("已恢复冻结/停用应用 " + done + " 个"
          + ((stillFrozen.size() + stillPanel.size()) > 0
              ? "，失败保留 " + (stillFrozen.size() + stillPanel.size()) : ""));
    } catch (Throwable ignored) {
    }
  }

  private static volatile boolean peerRulesFixed = false;

  /** 游龙安全护盾/游龙工具是配套/受保护应用，不能继续留在门禁黑名单里被强杀。 */
  public static void ensureGatePeerRules() {
    if (peerRulesFixed) return;
    try {
      String r = "/data/adb/maopai_gate/rules.conf";
      Shell.run(
          "R=" + r + "; [ -f $R ] || exit 0; "
              + "sed -i '/^BLACK=com.youlong.hd$/d; /^ALLY=com.youlong.hd$/d' $R 2>/dev/null; "
              + "grep -q '^ALLY=com.youlong.tool$' $R || echo 'ALLY=com.youlong.tool' >> $R; "
              + "pkill -f '[g]ate.sh' 2>/dev/null; echo ok");
      peerRulesFixed = true;
    } catch (Throwable ignored) {
    }
  }

  public static int runGuard(Context context) {
    int i = 0;
    if (!isOn(context) || !Shell.available()) {
      return 0;
    }
    try {
      ensureGatePeerRules();
      Set<String> setProtectedSet = protectedSet(context);
      HashSet hashSet = new HashSet();
      for (String str : Shell.run("pm list packages -d").split("\n")) {
        String strTrim = str.trim();
        if (strTrim.startsWith("package:")) {
          hashSet.add(strTrim.substring(8).trim());
        }
      }
      for (String str2 : setProtectedSet) {
        if (hashSet.contains(str2)) {
          Shell.run("pm enable " + Platform.userArg() + " " + str2);
          i++;
          LockKillerService.addLog("自保：已恢复被冻结的 " + str2);
        }
      }
      i += restorePermissions(context);
      i += restoreMiuiRunningBlockList(context);
      ensureShizukuServer(context);
      return KeepAlive.ensureEnabled(context) ? i + 1 : i;
    } catch (Throwable unused) {
      return i;
    }
  }

  /** MIUI 的“应用禁止运行”不是 pm disable；它保存在 Settings.Secure
   *  ep_app_disallow_running_list。清除后需要重启安全服务重新加载。 */
  public static int restoreMiuiRunningBlockList(Context context) {
    try {
      if (!Platform.isMiuiFamily()) return 0;
      String cur =
          RootShell.run(
              "settings " + Platform.userArg() + " get secure ep_app_disallow_running_list 2>/dev/null");
      if (cur == null) return 0;
      cur = cur.trim();
      if (cur.isEmpty() || "null".equals(cur)) return 0;
      RootShell.run(
          "settings " + Platform.userArg() + " put secure ep_app_disallow_running_list '' >/dev/null 2>&1; "
              + "am force-stop com.miui.securitycore >/dev/null 2>&1; "
              + "am force-stop com.miui.securitycenter >/dev/null 2>&1; echo ok");
      LockKillerService.addLog("已清除 MIUI 禁止运行名单（ep_app_disallow_running_list）");
      return 1;
    } catch (Throwable ignored) {
      return 0;
    }
  }

  private static volatile long lastShizukuStart = 0L;

  /** Shizuku 服务进程被杀后，通过管理器自带 StarterActivity 以 root 重新拉起。 */
  public static void ensureShizukuServer(Context context) {
    try {
      // Shizuku binder 只在主进程初始化。:guard 进程的 binder 假阴性会周期性拉起
      // StarterActivity，造成其他应用反复重连；统一由主进程做恢复决策。
      if (android.os.Build.VERSION.SDK_INT >= 28) {
        String proc = android.app.Application.getProcessName();
        if (proc != null && !proc.equals(context.getPackageName())) return;
      }
      if (!RootShell.isAvailable()) return;
      // 守卫进程里 Shizuku binder 可能未初始化；以 root 看到的真实服务进程为准，
      // 否则会误判掉线并周期性重启 Shizuku，导致其他应用反复重连。
      String realPid = RootShell.run("pidof shizuku_server 2>/dev/null");
      if (realPid == null || realPid.trim().isEmpty()) {
        // 某些 su 环境下没有 pidof；用 ps 再确认，避免把活着的服务误判为掉线。
        realPid = RootShell.run("ps -A -o NAME 2>/dev/null | grep -x shizuku_server");
      }
      if (realPid != null && !realPid.trim().isEmpty()) return;
      if (ShizukuHelper.isRunning()) return;
      if (!Shell.useShizuku()) return;
      long now = System.currentTimeMillis();
      if (now - lastShizukuStart < 30000L) return;
      context.getPackageManager().getPackageInfo("moe.shizuku.privileged.api", 0);
      lastShizukuStart = now;
      // Shizuku 13.x 的真正 root 启动器是 APK 里的 lib/arm64/libshizuku.so（可执行文件）；
      // StarterActivity 在部分 MIUI/被组件禁用时会直接退出。这里直接由 root 调 native starter。
      String abi = "arm64";
      try {
        String[] abis = android.os.Build.SUPPORTED_ABIS;
        if (abis != null && abis.length > 0) {
          String a = abis[0];
          if (a.contains("arm64")) abi = "arm64";
          else if (a.contains("armeabi")) abi = "arm";
          else if (a.contains("x86_64")) abi = "x86_64";
          else if (a.contains("x86")) abi = "x86";
        }
      } catch (Throwable ignored) {}
      RootShell.run(
          "pm enable " + Platform.userArg() + " moe.shizuku.privileged.api >/dev/null 2>&1; "
              + "pm unsuspend " + Platform.userArg() + " moe.shizuku.privileged.api >/dev/null 2>&1; "
              + "P=$(pm path moe.shizuku.privileged.api | sed -n 's/^package://p' | head -1); "
              + "for A in " + abi + " arm64 arm x86_64 x86; do "
              + "S=${P%/*}/lib/$A/libshizuku.so; "
              + "[ -x \"$S\" ] && \"$S\" --apk=\"$P\" >/dev/null 2>&1 && break; done; echo ok");
      LockKillerService.addLog("Shizuku 服务掉线，已由 root native starter 拉起");
    } catch (Throwable ignored) {}
  }

  private static volatile long lastPermRestore = 0L;
  private static volatile long lastShizukuWarn = 0L;
  private static volatile boolean adminWasActive = false;

  /** 关键权限缺失时自动补回（管理员/悬浮窗/通知监听/电池白名单/Shizuku/自身启用）。 */
  public static int restorePermissions(Context context) {
    long now = System.currentTimeMillis();
    if (now - lastPermRestore < 20000L) return 0;
    lastPermRestore = now;
    int n = 0;
    String pkg = context.getPackageName();
    try {
      boolean adminNow = isAdminActive(context);
      if (adminNow) adminWasActive = true;
      if (!adminNow) {
        try {
          if (adminWasActive) {
            LockKillerService.addLog("⚠ 设备管理员被移除，正在恢复（并记录调用者）");
            LockKillerService.addLog("管理员移除归因：" + Shell.run("logcat -d -t 80 2>/dev/null | grep -iE 'remove-active-admin|DevicePolicyManager|dpm' | tail -5"));
          }
        } catch (Throwable ignored) {}
        Shell.run("dpm set-active-admin " + Platform.userArg() + " " + pkg + "/.AdminReceiver 2>/dev/null");
        adminWasActive = true;
        if (isAdminActive(context)) {
          n++;
          LockKillerService.addLog("权限自愈：设备管理员已恢复");
        }
      }
    } catch (Throwable ignored) {}
    try {
      Shell.run("appops set " + pkg + " SYSTEM_ALERT_WINDOW allow 2>/dev/null; dumpsys deviceidle whitelist +"
          + pkg + " >/dev/null 2>&1; appops set " + pkg + " BACKGROUND_START allow 2>/dev/null; "
          + "appops set " + pkg + " SCHEDULE_EXACT_ALARM allow 2>/dev/null; "
          + "appops set " + pkg + " AUTO_START allow 2>/dev/null; "
          + "appops set " + pkg + " 10008 allow 2>/dev/null; "
          + "pm grant " + pkg + " android.permission.POST_NOTIFICATIONS 2>/dev/null; "
          + "cmd appops set " + pkg + " REQUEST_IGNORE_BATTERY_OPTIMIZATIONS allow 2>/dev/null");
    } catch (Throwable ignored) {}
    try {
      // 后台自愈只记录，不主动弹 Shizuku 授权界面；用户点权限入口时再请求。
      if (rikka.shizuku.Shizuku.pingBinder()
          && rikka.shizuku.Shizuku.checkSelfPermission()
              != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        long nowSh = System.currentTimeMillis();
        if (nowSh - lastShizukuWarn > 60000L) {
          lastShizukuWarn = nowSh;
          LockKillerService.addLog("Shizuku 权限缺失，等待用户手动授权（静默自愈）");
        }
      }
    } catch (Throwable ignored) {}
    try {
      Shell.run("pm enable " + Platform.userArg() + " " + pkg + " 2>/dev/null; pm unsuspend " + Platform.userArg() + " "
          + pkg + " 2>/dev/null; pm grant " + pkg
          + " moe.shizuku.manager.permission.API_V23 2>/dev/null");
    } catch (Throwable ignored) {}
    return n;
  }

  public static void setOn(Context context, boolean z) {
    context.getSharedPreferences("lk_prefs", 0).edit().putBoolean(KEY_ON, z).apply();
  }

  public static void stopRootDaemon() {
    try {
      if (RootShell.isAvailable()) {
        RootShell.run("pkill -f /data/local/tmp/mk_guard.sh 2>/dev/null");
      }
    } catch (Throwable unused) {
    }
  }

  public static void unmarkFrozen(Context context, String str) {
    SharedPreferences sharedPreferences = context.getSharedPreferences("lk_prefs", 0);
    HashSet hashSet = new HashSet(sharedPreferences.getStringSet(KEY_FROZEN_BY_US, new HashSet()));
    hashSet.remove(str);
    sharedPreferences.edit().putStringSet(KEY_FROZEN_BY_US, hashSet).apply();
  }
}
