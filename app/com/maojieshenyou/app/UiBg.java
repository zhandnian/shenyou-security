package com.maojieshenyou.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;

/** 统一深色渐变背景（程序绘制，不依赖相册图片）。 */
public final class UiBg {
  private static Bitmap cached;
  private static Bitmap cachedCustom;
  private static long cachedCustomAt;
  private static long cachedCustomSize;
  private static int cachedCustomW;
  private static int cachedCustomH;

  private UiBg() {}

  private static Bitmap make() {
    int w = 540, h = 960;
    Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
    Canvas c = new Canvas(b);
    Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setShader(new LinearGradient(0, 0, w, h,
        new int[] {0xFFF2F7FF, 0xFFE6F0FF, 0xFFDCE9FF, 0xFFF3ECFF}, null, Shader.TileMode.CLAMP));
    c.drawRect(0, 0, w, h, p);
    p.setShader(new RadialGradient(w * 0.78f, h * 0.16f, w * 0.85f,
        new int[] {0x668FD4FF, 0x00000000}, null, Shader.TileMode.CLAMP));
    c.drawRect(0, 0, w, h, p);
    p.setShader(new RadialGradient(w * 0.12f, h * 0.78f, w * 0.9f,
        new int[] {0x55C9B6FF, 0x00000000}, null, Shader.TileMode.CLAMP));
    c.drawRect(0, 0, w, h, p);
    p.setShader(null);
    p.setColor(0x33FFFFFF);
    for (int i = 0; i < 26; i++) {
      float x = (i * 137) % w;
      float y = (i * 263) % h;
      c.drawCircle(x, y, 1.6f + (i % 3), p);
    }
    p.setColor(0x18FFFFFF);
    for (int i = 0; i < 12; i++) {
      float y = 120 + i * 140;
      c.drawLine(0, y, w, y - 220, p);
    }
    return b;
  }

  public static synchronized void clear() {
    // 不主动 recycle：现有 BitmapDrawable 可能仍在其他 Activity 中绘制，交给 GC。
    cached = null;
    cachedCustom = null;
    cachedCustomAt = 0;
    cachedCustomSize = 0;
    cachedCustomW = 0;
    cachedCustomH = 0;
  }

  private static java.io.File custom(Activity a) {
    return new java.io.File(a.getFilesDir(), "ui_bg.jpg");
  }

  /** 按屏幕宽高做中心裁剪，避免自定义背景被拉伸变形。 */
  private static Bitmap fitCustom(Activity a, java.io.File f) {
    android.util.DisplayMetrics dm = a.getResources().getDisplayMetrics();
    int tw = Math.max(1, dm.widthPixels);
    int th = Math.max(1, dm.heightPixels);
    long at = f.lastModified();
    long size = f.length();
    if (cachedCustom != null && !cachedCustom.isRecycled()
        && cachedCustomAt == at && cachedCustomSize == size
        && cachedCustomW == tw && cachedCustomH == th) {
      return cachedCustom;
    }
    android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
    o.inJustDecodeBounds = true;
    android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
    int sw = o.outWidth;
    int sh = o.outHeight;
    if (sw <= 0 || sh <= 0) return null;
    int sample = 1;
    while (sw / (sample * 2) >= tw && sh / (sample * 2) >= th) sample *= 2;
    o.inJustDecodeBounds = false;
    o.inSampleSize = sample;
    o.inPreferredConfig = Bitmap.Config.RGB_565;
    Bitmap src = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
    if (src == null) return null;
    int w = src.getWidth();
    int h = src.getHeight();
    float srcRatio = (float) w / (float) h;
    float dstRatio = (float) tw / (float) th;
    int cw = w;
    int ch = h;
    if (srcRatio > dstRatio) cw = Math.max(1, Math.round(h * dstRatio));
    else ch = Math.max(1, Math.round(w / dstRatio));
    int x = Math.max(0, (w - cw) / 2);
    int y = Math.max(0, (h - ch) / 2);
    Bitmap crop = (cw == w && ch == h) ? src : Bitmap.createBitmap(src, x, y, cw, ch);
    Bitmap out = Bitmap.createScaledBitmap(crop, tw, th, true);
    if (crop != src) crop.recycle();
    if (out != src) {
      try { src.recycle(); } catch (Throwable ignored) {}
    }
    cachedCustom = out;
    cachedCustomAt = at;
    cachedCustomSize = size;
    cachedCustomW = tw;
    cachedCustomH = th;
    return out;
  }

  public static synchronized Drawable drawable(Activity a) {
    try {
      java.io.File f = custom(a);
      if (f.exists()) {
        Bitmap b = fitCustom(a, f);
        if (b != null) {
          BitmapDrawable d = new BitmapDrawable(a.getResources(), b);
          d.setGravity(android.view.Gravity.FILL);
          return d;
        }
      }
      if (cached == null || cached.isRecycled()) cached = make();
      BitmapDrawable d = new BitmapDrawable(a.getResources(), cached);
      d.setGravity(android.view.Gravity.FILL);
      return d;
    } catch (Throwable t) {
      return null;
    }
  }

  public static void apply(Activity a, View root) {
    try {
      Drawable d = drawable(a);
      if (d != null && root != null) root.setBackground(d);
    } catch (Throwable ignored) {}
  }

  public static void apply(Activity a) {
    try {
      Drawable d = drawable(a);
      if (d != null) a.getWindow().setBackgroundDrawable(d);
    } catch (Throwable ignored) {}
  }
}
