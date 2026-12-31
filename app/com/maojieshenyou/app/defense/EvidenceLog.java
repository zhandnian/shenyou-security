package com.maojieshenyou.app.defense;

import android.content.Context;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;
import org.json.JSONObject;

/**
 * 取证 / 审计日志。
 *
 * <p>每一次“信号 → 决策 → 动作”都落一条 JSONL，作用有三： 1) 用户能看懂“为什么处置了这个应用”（误伤申诉/撤销的依据）； 2)
 * 事后复盘攻击链（谁在什么时候用什么方式打了我们）； 3) 需要时把对手 APK 复制到私有目录做样本（对应设计 L5 取证）。
 *
 * <p>只存元数据，不抓对方的隐私内容。
 */
public final class EvidenceLog {

  private static final String TAG = "LKKiller";
  private static final String FILE = "defense-evidence.jsonl";
  private static final int MAX_MEM = 200;
  private static final ArrayDeque<String> MEM = new ArrayDeque<String>();

  private EvidenceLog() {}

  /** 记录一次信号（可能在决策前） */
  public static void signal(Context c, Signal s) {
    JSONObject o = base("signal");
    try {
      o.put("type", s.type.name());
      o.put("pkg", s.pkg == null ? "" : s.pkg);
      o.put("hard", s.isHard());
      o.put("evidence", s.evidence);
    } catch (Throwable ignored) {
    }
    write(c, o);
  }

  /** 记录一次处置：level 见 CounterStrike，actions 可多个 */
  public static void action(
      Context c, String pkg, int level, String reason, String actions, boolean ok) {
    JSONObject o = base("action");
    try {
      o.put("pkg", pkg == null ? "" : pkg);
      o.put("level", level);
      o.put("reason", reason);
      o.put("actions", actions);
      o.put("ok", ok);
    } catch (Throwable ignored) {
    }
    boolean self = pkg == null || pkg.equals(c.getPackageName());
    try {
      o.put("self", self);
    } catch (Throwable ignored) {
    }
    write(c, o);
    Log.i(
        TAG,
        (self ? "自愈" : "反制")
            + " L"
            + level
            + " "
            + (self ? "本应用" : pkg)
            + " -> "
            + actions
            + (ok ? "" : "（失败）"));
  }

  /** 抓样本：把对手 APK 复制到 files/evidence/，供人工分析；只在 L3+ 调用 */
  public static void snapshotApk(Context c, String pkg) {
    try {
      android.content.pm.ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg, 0);
      File src = new File(ai.sourceDir);
      File dir = new File(c.getFilesDir(), "evidence");
      if (!dir.exists()) {
        dir.mkdirs();
      }
      // 取证副本封顶：最多 8 个、总量 64MB，最旧的先删（否则反复反打会把用户存储写满）
      pruneSnapshots(dir);
      File dst = new File(dir, pkg + "-" + System.currentTimeMillis() + ".apk");
      java.io.FileInputStream in = new java.io.FileInputStream(src);
      java.io.FileOutputStream out = new java.io.FileOutputStream(dst);
      byte[] buf = new byte[64 * 1024];
      int n;
      while ((n = in.read(buf)) > 0) {
        out.write(buf, 0, n);
      }
      in.close();
      out.close();
      record(c, "snapshot", "sample=" + dst.getAbsolutePath() + " size=" + dst.length());
    } catch (Throwable t) {
      Log.w(TAG, "snapshotApk 失败 " + pkg + " : " + t);
    }
  }

  /** 取证 APK 副本封顶：数量 + 总量双上限，按 mtime 最旧的先删 */
  private static void pruneSnapshots(File dir) {
    try {
      File[] fs = dir.listFiles();
      if (fs == null) {
        return;
      }
      long total = 0;
      for (File f : fs) {
        total += f.length();
      }
      java.util.Arrays.sort(
          fs,
          new java.util.Comparator<File>() {
            public int compare(File a, File b) {
              return Long.valueOf(a.lastModified()).compareTo(Long.valueOf(b.lastModified()));
            }
          });
      for (int i = 0; i < fs.length; i++) {
        boolean tooMany = (fs.length - i) > 8;
        boolean tooBig = total > 64L * 1024 * 1024;
        if (!tooMany && !tooBig) {
          break;
        }
        total -= fs[i].length();
        fs[i].delete();
      }
    } catch (Throwable ignored) {
    }
  }

  public static String dump() {
    StringBuilder sb = new StringBuilder();
    synchronized (MEM) {
      for (String l : MEM) {
        sb.append(l).append('\n');
      }
    }
    return sb.toString();
  }

  public static void clear(Context c) {
    synchronized (MEM) {
      MEM.clear();
    }
    try {
      new File(c.getFilesDir(), FILE).delete();
    } catch (Throwable ignored) {
    }
  }

  // ------------------------------------------------------------------

  private static JSONObject base(String kind) {
    JSONObject o = new JSONObject();
    try {
      o.put("ts", System.currentTimeMillis());
      o.put("kind", kind);
      o.put("sdk", android.os.Build.VERSION.SDK_INT);
    } catch (Throwable ignored) {
    }
    return o;
  }

  private static void record(Context c, String kind, String msg) {
    JSONObject o = base(kind);
    try {
      o.put("msg", msg);
    } catch (Throwable ignored) {
    }
    write(c, o);
  }

  private static void write(Context c, JSONObject o) {
    String line = o.toString();
    synchronized (MEM) {
      MEM.addLast(line);
      while (MEM.size() > MAX_MEM) {
        MEM.removeFirst();
      }
    }
    if (c == null) {
      return;
    }
    synchronized (EvidenceLog.class) {
      try {
        File f = new File(c.getFilesDir(), FILE);
        // 简单封顶：> 512KB 时轮转一次（保留最近一半）
        if (f.exists() && f.length() > 512 * 1024) {
          File bak = new File(c.getFilesDir(), FILE + ".1");
          if (bak.exists()) {
            bak.delete();
          }
          f.renameTo(bak);
        }
        FileOutputStream fos = new FileOutputStream(f, true);
        OutputStreamWriter w = new OutputStreamWriter(fos, "UTF-8");
        w.write(line);
        w.write('\n');
        w.close();
      } catch (Throwable ignored) {
      }
    }
  }

  static String now() {
    return new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(new Date());
  }
}
