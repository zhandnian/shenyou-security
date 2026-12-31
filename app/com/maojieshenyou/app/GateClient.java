package com.maojieshenyou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONObject;

/**
 * v6.0：Maopai Gate v2 的 App 侧视图。 - 启动时把本应用证书写入 gate baseline（证书绑定基线） - 设置页“门禁 Gate v2”异步读取 gate
 * 状态/审计链 所有 Shell 调用都在后台线程，不占主线程。
 */
public final class GateClient {
  private static final String BASE = "/data/adb/maopai_gate";
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static final WeakReference<Activity> NO_ACTIVITY = new WeakReference<>(null);
  private static volatile WeakReference<Activity> currentActivity = NO_ACTIVITY;
  private static volatile boolean watcherStarted = false;

  private GateClient() {}

  public static void syncBaseline(final Context c) {
    Bg.run("lk-gate-baseline", 
            new Runnable() {
              @Override
              public void run() {
                try {
                  if (!Shell.available()) return;
                  String cert = "";
                  try {
                    String[] fp = ApkFingerprint.get(c, c.getPackageName());
                    if (fp != null && fp.length > 1 && fp[1] != null && fp[1].length() >= 8) {
                      cert = fp[1].substring(0, 8);
                    }
                  } catch (Throwable ignored) {
                  }
                  String cmd = "mkdir -p " + BASE + "/baseline 2>/dev/null; ";
                  if (cert != null && cert.length() >= 8) {
                    cmd +=
                        "printf '%s\\n' 'com.maojieshenyou.app|"
                            + cert
                            + "' > "
                            + BASE
                            + "/baseline/certs.txt 2>/dev/null; ";
                  }
                  cmd +=
                      "printf '%s\\n' 'com.maojieshenyou.app/.LockKillerService' > "
                          + BASE
                          + "/baseline/a11y.txt 2>/dev/null; echo ok";
                  Shell.run(cmd);
                } catch (Throwable ignored) {
                }
              }
            });
  }

  public static String summary(Context c) {
    if (Cap.hasRoot()) {
      return "FULL · Root Gate v2 + Lite 兜底 · 采集 / 判定 / 反制 / 审计";
    }
    if (Cap.hasShizuku() || Cap.hasWifiAdb() || Cap.hasShell()) {
      return "LITE · Shizuku/无线 ADB · 重装 / 启用 / 恢复 / 拉起";
    }
    return "DEGRADED · 纯无障碍自保 · 无外部重装/强杀";
  }

  public static void setActivity(Activity a) {
    currentActivity = new WeakReference<>(a);
  }

  public static void clearActivity(Activity a) {
    Activity cur = currentActivity.get();
    if (cur == null || cur == a) currentActivity = NO_ACTIVITY;
  }

  /** 后台监听拦截记录：App 在前台弹窗，在后台发通知。 */
  public static void startWatcher(final Context c) {
    if (watcherStarted) return;
    watcherStarted = true;
    final Context app = c.getApplicationContext();
    Bg.runDaemon("lk-intercept-watch", 
            new Runnable() {
              @Override
              public void run() {
                while (true) {
                  try {
                    if (Shell.available()) pollWatcher(app);
                  } catch (Throwable ignored) {
                  }
                  try {
                    Thread.sleep(15000L);
                  } catch (Throwable ignored) {
                  }
                }
              }
            });
  }

