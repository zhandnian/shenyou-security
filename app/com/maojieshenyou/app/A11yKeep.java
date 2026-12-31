package com.maojieshenyou.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/** 神游安全 · A11yKeep。 */
public final class A11yKeep {
  private static final String KEY = "a11y_keep";
  private static final String PREFS = "lk_prefs";
  private static volatile String lastSynced;
  private static volatile long lastWriteAt;

  private A11yKeep() {}

  public static List<String> candidates(Context context) {
    ArrayList arrayList = new ArrayList();
    Set<String> setAccessibilityCapable = Risks.accessibilityCapable(context, true);
    PackageManager packageManager = context.getPackageManager();
    for (String str : setAccessibilityCapable) {
      if (!str.equals(context.getPackageName())) {
        try {
          if (packageManager.getApplicationInfo(str, 0) != null) {
            arrayList.add(str);
          }
        } catch (Throwable unused) {
        }
      }
    }
    Collections.sort(
        arrayList,
        new Comparator<String>() {
          @Override // java.util.Comparator
          public int compare(String str2, String str3) {
            return str2.compareToIgnoreCase(str3);
          }
        });
    return arrayList;
  }

  private static boolean on(Context c) {
    try {
      return c.getSharedPreferences("lk_prefs", 0).getBoolean("a11y_keep_on", true);
    } catch (Throwable t) {
      return true;
    }
  }

    /** 把保活清单里的无障碍组件补回系统列表，返回补回数量。 */
public static int enforce(Context context) {
    if (!on(context)) return 0;
    boolean z;
    String strServiceComponent;
    Set<String> setKept = kept(context);
    if (setKept.isEmpty()
        || !Shell.available()
        || !Master.isOn(context)
        || LockKillerService.isPanelOpen()
        || System.currentTimeMillis() - lastWriteAt < 15000) {
      return 0;
    }
    try {
      String strTrim = Shell.run("settings get secure enabled_accessibility_services").trim();
      if ("null".equalsIgnoreCase(strTrim)) {
        strTrim = "";
      }
      ArrayList<String> arrayList = new ArrayList();
      for (String str : strTrim.split(":")) {
        if (!str.isEmpty()) {
          arrayList.add(str);
        }
      }
      int i = 0;
      for (String str2 : setKept) {
        Iterator it = arrayList.iterator();
        while (true) {
          if (!it.hasNext()) {
            z = false;
            break;
          }
          if (((String) it.next()).startsWith(str2 + "/")) {
            z = true;
            break;
          }
        }
        if (!z && (strServiceComponent = serviceComponent(context, str2)) != null) {
          arrayList.add(strServiceComponent);
          i++;
        }
      }
      if (i > 0) {
        StringBuilder sb = new StringBuilder();
        for (String str3 : arrayList) {
          if (sb.length() > 0) {
            sb.append(':');
          }
          sb.append(str3);
        }
        // v4.18：写回前归一化（去重 + canonical 写法），不再用 /data/local/tmp 临时文件
        String next = com.maojieshenyou.app.defense.A11yList.ensureOurs(context, sb.toString());
        com.maojieshenyou.app.defense.A11yList.write(context, next);
        lastWriteAt = System.currentTimeMillis();
        Log.i("LKKiller", "无障碍保活：补回 " + i + " 个应用的无障碍");
        LockKillerService.addLog("无障碍保活：已补回 " + i + " 个应用");
      }
      return i;
    } catch (Throwable unused) {
      return 0;
    }
  }

  public static boolean isKept(Context context, String str) {
    return kept(context).contains(str);
  }

  public static Set<String> kept(Context context) {
    Set<String> raw =
        new HashSet(
            context.getSharedPreferences("lk_prefs", 0).getStringSet(KEY, new HashSet()));
    // 过滤已卸载的应用，避免重装后“幽灵保活”
    Set<String> alive = new HashSet<>();
    boolean changed = false;
    for (String p : raw) {
      try {
        context.getPackageManager().getPackageInfo(p, 0);
        // 锁机/病毒特征的应用不允许靠保活名单“秒开”无障碍
        String low = p.toLowerCase();
        if (com.maojieshenyou.app.VirusDb.isKnownVirus(p)
            || low.contains(".lock")
            || low.contains("locks")
            || low.contains("suoji")) {
          changed = true;
          continue;
        }
        alive.add(p);
      } catch (Throwable t) {
        changed = true;
      }
    }
    if (changed) {
      context.getSharedPreferences("lk_prefs", 0).edit().putStringSet(KEY, alive).apply();
    }
    return alive;
  }

