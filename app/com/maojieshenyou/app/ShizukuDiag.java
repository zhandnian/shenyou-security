package com.maojieshenyou.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.SystemServiceHelper;

/** 临时诊断入口：验证 Shizuku CLI/直连 binder 是否经过守卫。 */
public final class ShizukuDiag {
  private static boolean registered;

  public static void register(Context ctx) {
    if (registered) return;
    try {
      BroadcastReceiver r = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
          final String mode = intent.getStringExtra("mode");
          new Thread(new Runnable() { @Override public void run() { simulate(mode); } }, "ShizukuDiag").start();
        }
      };
      IntentFilter f = new IntentFilter("com.maojieshenyou.app.DIAG_SHIZUKU");
      if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
      else ctx.registerReceiver(r, f);
      registered = true;
      Log.i("ShenyouDiag", "receiver registered");
    } catch (Throwable t) {
      Log.e("ShenyouDiag", "register err " + t, t);
    }
  }

  private static void log(String s) { Log.i("ShenyouDiag", s); }

  private static void simulate(String mode) {
    log("start mode=" + mode + " running=" + ShizukuHelper.isRunning() + " perm=" + ShizukuHelper.hasPermission());
    if (mode == null || "all".equals(mode) || "newproc".equals(mode) || "protected".equals(mode)) {
      try {
        String out = ShizukuHelper.run("id");
        log("newproc id => [" + out + "]");
      } catch (Throwable t) { log("newproc id err=" + t); }
      try {
        String out = ShizukuHelper.run("am force-stop com.youlong.tool; echo rc=$?");
        log("newproc protected => [" + out + "]");
      } catch (Throwable t) { log("newproc protected err=" + t); }
    }
    if (mode == null || "all".equals(mode) || "direct".equals(mode)) {
      try {
        IBinder b = SystemServiceHelper.getSystemService("package");
        log("direct binder=" + b);
        if (b != null) {
          Parcel data = Parcel.obtain();
          Parcel reply = Parcel.obtain();
          try {
            data.writeInterfaceToken("android.content.pm.IPackageManager");
            new ShizukuBinderWrapper(b).transact(1, data, reply, 0);
            log("direct transact returned (allowed)");
          } finally { data.recycle(); reply.recycle(); }
        }
      } catch (Throwable t) { log("direct err=" + t); }
    }
    if ("guard_shell".equals(mode)) {
      try {
        String out = Shell.run("sh /data/local/tmp/maopai_lite/shenyou-shizuku-launcher.sh 2>&1");
        log("guard_shell => [" + out + "]");
      } catch (Throwable t) { log("guard_shell err=" + t); }
    }
    log("done mode=" + mode);
  }
}
