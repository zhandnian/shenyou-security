package com.maojieshenyou.app;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.os.UserHandle;

/** root app_process helper：设置 PackageManager 系统级“禁止卸载”标记（支持多用户）。 */
public final class UninstallLockHelper {
  private UninstallLockHelper() {}

  private static void print(String s) {
    System.out.println(s);
  }

  private static int parseUser(String s) {
    try {
      return Integer.parseInt(s.trim());
    } catch (Throwable t) {
      return 0;
    }
  }

  private static boolean setViaPackageManager(
      PackageManager pm, String pkg, boolean blocked, int userId) {
    try {
      java.lang.reflect.Method m =
          PackageManager.class.getMethod(
              "setBlockUninstallForUser", String.class, boolean.class, UserHandle.class);
      m.setAccessible(true);
      m.invoke(
          pm, pkg, Boolean.valueOf(blocked), UserHandle.getUserHandleForUid(userId * 100000));
      return true;
    } catch (Throwable t) {
      // 兼容旧版：这里失败时静默回退，不把预期内的反射差异当错误刷给 UI
    }
    try {
      java.lang.reflect.Method m =
          PackageManager.class.getMethod(
              "setBlockUninstallForUser", String.class, boolean.class, int.class);
      m.setAccessible(true);
      m.invoke(pm, pkg, Boolean.valueOf(blocked), Integer.valueOf(userId));
      return true;
    } catch (Throwable t) {
      // 同上，静默回退到 IPackageManager
    }
    return false;
  }

  private static boolean setViaIPackageManager(String pkg, boolean blocked, int userId) {
    try {
      Class<?> sm = Class.forName("android.os.ServiceManager");
      Object binder = sm.getMethod("getService", String.class).invoke(null, "package");
      if (binder == null) {
        print("BINDER_NULL");
        return false;
      }
      Class<?> stub = Class.forName("android.content.pm.IPackageManager$Stub");
      Object ipm = stub.getMethod("asInterface", android.os.IBinder.class).invoke(null, binder);
      java.lang.reflect.Method m =
          ipm.getClass().getMethod(
              "setBlockUninstallForUser", String.class, boolean.class, int.class);
      m.setAccessible(true);
      m.invoke(ipm, pkg, Boolean.valueOf(blocked), Integer.valueOf(userId));
      return true;
    } catch (Throwable t) {
      print("IPM_FAIL " + t);
    }
    return false;
  }

  private static String queryViaIPackageManager(String pkg, int userId) {
    try {
      Class<?> sm = Class.forName("android.os.ServiceManager");
      Object binder = sm.getMethod("getService", String.class).invoke(null, "package");
      if (binder == null) return "BINDER_NULL";
      Class<?> stub = Class.forName("android.content.pm.IPackageManager$Stub");
      Object ipm = stub.getMethod("asInterface", android.os.IBinder.class).invoke(null, binder);
      java.lang.reflect.Method m =
          ipm.getClass().getMethod("getBlockUninstallForUser", String.class, int.class);
      m.setAccessible(true);
      Object r = m.invoke(ipm, pkg, Integer.valueOf(userId));
      return String.valueOf(r);
    } catch (Throwable t) {
      return "QUERY_FAIL " + t;
    }
  }

  public static void main(String[] args) {
    try {
      if (args == null || args.length < 2) {
        print("USAGE pkg 0|1 [user] | --query pkg [user]");
        return;
      }
      if ("--query".equals(args[0])) {
        int userId = args.length > 2 ? parseUser(args[2]) : 0;
        print("BLOCKED=" + queryViaIPackageManager(args[1], userId));
        return;
      }
      String pkg = args[0];
      boolean blocked = "1".equals(args[1]);
      int userId = args.length > 2 ? parseUser(args[2]) : 0;
      Looper.prepare();
      Class<?> at = Class.forName("android.app.ActivityThread");
      Object thread = at.getMethod("systemMain").invoke(null);
      Context ctx = (Context) at.getMethod("getSystemContext").invoke(thread);
      PackageManager pm = ctx.getPackageManager();
      boolean ok = setViaIPackageManager(pkg, blocked, userId);
      if (!ok) ok = setViaPackageManager(pm, pkg, blocked, userId);
      print(ok ? (blocked ? "OK_BLOCK " + pkg : "OK_UNBLOCK " + pkg) : "FAIL " + pkg);
    } catch (Throwable t) {
      print("FAIL " + t);
    }
  }
}
