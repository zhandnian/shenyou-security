package com.maojieshenyou.app;

import android.os.Build;
import io.github.muntashirakon.adb.AbsAdbConnectionManager;
import io.github.muntashirakon.adb.AdbStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.util.concurrent.TimeUnit;

/** v4.98：原生 ADB 配对（SPAKE2/TLS），复用神游自己的 ADB 私钥，配对成功后旧 mDNS 通道也获得授权 */
public final class NativeAdbBridge extends AbsAdbConnectionManager {
  private static volatile NativeAdbBridge INSTANCE;
  private static volatile boolean READY = false;
  private static volatile String LAST_ERROR = "";
  private static volatile String LAST_STAGE = "";

  private PrivateKey key;
  private Certificate cert;

  private NativeAdbBridge() throws Exception {
    key = Adb.pairPrivateKey();
    cert = AdbTls.certificate(key, Adb.pairPublicKey());
    setApi(Build.VERSION.SDK_INT);
    setTimeout(15, TimeUnit.SECONDS);
  }

  @Override
  protected PrivateKey getPrivateKey() {
    return key;
  }

  @Override
  protected Certificate getCertificate() {
    return cert;
  }

  @Override
  protected String getDeviceName() {
    return "MaopaiNativeAdb";
  }

  public static boolean isReady() {
    return READY;
  }

  public static String lastError() {
    return LAST_ERROR;
  }

  public static String lastStage() {
    return LAST_STAGE;
  }

  public static synchronized String pairAndConnect(
      String host, int pairPort, String code, int debugPort) {
    LAST_ERROR = "";
    LAST_STAGE = "";
    try {
      NativeAdbBridge m = new NativeAdbBridge();
      LAST_STAGE = "pair";
      boolean paired = m.pair(host, pairPort, code);
      if (!paired) throw new IllegalStateException("pair returned false");
      // 配对成功 = adbd 已接受我们的公钥；现有 mDNS Adb 通道会复用同一把 key。
      // 调试端口可能刚好轮换/被其它工具占用，connect 失败不再算配对失败。
      LAST_STAGE = "pair-ok";
      try {
        Adb.probeIfStale(0L);
        Cap.refreshNow();
      } catch (Throwable ignored) {
      }
      return "pair-ok";
    } catch (Throwable t) {
      LAST_STAGE = "failed-" + LAST_STAGE;
      LAST_ERROR = t.toString();
      READY = false;
      INSTANCE = null;
      return null;
    }
  }

  public static String shell(String cmd) {
    NativeAdbBridge m = INSTANCE;
    if (m == null || !READY) return "";
    AdbStream s = null;
    try {
      s = m.openStream("shell:" + cmd);
      InputStream in = s.openInputStream();
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buf = new byte[4096];
      int n;
      while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
      return out.toString("UTF-8");
    } catch (Throwable t) {
      LAST_ERROR = t.toString();
      return "";
    } finally {
      try {
        if (s != null) s.close();
      } catch (Throwable ignored) {
      }
    }
  }
}
