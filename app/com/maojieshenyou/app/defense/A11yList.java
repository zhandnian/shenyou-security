package com.maojieshenyou.app.defense;

import android.content.Context;
import android.provider.Settings;
import android.util.Log;
import com.maojieshenyou.app.Shell;
import java.util.LinkedHashSet;
import java.util.Locale;

/**
 * 无障碍组件列表（settings secure enabled_accessibility_services）归一化工具。
 *
 * <p>背景（v4.18 修复）：同一个无障碍服务在系统里允许两种写法 - 全限定：com.maojieshenyou.app/com.maojieshenyou.app.LockKillerService
 * - 简称： com.maojieshenyou.app/.LockKillerService 旧版本用「字符串包含」判断和「直接拼接」写入，导致两种写法被同时写进列表：
 * com.maojieshenyou.app/com.maojieshenyou.app.LockKillerService:com.maojieshenyou.app/.LockKillerService
 * 电池/系统安全中心再把其中一种规范化，就会和我们的回写「打架」。
 *
 * <p>本类的口径： 1) canonical() —— 我们自己的组件统一用简称写法 `<pkg>/.LockKillerService`； 2) canonicalize() ——
 * 任意组件条目归一：同包全限定类名 → `<pkg>/.<简单类名>`； 3) dedupe() —— 按「包名 + 类名（去包前缀）」去重，保留首次出现顺序； 4) ensureOurs()
 * —— 先 dedupe，再按「包名 + 类名」判断，没有我们的组件才追加 canonical； 5) removePackage()—— 去掉某个包的组件（反打缴械用），其它条目保持归一化；
 * 6) normalizeWrite()—— 读当前值 → ensureOurs → 有变化才写回（CounterBootstrap.init 调用一次）。
 *
 * <p>判断「我们的组件在不在」一律走 containsOurs()，不再用字符串包含 （全限定写法包含简称、简称不包含全限定，字符串比较会误判）。
 */
public final class A11yList {

  private static final String TAG = "LKKiller";
  private static final String KEY = "enabled_accessibility_services";
  private static final String SVC = "LockKillerService";

  private A11yList() {}

  /** 我们自己的组件规范写法：<pkg>/.LockKillerService */
  public static String canonical(Context c) {
    String pkg = c == null ? "com.maojieshenyou.app" : c.getPackageName();
    return pkg + "/." + SVC;
  }

  // ===================== 读 =====================

  /** 直接读 settings（普通 App 可读；写仍走 shell） */
  public static String read(Context c) {
    try {
      return normRaw(
          Settings.Secure.getString(
              c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES));
    } catch (Throwable t) {
      return "";
    }
  }

  /** 走 shell 读（与 shell 写同一数据源，用于写回前核对） */
  public static String readShell(Context c) {
    if (c == null || !Shell.available()) {
      return "";
    }
    try {
      return normRaw(Shell.run("settings get secure " + KEY).trim());
    } catch (Throwable t) {
      return "";
    }
  }

  private static String normRaw(String v) {
    if (v == null) {
      return "";
    }
    String t = v.trim();
    if (t.isEmpty() || "null".equalsIgnoreCase(t) || "Null".equals(t)) {
      return "";
    }
    return t;
  }

  // ===================== 归一 / 去重 =====================

  /** 单个组件条目归一：同包全限定类名改简称写法；其它保持原样 */
  public static String canonicalize(String entry) {
    if (entry == null) {
      return "";
    }
    String t = entry.trim();
    if (t.isEmpty()) {
      return "";
    }
    int i = t.indexOf('/');
    if (i <= 0 || i >= t.length() - 1) {
      return t;
    }
    String pkg = t.substring(0, i).trim();
    String cls = t.substring(i + 1).trim();
    if (pkg.isEmpty() || cls.isEmpty()) {
      return t;
    }
    if (cls.charAt(0) == '.') {
      // 已经是简称写法
      return pkg + "/" + cls;
    }
    String pfx = pkg + ".";
    if (cls.startsWith(pfx) && cls.length() > pfx.length()) {
      return pkg + "/." + cls.substring(pfx.length());
    }
    // 类不在本包（少见）：保持原样，别乱改
    return t;
  }

