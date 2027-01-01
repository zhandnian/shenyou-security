package com.maojieshenyou.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.MediaStore;
import android.provider.Settings;
import android.provider.Telephony;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 神罚模式识别系统（防误伤）：
 *  - 系统应用、白名单、日常保护、关键应用、录屏、默认桌面/输入法/短信/拨号/相机/浏览器、本机可信工具：永不自动卸载；
 *  - 已知病毒 / 锁机特征 / 复合证据（霸屏+多次+壁纸）→ 高置信，立即卸载；
 *  - 仅「无障碍悬浮层、设备管理员+霸屏、悬浮窗+劫持」等中等证据 → 先隔离并观察，20 秒内再次命中才卸载；
 *  - 仅全屏/悬浮窗（正常视频、游戏、会议、录屏）不算霸屏，不会自动卸载。
 */
public final class PunishJudge {
  public static final class Decision {
    public final boolean allow;
    public final boolean isolate;
    public final String reason;
    Decision(boolean allow, boolean isolate, String reason) {
      this.allow = allow; this.isolate = isolate; this.reason = reason;
    }
  }

  private static final Map<String, long[]> OBS = new ConcurrentHashMap<>();
  private static final long OBS_WINDOW_MS = 20000L;

  private PunishJudge() {}

  private static boolean isTrustedTool(String pkg) {
    return "com.youlong.tool".equals(pkg)
        || "com.dsharnessmobile.shell".equals(pkg)
        || "moe.shizuku.privileged.api".equals(pkg)
        || "me.weishu.kernelsu".equals(pkg)
        || "com.rifsxd.ksunext".equals(pkg)
        || "com.sukisu.ultra".equals(pkg)
        || "com.lockkiller.app".equals(pkg);
  }

  private static String resolvePkg(PackageManager pm, Intent intent) {
    try {
      ResolveInfo ri = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
      if (ri != null && ri.activityInfo != null) return ri.activityInfo.packageName;
    } catch (Throwable ignored) {}
    return null;
  }

