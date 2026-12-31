package com.maojieshenyou.app;

import android.content.Context;
import android.os.Build;
import java.lang.reflect.Method;

/**
 * 统一平台/厂商/用户/路径探测。
 *
 * <p>目标：把“厂商/Android 版本/root 管理器/当前用户/路径”从散落硬编码收敛到单点，能力探测失败时保留安全默认值。
 * 现有默认值等于当前 17.92 行为，保证旧机升级不变。
 */
public final class Platform {
  private Platform() {}

  private static volatile String vendorFamily;
  private static volatile String vendorDisplay;
  private static volatile long vendorAt = 0L;

  public static String appId(Context c) {
    if (c != null) {
      try {
        String p = c.getPackageName();
        if (p != null && p.length() > 0) return p;
      } catch (Throwable ignored) {
      }
    }
    return "com.maojieshenyou.app";
  }

  /** 当前进程用户；多用户/工作资料下不再假设 user 0（现有设备仍为 0）。 */
  public static int userId() {
    try {
      // 不依赖隐藏/API 差异：App UID=userId*100000+appId
      return android.os.Process.myUid() / 100000;
    } catch (Throwable t) {
      return 0;
    }
  }

  /** pm/settings/am/appops/dpm 通用的 --user 参数（user 0 与原行为一致，工作资料跟随当前用户）。 */
  public static String userArg() {
    return "--user " + userId();
  }

  /** 当前用户下某包的数据目录；自身优先用 Context.getDataDir()。 */
  public static String appDataDir(Context c) {
    try {
      if (c != null && c.getDataDir() != null) return c.getDataDir().getAbsolutePath();
    } catch (Throwable ignored) {
    }
    return appDataDir(c == null ? appId(null) : appId(c));
  }

  public static String appDataDir(String pkg) {
    return "/data/user/" + userId() + "/" + (pkg == null ? appId(null) : pkg);
  }

  public static String appFilesDir(Context c) {
    try {
      if (c != null && c.getFilesDir() != null) return c.getFilesDir().getAbsolutePath();
    } catch (Throwable ignored) {
    }
    return appDataDir(c) + "/files";
  }

  public static String userDeDir(Context c) {
    return "/data/user_de/" + userId() + "/" + (c == null ? appId(null) : appId(c));
  }

  /** 读取系统属性；不启 shell，可在主线程安全使用。 */
  public static String prop(String key, String def) {
    try {
      Class<?> sp = Class.forName("android.os.SystemProperties");
      Method m = sp.getMethod("get", String.class, String.class);
      Object v = m.invoke(null, key, def);
      return v == null ? def : String.valueOf(v);
    } catch (Throwable t) {
      return def;
    }
  }

