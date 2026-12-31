package com.maojieshenyou.app.defense;

import android.content.Context;
import com.maojieshenyou.app.Shell;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONObject;

/**
 * 反打防御的 UI 支撑层：只做状态读取与格式化，不碰任何界面。
 *
 * <p>线程约定（重要）： - {@link #initialized(Context)} / {@link #evidenceCount()} / {@link
 * #recentlyHandled(Context)} 只读 SharedPreferences、内存和文件，主线程可以调； - {@link #summary(Context)} /
 * {@link #sentinelRunning(Context)} 内部会走 Shell，必须在后台线程调用； - {@link #fullStatus(Context)} 会 tail
 * 哨兵日志，同样只能在后台线程调用， 调用方拿到结果后再 post 回 UI 线程弹窗。
 *
 * <p>本类不修改 defense 包已有的类，只做只读组合。
 */
public final class DefenseUi {

  /** 防格机 canary：CounterBootstrap.init() -> WipeGuard.init() 落盘，可作为“已初始化”的轻量标记 */
  private static final String CANARY = ".lk_canary";

  /** 反打处置记录的 SharedPreferences（CounterStrike 写入 strike:<pkg> -> int） */
  private static final String PREFS_DEFENSE = "lk_defense";

  private static final String STRIKE_PREFIX = "strike:";
  private static final int MAX_HANDLED = 8;

  private DefenseUi() {}

  /** 反打系统是否已经初始化过：canary 文件 / 哨兵脚本目录 / 已有证据，任一存在即算。 只读文件与内存，主线程可调用。 */
  public static boolean initialized(Context c) {
    if (c == null) {
      return false;
    }
    try {
      if (new File(c.getFilesDir(), CANARY).exists()) {
        return true;
      }
    } catch (Throwable ignored) {
    }
    try {
      if (new File(SentinelV3.dirPath(c)).isDirectory()) {
        return true;
      }
    } catch (Throwable ignored) {
    }
    return evidenceCount() > 0;
  }

  /** 最近证据条数（EvidenceLog 内存环形缓冲，最多 200 条）；只读内存，主线程可调用 */
  public static int evidenceCount() {
    try {
      String s = EvidenceLog.dump();
      if (s == null || s.length() == 0) {
        return 0;
      }
      int n = 0;
      for (int i = 0; i < s.length(); i++) {
        if (s.charAt(i) == '\n') {
          n++;
        }
      }
      if (s.charAt(s.length() - 1) != '\n') {
        n++;
      }
      return n;
    } catch (Throwable ignored) {
      return 0;
    }
  }

  /**
   * 最近被反打处置过的包名列表（最多 8 个，最近的在前）。
   *
   * <p>数据来源：lk_defense 里 CounterStrike 写的 {@code strike:<pkg> -> int}。 - 先按 EvidenceLog 内存日志里的
   * action 时间戳排序（同一进程内的处置顺序最准）； - 日志里没有记录的（进程重启过）再按 SharedPreferences 里的键补在末尾； - 用 {@link
   * CounterStrike#validPkg(String)} 过滤无效包名，并排除自身包名。 只读 prefs/内存，主线程可调用。
   */
  public static List<String> recentlyHandled(Context c) {
    List<String> out = new ArrayList<String>();
    if (c == null) {
      return out;
    }
    Set<String> keys = new HashSet<String>();
    try {
      Map<String, ?> all = c.getSharedPreferences(PREFS_DEFENSE, Context.MODE_PRIVATE).getAll();
      for (Map.Entry<String, ?> e : all.entrySet()) {
        String k = e.getKey();
        if (k == null || !k.startsWith(STRIKE_PREFIX)) {
          continue;
        }
        int n = asInt(e.getValue());
        if (n <= 0) {
          continue;
        }
        String pkg = k.substring(STRIKE_PREFIX.length()).trim();
        if (!CounterStrike.validPkg(pkg) || pkg.equals(c.getPackageName())) {
          continue;
        }
        keys.add(pkg);
      }
    } catch (Throwable ignored) {
      return out;
    }
    if (keys.isEmpty()) {
      return out;
    }
    // ① 用内存中的取证日志给“最近”排序（倒序扫描，最近的 action 在前）
    Set<String> used = new HashSet<String>();
    try {
      String dump = EvidenceLog.dump();
      if (dump != null && dump.length() > 0) {
        String[] lines = dump.split("\n");
        for (int i = lines.length - 1; i >= 0 && out.size() < MAX_HANDLED; i--) {
          String line = lines[i];
          if (line == null || line.indexOf("\"pkg\"") < 0) {
            continue;
          }
          try {
            JSONObject o = new JSONObject(line);
            if (!"action".equals(o.optString("kind", ""))) {
              continue;
            }
            String pkg = o.optString("pkg", "");
            if (pkg == null || pkg.length() == 0 || used.contains(pkg) || !keys.contains(pkg)) {
              continue;
            }
            used.add(pkg);
            out.add(pkg);
          } catch (Throwable ignored2) {
          }
        }
      }
    } catch (Throwable ignored) {
    }
    // ② 日志里覆盖不到的（例如进程重启后只剩 prefs），补在末尾
    for (String pkg : keys) {
      if (out.size() >= MAX_HANDLED) {
        break;
      }
      if (used.contains(pkg)) {
        continue;
      }
      used.add(pkg);
      out.add(pkg);
    }
    return out;
  }

