package com.maojieshenyou.app;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Looper;

/**
 * 以目标包自己的 UID 运行（app_process），调用目标自己拥有的
 * DevicePolicyManager.removeActiveAdmin()。这是 Android 允许的正常路径：
 * 设备管理员只能由拥有它的应用自行移除，非 testOnly 也可以通过。
 */
public final class AdminUidRemover {
  private AdminUidRemover() {}

  public static void main(String[] args) {
    try {
      Looper.prepare();
      if (args == null || args.length < 2) {
        System.out.println("usage: pkg component");
        return;
      }
      Class<?> atClass = Class.forName("android.app.ActivityThread");
      Object thread = atClass.getMethod("systemMain").invoke(null);
      Context ctx = (Context) atClass.getMethod("getSystemContext").invoke(thread);
      DevicePolicyManager dpm =
          (DevicePolicyManager) ctx.getSystemService(Context.DEVICE_POLICY_SERVICE);
      ComponentName cn = new ComponentName(args[0], args[1]);
      String pkg = args[0];
      // 这个 helper 只用于移除“其他应用”的管理员；不允许自拆神游管理员。
      if ("com.maojieshenyou.app".equals(pkg)) {
        System.out.println("REFUSED_SELF_ADMIN");
        return;
      }
      // Device Owner / Profile Owner 也先按应用自身 UID 清理，再走普通管理员移除。
      if (dpm.isDeviceOwnerApp(pkg)) {
        try {
          dpm.clearDeviceOwnerApp(pkg);
          System.out.println("CLEARED_DO " + pkg);
        } catch (Throwable t) {
          System.out.println("CLEAR_DO_FAILED " + t);
        }
      }
      if (dpm.isProfileOwnerApp(pkg)) {
        try {
          dpm.clearProfileOwner(cn);
          System.out.println("CLEARED_PO " + pkg);
        } catch (Throwable t) {
          System.out.println("CLEAR_PO_FAILED " + t);
        }
      }
      dpm.removeActiveAdmin(cn);
      System.out.println("REMOVED " + cn);
    } catch (Throwable t) {
      System.out.println("FAILED " + t);
      try {
        t.printStackTrace();
      } catch (Throwable ignored) {
      }
    }
  }
}