  private static void detectVendor() {
    if (vendorFamily != null && System.currentTimeMillis() - vendorAt < 300000L) return;
    synchronized (Platform.class) {
      if (vendorFamily != null && System.currentTimeMillis() - vendorAt < 300000L) return;
      String maker = String.valueOf(Build.MANUFACTURER) + " " + String.valueOf(Build.BRAND);
      String m = maker.toLowerCase();
      String miuiName = prop("ro.miui.ui.version.name", "");
      String miOs = prop("ro.mi.os.version.name", "");
      String miOsCode = prop("ro.mi.os.version.code", "");
      String oppoRom = prop("ro.build.version.opporom", "");
      String oplusRom = prop("ro.build.version.oplusrom", "");
      String oxygen = prop("ro.build.version.oxygenos", "");
      String vivoOs = prop("ro.vivo.os.version", "");
      String vivoName = prop("ro.vivo.os.name", "");
      String emui = prop("ro.build.version.emui", "");
      String harmony = prop("hw_sc.build.platform.version", "");
      String harmony2 = prop("ro.build.version.harmony", "");
      String magic = prop("ro.build.version.magic", "");
      String oneui = prop("ro.build.version.oneui", "");
      String flyme = prop("ro.build.version.flyme", "");
      String display;
      String family;
      if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") || m.contains("blackshark")
          || !miuiName.isEmpty() || !miOs.isEmpty() || !miOsCode.isEmpty()) {
        family = "MIUI";
        // HyperOS 以 ro.mi.os.* 优先；没有 HyperOS 属性时仍保持旧 MIUI 分支语义。
        display = (!miOs.isEmpty() || !miOsCode.isEmpty()) ? "HyperOS" : "MIUI";
        if (m.contains("blackshark")) display = "JoyUI";
      } else if (m.contains("oppo") || m.contains("realme") || m.contains("oneplus")
          || m.contains("heytap") || !oppoRom.isEmpty() || !oplusRom.isEmpty() || !oxygen.isEmpty()) {
        family = "ColorOS";
        display = !oxygen.isEmpty() || m.contains("oneplus")
            ? "OxygenOS" : (m.contains("realme") ? "realme UI" : "ColorOS");
      } else if (m.contains("vivo") || m.contains("iqoo") || !vivoOs.isEmpty() || !vivoName.isEmpty()) {
        family = "OriginOS";
        display = "OriginOS";
      } else if (m.contains("honor") || !magic.isEmpty()) {
        family = "MagicOS";
        display = "MagicOS";
      } else if (m.contains("huawei") || !emui.isEmpty() || !harmony.isEmpty()
          || !harmony2.isEmpty()) {
        family = "EMUI";
        display = (!harmony.isEmpty() || !harmony2.isEmpty()) ? "HarmonyOS" : "EMUI";
      } else if (m.contains("samsung") || !oneui.isEmpty()) {
        family = "OneUI";
        display = "OneUI";
      } else if (m.contains("meizu") || !flyme.isEmpty()) {
        family = "Flyme";
        display = "Flyme";
      } else if (m.contains("sony")) {
        family = "XperiaUI";
        display = "XperiaUI";
      } else if (m.contains("motorola")) {
        family = "MyUX";
        display = "MyUX";
      } else if (m.contains("asus")) {
        family = "ZenUI";
        display = "ZenUI";
      } else if (m.contains("lenovo") || m.contains("zuk")) {
        family = "ZUI";
        display = "ZUI";
      } else if (m.contains("zte") || m.contains("nubia")) {
        family = "MyOS";
        display = "MyOS";
      } else if (m.contains("transsion") || m.contains("tecno") || m.contains("infinix")
          || m.contains("itel")) {
        family = "HiOS";
        display = "HiOS";
      } else if (m.contains("pixel") || m.contains("google")) {
        family = "PixelUI";
        display = "PixelUI";
      } else {
        family = "AOSP";
        display = "AOSP";
      }
      vendorFamily = family;
      vendorDisplay = display;
      vendorAt = System.currentTimeMillis();
    }
  }

  /** 兼容 RomCaps.rom() 的家族名；小米/Redmi/POCO/HyperOS 仍返回 "MIUI"。 */
  public static String vendorFamily() {
    detectVendor();
    return vendorFamily;
  }

  public static String vendorDisplayName() {
    detectVendor();
    return vendorDisplay;
  }

  public static boolean isMiuiFamily() {
    return "MIUI".equals(vendorFamily());
  }

  public static boolean isHyperOs() {
    detectVendor();
    return "MIUI".equals(vendorFamily) && "HyperOS".equals(vendorDisplay);
  }

  public static int sdk() {
    return Build.VERSION.SDK_INT;
  }

  /** 各 OEM 系统/厂商应用包名前缀（用于展示识别与脚本保护列表；系统应用判定仍优先用 PackageManager 真实标志）。 */
  private static final String[] VENDOR_PREFIXES = {
    "com.miui.", "com.xiaomi.", "com.huawei.", "com.hihonor.", "com.coloros.", "com.oplus.",
    "com.oppo.", "com.heytap.", "com.realme.", "com.vivo.", "com.iqoo.", "com.samsung.",
    "com.sec.", "com.meizu.", "com.transsion.", "com.tecno.", "com.infinix.", "com.itel.",
    "com.zte.", "com.nubia.", "com.motorola.", "com.lenovo.", "com.asus.", "com.sony.",
    "com.sonymobile.", "com.tcl.", "com.qualcomm.", "com.mediatek."
  };

  public static boolean isVendorPackage(String pkg) {
    if (pkg == null) return false;
    for (String p : VENDOR_PREFIXES) if (pkg.startsWith(p)) return true;
    return false;
  }

  public static String[] vendorPrefixes() {
    return VENDOR_PREFIXES.clone();
  }

  public static String runtimeDir() {
    return "/data/adb/shenyou";
  }

  public static String liteDir() {
    return "/data/local/tmp/maopai_lite";
  }

  public static String moduleId() {
    return "maopai_guard";
  }

  private static volatile boolean envExported = false;

  /**
   * 把当前进程的包名/用户/数据目录写到 root-only platform.env，供模块脚本（mjsud/uninstall_watch 等）读取。
   * 默认 user 0 / 原路径与旧行为完全一致；工作资料 user 10 时脚本可跟随 App 数据目录。
   */
  public static void exportEnv(Context c) {
    if (c == null || envExported) return;
    try {
      if (!Shell.availableFast()) return;
      String pkg = appId(c);
      int uid = userId();
      String data = c.getDataDir() == null ? ("/data/user/" + uid + "/" + pkg) : c.getDataDir().getAbsolutePath();
      String files = c.getFilesDir() == null ? (data + "/files") : c.getFilesDir().getAbsolutePath();
      String de = "/data/user_de/" + uid + "/" + pkg;
      String cmd =
          "mkdir -p /data/adb/shenyou 2>/dev/null; "
              + "{ printf 'APP_ID=%s\\n' '" + pkg + "'; "
              + "printf 'USER_ID=%s\\n' '" + uid + "'; "
              + "printf 'APP_DATA=%s\\n' '" + data + "'; "
              + "printf 'APP_FILES=%s\\n' '" + files + "'; "
              + "printf 'APP_DATA_DE=%s\\n' '" + de + "'; "
              + "printf 'RUNTIME_DIR=%s\\n' '/data/adb/shenyou'; "
              + "printf 'LITE_DIR=%s\\n' '/data/local/tmp/maopai_lite'; }"
              + " > /data/adb/shenyou/platform.env.tmp 2>/dev/null; "
              + "chmod 600 /data/adb/shenyou/platform.env.tmp 2>/dev/null; "
              + "mv -f /data/adb/shenyou/platform.env.tmp /data/adb/shenyou/platform.env 2>/dev/null; echo ok";
      String out = Shell.run(cmd);
      if (out != null && out.contains("ok")) envExported = true;
    } catch (Throwable ignored) {
    }
  }
}