  private static boolean isDefaultRole(Context c, String pkg) {
    try {
      PackageManager pm = c.getPackageManager();
      Intent home = new Intent(Intent.ACTION_MAIN);
      home.addCategory(Intent.CATEGORY_HOME);
      if (pkg.equals(resolvePkg(pm, home))) return true;
      String ime = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
      if (ime != null && (ime.startsWith(pkg + "/") || ime.startsWith(pkg + ":"))) return true;
      try { if (pkg.equals(Telephony.Sms.getDefaultSmsPackage(c))) return true; } catch (Throwable ignored) {}
      Intent dial = new Intent(Intent.ACTION_DIAL);
      if (pkg.equals(resolvePkg(pm, dial))) return true;
      Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
      if (pkg.equals(resolvePkg(pm, cam))) return true;
      Intent web = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("http://example.com"));
      if (pkg.equals(resolvePkg(pm, web))) return true;
    } catch (Throwable ignored) {}
    return false;
  }

  private static boolean excluded(Context c, String pkg) {
    try {
      if (pkg == null || pkg.isEmpty() || pkg.equals(c.getPackageName())) return true;
      if (isTrustedTool(pkg)) return true;
      if ("android".equals(pkg) || pkg.equals("com.android.systemui") || pkg.equals("com.android.settings")
          || pkg.equals("com.android.permissioncontroller") || pkg.startsWith("com.android.permissioncontroller")) return true;
      if (Whitelist.isProtected(c, pkg)) return true;
      if (Risks.isDailyProtected(c, pkg)) return true;
      if (Whitelist.isScreenRecorder(pkg)) return true;
      if (CriticalApps.isCritical(c, pkg)) return true;
      ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
      if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
          || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) return true;
      if (isDefaultRole(c, pkg)) return true;
    } catch (Throwable ignored) {}
    return false;
  }

  private static Decision deny(String why) { return new Decision(false, false, why); }
  private static Decision isolate(String why) { return new Decision(false, true, why); }
  private static Decision allow(String why) { return new Decision(true, false, why); }

  /** 主判定：allow=可直接自动卸载；isolate=先隔离/观察；两者皆非=不处置。 */
  public static Decision judge(Context c, String pkg, String source) {
    if (c == null || pkg == null || !IsolationEngine.valid(pkg)) return deny("包名无效");
    if (excluded(c, pkg)) return deny("系统/白名单/日常/默认角色，防误伤");
    boolean virus = false, lock = false, a11y = false, admin = false, overlay = false, hijack = false;
    try { virus = VirusDb.isKnownVirus(pkg); } catch (Throwable ignored) {}
    try { lock = PrivilegeMonitor.isLockApp(c, pkg); } catch (Throwable ignored) {}
    try { a11y = Risks.accessibilityPackages(c).contains(pkg); } catch (Throwable ignored) {}
    try { admin = AdminRemover.isAdminActive(c, pkg); } catch (Throwable ignored) {}
    try { overlay = Risks.hasOverlay(c, pkg, Risks.uid(c.getPackageManager(), pkg)); } catch (Throwable ignored) {}
    try { hijack = LockKillerService.recentHijack(pkg); } catch (Throwable ignored) {}
    String src = source == null ? "" : source;
    boolean srcScreen = src.contains("hijack") || src.contains("overlay") || src.contains("霸屏")
        || src.contains("panel") || src.contains("lock") || src.contains("foreground");
    // 高置信：已知病毒、锁机特征、复合证据、或“无障碍+霸屏劫持”直接卸载
    if (virus) { OBS.remove(pkg); return allow("已知病毒"); }
    if (lock) { OBS.remove(pkg); return allow("锁机特征"); }
    if (hijack && (src.contains("compound") || src.contains("复合"))) {
      OBS.remove(pkg);
      return allow("复合证据(霸屏+多次+壁纸)");
    }
    if (a11y && hijack) {
      OBS.remove(pkg);
      return allow("无障碍+霸屏劫持");
    }
    // 中等证据：管理员+霸屏，或无障碍/管理员+悬浮层；第一次先隔离观察并记住首击证据，20 秒内二次命中才卸载
    long curMask = (a11y ? 1L : 0L) | (admin ? 2L : 0L) | (overlay ? 4L : 0L)
        | (hijack ? 8L : 0L) | (srcScreen ? 16L : 0L);
    long now = System.currentTimeMillis();
    synchronized (OBS) {
      long[] v = OBS.get(pkg);
      long firstAt = (v != null && now - v[0] <= OBS_WINDOW_MS) ? v[0] : now;
      long mask = curMask;
      int hits = 1;
      if (v != null && now - v[0] <= OBS_WINDOW_MS) {
        mask |= v[2];
        hits = (int) v[1] + 1;
      }
      boolean a11yM = (mask & 1L) != 0L;
      boolean adminM = (mask & 2L) != 0L;
      boolean overlayM = (mask & 4L) != 0L;
      boolean hijackM = (mask & 8L) != 0L;
      boolean srcM = (mask & 16L) != 0L;
      boolean medium = (a11yM && (overlayM || hijackM || srcM))
          || (adminM && (overlayM || hijackM || srcM));
      if (medium) {
        if (hits >= 2) {
          OBS.remove(pkg);
          return allow("二次确认（" + (a11yM ? "无障碍" : "管理员") + "+霸屏）");
        }
        OBS.put(pkg, new long[] {firstAt, 1, mask});
        return isolate("识别观察 1/2（" + (a11yM ? "无障碍" : "管理员") + "+霸屏）");
      }
      OBS.remove(pkg);
      if (hijack || srcScreen || overlay) return isolate("证据不足，先隔离");
      return deny("无霸屏/高危证据");
    }
  }
}
