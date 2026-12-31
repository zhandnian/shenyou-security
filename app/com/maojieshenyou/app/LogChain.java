package com.maojieshenyou.app;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.security.MessageDigest;

/** v11.3：日志哈希链校验——逐条重算链值，删改/重排都会断链。 */
public final class LogChain {
  private LogChain() {}

  private static String sha(String... parts) throws Exception {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    for (String p : parts) md.update(p.getBytes("UTF-8"));
    byte[] d = md.digest();
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < 8; i++) sb.append(String.format("%02x", d[i]));
    return sb.toString();
  }

  private static void verifyOne(Context c, File chain, File log) {
    try {
      int chainLines = 0;
      int broken = 0;
      boolean legacy = false;
      String prev = "GENESIS";
      BufferedReader r = new BufferedReader(new FileReader(chain));
      String line;
      while ((line = r.readLine()) != null) {
        if (line.trim().isEmpty()) continue;
        chainLines++;
        String[] f = line.trim().split(" ");
        if (f.length < 3) { legacy = true; break; }
        if (!sha(prev, f[1]).equals(f[0])) broken++;
        prev = f[0];
      }
      r.close();
      // 链行自身还带有日志内容哈希，必须与 oplog 对应行重算比对；
      // 只验证链行 SHA 无法发现日志内容被删改。
      try {
        java.util.List<String> logs = new java.util.ArrayList<>();
        if (log != null && log.exists()) {
          BufferedReader lr = new BufferedReader(new FileReader(log));
          String ll;
          while ((ll = lr.readLine()) != null) logs.add(ll);
          lr.close();
        }
        if (!legacy && chainLines > 0) {
          java.util.List<String> chains = new java.util.ArrayList<>();
          BufferedReader cr = new BufferedReader(new FileReader(chain));
          String cl;
          while ((cl = cr.readLine()) != null) if (!cl.trim().isEmpty()) chains.add(cl.trim());
          cr.close();
          int offset = logs.size() - chains.size();
          if (offset < 0) {
            broken += -offset;
          } else {
            for (int i = 0; i < chains.size() && i + offset < logs.size(); i++) {
              String[] cf = chains.get(i).split(" ");
              if (cf.length >= 2) {
                String expect = sha(logs.get(i + offset));
                if (!expect.equals(cf[1])) broken++;
              } else {
                broken++;
              }
            }
          }
        }
      } catch (Throwable ignored) {
      }
      if (legacy) {
        File old = new File(chain.getAbsolutePath() + ".old");
        try { if (old.exists()) old.delete(); chain.renameTo(old); } catch (Throwable ignored) {}
        LockKillerService.addLog("旧日志链已归档：" + chain.getName());
        return;
      }
      if (broken > 0) {
        LockKillerService.addLog("⚠ 日志链断裂(" + chain.getName() + ")：" + broken + " 条不匹配");
        File bad = new File(chain.getAbsolutePath() + ".broken");
        try { if (bad.exists()) bad.delete(); chain.renameTo(bad); } catch (Throwable ignored) {}
      }
    } catch (Throwable ignored) {}
  }

  public static void verify(Context c) {
    try {
      File log = new File(c.getFilesDir(), "oplog.txt");
      if (!log.exists()) return;
      File chain = new File(c.getFilesDir(), "oplog.chain");
      File guard = new File(c.getFilesDir(), "oplog.chain.guard");
      if (guard.exists()) verifyOne(c, guard, log);
      if (chain.exists()) verifyOne(c, chain, log);
    } catch (Throwable ignored) {
    }
  }
}