  private static void pollWatcher(Context app) {
    checkMode(app);
    String out = Shell.run("tail -20 /data/local/tmp/maopai_intercepts.jsonl 2>/dev/null");
    if (out == null || out.trim().length() == 0) return;
    SharedPreferences sp = app.getSharedPreferences("lk_prefs", 0);
    long last = sp.getLong("gate_last_notified_ts", 0L);
    long max = last;
    int n = 0;
    JSONObject latest = null;
    StringBuilder full = new StringBuilder();
    SimpleDateFormat f = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
    for (String line : out.split("\n")) {
      if (line == null || line.trim().length() == 0) continue;
      try {
        JSONObject o = new JSONObject(line);
        long ts = o.optLong("ts", 0L);
        if (ts <= last) continue;
        latest = o;
        if (ts > max) max = ts;
        n++;
        String caller = o.optString("caller", "unknown");
        String uid = o.optString("uid", "?");
        String pid = o.optString("pid", "?");
        if (caller.length() == 0 || "unknown".equals(caller))
          caller = "未知调用者（uid=" + uid + " pid=" + pid + "）";
        if (n <= 3) {
          if (n > 1) full.append("\n");
          full.append("⏱ ").append(f.format(new Date(ts * 1000L))).append("\n");
          full.append("👤 ").append(caller).append("\n");
          full.append("🚫 ").append(reasonCn(o.optString("reason", ""))).append("\n");
          full.append("🎯 ").append(targetCn(o.optString("target", ""))).append("\n");
          full.append("🛠 ").append(actionCn(o.optString("action", "")));
        }
      } catch (Throwable ignored) {
      }
    }
    if (n == 0 || latest == null) return;
    Activity a = currentActivity.get();
    if (a != null && !a.isFinishing()) {
      checkIntercepts(a);
      sp.edit().putLong("gate_last_notified_ts", max).apply();
      return;
    }
    String caller = latest.optString("caller", "unknown");
    String uid = latest.optString("uid", "?");
    String pid = latest.optString("pid", "?");
    if (caller.length() == 0 || "unknown".equals(caller))
      caller = "未知调用者（uid=" + uid + " pid=" + pid + "）";
    String summary =
        "调用者 "
            + caller
            + " · 拦截 "
            + reasonCn(latest.optString("reason", ""))
            + " · 目标 "
            + targetCn(latest.optString("target", ""));
    notifyIntercept(app, n, summary, full.toString(), max);
    sp.edit().putLong("gate_last_notified_ts", max).apply();
  }

