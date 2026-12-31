package com.maojieshenyou.app;

import android.content.Context;
import android.media.AudioManager;

/** v4.30：媒体场景保护——抖音/快手等音视频应用里调音量不再触发面板/清场。 */
public final class MediaGuard {
  private static final String[] MEDIA_PKGS = {
    "com.ss.android.ugc.aweme",
    "com.ss.android.ugc.aweme.lite",
    "com.ss.android.ugc.live",
    "com.smile.gifmaker",
    "com.kuaishou.nebula",
    "com.kuaishou.kgx.novel",
    "tv.danmaku.bili",
    "com.bilibili.app.in",
    "com.tencent.qqlive",
    "com.qiyi.video",
    "com.youku.phone",
    "com.miui.video",
    "com.hunantv.imgo.activity",
    "com.lemon.lv",
    "com.ss.android.article.video",
    "com.netease.cloudmusic",
    "com.tencent.qqmusic",
    "com.kugou.android",
    "com.ximalaya.ting.android",
    "com.google.android.youtube",
    "com.tencent.weishi",
    "com.zhiliaoapp.musically"
  };

  private MediaGuard() {}

  public static boolean isMediaPkg(String pkg) {
    if (pkg == null || pkg.isEmpty()) {
      return false;
    }
    for (String m : MEDIA_PKGS) {
      if (pkg.equals(m) || pkg.startsWith(m + ":") || pkg.startsWith(m + ".")) {
        return true;
      }
    }
    return false;
  }

  public static boolean isMediaPlaying(Context c) {
    try {
      AudioManager am = (AudioManager) c.getSystemService("audio");
      return am != null && am.isMusicActive();
    } catch (Throwable t) {
      return false;
    }
  }

  public static boolean shouldSkipTrigger(Context c, String foreground) {
    return isMediaPkg(foreground) || isMediaPlaying(c);
  }
}