  /** 应用被卸载时立即从保活名单移除。 */
  public static void remove(Context context, String pkg) {
    try {
      Set<String> set = kept(context);
      if (set.remove(pkg)) {
        context.getSharedPreferences("lk_prefs", 0).edit().putStringSet(KEY, set).apply();
        com.maojieshenyou.app.LockKillerService.addLog("保活名单：已移除卸载应用 " + pkg);
      }
    } catch (Throwable ignored) {}
  }

  public static String serviceComponent(Context context, String str) {
    PackageManager packageManager = context.getPackageManager();
    try {
      PackageInfo packageInfo = packageManager.getPackageInfo(str, 4);
      if (packageInfo != null && packageInfo.services != null) {
        for (ServiceInfo serviceInfo : packageInfo.services) {
          if (serviceInfo.permission != null
              && serviceInfo.permission.contains("BIND_ACCESSIBILITY_SERVICE")) {
            return str + "/" + serviceInfo.name;
          }
        }
      }
    } catch (Throwable unused) {
    }
    try {
      for (ResolveInfo resolveInfo :
          packageManager.queryIntentServices(
              new Intent("android.accessibilityservice.AccessibilityService"), 0)) {
        if (resolveInfo.serviceInfo != null && str.equals(resolveInfo.serviceInfo.packageName)) {
          return str + "/" + resolveInfo.serviceInfo.name;
        }
      }
      return null;
    } catch (Throwable unused2) {
      return null;
    }
  }

  public static void setKept(Context context, Set<String> set) {
    context.getSharedPreferences("lk_prefs", 0).edit().putStringSet(KEY, new HashSet(set)).apply();
  }

    /** 把保活清单导出到 /data/local/tmp/mk_a11y_keep，供门禁/哨兵补回。 */
public static void sync(Context context) {
    try {
      if (!on(context)) {
        return;
      }
      if (Shell.available() && Master.isOn(context)) {
        StringBuilder sb = new StringBuilder();
        for (String str : kept(context)) {
          if (VirusDb.isKnownVirus(str)) {
            Log.w("LKKiller", "保活跳过病毒库应用: " + str);
          } else {
            String strServiceComponent = serviceComponent(context, str);
            if (strServiceComponent != null && !strServiceComponent.isEmpty()) {
              sb.append(strServiceComponent);
              sb.append('\n');
            }
          }
        }
        String string = sb.toString();
        if (string.equals(lastSynced)
            && new java.io.File("/data/local/tmp/mk_a11y_keep").exists()) {
          return;
        }
        File file = new File(context.getFilesDir(), "a11y_keep.txt");
        int length = 0;
        FileOutputStream fileOutputStream = new FileOutputStream(file, false);
        fileOutputStream.write(string.getBytes("UTF-8"));
        fileOutputStream.close();
        // v11.3：同步给门禁/哨兵，让"别人的无障碍"也按 2 秒节奏补回
        try {
          java.io.File kf = new java.io.File(context.getCacheDir(), "mk_a11y_keep.tmp");
          FileOutputStream kfo = new FileOutputStream(kf, false);
          kfo.write(string.getBytes("UTF-8"));
          kfo.close();
          Shell.run(
              "mkdir -p /data/local/tmp; cp -f '"
                  + kf.getAbsolutePath()
                  + "' /data/local/tmp/mk_a11y_keep; chmod 644 /data/local/tmp/mk_a11y_keep; echo"
                  + " ok");
        } catch (Throwable ignored) {
        }
        Log.i(
            "LKKiller",
            "无障碍保活清单已更新（本地），共 " + (string.isEmpty() ? 0 : string.split("\n").length) + " 项");
        lastSynced = string;
        StringBuilder sb2 = new StringBuilder();
        sb2.append("无障碍保活清单已同步给哨兵，共 ");
        if (!string.isEmpty()) {
          length = string.split("\n").length;
        }
        sb2.append(length);
        sb2.append(" 项");
        Log.i("LKKiller", sb2.toString());
      }
    } catch (Throwable th) {
      Log.w("LKKiller", "同步保活清单失败: " + th);
    }
  }

  public static void toggle(Context context, String str) {
    Set<String> setKept = kept(context);
    if (!setKept.remove(str)) {
      setKept.add(str);
    }
    setKept(context, setKept);
  }
}
