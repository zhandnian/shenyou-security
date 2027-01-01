package com.maojieshenyou.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.provider.Settings;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 病毒防护（RAT 预防）：新装/升级基线、提权监控（无障碍/设备管理员）、短信库读取监控。 高危锁机类新增管理员会请求自动移除；其余结果写日志并弹高优先级通知。 */
public final class AvGuard {
  public static final String TAG = "病毒防护";
  private static final String CH = "maopai_av";
  private static volatile boolean started = false;
  private static volatile long lastSmsCheck = 0L;
  private static int noticeId = 9000;
  private static final Set<String> alerted = new HashSet<>();
  private static final String BASELINE_FILE = "av_baseline.tsv";
  private static final int BASELINE_VERSION = 2;
  /** 应用升级基线中重点关注的权限（新增这些权限才告警）。 */
  private static final String[] DANGER_PERMS = {
    "android.permission.READ_SMS",
    "android.permission.RECEIVE_SMS",
    "android.permission.SEND_SMS",
    "android.permission.READ_CONTACTS",
    "android.permission.WRITE_CONTACTS",
    "android.permission.READ_CALL_LOG",
    "android.permission.WRITE_CALL_LOG",
    "android.permission.RECORD_AUDIO",
    "android.permission.CAMERA",
    "android.permission.ACCESS_FINE_LOCATION",
    "android.permission.ACCESS_COARSE_LOCATION",
    "android.permission.SYSTEM_ALERT_WINDOW",
    "android.permission.REQUEST_INSTALL_PACKAGES",
    "android.permission.PACKAGE_USAGE_STATS",
    "android.permission.READ_PHONE_STATE"
  };

  private AvGuard() {}

  static boolean enabled(Context c) {
    return GuardPrefs.getBoolean(c, "av_enabled", true);
  }

  static void ensure(final Context c) {
    if (!enabled(c) || started) return;
    started = true;
    Thread t =
        new Thread(
            new Runnable() {
              @Override
              public void run() {
                try {
                  Thread.sleep(3000L);
                } catch (Throwable ignored) {
                }
                long lastMain = 0L;
                while (true) {
                  if (!enabled(c)) {
                    started = false;
                    return;
                  }
                  long now = System.currentTimeMillis();
                  if (now - lastMain >= 30000L) { // 15 秒一次，降低常驻开销
                    lastMain = now;
                    try {
                      checkInstall(c);
                    } catch (Throwable ignored) {
                    }
                    try {
                      checkPrivilege(c);
                    } catch (Throwable ignored) {
                    }
                  }
                  try {
                    if (now - lastSmsCheck > 45000L) {
                      lastSmsCheck = now;
                      checkSmsRead(c);
                    }
                  } catch (Throwable ignored) {
                  }
                  try {
                    Thread.sleep(5000L);
                  } catch (Throwable ignored) {
                  }
                }
              }
            },
            "lk-av-guard");
    t.setDaemon(true);
    t.start();
  }

  /** 手动“立即扫描”。 */
  static void scanNow(final Context c) {
    Bg.run(
            new Runnable() {
              public void run() {
                ModuleLogs.add(TAG, "扫描：检查新装应用…");
                try {
                  checkInstall(c);
                } catch (Throwable ignored) {
                }
                ModuleLogs.add(TAG, "扫描：检查提权状态（无障碍/设备管理员）…");
                try {
                  checkPrivilege(c);
                } catch (Throwable ignored) {
                }
                ModuleLogs.add(TAG, "扫描：检查短信库读取…");
                try {
                  checkSmsRead(c);
                } catch (Throwable ignored) {
                }
                ModuleLogs.add(TAG, "手动扫描完成");
              }
            });
  }

  private static android.content.SharedPreferences state(Context c) {
    return c.getSharedPreferences("lk_guard_prefs", 0);
  }

  static void resetBaseline(Context c) {
    try {
      baselineFile(c).delete();
    } catch (Throwable ignored) {
    }
    state(c)
        .edit()
        .remove("av_known_pkgs")
        .remove("av_last_a11y")
        .remove("av_last_admin")
        .remove("av_baseline_ver")
        .apply();
  }

