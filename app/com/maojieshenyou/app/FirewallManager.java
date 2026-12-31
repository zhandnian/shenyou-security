package com.maojieshenyou.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.VpnService;
import android.widget.Toast;
import java.util.ArrayList;

/** 按应用断网：复用 App 已声明的 AdBlockVpnService，仅把选中应用放进 VPN 后丢弃其流量。 */
public final class FirewallManager {
  public static final int REQ_VPN = 0x8911;
  private static final String PREFS = "lk_prefs";
  private static final String KEY_ON = "firewall_on";
  private static final String KEY_PKGS = "firewall_pkgs";
  private static ArrayList<String> pending = null;

  private FirewallManager() {}

  public static boolean isOn(Context c) {
    try { return c.getSharedPreferences(PREFS, 0).getBoolean(KEY_ON, false); } catch (Throwable ignored) { return false; }
  }

  public static ArrayList<String> selected(Context c) {
    ArrayList<String> out = new ArrayList<String>();
    try {
      String raw = c.getSharedPreferences(PREFS, 0).getString(KEY_PKGS, "");
      if (raw != null) for (String s : raw.split(",")) if (s.trim().length() > 0) out.add(s.trim());
    } catch (Throwable ignored) {}
    return out;
  }

  public static void requestStart(Activity a, ArrayList<String> pkgs) {
    if (pkgs == null || pkgs.isEmpty()) {
      Toast.makeText(a, "先选择要断网的应用", Toast.LENGTH_SHORT).show();
      return;
    }
    ArrayList<String> filtered = new ArrayList<String>();
    for (String p : pkgs) {
      if (p == null || p.length() == 0) continue;
      if (p.equals(a.getPackageName()) || p.equals("com.dsharnessmobile.shell")) continue;
      filtered.add(p);
    }
    if (filtered.isEmpty()) {
      Toast.makeText(a, "不能断网当前 App / 宿主", Toast.LENGTH_SHORT).show();
      return;
    }
    pending = filtered;
    try {
      Intent prep = VpnService.prepare(a);
      if (prep == null) {
        start(a, pending);
        pending = null;
      } else {
        a.startActivityForResult(prep, REQ_VPN);
      }
    } catch (Throwable t) {
      pending = null;
      Toast.makeText(a, "VPN 准备失败: " + t, Toast.LENGTH_LONG).show();
    }
  }

  public static void onActivityResult(Activity a, int resultCode) {
    ArrayList<String> p = pending;
    pending = null;
    if (resultCode == Activity.RESULT_OK && p != null) start(a, p);
    else Toast.makeText(a, "未授权 VPN，按应用断网未开启", Toast.LENGTH_SHORT).show();
  }

  public static void start(Context c, ArrayList<String> pkgs) {
    try {
      Intent i = new Intent(c, AdBlockVpnService.class);
      i.setAction("firewall_start");
      i.putStringArrayListExtra("fw_pkgs", pkgs);
      if (android.os.Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
      else c.startService(i);
    } catch (Throwable t) {
      Toast.makeText(c, "启动防火墙失败: " + t, Toast.LENGTH_LONG).show();
    }
  }

  public static void stop(Context c) {
    try {
      Intent i = new Intent(c, AdBlockVpnService.class);
      i.setAction("firewall_stop");
      c.startService(i);
    } catch (Throwable ignored) {}
  }
}