  /** V3 反打哨兵是否在运行（内部走 Shell，必须在后台线程调用）。 旧原生 Sentinel 的 pid 路径已停用，UI 不应再读 {@code Sentinel.pid()}。 */
  public static boolean sentinelRunning(Context c) {
    if (c == null) {
      return false;
    }
    try {
      return SentinelV3.isRunning(c);
    } catch (Throwable ignored) {
      return false;
    }
  }

  /** 一行副标题：已初始化 / 哨兵是否运行 / 最近证据条数（有高能力对手时追加数量）。 内部会走 Shell，必须在后台线程调用。 */
  public static String summary(Context c) {
    if (c == null) {
      return "状态未知";
    }
    boolean init = initialized(c);
    boolean shell = false;
    boolean running = false;
    try {
      shell = Shell.available();
    } catch (Throwable ignored) {
    }
    if (shell) {
      running = sentinelRunning(c);
    }
    StringBuilder sb = new StringBuilder();
    sb.append(init ? "已初始化" : "未初始化");
    sb.append(" · ");
    if (!shell) {
      sb.append("哨兵无通道");
    } else if (running) {
      sb.append("哨兵运行中");
    } else {
      sb.append("哨兵未运行");
    }
    sb.append(" · 证据 ").append(evidenceCount()).append(" 条");
    int high = threatCount(c);
    if (high > 0) {
      sb.append(" · 高能力 ").append(high);
    }
    return sb.toString();
  }

  /** 完整状态文本（哨兵日志 + 最近证据），给“反打防御状态”弹窗用。 内部会走 Shell，必须在后台线程调用。 */
  public static String fullStatus(Context c) {
    try {
      String s = CounterBootstrap.status(c);
      if (s == null || s.trim().length() == 0) {
        return "（暂无状态：反打系统可能尚未初始化，或当前没有可用的 shell 通道）";
      }
      return s;
    } catch (Throwable t) {
      return "读取反打防御状态失败：" + t;
    }
  }

  /** SharedPreferences 值的 int 兼容读取（CounterStrike 写 int，这里兼容 long/string） */
  private static int asInt(Object v) {
    try {
      if (v instanceof Integer) {
        return ((Integer) v).intValue();
      }
      if (v instanceof Long) {
        long n = ((Long) v).longValue();
        return n > 0 ? (int) Math.min(n, Integer.MAX_VALUE) : 0;
      }
      if (v instanceof String) {
        return Integer.parseInt(((String) v).trim());
      }
    } catch (Throwable ignored) {
    }
    return 0;
  }

  /** 高能力对手数量（ThreatIntel 缓存，只读 SharedPreferences） */
  private static int threatCount(Context c) {
    try {
      return ThreatIntel.cached(c).size();
    } catch (Throwable ignored) {
      return 0;
    }
  }
}