  // ------------------------------------------------------------ 新装扫描

  private static File baselineFile(Context c) {
    return new File(c.getFilesDir(), BASELINE_FILE);
  }

  private static int detailFlags() {
    return (Build.VERSION.SDK_INT >= 28
            ? PackageManager.GET_SIGNING_CERTIFICATES
            : PackageManager.GET_SIGNATURES)
        | PackageManager.GET_PERMISSIONS;
  }

  private static long versionOf(PackageInfo pi) {
    try {
      return Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
    } catch (Throwable ignored) {
      return pi.versionCode;
    }
  }

  private static int privilegeFlags(PackageInfo pi) {
    int flags = 0;
    try {
      if (pi.requestedPermissions != null) {
        for (String p : pi.requestedPermissions) {
          if ("android.permission.BIND_DEVICE_ADMIN".equals(p)) flags |= 2;
        }
      }
      if (pi.services != null) {
        for (ServiceInfo si : pi.services) {
          if (si == null) continue;
          if ("android.permission.BIND_ACCESSIBILITY_SERVICE".equals(si.permission)) flags |= 1;
          if ("android.permission.BIND_DEVICE_ADMIN".equals(si.permission)) flags |= 2;
        }
      }
      if (pi.receivers != null) {
        for (android.content.pm.ActivityInfo ai : pi.receivers) {
          if (ai == null || ai.permission == null) continue;
          if ("android.permission.BIND_DEVICE_ADMIN".equals(ai.permission.toString())) flags |= 2;
        }
      }
    } catch (Throwable ignored) {
    }
    return flags;
  }

