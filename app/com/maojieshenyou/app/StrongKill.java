package com.maojieshenyou.app;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 强杀引擎：一次 root/shell 往返，用原始 cmd.orig 批量 force-stop + pidof/kill -9，
 * 解决旧路径每个应用走 am 包装器（约 100ms/个）+ am stop-service/cmd 重复调用导致
 * 清场动辄十几秒、杀完又活的问题。
 *
 * 保护边界：系统应用、关键应用、白名单/内置放行（桌面/输入法/DSH/游龙/Shizuku/Root 管理器等）绝不强杀；
 * 日常应用（微信/支付宝/抖音等）只在显式“强杀/清场”时不再额外豁免（自动处置仍走 Risks.isDailyProtected）。
 */
public final class StrongKill {
  private StrongKill() {}

  private static boolean safeTarget(Context c, String pkg) {
    if (c == null || pkg == null || pkg.isEmpty() || pkg.length() > 180) return false;
    if (!pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")) return false;
    if (pkg.equals(c.getPackageName())) return false;
    try {
      if (Whitelist.isStrongKillProtected(c, pkg)) return false;
      if (CriticalApps.isCritical(c, pkg)) return false;
      ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
      if ((ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) {
        return false;
      }
    } catch (Throwable ignored) {
      return false;
    }
    return true;
  }

  /** 所有可强杀的非白名单第三方应用（不排除日常应用）。 */
  public static List<String> allTargets(Context c) {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    try {
      // 只读内存/磁盘缓存，绝不在面板清场线程里触发 PackageManager 全量扫描（MIUI 上能卡十几秒）
      java.util.List<LockKillerService.Entry> entries = null;
      LockKillerService svc = LockKillerService.instance;
      if (svc != null) {
        try { entries = svc.peekEntries(); } catch (Throwable ignored) {}
      }
      if (entries == null || entries.isEmpty()) {
        try { entries = LockKillerService.readEntryCache(c); } catch (Throwable ignored) {}
      }
      if (entries != null) {
        for (LockKillerService.Entry e : entries) {
          if (e == null || e.pkg == null || e.system) continue;
          if (safeTarget(c, e.pkg)) out.add(e.pkg);
        }
      }
    } catch (Throwable ignored) {
    }
    try {
      String fg = LockKillerService.currentAppForeground();
      if (fg != null && safeTarget(c, fg)) out.add(fg);
    } catch (Throwable ignored) {
    }
    return new ArrayList<>(out);
  }

  public static List<String> filterTargets(Context c, Collection<String> pkgs) {
    LinkedHashSet<String> out = new LinkedHashSet<>();
    if (pkgs == null) return new ArrayList<>();
    for (String p : pkgs) {
      if (safeTarget(c, p)) out.add(p);
    }
    return new ArrayList<>(out);
  }

  private static String buildScript(List<String> pkgs, int rounds) {
    rounds = Math.max(1, Math.min(4, rounds));
    StringBuilder sb = new StringBuilder();
    sb.append("C=/data/local/tmp/maopai_lite/cmd.orig; [ -x \"$C\" ] || C=cmd; ");
    sb.append("K='");
    boolean first = true;
    for (String p : pkgs) {
      if (!first) sb.append(' ');
      first = false;
      sb.append(p);
    }
    sb.append("'; ");
    sb.append("i=0; while [ $i -lt ").append(rounds).append(" ]; do i=$((i+1)); ");
    // 批量 force-stop：原始 cmd.orig 直连，绕过每应用 am/cmd 包装器开销（实测 40 个约 0.7s vs 包装器 4s+）
    sb.append("for p in $K; do \"$C\" activity force-stop ").append(Platform.userArg())
        .append(" \"$p\" >/dev/null 2>&1; done; ");
    // 补刀：把残留进程（含 :remote/守护）按包名 pidof 后 kill -9；root 下生效，shell 下失败也无害
    sb.append("for p in $K; do for x in $(pidof \"$p\" 2>/dev/null); do kill -9 \"$x\" 2>/dev/null; done; done; ");
    sb.append("if [ $i -lt ").append(rounds).append(" ]; then sleep 0.15; fi; ");
    sb.append("done; echo killed");
    return sb.toString();
  }

  /** 批量强杀（root 直连优先，失败或不可用退回当前引擎通道）。返回实际目标数。 */
  public static int stopAll(Context c, Collection<String> pkgs, int rounds) {
    List<String> valid = filterTargets(c, pkgs);
    if (valid.isEmpty()) return 0;
    String cmd = buildScript(valid, rounds);
    String out = "";
    try {
      if (RootEnv.rootAvailable()) out = RootEnv.runRootTransient(cmd);
    } catch (Throwable ignored) {
    }
    if (out == null || !out.contains("killed")) {
      try {
        if (Shell.available()) out = Shell.run(cmd);
      } catch (Throwable ignored) {
      }
    }
    return valid.size();
  }

  /** 强杀单个目标（保留白名单/系统保护）。 */
  public static int stopOne(Context c, String pkg, int rounds) {
    if (!safeTarget(c, pkg)) return 0;
    List<String> list = new ArrayList<>();
    list.add(pkg);
    int n = stopAll(c, list, rounds);
    if (n > 0) {
      try { LockKillerService.noteAction(pkg, "强杀"); } catch (Throwable ignored) {}
    }
    return n;
  }
}
