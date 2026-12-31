package com.maojieshenyou.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.security.MessageDigest;

/** v5.44：APK 内容指纹（SHA-256）+ 签名证书 SHA-256，用于真正的样本识别。 */
public final class ApkFingerprint {
  private static final String SP = "lk_fingerprints";

  private ApkFingerprint() {}

  /** 返回 [apkSha256, certSha256]；失败返回空串。 */
  public static String[] get(Context c, String pkg) {
    String[] out = new String[] {"", ""};
    if (c == null || pkg == null || pkg.isEmpty()) return out;
    try {
      PackageManager pm = c.getPackageManager();
      PackageInfo pi = pm.getPackageInfo(pkg, 0);
      long ver = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
      String key = "v" + ver;
      SharedPreferences sp = c.getSharedPreferences(SP, 0);
      String cached = sp.getString(pkg, "");
      if (cached != null && cached.startsWith(key + "|")) {
        String[] p = cached.split("\\|", -1);
        if (p.length >= 3) {
          out[0] = p[1];
          out[1] = p[2];
          return out;
        }
      }
      String apk = "";
      try {
        File f = new File(pi.applicationInfo.sourceDir);
        apk = sha256(f);
      } catch (Throwable t) {
        Log.w("LKKiller", "APK hash failed " + pkg + ": " + t);
      }
      String cert = certSha256(pi);
      out[0] = apk;
      out[1] = cert;
      try {
        sp.edit().putString(pkg, key + "|" + apk + "|" + cert).apply();
      } catch (Throwable ignored) {
      }
    } catch (Throwable t) {
      Log.w("LKKiller", "Fingerprint failed " + pkg + ": " + t);
    }
    return out;
  }

  private static String certSha256(PackageInfo pi) {
    try {
      Signature[] sigs;
      if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) {
        sigs = pi.signingInfo.getApkContentsSigners();
      } else {
        sigs = pi.signatures;
      }
      if (sigs == null || sigs.length == 0) return "";
      return sha256(sigs[0].toByteArray());
    } catch (Throwable t) {
      return "";
    }
  }

  public static String sha256(File f) throws Exception {
    if (f == null || !f.isFile()) return "";
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    FileInputStream in = new FileInputStream(f);
    byte[] buf = new byte[64 * 1024];
    try {
      int n;
      while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
    } finally {
      try {
        in.close();
      } catch (Throwable ignored) {
      }
    }
    return hex(md.digest());
  }

  public static String sha256(byte[] data) throws Exception {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    return hex(md.digest(data));
  }

  private static String hex(byte[] b) {
    StringBuilder sb = new StringBuilder(b.length * 2);
    for (byte x : b) sb.append(String.format("%02x", x & 0xff));
    return sb.toString();
  }
}
