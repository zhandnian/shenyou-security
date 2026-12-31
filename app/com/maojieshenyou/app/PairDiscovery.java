package com.maojieshenyou.app;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/** v5.03：自动发现无线调试的配对端口和连接端口（每个服务使用独立 listeners） */
public final class PairDiscovery {
  public interface Callback {
    void onReady(String host, int pairPort, int debugPort);

    void onError(String msg);
  }

  private static final String TAG = "LKKiller";
  private static final String TYPE_PAIR = "_adb-tls-pairing._tcp";
  private static final String TYPE_CONNECT = "_adb-tls-connect._tcp";

  private PairDiscovery() {}

  public static void discover(final Context c, final Callback cb) {
    final NsdManager nsd = (NsdManager) c.getSystemService(Context.NSD_SERVICE);
    if (nsd == null) {
      cb.onError("系统没有 mDNS 服务");
      return;
    }
    final Handler h = new Handler(Looper.getMainLooper());
    final String[] host = {null};
    final int[] pair = {0};
    final int[] debug = {0};
    final boolean[] done = {false};

    // 不再同时监听 _adb-tls-connect：Adb.startNsdDiscovery() 已占用该服务类型，
    // 重复 discoverServices 在部分 ROM 会 FAILURE_ALREADY_ACTIVE，导致一直等到超时。
    // 配对只需要 pairing 端口；debug 端口由 Adb 现有 mDNS 监听继续跟踪。
    NsdManager.DiscoveryListener pairListener =
        makeListener(nsd, true, host, pair, debug, done, cb);
    try {
      debug[0] = Adb.nsdPort();
      nsd.discoverServices(TYPE_PAIR, NsdManager.PROTOCOL_DNS_SD, pairListener);
    } catch (Throwable t) {
      cb.onError("启动 mDNS 失败: " + t);
      return;
    }
    h.postDelayed(
        new Runnable() {
          @Override
          public void run() {
            synchronized (PairDiscovery.class) {
              boolean alreadyDone = done[0];
              done[0] = true;
              try {
                nsd.stopServiceDiscovery(pairListener);
              } catch (Throwable ignored) {
              }
              if (alreadyDone) return;
              if (host[0] == null) host[0] = "127.0.0.1";
              if (pair[0] > 0) {
                if (debug[0] == 0) debug[0] = Adb.nsdPort();
                cb.onReady(host[0], pair[0], debug[0]);
              } else {
                cb.onError("未发现配对端口；请先打开「无线调试 → 使用配对码配对设备」并保持弹窗");
              }
            }
          }
        },
        6000L);
  }

  private static NsdManager.DiscoveryListener makeListener(
      final NsdManager nsd,
      final boolean isPair,
      final String[] host,
      final int[] pair,
      final int[] debug,
      final boolean[] done,
      final Callback cb) {
    return new NsdManager.DiscoveryListener() {
      @Override
      public void onStartDiscoveryFailed(String s, int i) {}

      @Override
      public void onStopDiscoveryFailed(String s, int i) {}

      @Override
      public void onDiscoveryStarted(String s) {}

      @Override
      public void onDiscoveryStopped(String s) {}

      @Override
      public void onServiceLost(NsdServiceInfo info) {}

      @Override
      public void onServiceFound(NsdServiceInfo info) {
        try {
          nsd.resolveService(
              info,
              new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo i, int e) {}

                @Override
                public void onServiceResolved(NsdServiceInfo r) {
                  synchronized (PairDiscovery.class) {
                    if (done[0]) return;
                    try {
                      if (r.getHost() != null) {
                        String hh = r.getHost().getHostAddress();
                        if (hh != null && !hh.contains(":")) host[0] = hh;
                        else if (host[0] == null) host[0] = "127.0.0.1";
                      }
                      if (isPair) pair[0] = r.getPort();
                      else debug[0] = r.getPort();
                      Log.i(
                          TAG,
                          "PairDiscovery "
                              + (isPair ? "pair" : "debug")
                              + " host="
                              + host[0]
                              + " port="
                              + r.getPort());
                      if (pair[0] > 0) {
                        if (host[0] == null) host[0] = "127.0.0.1";
                        if (debug[0] == 0) debug[0] = Adb.nsdPort();
                        done[0] = true;
                        cb.onReady(host[0], pair[0], debug[0]);
                      }
                    } catch (Throwable ignored) {
                    }
                  }
                }
              });
        } catch (Throwable t) {
          Log.w(TAG, "resolve " + t);
        }
      }
    };
  }
}