  private static void checkMode(Context c) {
    try {
      String mode = Shell.run("cat /data/local/tmp/maopai_lite/mode.flag 2>/dev/null").trim();
      if (mode.length() == 0) return;
      SharedPreferences sp = c.getSharedPreferences("lk_prefs", 0);
      String old = sp.getString("gate_mode", "");
      if (mode.equals(old)) return;
      sp.edit().putString("gate_mode", mode).apply();
      NotificationManager nm =
          (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm == null) return;
      String ch = "mk_intercept";
      if (Build.VERSION.SDK_INT >= 26) {
        nm.createNotificationChannel(
            new NotificationChannel(ch, "拦截通知", NotificationManager.IMPORTANCE_HIGH));
      }
      Intent i = new Intent(c, MainActivity.class);
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
      PendingIntent pi =
          PendingIntent.getActivity(
              c, 2, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
      String title =
          "FULL".equals(mode)
              ? "🛡 防护恢复 FULL"
              : ("LITE".equals(mode) ? "⚠ 防护降级 LITE" : "⚠ 仅剩应用内自保");
      String text =
          "FULL".equals(mode)
              ? "Root Gate v2 + Lite 兜底已在运行"
              : ("LITE".equals(mode)
                  ? "Root 不可用，Gate Lite 接管：重装/启用/恢复/拉起"
                  : "没有 Shizuku/ADB，已降级为纯无障碍自保");
      Notification.Builder b =
          Build.VERSION.SDK_INT >= 26
              ? new Notification.Builder(c, ch)
              : new Notification.Builder(c);
      b.setSmallIcon(android.R.drawable.stat_sys_warning)
          .setContentTitle(title)
          .setContentText(text)
          .setStyle(new Notification.BigTextStyle().bigText(text))
          .setAutoCancel(true)
          .setContentIntent(pi);
      nm.notify(7000 + Math.abs(mode.hashCode() % 1000), b.build());
    } catch (Throwable ignored) {
    }
  }

  private static void notifyIntercept(Context c, int count, String summary, String full, long ts) {
    try {
      NotificationManager nm =
          (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
      if (nm == null) return;
      String ch = "mk_intercept";
      if (Build.VERSION.SDK_INT >= 26) {
        NotificationChannel nc =
            new NotificationChannel(ch, "拦截通知", NotificationManager.IMPORTANCE_HIGH);
        nc.setDescription("门禁 block/counter 时的用户可见提示");
        nm.createNotificationChannel(nc);
      }
      Intent i = new Intent(c, MainActivity.class);
      i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
      PendingIntent pi =
          PendingIntent.getActivity(
              c,
              1,
              i,
              PendingIntent.FLAG_UPDATE_CURRENT
                  | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
      Notification.Builder b =
          Build.VERSION.SDK_INT >= 26
              ? new Notification.Builder(c, ch)
              : new Notification.Builder(c);
      b.setSmallIcon(android.R.drawable.stat_sys_warning)
          .setContentTitle("🛡 拦截成功 · " + count + " 次")
          .setContentText(summary)
          .setStyle(new Notification.BigTextStyle().bigText(full.length() == 0 ? summary : full))
          .setAutoCancel(true)
          .setContentIntent(pi);
      nm.notify((int) (ts % 100000), b.build());
    } catch (Throwable ignored) {
    }
  }

  /** 命中 block/counter 后，App 在前台时弹窗：拦截了谁、拦截了什么。 */
  public static void checkIntercepts(final Activity activity) {
    if (activity == null) return;
    Bg.run("lk-gate-intercepts", 
            new Runnable() {
              @Override
              public void run() {
                try {
                  if (!Shell.available()) return;
                  String out =
                      Shell.run("tail -40 /data/local/tmp/maopai_intercepts.jsonl 2>/dev/null");
                  if (out == null || out.trim().length() == 0) return;
                  final SharedPreferences sp = activity.getSharedPreferences("lk_prefs", 0);
                  long last = sp.getLong("gate_last_intercept_ts", 0L);
                  long max = last;
                  int n = 0;
                  final StringBuilder sb = new StringBuilder();
                  SimpleDateFormat f = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
                  String[] lines = out.split("\n");
                  for (String line : lines) {
                    if (line == null || line.trim().length() == 0) continue;
                    try {
                      JSONObject o = new JSONObject(line);
                      long ts = o.optLong("ts", 0L);
                      if (ts <= last) continue;
                      if (n >= 6) break;
                      String caller = o.optString("caller", "unknown");
                      String uid = o.optString("uid", "?");
                      String pid = o.optString("pid", "?");
                      String target = o.optString("target", "");
                      String reason = o.optString("reason", "");
                      String action = o.optString("action", "");
                      if (caller.length() == 0 || "unknown".equals(caller)) {
                        caller = "未知调用者（uid=" + uid + " pid=" + pid + "）";
                      }
                      target = targetCn(target);
                      if (n > 0) sb.append("\n");
                      sb.append("⏱ ").append(f.format(new Date(ts * 1000L))).append("\n");
                      sb.append("👤 调用者：").append(caller).append("\n");
                      sb.append("🚫 拦截：").append(reasonCn(reason)).append("\n");
                      sb.append("🎯 目标：").append(target).append("\n");
                      sb.append("🛠 处置：").append(actionCn(action));
                      n++;
                      if (ts > max) max = ts;
                    } catch (Throwable ignored) {
                    }
                  }
                  if (n == 0) return;
                  final int count = n;
                  final String msg = sb.toString();
                  final long newMax = max;
                  MAIN.post(
                      new Runnable() {
                        @Override
                        public void run() {
                          try {
                            if (activity.isFinishing()) return;
                            new AlertDialog.Builder(activity)
                                .setTitle("🛡 拦截成功 · " + count + " 次")
                                .setMessage(msg)
                                .setPositiveButton("知道了", null)
                                .show();
                            sp.edit()
                                .putLong("gate_last_intercept_ts", newMax)
                                .putLong("gate_last_notified_ts", newMax)
                                .apply();
                          } catch (Throwable ignored) {
                          }
                        }
                      });
                } catch (Throwable ignored) {
                }
              }
            });
  }

  private static String reasonCn(String r) {
    if ("uninstall-self".equals(r)) return "卸载本应用";
    if ("uninstall-other".equals(r)) return "卸载其他应用";
    if ("clear-self".equals(r) || "clear-other".equals(r)) return "清空应用数据";
    if ("disable-self".equals(r)) return "禁用本应用";
    if ("disable-other".equals(r)) return "禁用其他应用";
    if ("forcestop-self".equals(r)) return "强制停止本应用";
    if ("forcestop-other".equals(r)) return "强制停止其他应用";
    if ("wipe-a11y".equals(r)) return "删除无障碍配置";
    if ("hijack-a11y".equals(r)) return "改写无障碍配置";
    if ("policy-hijack".equals(r)) return "改写系统策略";
    if ("adb-revoke".equals(r)) return "撤销运行时权限";
    return r;
  }

  private static String targetCn(String t) {
    if (t == null || t.length() == 0 || "unknown".equals(t)) return "系统设置";
    if ("com.maojieshenyou.app".equals(t)) return "神游安全";
    return t;
  }

  private static String actionCn(String a) {
    if ("kill+counter+heal".equals(a)) return "已终止调用者 · 已反制 · 已恢复";
    if ("kill+heal".equals(a)) return "已终止调用者 · 已恢复";
    if ("circuit-open".equals(a)) return "熔断中 · 仅记录";
    return a;
  }

  public static void show(final Context c) {
    final Context app = c.getApplicationContext();
    Bg.run("lk-gate-status", 
            new Runnable() {
              @Override
              public void run() {
                final String text = status(app);
                MAIN.post(
                    new Runnable() {
                      @Override
                      public void run() {
                        try {
                          new AlertDialog.Builder(c)
                              .setTitle("门禁 Gate v2")
                              .setMessage(text)
                              .setPositiveButton(
                                  "刷新",
                                  new android.content.DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(android.content.DialogInterface d, int w) {
                                      show(c);
                                    }
                                  })
                              .setNegativeButton("关闭", null)
                              .show();
                        } catch (Throwable ignored) {
                        }
                      }
                    });
              }
            });
  }

  private static String status(Context c) {
    try {
      if (!Shell.available()) {
        return "无 Root/Shizuku 执行通道。\nGate v2 是 root 模块，需要 KernelSU。";
      }
      String pids =
          Shell.run(
                  "for f in "
                      + BASE
                      + "/gate.*.pid; do [ -f \"$f\" ] || continue; p=$(cat \"$f\" 2>/dev/null); ["
                      + " -n \"$p\" ] && [ -d \"/proc/$p\" ] && echo \"$p\"; done 2>/dev/null")
              .trim();
      String audit = Shell.run("tail -2 " + BASE + "/audit.jsonl 2>/dev/null").trim();
      String chain = Shell.run("tail -1 " + BASE + "/audit.chain 2>/dev/null").trim();
      String state = Shell.run("cat " + BASE + "/state/circuit.until 2>/dev/null").trim();
      StringBuilder sb = new StringBuilder();
      sb.append("状态：")
          .append(
              pids.length() == 0
                  ? "未运行（module service 未启动）"
                  : "运行中 pid=" + pids.replace('\n', ','));
      sb.append("\n\n最近审计：\n").append(audit.length() == 0 ? "（暂无 block/counter）" : audit);
      sb.append("\n\n哈希链：\n").append(chain.length() == 0 ? "（空）" : chain);
      if (state.length() > 0) sb.append("\n\n熔断 until：").append(state);
      if (!Cap.hasRoot()) {
        sb.append("\n\nGate Lite：\n").append(PortableGate.status(c));
      }
      sb.append("\n\n自家网关：\n").append(GateBroker.status());
      sb.append("\n\n规则：/data/adb/maopai_gate/rules.conf\n暂停处置：touch /data/adb/maopai_gate/PAUSED");
      return sb.toString();
    } catch (Throwable t) {
      return "读取失败：" + t;
    }
  }
}
