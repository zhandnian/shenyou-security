package com.maojieshenyou.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;

/** v11.3：无线 ADB 配对通知（仅本机配对，不上传配对码）。 */
public final class PairNotify {
  private static final String CHANNEL = "mk_pair";
  private static final int ID = 4101;

  private PairNotify() {}

  private static NotificationManager nm(Context c) {
    return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
  }

  private static void channel(Context c) {
    if (Build.VERSION.SDK_INT >= 26) {
      NotificationChannel ch = new NotificationChannel(CHANNEL, "神游安全 · 无线 ADB 配对", 4);
      ch.setDescription("填写系统无线调试里的 6 位配对码");
      NotificationManager n = nm(c);
      if (n != null) n.createNotificationChannel(ch);
    }
  }

  private static PendingIntent settings(Context c) {
    Intent open = new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
    open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    return PendingIntent.getActivity(c, 0, open, 201326592);
  }

  /** 手动触发：无线 ADB 配对入口（不会自动弹出）。 */
  public static void show(Context c) {
    channel(c);
    NotificationManager n = nm(c);
    if (n == null) return;
    RemoteInput remote =
        new RemoteInput.Builder(PairReplyReceiver.KEY).setLabel("6 位无线 ADB 配对码").build();
    Intent reply = new Intent(PairReplyReceiver.ACTION).setPackage(c.getPackageName());
    int flags = PendingIntent.FLAG_UPDATE_CURRENT;
    if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
    PendingIntent rpi = PendingIntent.getBroadcast(c, 1, reply, flags);
    Notification.Action action =
        new Notification.Action.Builder(android.R.drawable.ic_menu_send, "输入配对码", rpi)
            .addRemoteInput(remote)
            .build();
    Notification.Builder b =
        Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(c, CHANNEL)
            : new Notification.Builder(c);
    b.setContentTitle("神游安全 · 无线 ADB 配对")
        .setContentText("点「输入配对码」填写 6 位码（仅本机配对，不上传）")
        .setSmallIcon(android.R.drawable.ic_lock_lock)
        .setContentIntent(settings(c))
        .addAction(action)
        .setAutoCancel(true)
        .setOnlyAlertOnce(true);
    n.notify(ID, b.build());
  }

  public static void progress(Context c, String text) {
    channel(c);
    NotificationManager n = nm(c);
    if (n == null) return;
    Notification.Builder b =
        Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(c, CHANNEL)
            : new Notification.Builder(c);
    b.setContentTitle("神游安全 · 无线 ADB 配对")
        .setContentText(text)
        .setSmallIcon(android.R.drawable.ic_lock_lock)
        .setOngoing(true);
    n.notify(ID, b.build());
  }

  public static void result(Context c, String text, boolean ok) {
    channel(c);
    NotificationManager n = nm(c);
    if (n == null) return;
    Notification.Builder b =
        Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(c, CHANNEL)
            : new Notification.Builder(c);
    b.setContentTitle(ok ? "神游安全 · 无线 ADB 配对成功" : "神游安全 · 无线 ADB 配对失败")
        .setContentText(text)
        .setSmallIcon(android.R.drawable.ic_lock_lock)
        .setAutoCancel(true);
    n.notify(ID, b.build());
  }

  public static void cancel(Context c) {
    NotificationManager n = nm(c);
    if (n != null) n.cancel(ID);
  }
}
