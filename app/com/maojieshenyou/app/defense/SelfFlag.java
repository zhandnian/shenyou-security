package com.maojieshenyou.app.defense;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import java.security.MessageDigest;

/**
 * 全局小工具：自身操作标记、签名指纹。
 *
 * <p>“自身操作标记”很重要：我们自己去改无障碍/ADB 开关时，要先打个标记， 否则 Detectors 会把我们自己的修复动作当成“被攻击”，导致自打自的循环。
 */
public final class SelfFlag {

  private static final String PREFS = "lk_defense";
  private static final long REPAIR_GUARD_MS = 60 * 1000L;

  private SelfFlag() {}

  /** 最近是否由我们主动发起过修复（防自打自） */
  public static boolean recentRepair(Context c) {
    try {
      SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
      long t = sp.getLong("repair_at", 0L);
      return System.currentTimeMillis() - t < REPAIR_GUARD_MS;
    } catch (Throwable ignored) {
      return false;
    }
  }

  public static void markRepair(Context c) {
    try {
      c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
          .edit()
          .putLong("repair_at", System.currentTimeMillis())
          .apply();
    } catch (Throwable ignored) {
    }
  }

  // ===================== 签名指纹 =====================

  /** 构建时注入的期望签名（SHA-256 hex）；没有就跳过完整性校验 */
  public static String expectedSignature(Context c) {
    try {
      String pin = com.maojieshenyou.app.AppPin.SIGNING_SHA256;
      if (pin != null && pin.length() == 64) return pin;
      return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("expected_sig", null);
    } catch (Throwable ignored) {
      return null;
    }
  }

  /** 基线来自构建固定证书；仅在未注入常量时把当前签名写入（旧开发包兼容）。 */
  public static void pinCurrentSignature(Context c) {
    try {
      String pin = com.maojieshenyou.app.AppPin.SIGNING_SHA256;
      String base = (pin != null && pin.length() == 64) ? pin : currentSignature(c);
      if (base != null) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("expected_sig", base)
            .apply();
      }
    } catch (Throwable ignored) {
    }
  }

  public static String currentSignature(Context c) {
    try {
      PackageManager pm = c.getPackageManager();
      PackageInfo pi;
      if (Build.VERSION.SDK_INT >= 28) {
        pi = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
        Signature[] sigs = pi.signingInfo == null ? null : pi.signingInfo.getApkContentsSigners();
        return sigs == null || sigs.length == 0 ? null : sha256(sigs[0].toByteArray());
      } else {
        pi = pm.getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNATURES);
        Signature[] sigs = pi.signatures;
        return sigs == null || sigs.length == 0 ? null : sha256(sigs[0].toByteArray());
      }
    } catch (Throwable ignored) {
      return null;
    }
  }

  private static String sha256(byte[] data) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      byte[] d = md.digest(data);
      StringBuilder sb = new StringBuilder();
      for (byte b : d) {
        sb.append(String.format("%02x", b));
      }
      return sb.toString();
    } catch (Throwable ignored) {
      return null;
    }
  }
}
