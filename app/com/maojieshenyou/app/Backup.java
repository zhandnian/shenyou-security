package com.maojieshenyou.app;

import android.content.Context;
import android.provider.Settings;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.MessageDigest;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** v11.3：配置加密导出/导入（白名单、流程、广告白名单、游戏套餐等）。 */
public final class Backup {
  private static final String[] KEYS = {
    "whitelist",
    "pipeline",
    "adblock_white",
    "game_profile",
    "game_auto_profile",
    "hide_env",
    "press_count",
    "shake_level",
    "response_mode",
    "defense_mode",
    "quarantined",
    "a11y_keep_on",
    "a11y_keep",
    "auto_heal",
    "master_on",
    "attackers",
    "known_a11y"
  };
  private static final byte[] SALT = "shenyou-config-v1".getBytes();

  private Backup() {}

  private static File file(Context c) {
    File dir = c.getExternalFilesDir(null);
    if (dir == null) dir = c.getFilesDir();
    return new File(dir, "shenyou_config.enc");
  }

  private static SecretKeySpec key(Context c) {
    try {
      String id = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ANDROID_ID);
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      md.update(SALT);
      md.update((id == null ? "unknown" : id).getBytes());
      return new SecretKeySpec(md.digest(), "AES");
    } catch (Throwable t) {
      return new SecretKeySpec("0123456789abcdef0123456789abcdef".getBytes(), "AES");
    }
  }

  public static String export(Context c) {
    try {
      StringBuilder sb = new StringBuilder();
      for (String k : KEYS) {
        Object v = c.getSharedPreferences("lk_prefs", 0).getAll().get(k);
        if (v == null) continue;
        sb.append(k).append('=').append(String.valueOf(v).replace("\n", "\\n")).append('\n');
      }
      byte[] iv = new byte[12];
      new java.security.SecureRandom().nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key(c), new GCMParameterSpec(128, iv));
      byte[] enc = cipher.doFinal(sb.toString().getBytes("UTF-8"));
      File f = file(c);
      FileOutputStream out = new FileOutputStream(f);
      out.write(iv);
      out.write(enc);
      out.close();
      // 顺带备份应用清单（包名 + 名称），用于卸载/换机后核对
      try {
        java.io.File apps = new java.io.File(file(c).getParentFile(), "shenyou_apps.txt");
        java.io.FileWriter aw = new java.io.FileWriter(apps, false);
        android.content.pm.PackageManager pm = c.getPackageManager();
        for (android.content.pm.ApplicationInfo ai :
            pm.getInstalledApplications(android.content.pm.PackageManager.GET_META_DATA)) {
          String label = String.valueOf(ai.loadLabel(pm)).replace("\n", " ");
          aw.write(ai.packageName + "\t" + label + "\n");
        }
        aw.close();
      } catch (Throwable ignored) {}

      return "已导出：" + f.getAbsolutePath() + "\n条目 "
          + sb.toString().split("\n").length + " 项\n应用清单：shenyou_apps.txt";
    } catch (Throwable t) {
      return "导出失败: " + t;
    }
  }

  public static String importConfig(Context c) {
    try {
      File f = file(c);
      if (!f.exists()) return "没有导出文件：" + f.getAbsolutePath();
      byte[] all = new byte[(int) f.length()];
      FileInputStream in = new FileInputStream(f);
      in.read(all);
      in.close();
      byte[] iv = new byte[12];
      byte[] enc = new byte[all.length - 12];
      System.arraycopy(all, 0, iv, 0, 12);
      System.arraycopy(all, 12, enc, 0, enc.length);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key(c), new GCMParameterSpec(128, iv));
      String text = new String(cipher.doFinal(enc), "UTF-8");
      android.content.SharedPreferences.Editor ed = c.getSharedPreferences("lk_prefs", 0).edit();
      int n = 0;
      for (String line : text.split("\n")) {
        int i = line.indexOf('=');
        if (i <= 0) continue;
        String k = line.substring(0, i);
        String v = line.substring(i + 1).replace("\\n", "\n");
        boolean known = false;
        for (String kk : KEYS) {
          if (kk.equals(k)) {
            known = true;
            break;
          }
        }
        if (!known) continue;
        if ("whitelist".equals(k)
            || "adblock_white".equals(k)
            || "quarantined".equals(k)
            || "a11y_keep".equals(k)
            || "attackers".equals(k)
            || "known_a11y".equals(k)) {
          java.util.Set<String> set = new java.util.HashSet<>();
          for (String p : v.replace("[", "").replace("]", "").split(",")) {
            if (p.trim().length() > 0) set.add(p.trim());
          }
          ed.putStringSet(k, set);
        } else if ("game_profile".equals(k)
            || "game_auto_profile".equals(k)
            || "press_count".equals(k)
            || "shake_level".equals(k)
            || "response_mode".equals(k)
            || "defense_mode".equals(k)) {
          try {
            ed.putInt(k, Integer.parseInt(v.trim()));
          } catch (Throwable ignored) {
          }
        } else if ("hide_env".equals(k)
            || "a11y_keep_on".equals(k)
            || "auto_heal".equals(k)
            || "master_on".equals(k)) {
          ed.putBoolean(k, Boolean.parseBoolean(v.trim()));
        } else {
          ed.putString(k, v);
        }
        n++;
      }
      ed.apply();
      return "已导入 " + n + " 项配置";
    } catch (Throwable t) {
      return "导入失败: " + t;
    }
  }
}
