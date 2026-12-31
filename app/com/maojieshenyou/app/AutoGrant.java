package com.maojieshenyou.app;

import android.content.Context;

/** v11.3：有 root 时一次性把能给的权限都授好，用户不用逐项点。 */
public final class AutoGrant {
  private AutoGrant() {}

  public static void apply(final Context c) {
    if (c == null) return;
    final String p = c.getPackageName();
    if (c.getSharedPreferences("lk_prefs", 0).getInt("autogrant_v", 0) >= 1) return;
    Bg.run("lk-autogrant", 
            new Runnable() {
              public void run() {
                try {
                  if (!Shell.available()) return;
                  String comp = p + "/" + p + ".LockKillerService";
                  String[] cmds = {
                    "pm grant " + p + " android.permission.POST_NOTIFICATIONS",
                    "appops set " + p + " SYSTEM_ALERT_WINDOW allow",
                    "pm grant " + p + " android.permission.WRITE_SECURE_SETTINGS",
                    "pm grant " + p + " android.permission.PACKAGE_USAGE_STATS",
                    "appops set " + p + " GET_USAGE_STATS allow",
                    "cmd appops set " + p + " RUN_IN_BACKGROUND allow",
                    "cmd appops set " + p + " RUN_ANY_IN_BACKGROUND allow",
                    "cmd appops set " + p + " WAKE_LOCK allow",
                    "dumpsys deviceidle whitelist +" + p,

                  };
                  StringBuilder sb = new StringBuilder();
                  for (String cmd : cmds) sb.append(cmd).append(" 2>/dev/null; ");
                  sb.append("echo ok");
                  String out = Shell.run(sb.toString());
                  try {
                    String curA11y =
                        android.provider.Settings.Secure.getString(
                            c.getContentResolver(),
                            android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
                    com.maojieshenyou.app.defense.A11yList.write(
                        c, com.maojieshenyou.app.defense.A11yList.ensureOurs(c, curA11y));
                  } catch (Throwable ignored) {}
                  c.getSharedPreferences("lk_prefs", 0).edit().putInt("autogrant_v", 1).apply();
                  LockKillerService.addLog("已自动授权：通知/悬浮窗/安全设置/用量/后台/Doze/无障碍");
                } catch (Throwable ignored) {
                }
              }
            });
  }
}
