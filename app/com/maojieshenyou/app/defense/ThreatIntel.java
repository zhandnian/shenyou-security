package com.maojieshenyou.app.defense;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.util.Log;
import com.maojieshenyou.app.Risks;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 高能力对手画像（Threat Intelligence）。
 *
 * <p>为什么需要它： 神游现有的威胁模型只认“无障碍 + 悬浮窗 + 装包”的锁机病毒； 对 Mio / 游龙护盾这类“root/Stellar/ADB/KPM/QuickJS/APK
 * 改写”的超级工具完全无感 （它们可能 a11y 没开、也不弹悬浮窗，但一条 root 命令就能把我们打死）。
 *
 * <p>本类扫描已安装应用，按“对抗能力”打分，把高危目标写进本地名单； CounterStrike.muzzle() 可以对它们做“预防性缴械”（只撤 a11y/悬浮窗 +
 * force-stop，不关停）。
 *
 * <p>打分不是定罪：只是把“能打我们的工具”挑出来，是否动手由策略/用户决定。
 */
public final class ThreatIntel {

  private static final String TAG = "LKKiller";
  private static final String PREFS = "lk_defense";
  private static final String KEY = "highcap";

  /** 分数达到这个值才进高危名单 */
  public static final int HIGH_RISK = 40;

  /** 达到这个值才允许自动预防性缴械（需用户打开 preempt_muzzle） */
  public static final int MUZZLE_RISK = 70;

  public static final class Threat {
    public final String pkg;
    public final String label;
    public final int score;
    public final String reasons;

    Threat(String pkg, String label, int score, String reasons) {
      this.pkg = pkg;
      this.label = label;
      this.score = score;
      this.reasons = reasons;
    }

    public String toJson() {
      JSONObject o = new JSONObject();
      try {
        o.put("pkg", pkg);
        o.put("label", label);
        o.put("score", score);
        o.put("reasons", reasons);
      } catch (Throwable ignored) {
      }
      return o.toString();
    }

    public static Threat fromJson(String s) {
      try {
        JSONObject o = new JSONObject(s);
        return new Threat(
            o.optString("pkg"), o.optString("label"), o.optInt("score"), o.optString("reasons"));
      } catch (Throwable t) {
        return null;
      }
    }
  }

  private ThreatIntel() {}

  // ===================== 扫描 =====================

  /** 后台调用；返回按分数降序的高危名单，并落盘缓存 */
  public static synchronized List<Threat> scan(Context c) {
    List<Threat> out = new ArrayList<Threat>();
    if (c == null) {
      return out;
    }
    PackageManager pm = c.getPackageManager();
    List<ApplicationInfo> apps;
    try {
      apps = pm.getInstalledApplications(0);
    } catch (Throwable t) {
      return out;
    }
    for (ApplicationInfo ai : apps) {
      try {
        if (ai == null || ai.packageName == null) {
          continue;
        }
        if (ai.packageName.equals(c.getPackageName())) {
          continue;
        }
        if (CounterStrike.isExempt(c, ai.packageName)) {
          continue;
        }
        int[] s = score(c, pm, ai);
        if (s[0] >= HIGH_RISK) {
          String label = ai.loadLabel(pm) == null ? "" : ai.loadLabel(pm).toString();
          out.add(new Threat(ai.packageName, label, s[0], describe(s[0])));
        }
      } catch (Throwable ignored) {
      }
    }
    Collections.sort(
        out,
        new Comparator<Threat>() {
          public int compare(Threat a, Threat b) {
            return b.score - a.score;
          }
        });
    if (out.size() > 40) {
      out = new ArrayList<Threat>(out.subList(0, 40));
    }
    save(c, out);
    return out;
  }

  /** 从缓存读（UI 主线程可用） */
  public static List<Threat> cached(Context c) {
    List<Threat> out = new ArrayList<Threat>();
    try {
      SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
      String raw = sp.getString(KEY, "");
      if (raw == null || raw.isEmpty()) {
        return out;
      }
      JSONArray arr = new JSONArray(raw);
      for (int i = 0; i < arr.length(); i++) {
        Threat t = Threat.fromJson(arr.optString(i));
        if (t != null) {
          out.add(t);
        }
      }
    } catch (Throwable ignored) {
    }
    return out;
  }

  /** 单个应用快速评分（返回 score） */
  public static int scoreOf(Context c, String pkg) {
    try {
      PackageManager pm = c.getPackageManager();
      ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
      return score(c, pm, ai)[0];
    } catch (Throwable t) {
      return 0;
    }
  }

  public static boolean isHighCapability(Context c, String pkg) {
    if (scoreOf(c, pkg) >= HIGH_RISK) return true;
    try {
      if (com.maojieshenyou.app.defense.CounterStrike.strikes(c, pkg) > 0) return true;
    } catch (Throwable ignored) {
    }
    return false;
  }

  /** 预防性缴械：只对“分数很高 + 用户已开启 preempt_muzzle + 不在白名单”的对手做 muzzle。 返回真正处理的数量。 */
  public static int preemptivelyMuzzle(Context c, List<Threat> threats) {
    if (c == null || threats == null) {
      return 0;
    }
    boolean enabled =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("preempt_muzzle", false);
    if (!enabled) {
      return 0;
    }
    int n = 0;
    for (Threat t : threats) {
      if (t.score < MUZZLE_RISK || isWhitelisted(c, t.pkg)) {
        continue;
      }
      CounterStrike.muzzle(c, t.pkg);
      EvidenceLog.action(c, t.pkg, CounterStrike.L2, "预防性缴械（能力分=" + t.score + "）", t.reasons, true);
      n++;
      if (n >= 3) {
        break;
      }
    }
    return n;
  }