  /** 按「包名 + 类名（去包前缀）」去重，保留首次出现顺序 */
  public static String dedupe(String raw) {
    String r = normRaw(raw);
    if (r.isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder();
    LinkedHashSet<String> seen = new LinkedHashSet<String>();
    for (String part : r.split(":")) {
      String e = canonicalize(part);
      if (e.isEmpty()) {
        continue;
      }
      String k = e.toLowerCase(Locale.ROOT);
      if (!seen.add(k)) {
        continue;
      }
      if (sb.length() > 0) {
        sb.append(':');
      }
      sb.append(e);
    }
    return sb.toString();
  }

  /** 列表里是否已有我们这个组件（按归一后的包名+类名判断） */
  public static boolean containsOurs(Context c, String raw) {
    if (c == null) {
      return false;
    }
    String want = canonical(c).toLowerCase(Locale.ROOT);
    for (String part : normRaw(raw).split(":")) {
      String e = canonicalize(part);
      if (!e.isEmpty() && e.toLowerCase(Locale.ROOT).equals(want)) {
        return true;
      }
    }
    return false;
  }

  /** dedupe 后按包名+类名判断，没有我们的组件才追加 canonical */
  public static String ensureOurs(Context c, String raw) {
    if (c == null) {
      return dedupe(raw);
    }
    String d = dedupe(raw);
    if (containsOurs(c, d)) {
      return d;
    }
    String canon = canonical(c);
    return d.isEmpty() ? canon : d + ":" + canon;
  }

  /** 去掉某个包的所有组件（反打缴械）；结果仍保持归一化 */
  public static String removePackage(String raw, String pkg) {
    if (pkg == null || pkg.trim().isEmpty()) {
      return canonicalizeList(raw);
    }
    String p = pkg.trim();
    StringBuilder sb = new StringBuilder();
    for (String part : normRaw(raw).split(":")) {
      String e = canonicalize(part);
      if (e.isEmpty()) {
        continue;
      }
      int i = e.indexOf('/');
      String ep = i > 0 ? e.substring(0, i).trim() : e;
      if (ep.equalsIgnoreCase(p)) {
        continue;
      }
      if (sb.length() > 0) {
        sb.append(':');
      }
      sb.append(e);
    }
    return sb.toString();
  }

  private static String canonicalizeList(String raw) {
    StringBuilder sb = new StringBuilder();
    for (String part : normRaw(raw).split(":")) {
      String e = canonicalize(part);
      if (e.isEmpty()) {
        continue;
      }
      if (sb.length() > 0) {
        sb.append(':');
      }
      sb.append(e);
    }
    return sb.toString();
  }

  // ===================== 写 =====================

  /** shell 单引号转义：值可能来自 settings（可被 root/系统写入），不能直接拼进命令 */
  public static String esc(String v) {
    return "'" + (v == null ? "" : v.replace("'", "'\\''")) + "'";
  }

  /** 写回 settings（需要 shell 通道）；成功后同步 accessibility_enabled=1 */
  public static boolean write(Context c, String raw) {
    if (c == null || !Shell.available()) {
      return false;
    }
    try {
      String v = normRaw(raw);
      String cmd = "settings put secure " + KEY + " " + esc(v);
      // 只有列表里确实有我方组件时才打开无障碍总开关；和列表写入合并成一次 shell 调用。
      if (containsOurs(c, v)) cmd += "; settings put secure accessibility_enabled 1";
      Shell.run(cmd);
      // 写入后同步基线，避免检测器把自家写入判成篡改
      try {
        c.getSharedPreferences("lk_defense", 0)
            .edit().putString("base_a11y", v).apply();
      } catch (Throwable ignored) {}
      return true;
    } catch (Throwable t) {
      Log.w(TAG, "写回无障碍列表失败: " + t);
      return false;
    }
  }

  /**
   * 读当前值 → ensureOurs → 有变化才写回。 CounterBootstrap.init 启动时调用一次，把历史遗留的重复/非规范写法收敛掉。
   *
   * @return true = 真的写了（值有变化）；false = 无需写/无 shell
   */
  public static boolean normalizeWrite(Context c) {
    if (c == null || !Shell.available()) {
      return false;
    }
    try {
      String cur = readShell(c);
      String next = ensureOurs(c, cur);
      if (next.equalsIgnoreCase(cur)) {
        return false;
      }
      boolean ok = write(c, next);
      if (ok) {
        Log.i(TAG, "无障碍列表归一化: [" + cur + "] -> [" + next + "]");
        EvidenceLog.action(
            c, c.getPackageName(), CounterStrike.L1, "无障碍列表归一化（去重 / 规范写法）", "a11y-normalize", true);
      }
      return ok;
    } catch (Throwable t) {
      Log.w(TAG, "无障碍列表归一化失败: " + t);
      return false;
    }
  }
}
