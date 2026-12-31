package com.maojieshenyou.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** Shell 场景自动化：每日定时执行 shell 命令；使用现有 KeepAliveReceiver 接收闹钟。 */
public final class ShellAutomation {
  private static final String PREFS = "lk_prefs";
  private static final String KEY = "shell_tasks";

  private ShellAutomation() {}

  public static final class Task {
    public String id;
    public String name;
    public int hour;
    public int minute;
    public String cmd;
    public boolean enabled = true;
  }

  public static List<Task> list(Context c) {
    List<Task> out = new ArrayList<Task>();
    try {
      SharedPreferences sp = c.getSharedPreferences(PREFS, 0);
      String raw = sp.getString(KEY, "");
      if (raw == null || raw.length() == 0) return out;
      JSONArray arr = new JSONArray(raw);
      for (int i = 0; i < arr.length(); i++) {
        JSONObject o = arr.optJSONObject(i);
        if (o == null) continue;
        Task t = new Task();
        t.id = o.optString("id", "");
        t.name = o.optString("name", "任务");
        t.hour = o.optInt("hour", 0);
        t.minute = o.optInt("minute", 0);
        t.cmd = o.optString("cmd", "");
        t.enabled = o.optBoolean("enabled", true);
        if (t.id.length() > 0 && t.cmd != null && t.cmd.length() > 0) out.add(t);
      }
    } catch (Throwable ignored) {
    }
    return out;
  }

  public static void save(Context c, List<Task> tasks) {
    try {
      JSONArray arr = new JSONArray();
      for (Task t : tasks) {
        JSONObject o = new JSONObject();
        o.put("id", t.id);
        o.put("name", t.name);
        o.put("hour", t.hour);
        o.put("minute", t.minute);
        o.put("cmd", t.cmd);
        o.put("enabled", t.enabled);
        arr.put(o);
      }
      c.getSharedPreferences(PREFS, 0).edit().putString(KEY, arr.toString()).apply();
    } catch (Throwable ignored) {
    }
  }

  public static Task add(Context c, String name, int hour, int minute, String cmd) {
    Task t = new Task();
    t.id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    t.name = name == null || name.trim().length() == 0 ? "定时任务" : name.trim();
    t.hour = Math.max(0, Math.min(23, hour));
    t.minute = Math.max(0, Math.min(59, minute));
    t.cmd = cmd == null ? "" : cmd.trim();
    t.enabled = true;
    List<Task> l = list(c);
    l.add(t);
    save(c, l);
    schedule(c, t);
    return t;
  }

  public static void remove(Context c, String id) {
    List<Task> l = list(c);
    Iterator<Task> it = l.iterator();
    while (it.hasNext()) {
      Task t = it.next();
      if (id != null && id.equals(t.id)) {
        cancel(c, t);
        it.remove();
      }
    }
    save(c, l);
  }

  public static void setEnabled(Context c, String id, boolean on) {
    List<Task> l = list(c);
    for (Task t : l) {
      if (id != null && id.equals(t.id)) {
        t.enabled = on;
        if (on) schedule(c, t);
        else cancel(c, t);
      }
    }
    save(c, l);
  }

  public static void scheduleAll(Context c) {
    for (Task t : list(c)) {
      if (t.enabled) schedule(c, t);
    }
  }

  public static void rescheduleAfter(Context c, String id) {
    if (id == null) return;
    for (Task t : list(c)) {
      if (id.equals(t.id) && t.enabled) schedule(c, t);
    }
  }

  public static void runNow(Context c, final String cmd) {
    if (cmd == null || cmd.trim().length() == 0) return;
    try {
      Bg.run("shell-task-now", new Runnable() {
        public void run() {
          try { Shell.run(cmd); } catch (Throwable ignored) {}
        }
      });
    } catch (Throwable ignored) {
    }
  }

  private static PendingIntent pending(Context c, Task t) {
    Intent i = new Intent(c, KeepAliveReceiver.class);
    i.setAction(KeepAliveReceiver.ACTION_SHELL_TASK);
    i.putExtra("id", t.id);
    i.putExtra("cmd", t.cmd);
    int flags = PendingIntent.FLAG_UPDATE_CURRENT;
    if (android.os.Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
    return PendingIntent.getBroadcast(c, ("shell_" + t.id).hashCode(), i, flags);
  }

  public static void schedule(Context c, Task t) {
    try {
      AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
      if (am == null) return;
      Calendar cal = Calendar.getInstance();
      long now = System.currentTimeMillis();
      cal.set(Calendar.HOUR_OF_DAY, t.hour);
      cal.set(Calendar.MINUTE, t.minute);
      cal.set(Calendar.SECOND, 0);
      cal.set(Calendar.MILLISECOND, 0);
      if (cal.getTimeInMillis() <= now) cal.add(Calendar.DAY_OF_YEAR, 1);
      am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.getTimeInMillis(), pending(c, t));
    } catch (Throwable ignored) {
    }
  }

  public static void cancel(Context c, Task t) {
    try {
      AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
      if (am != null) am.cancel(pending(c, t));
    } catch (Throwable ignored) {
    }
  }
}