  // ===================== 评分 =====================

  /**
   * @return [分数, 原始能力位]
   */
  private static int[] score(Context c, PackageManager pm, ApplicationInfo ai) {
    int sc = 0;
    StringBuilder why = new StringBuilder();

    // ① 权限/声明层
    try {
      PackageInfo pi = pm.getPackageInfo(ai.packageName, PackageManager.GET_PERMISSIONS);
      String[] perms = pi.requestedPermissions;
      if (perms != null) {
        for (String p : perms) {
          if (p == null) {
            continue;
          }
          if (p.equals("moe.shizuku.manager.permission.API_V23")) {
            sc += 40;
            why.append("Shizuku;");
          } else if (p.equals("com.rosan.dhizuku.permission.API")) {
            sc += 35;
            why.append("Dhizuku;");
          } else if (p.equals("android.permission.BIND_DEVICE_ADMIN")) {
            sc += 10;
            why.append("DeviceAdmin;");
          }
        }
      }
    } catch (Throwable ignored) {
    }

    // ② 原生库指纹（libadb/libquickjs/libchid/libhelper/libstellar/librish）
    try {
      File dir = ai.nativeLibraryDir == null ? null : new File(ai.nativeLibraryDir);
      if (dir != null && dir.isDirectory()) {
        String[] libs = dir.list();
        if (libs != null) {
          int libHits = 0;
          for (String l : libs) {
            String n = l.toLowerCase();
            if (n.contains("adb")
                || n.contains("quickjs")
                || n.contains("chid")
                || n.contains("helper")
                || n.contains("stellar")
                || n.contains("rish")) {
              libHits++;
            }
          }
          if (libHits > 0) {
            sc += Math.min(30, libHits * 15);
            why.append("NativeCap(").append(libHits).append(");");
          }
        }
      }
    } catch (Throwable ignored) {
    }

    // ③ APK 资产指纹（KPM/KPatch/rish/adb/quickjs/self_defense/first_aid/keep_alive）
    try {
      ZipFile zf = new ZipFile(ai.sourceDir);
      try {
        java.util.Enumeration<? extends ZipEntry> en = zf.entries();
        int aHits = 0;
        while (en.hasMoreElements()) {
          String n = en.nextElement().getName().toLowerCase();
          if (n.contains("kpm")
              || n.contains("kpatch")
              || n.contains("rish")
              || n.contains("adb")
              || n.contains("quickjs")
              || n.contains("self_defense")
              || n.contains("first_aid")
              || n.contains("keep_alive")) {
            aHits++;
          }
        }
        if (aHits > 0) {
          sc += Math.min(40, aHits * 10);
          why.append("AssetCap(").append(aHits).append(");");
        }
      } finally {
        try {
          zf.close();
        } catch (Throwable ignored) {
        }
      }
    } catch (Throwable ignored) {
    }

    // ④ Stellar 组件（服务/接收器/Activity 名字里带 stellar）
    try {
      PackageInfo pi =
          pm.getPackageInfo(
              ai.packageName,
              PackageManager.GET_SERVICES
                  | PackageManager.GET_RECEIVERS
                  | PackageManager.GET_ACTIVITIES);
      boolean stellar = false;
      if (pi.activities != null) {
        for (android.content.pm.ActivityInfo t : pi.activities) {
          stellar |= t.name != null && t.name.toLowerCase().contains("stellar");
        }
      }
      if (pi.services != null) {
        for (android.content.pm.ServiceInfo t : pi.services) {
          stellar |= t.name != null && t.name.toLowerCase().contains("stellar");
        }
      }
      if (pi.receivers != null) {
        for (android.content.pm.ActivityInfo t : pi.receivers) {
          stellar |= t.name != null && t.name.toLowerCase().contains("stellar");
        }
      }
      if (stellar) {
        sc += 30;
        why.append("Stellar;");
      }
    } catch (Throwable ignored) {
    }

    // ⑤ 现有风险位（a11y/悬浮窗/root 特征）
    try {
      if (Risks.accessibilityPackages(c).contains(ai.packageName)) {
        sc += 15;
        why.append("A11y;");
      }
      if (Risks.hasOverlay(c, ai.packageName, ai.uid)) {
        sc += 10;
        why.append("Overlay;");
      }
      if (Risks.looksRoot(ai.packageName)) {
        sc += 30;
        why.append("RootName;");
      }
    } catch (Throwable ignored) {
    }

    return new int[] {sc, 0};
  }

  private static String describe(int score) {
    if (score >= MUZZLE_RISK) {
      return "极高对抗能力";
    }
    if (score >= HIGH_RISK) {
      return "高对抗能力";
    }
    return "低";
  }

  private static void save(Context c, List<Threat> list) {
    try {
      JSONArray arr = new JSONArray();
      for (Threat t : list) {
        arr.put(t.toJson());
      }
      c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
          .edit()
          .putString(KEY, arr.toString())
          .apply();
      Log.i(TAG, "ThreatIntel: " + list.size() + " 个高能力应用");
    } catch (Throwable ignored) {
    }
  }

  private static boolean isWhitelisted(Context c, String pkg) {
    try {
      return c.getSharedPreferences("lk_prefs", Context.MODE_PRIVATE)
          .getStringSet("whitelist", new java.util.HashSet<String>())
          .contains(pkg);
    } catch (Throwable t) {
      return false;
    }
  }
}