  private static long dangerMask(PackageInfo pi) {
    long mask = 0;
    try {
      if (pi.requestedPermissions != null) {
        for (String p : pi.requestedPermissions) {
          if (p == null) continue;
          for (int i = 0; i < DANGER_PERMS.length; i++) {
            if (DANGER_PERMS[i].equals(p)) {
              mask |= (1L << i);
              break;
            }
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return mask;
  }

  private static String signatureHash(PackageInfo pi) {
    try {
      android.content.pm.Signature[] sigs = null;
      if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) {
        sigs = pi.signingInfo.getApkContentsSigners();
      }
      if (sigs == null) sigs = pi.signatures;
      if (sigs == null || sigs.length == 0) return "";
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      for (android.content.pm.Signature sig : sigs) {
        if (sig != null) md.update(sig.toByteArray());
      }
      byte[] d = md.digest();
      StringBuilder sb = new StringBuilder(d.length * 2);
      for (byte b : d) {
        int v = b & 0xff;
        if (v < 16) sb.append('0');
        sb.append(Integer.toHexString(v));
      }
      return sb.toString();
    } catch (Throwable ignored) {
      return "";
    }
  }

  private static String baselineLine(PackageInfo pi) {
    return pi.packageName
        + "\t"
        + versionOf(pi)
        + "\t"
        + privilegeFlags(pi)
        + "\t"
        + dangerMask(pi)
        + "\t"
        + signatureHash(pi);
  }

  private static String[] parts(String line) {
    return line == null ? new String[0] : line.split("\t", -1);
  }

  private static long entryVersion(String line) {
    String[] p = parts(line);
    try {
      return p.length > 1 ? Long.parseLong(p[1]) : -1;
    } catch (Throwable ignored) {
      return -1;
    }
  }

  private static int entryFlags(String line) {
    String[] p = parts(line);
    try {
      return p.length > 2 ? Integer.parseInt(p[2]) : 0;
    } catch (Throwable ignored) {
      return 0;
    }
  }

  private static long entryMask(String line) {
    String[] p = parts(line);
    try {
      return p.length > 3 ? Long.parseLong(p[3]) : 0;
    } catch (Throwable ignored) {
      return 0;
    }
  }

  private static String entrySig(String line) {
    String[] p = parts(line);
    return p.length > 4 ? p[4] : "";
  }

  private static Map<String, String> readBaseline(Context c) {
    Map<String, String> out = new HashMap<>();
    BufferedReader r = null;
    try {
      File f = baselineFile(c);
      if (!f.exists() || f.length() > 2L * 1024L * 1024L) return out;
      r = new BufferedReader(new FileReader(f));
      String line;
      while ((line = r.readLine()) != null) {
        int tab = line.indexOf('\t');
        if (tab > 0) out.put(line.substring(0, tab), line);
      }
    } catch (Throwable ignored) {
    } finally {
      if (r != null) {
        try {
          r.close();
        } catch (Throwable ignored) {
        }
      }
    }
    return out;
  }

  private static void writeBaseline(Context c, Map<String, String> map) {
    FileWriter w = null;
    File tmp = null;
    try {
      File f = baselineFile(c);
      tmp = new File(f.getParentFile(), BASELINE_FILE + ".tmp");
      w = new FileWriter(tmp, false);
      for (String line : map.values()) {
        if (line == null) continue;
        w.write(line);
        w.write('\n');
      }
      w.flush();
      w.close();
      w = null;
      if (!tmp.renameTo(f)) {
        // 少数文件系统 rename 失败时退化为覆盖写；下一次巡检会重建。
        w = new FileWriter(f, false);
        for (String line : map.values()) {
          if (line == null) continue;
          w.write(line);
          w.write('\n');
        }
        w.close();
        w = null;
        tmp.delete();
      }
    } catch (Throwable ignored) {
      if (tmp != null) tmp.delete();
    } finally {
      if (w != null) {
        try {
          w.close();
        } catch (Throwable ignored) {
        }
      }
    }
  }

  private static Map<String, String> baselineForVisibleApps(Context c) {
    Map<String, String> out = new HashMap<>();
    try {
      PackageManager pm = c.getPackageManager();
      Set<String> pkgs = new HashSet<>();
      pkgs.add(c.getPackageName());
      try {
        android.content.Intent main = new android.content.Intent(android.content.Intent.ACTION_MAIN);
        main.addCategory(android.content.Intent.CATEGORY_LAUNCHER);
        List<android.content.pm.ResolveInfo> ris = pm.queryIntentActivities(main, 0);
        if (ris != null) {
          for (android.content.pm.ResolveInfo ri : ris) {
            if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
              pkgs.add(ri.activityInfo.packageName);
            }
          }
        }
      } catch (Throwable ignored) {
      }
      try {
        String a11y =
            Settings.Secure.getString(
                c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (a11y != null) {
          for (String s : a11y.split(":")) {
            int slash = s.indexOf('/');
            if (slash > 0) pkgs.add(s.substring(0, slash));
          }
        }
      } catch (Throwable ignored) {
      }
      try {
        android.app.admin.DevicePolicyManager dpm =
            (android.app.admin.DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (dpm != null) {
          List<android.content.ComponentName> admins = dpm.getActiveAdmins();
          if (admins != null) {
            for (android.content.ComponentName cn : admins) {
              if (cn != null) pkgs.add(cn.getPackageName());
            }
          }
        }
      } catch (Throwable ignored) {
      }
      for (String pkg : pkgs) {
        try {
          PackageInfo pi = pm.getPackageInfo(pkg, detailFlags());
          if (pi != null) out.put(pkg, baselineLine(pi));
        } catch (Throwable ignored) {
        }
      }
    } catch (Throwable ignored) {
    }
    return out;
  }

  /** 包安装/替换广播：升级时对比旧基线；新装时补基线并走新装扫描。在 GuardService 后台线程调用。 */
  static void onPackageChanged(Context c, String pkg, boolean replaced) {
    if (c == null || pkg == null || pkg.isEmpty()) return;
    synchronized (AvGuard.class) {
    try {
      PackageManager pm = c.getPackageManager();
      PackageInfo pi = pm.getPackageInfo(pkg, detailFlags());
      if (pi == null) return;
      Map<String, String> base = readBaseline(c);
      String oldLine = base.get(pkg);
      String freshLine = baselineLine(pi);
      // 新装（含卸载后重装）：刷新基线并走新装扫描；只有覆盖更新才做升级差分。
      if (oldLine == null || !replaced) {
        base.put(pkg, freshLine);
        writeBaseline(c, base);
        if (oldLine == null) {
          try {
            evaluate(c, pkg);
          } catch (Throwable ignored) {
          }
        }
        return;
      }
      long ov = entryVersion(oldLine);
      long cv = versionOf(pi);
      if (replaced || ov < 0 || ov != cv) {
        String msg = diffBaseline(c, pkg, oldLine, freshLine, pi, ov, cv);
        if (msg != null) alert(c, pkg, msg);
        base.put(pkg, freshLine);
        writeBaseline(c, base);
      }
    } catch (Throwable ignored) {
    }
    }
  }

  private static void checkInstall(Context c) {
    PackageManager pm = c.getPackageManager();
    List<PackageInfo> list;
    try {
      list = pm.getInstalledPackages(0);
    } catch (Throwable t) {
      return;
    }
    Map<String, String> base = readBaseline(c);
    android.content.SharedPreferences sp = state(c);
    if (base.isEmpty() || sp.getInt("av_baseline_ver", 0) != BASELINE_VERSION) {
      // 首次运行/基线格式升级：建立当前可见应用的签名、权限、组件基线，不报警。
      // 注意：MIUI/HyperOS 上带 flags 的 getInstalledPackages 只返回本应用（已实测），
      // 所以这里改用桌面启动项枚举 + 当前无障碍/管理员持有者，再逐个查询 PackageInfo。
      try {
        Map<String, String> fresh = baselineForVisibleApps(c);
        if (!fresh.isEmpty()) {
          writeBaseline(c, fresh);
          sp.edit().putInt("av_baseline_ver", BASELINE_VERSION).apply();
          ModuleLogs.add(TAG, "升级基线：已建立 " + fresh.size() + " 个应用指纹");
        }
      } catch (Throwable ignored) {
      }
      return;
    }

    Map<String, String> changed = new HashMap<>();
    List<String> added = new ArrayList<>();
    for (PackageInfo pi : list) {
      if (pi == null || pi.packageName == null) continue;
      String pkg = pi.packageName;
      String old = base.get(pkg);
      if (old == null) {
        added.add(pkg);
        continue;
      }
      try {
        long ov = entryVersion(old);
        long cv = versionOf(pi);
        if (ov >= 0 && ov != cv) {
          PackageInfo det = pm.getPackageInfo(pkg, detailFlags());
          String freshLine = baselineLine(det);
          changed.put(pkg, freshLine);
          String msg = diffBaseline(c, pkg, old, freshLine, det, ov, cv);
          if (msg != null) alert(c, pkg, msg);
        }
      } catch (Throwable ignored) {
      }
    }

    for (String pkg : added) {
      try {
        PackageInfo det = pm.getPackageInfo(pkg, detailFlags());
        String line = baselineLine(det);
        base.put(pkg, line);
        changed.put(pkg, line);
      } catch (Throwable ignored) {
      }
      try {
        evaluate(c, pkg);
      } catch (Throwable ignored) {
      }
    }

    if (!changed.isEmpty()) {
      base.putAll(changed);
      writeBaseline(c, base);
    }
  }

  private static String diffBaseline(
      Context c, String pkg, String oldLine, String newLine, PackageInfo pi, long oldVer, long newVer) {
    try {
      if (pi.applicationInfo == null) return null;
      if (pi.applicationInfo.uid < android.os.Process.FIRST_APPLICATION_UID) return null;
      if (AvPerms.isRealSystemApp(c, pi)) return null;
      if (ignored(c, pkg)) return null;
    } catch (Throwable ignored) {
      return null;
    }
    String label = pkg;
    try {
      label = c.getPackageManager().getApplicationLabel(pi.applicationInfo).toString();
    } catch (Throwable ignored) {
    }
    StringBuilder sb = new StringBuilder();
    String oldSig = entrySig(oldLine);
    String newSig = entrySig(newLine);
    if (!oldSig.isEmpty() && !newSig.isEmpty() && !oldSig.equals(newSig)) {
      sb.append("签名变化；");
    }
    int oldFlags = entryFlags(oldLine);
    int newFlags = entryFlags(newLine);
    if ((newFlags & 1) != 0 && (oldFlags & 1) == 0) sb.append("新增无障碍服务；");
    if ((newFlags & 2) != 0 && (oldFlags & 2) == 0) sb.append("新增设备管理器；");
    long addedMask = entryMask(newLine) & ~entryMask(oldLine);
    if (addedMask != 0) {
      sb.append("新增危险权限: ");
      boolean first = true;
      for (int i = 0; i < DANGER_PERMS.length; i++) {
        if ((addedMask & (1L << i)) == 0) continue;
        if (!first) sb.append(", ");
        sb.append(DANGER_PERMS[i].replace("android.permission.", ""));
        first = false;
      }
      sb.append("；");
    }
    if (newVer < oldVer) sb.append("版本回退；");
    if (sb.length() == 0) return null;
    return "应用升级变化：" + label + " (" + pkg + ") " + sb;
  }

  private static void evaluate(Context c, String pkg) {
    PackageInfo pi;
    try {
      pi = c.getPackageManager().getPackageInfo(pkg, 0);
    } catch (Throwable t) {
      return;
    }
    if (pi.applicationInfo == null) return;
    if (pi.applicationInfo.uid < android.os.Process.FIRST_APPLICATION_UID) return; // 系统 UID 跳过
    if (AvPerms.isRealSystemApp(c, pi)) return; // 真系统应用不报警

    String label;
    try {
      label = c.getPackageManager().getApplicationLabel(pi.applicationInfo).toString();
    } catch (Throwable t) {
      label = pkg;
    }
    long size = 0;
    try {
      String src = pi.applicationInfo.sourceDir;
      if (src != null) size = new File(src).length();
    } catch (Throwable ignored) {
    }

    boolean a11y = false, admin = false, sms = false;
    try {
      if (pi.requestedPermissions != null) {
        for (String p : pi.requestedPermissions) {
          if (p == null) continue;
          if (p.contains("READ_SMS") || p.contains("RECEIVE_SMS")) sms = true;
          if (p.contains("BIND_DEVICE_ADMIN")) admin = true;
        }
      }
    } catch (Throwable ignored) {
    }
    try {
      if (pi.services != null) {
        for (ServiceInfo si : pi.services) {
          if (si == null) continue;
          if ("android.permission.BIND_ACCESSIBILITY_SERVICE".equals(si.permission)) a11y = true;
          if ("android.permission.BIND_DEVICE_ADMIN".equals(si.permission)) admin = true;
        }
      }
    } catch (Throwable ignored) {
    }

    boolean sysLike = AvPerms.looksSystemLabel(label);

    if (a11y && sms) {
      alert(c, pkg, "高危：装完就同时要「无障碍 + 短信」——典型验证码窃取组合（" + label + "）");
      return;
    }
    if (admin && sms) {
      alert(c, pkg, "高危：同时要「设备管理员 + 短信」——典型 RAT 组合（" + label + "）");
      return;
    }
    if (size > 0 && size < 512000 && sysLike) {
      alert(c, pkg, "可疑：只有 " + (size / 1024) + "KB 却叫「" + label + "」，注意是不是伪装系统服务");
      return;
    }
    if (a11y) {
      alert(c, pkg, "留意：新装应用「" + label + "」声明了无障碍服务，确认是你自己装的");
      return;
    }
    ModuleLogs.add(TAG, "新装：" + pkg + "（" + label + "，" + (size / 1024) + "KB）");
  }

  // ------------------------------------------------------------ 提权监控

  private static void checkPrivilege(Context c) {
    android.content.SharedPreferences sp = state(c);

    String a11y = "";
    try {
      a11y =
          Settings.Secure.getString(
              c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
    } catch (Throwable ignored) {
    }
    if (a11y == null) a11y = "";
    String lastA11y = sp.getString("av_last_a11y", null);
    if (lastA11y != null && !a11y.equals(lastA11y)) {
      Set<String> before = new HashSet<>();
      for (String s : lastA11y.split(":")) if (!s.isEmpty()) before.add(s);
      for (String s : a11y.split(":")) {
        if (s.isEmpty() || before.contains(s)) continue;
        if (s.contains("com.android") || s.contains("com.lockkiller") || s.contains("com.miui"))
          continue;
        // v11.3：本机工具（DSH 设备控制）与用户白名单不告警
        if (ignored(c, s.split("/")[0])) continue;
        alert(c, s, "新的无障碍服务被开启：" + s + "（可能被用来读屏/点按/劫持）");
      }
    }
    sp.edit().putString("av_last_a11y", a11y).apply();

    String admin = "";
    try {
      android.app.admin.DevicePolicyManager dpm =
          (android.app.admin.DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
      if (dpm != null) {
        List<android.content.ComponentName> admins = dpm.getActiveAdmins();
        StringBuilder sb = new StringBuilder();
        if (admins != null)
          for (android.content.ComponentName cn : admins) {
            if (cn != null) sb.append(cn.flattenToString()).append(':');
          }
        admin = sb.toString();
      }
    } catch (Throwable ignored) {
    }
    String lastAdmin = sp.getString("av_last_admin", null);
    if (lastAdmin != null && !admin.equals(lastAdmin)) {
      Set<String> before = new HashSet<>();
      for (String s : lastAdmin.split(":")) if (!s.isEmpty()) before.add(s);
      for (String s : admin.split(":")) {
        if (s.isEmpty() || before.contains(s)) continue;
        if (s.contains("com.lockkiller") || s.contains("com.android") || s.contains("com.miui"))
          continue;
        alert(c, s, "新的设备管理员被激活：" + s + "（可锁屏/清数据/改密码）");
        try {
          String adminPkg = s.indexOf('/') > 0 ? s.substring(0, s.indexOf('/')) : s;
          if (VirusDb.isKnownVirus(adminPkg) || PrivilegeMonitor.isLockApp(c, adminPkg)) {
            ModuleLogs.add(TAG, "高危锁机类新增管理员，已请求移除: " + s);
            AdminRemover.request(c, adminPkg);
          }
        } catch (Throwable ignored) {
        }
      }
    }
    sp.edit().putString("av_last_admin", admin).apply();
  }

  // ------------------------------------------------------------ 短信库监控

  /** 短信库文件名在不同 ROM 上不一样：AOSP/小米/三星多是 mmssms.db，Google Messages 用 bugle_db。 */
    private static final String SMS_DB_GREP =
      "/(com\\.android\\.providers\\.telephony|com\\.google\\.android\\.apps\\.messaging)/databases/(mmssms|bugle_db)";


  private static void checkSmsRead(Context c) {
    if (!RootShell.isAvailable()) return;
    if (!GuardPrefs.getBoolean(c, "av_sms_monitor", true)) return;
    String out;
    try {
      int firstAppUid = android.os.Process.FIRST_APPLICATION_UID;
      out =
          RootShell.run(
              "for p in $(ls -l /proc/*/fd 2>/dev/null | grep -Ei '"
                  + SMS_DB_GREP
                  + "' | "
                  + "sed 's#.*/proc/##; s#/fd.*##' | sort -u); do "
                  + "[ -d /proc/$p ] || continue; "
                  + "u=$(awk '/^Uid:/{print $2}' /proc/$p/status 2>/dev/null); "
                  + "case \"$u\" in ''|*[!0-9]*) continue ;; esac; "
                  + "[ \"$u\" -ge "
                  + firstAppUid
                  + " ] 2>/dev/null || continue; "
                  + "cmd=$(cat /proc/$p/cmdline 2>/dev/null | tr '\\0' ' '); "
                  + "[ -n \"$cmd\" ] && echo \"$u $cmd\"; done 2>/dev/null");
    } catch (Throwable t) {
      return;
    }
    if (out == null || out.trim().isEmpty()) return;
    Set<String> white = smsWhitelist(c);
    for (String line : out.split("\n")) {
      final String p = line.trim();
      if (p.isEmpty()) continue;
      int sp = p.indexOf(' ');
      if (sp <= 0) continue;
      String uidStr = p.substring(0, sp).trim();
      if (!uidStr.matches("[0-9]+")) continue; // 过滤 Terminated/Killed/cat 等 shell 提示语
      String proc = p.substring(sp + 1).trim();
      if (proc.isEmpty()) continue;
      if (proc.equals("Terminated") || proc.equals("Killed") || proc.startsWith("cat:")
          || proc.startsWith("/proc/")) continue;
      String pkg = proc.split(":")[0].split(" ")[0].trim();
      // 只接受正常包名格式，避免把 Terminated 之类的文本当应用名弹告警
      if (pkg.isEmpty() || !pkg.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")) continue;
      if (white.contains(pkg)) continue;
      if (pkg.contains("com.lockkiller")) continue;
      // v11.3：系统组件（WebView/MediaProvider 等）与本机工具不算验证码窃取
      if (ignored(c, pkg)) continue;
      String low = pkg.toLowerCase();
      // 各厂商短信/电话模块名字千奇百怪，按关键词整体放行
      if (low.contains("sms")
          || low.contains("mms")
          || low.contains("messag")
          || low.contains("telephony")
          || low.contains("xmsf")
          || low.contains("dialer")
          || low.contains(".phone")) continue;
      alertOnce(c, "sms:" + pkg, pkg, "进程正在读取短信数据库：" + pkg + "（可能是验证码窃取）");
    }
  }

  /** 动态白名单：默认短信应用、电话/短信 provider、以及系统应用里本身持有 READ_SMS 的 （各厂商短信/电话模块名字都不一样，逐个写死必漏）。 */
  private static boolean ignored(Context c, String pkg) {
    try {
      if (VirusDb.excludedPkg(pkg)) return true;
      if (Whitelist.isProtected(c, pkg)) return true;
      android.content.pm.ApplicationInfo ai =
          c.getPackageManager().getApplicationInfo(pkg, 0);
      if ((ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) return true;
    } catch (Throwable ignored) {
    }
    return false;
  }

  private static Set<String> smsWhitelist(Context c) {
    Set<String> w = new HashSet<>();
    w.add(c.getPackageName());
    w.add("com.android.providers.telephony");
    try {
      String def = android.provider.Telephony.Sms.getDefaultSmsPackage(c);
      if (def != null) w.add(def);
    } catch (Throwable ignored) {
    }
    try {
      android.content.pm.PackageManager pm = c.getPackageManager();
      for (PackageInfo pi :
          pm.getInstalledPackages(android.content.pm.PackageManager.GET_PERMISSIONS)) {
        if (pi.applicationInfo == null) continue;
        int flags = pi.applicationInfo.flags;
        if ((flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0)
          continue;
        if (pi.requestedPermissions == null) continue;
        for (String perm : pi.requestedPermissions) {
          if ("android.permission.READ_SMS".equals(perm)) {
            w.add(pi.packageName);
            break;
          }
        }
      }
    } catch (Throwable ignored) {
    }
    return w;
  }

  // ------------------------------------------------------------ 报警

  private static void alertOnce(Context c, String key, String pkg, String msg) {
    synchronized (alerted) {
      if (alerted.contains(key)) return;
      alerted.add(key);
    }
    alert(c, pkg, msg);
  }

  private static void alert(Context c, String pkg, String msg) {
    ModuleLogs.add(TAG, msg);
    try {
      NotificationManager nm =
          (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm == null) return;
      if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null) {
        NotificationChannel ch =
            new NotificationChannel(CH, "病毒防护告警", NotificationManager.IMPORTANCE_HIGH);
        ch.enableVibration(true);
        nm.createNotificationChannel(ch);
      }
      Notification.Builder b =
          Build.VERSION.SDK_INT >= 26
              ? new Notification.Builder(c, CH)
              : new Notification.Builder(c);
      b.setContentTitle("神游 · 病毒防护告警")
          .setContentText(msg)
          .setStyle(new Notification.BigTextStyle().bigText(msg))
          .setSmallIcon(android.R.drawable.stat_sys_warning)
          .setAutoCancel(true);
      nm.notify(noticeId++, b.build());
      if (noticeId > 9100) noticeId = 9000;
    } catch (Throwable ignored) {
    }
  }
}
