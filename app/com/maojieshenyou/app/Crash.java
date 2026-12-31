package com.maojieshenyou.app;

import android.content.Context;
import android.util.Log;
import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 神游安全 · Crash。 */
public final class Crash {
  private static final long MAX_LOG_BYTES = 131072;
  private static File dir = null;
  private static volatile boolean inited = false;

  private Crash() {}

  public static synchronized void append(String str, String str2) {
    if (dir == null) {
      return;
    }
    FileWriter fileWriter = null;
    try {
      try {
        File file = new File(dir, str);
        if (file.exists() && file.length() > MAX_LOG_BYTES) {
          File file2 = new File(dir, str + ".old");
          if (file2.exists()) {
            file2.delete();
          }
          file.renameTo(file2);
        }
        FileWriter fileWriter2 = new FileWriter(file, true);
        try {
          fileWriter2.write(str2 + "\n");
          fileWriter2.flush();
          fileWriter2.close();
        } catch (Throwable unused) {
          fileWriter = fileWriter2;
          if (fileWriter != null) {
            fileWriter.close();
          }
        }
      } catch (Throwable unused2) {
      }
    } catch (Throwable unused3) {
    }
  }

  public static File dir() {
    return dir;
  }

  public static synchronized void init(Context context) {
    File externalFilesDir;
    if (inited) {
      return;
    }
    try {
      File file = new File("/sdcard/Download/DSHA");
      if (!file.exists()) {
        file.mkdirs();
      }
      if (file.isDirectory()) {
        dir = file;
      }
    } catch (Throwable unused) {
    }
    try {
      File file2 = dir;
      if ((file2 == null || !file2.canWrite())
          && (externalFilesDir = context.getExternalFilesDir(null)) != null) {
        externalFilesDir.mkdirs();
        FileWriter fileWriter = new FileWriter(new File(externalFilesDir, "maopai-boot.txt"), true);
        fileWriter.write("");
        fileWriter.close();
        dir = externalFilesDir;
      }
    } catch (Throwable unused2) {
    }
    try {
      final Thread.UncaughtExceptionHandler defaultUncaughtExceptionHandler =
          Thread.getDefaultUncaughtExceptionHandler();
      inited = true;
      Thread.setDefaultUncaughtExceptionHandler(
          new Thread.UncaughtExceptionHandler() {
            @Override // java.lang.Thread.UncaughtExceptionHandler
            public void uncaughtException(Thread thread, Throwable th) {
              try {
                Crash.append(
                    "maopai-crash.txt",
                    "===== 崩溃 "
                        + Crash.now()
                        + " thread="
                        + thread.getName()
                        + " =====\n"
                        + Log.getStackTraceString(th)
                        + '\n');
              } catch (Throwable unused3) {
              }
              Thread.UncaughtExceptionHandler uncaughtExceptionHandler =
                  defaultUncaughtExceptionHandler;
              if (uncaughtExceptionHandler != null) {
                uncaughtExceptionHandler.uncaughtException(thread, th);
              }
            }
          });
    } catch (Throwable unused3) {
    }
    StringBuilder sb = new StringBuilder("Crash.init 完成，dir=");
    File file3 = dir;
    sb.append(file3 == null ? "null" : file3.getAbsolutePath());
    mark(sb.toString());
  }

  public static void mark(String str) {
    append("maopai-boot.txt", now() + "  " + str);
  }

  public static String now() {
    return new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
  }
}
