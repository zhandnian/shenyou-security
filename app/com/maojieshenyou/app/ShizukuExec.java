package com.maojieshenyou.app;

import android.app.Activity;
import android.content.Context;
import java.io.BufferedReader;
import java.io.InputStreamReader;

/** v11.3：Shizuku 通道——通过 Binder 让 shell 执行命令，绕开 su 命令过滤。 */
public final class ShizukuExec {
  private static volatile boolean binderReady = false;
  private static volatile boolean permissionAsked = false;

  private ShizukuExec() {}

  public static void init(final Context c) {
    try {
      rikka.shizuku.Shizuku.addBinderReceivedListener(
          new rikka.shizuku.Shizuku.OnBinderReceivedListener() {
            @Override
            public void onBinderReceived() {
              binderReady = true;
            }
          });
      rikka.shizuku.Shizuku.addBinderDeadListener(
          new rikka.shizuku.Shizuku.OnBinderDeadListener() {
            @Override
            public void onBinderDead() {
              binderReady = false;
            }
          });
      rikka.shizuku.Shizuku.addRequestPermissionResultListener(
          new rikka.shizuku.Shizuku.OnRequestPermissionResultListener() {
            @Override
            public void onRequestPermissionResult(int requestCode, int grantResult) {}
          });
      binderReady = rikka.shizuku.Shizuku.pingBinder();
    } catch (Throwable ignored) {
    }
  }

  public static boolean available() {
    try {
      return binderReady && rikka.shizuku.Shizuku.pingBinder();
    } catch (Throwable t) {
      return false;
    }
  }

  public static void ensurePermission(Activity a) {
    if (a == null || permissionAsked) return;
    try {
      permissionAsked = true;
      if (rikka.shizuku.Shizuku.checkSelfPermission() != 0) return;
      rikka.shizuku.Shizuku.requestPermission(0x5A5A);
    } catch (Throwable ignored) {
    }
  }

  /** 通过 Shizuku 以 shell 身份执行，返回输出；失败返回 null */
  public static String run(String cmd) {
    if (!available()) return null;
    try {
      rikka.shizuku.ShizukuRemoteProcess p =
          rikka.shizuku.Shizuku.newProcess(new String[] {"sh", "-c", cmd}, null, null);
      if (p == null) return null;
      BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
      StringBuilder sb = new StringBuilder();
      String line;
      int n = 0;
      while ((line = r.readLine()) != null && n++ < 400) sb.append(line).append('\n');
      r.close();
      p.waitFor();
      return sb.toString();
    } catch (Throwable t) {
      return null;
    }
  }
}
