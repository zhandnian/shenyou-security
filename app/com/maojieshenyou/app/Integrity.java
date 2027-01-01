package com.maojieshenyou.app;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;

/** v11.3：脚本/资产完整性——哈希不匹配就用内置副本覆盖。 */
public final class Integrity {
  private static final String[] SCRIPTS = {"gate_shell.sh"};

  private Integrity() {}

    /** 脚本完整性：当前只校验 ShellGate（gate_shell.sh）的哈希/属主。 */
public static void check(Context c) {
    try {
      if (!Shell.available()) return;
      for (String name : SCRIPTS) {
        File deployed = new File("/data/local/tmp/maopai_lite/" + name);
        if (!deployed.exists()) continue;
        if ("gate_shell.sh".equals(name)) {
          String want = c.getSharedPreferences("lk_prefs", 0).getString("gate_hash", null);
          String got = Shell.run("sha256sum " + deployed.getAbsolutePath()
              + " 2>/dev/null | cut -d' ' -f1").trim();
          if (want != null && want.length() == 64 && got != null && !want.equals(got)) {
            LockKillerService.addLog("⚠ 门禁脚本被替换，要求属主重建");
            try { ShellGate.start(c); } catch (Throwable ignored) {}
          }
          continue; // gate_shell 由 ShellGate 专属，不做 assets 覆盖
        }
        String want = assetHash(c, name);
        String got = fileHash(deployed);
        if (want != null && got != null && !want.equals(got)) {
          LockKillerService.addLog("脚本被改动，已用内置副本覆盖: " + name);
          deploy(c, name);
        }
      }
    } catch (Throwable ignored) {
    }
  }

  private static String assetHash(Context c, String name) {
    try {
      return digest(c.getAssets().open(name));
    } catch (Throwable t) {
      return null;
    }
  }

  private static String fileHash(File f) {
    try {
      return digest(new java.io.FileInputStream(f));
    } catch (Throwable t) {
      return null;
    }
  }

  private static String digest(InputStream in) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
      in.close();
      StringBuilder sb = new StringBuilder();
      for (byte b : md.digest()) sb.append(String.format("%02x", b));
      return sb.toString();
    } catch (Throwable t) {
      return null;
    }
  }

  private static void deploy(Context c, String name) {
    try {
      File tmp = new File(c.getCacheDir(), name);
      InputStream in = c.getAssets().open(name);
      FileOutputStream out = new FileOutputStream(tmp);
      byte[] buf = new byte[8192];
      int n;
      while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
      out.close();
      in.close();
      Shell.run(
          "chattr -i /data/local/tmp/maopai_lite/"
              + name
              + " 2>/dev/null; "
              + "cp -f '"
              + tmp.getAbsolutePath()
              + "' /data/local/tmp/maopai_lite/"
              + name
              + "; "
              + "chmod 755 /data/local/tmp/maopai_lite/"
              + name
              + "; "
              + "chattr +i /data/local/tmp/maopai_lite/"
              + name
              + " 2>/dev/null; echo ok");
    } catch (Throwable ignored) {
    }
  }
}
