package com.maojieshenyou.app;

import android.content.Context;

/** v11.3：蜜罐诱饵——被改动即说明有人在动我们。 */
public final class Decoy {
  private static final String[] FILES = {
    "/data/local/tmp/maopai_lite/mk_key", "/data/local/tmp/.mk_self.apk", "/data/adb/.mk_token"
  };
  private static final String CONTENT = "shenyou-decoy-v1";

  private Decoy() {}

  public static void init(Context c) {
    try {
      if (!Shell.available()) return;
      StringBuilder sb = new StringBuilder();
      for (String f : FILES) {
        sb.append("mkdir -p $(dirname ")
            .append(f)
            .append(") 2>/dev/null; ")
            .append("[ -f ")
            .append(f)
            .append(" ] || echo '")
            .append(CONTENT)
            .append("' > ")
            .append(f)
            .append("; ");
      }
      Shell.run(sb.append("echo ok").toString());
    } catch (Throwable ignored) {
    }
  }

    /** 校验 3 个蜜罐文件，被改动即判定有人在动我们。 */
public static void check(Context c) {
    try {
      if (!Shell.available()) return;
      for (String f : FILES) {
        String out = Shell.run("cat " + f + " 2>/dev/null");
        if (out == null || !out.contains(CONTENT)) {
          LockKillerService.addLog("⚠ 蜜罐被改动: " + f);
          Exclusive.trigger(c, "蜜罐被改动 " + f);
        }
      }
    } catch (Throwable ignored) {
    }
  }
}
