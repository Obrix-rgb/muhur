package dev.obrix.muhur;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Bildirim {
    public static final int ID_ARAMA = 2;
    public static final int ID_MESAJ = 1;
    public static final int ID_SERVIS = 3;
    public static final String K_ARAMA = "aramalar_sessiz";
    public static final String K_MESAJ = "mesajlar";

    private Bildirim() {
    }

    public static void kanallar(Context context) {
        NotificationManager notificationManager = (NotificationManager) context.getSystemService("notification");
        if (notificationManager == null) {
            return;
        }
        NotificationChannel notificationChannel = new NotificationChannel(K_MESAJ, "Mesajlar", 3);
        notificationChannel.setDescription("Gelen mesajlar");
        notificationManager.createNotificationChannel(notificationChannel);
        NotificationChannel notificationChannel2 = new NotificationChannel(K_ARAMA, "Aramalar", 2);
        notificationChannel2.setDescription("Gelen aramalar (sessiz: zil sesi ayrıca çalar)");
        notificationChannel2.setSound(null, null);
        notificationChannel2.enableVibration(false);
        notificationManager.createNotificationChannel(notificationChannel2);
    }

    private static boolean izinli(Context context) {
        NotificationManager notificationManager = (NotificationManager) context.getSystemService("notification");
        return notificationManager != null && notificationManager.areNotificationsEnabled();
    }

    public static void goster(Context context, String str, String str2) {
        NotificationManager notificationManager;
        if (izinli(context) && (notificationManager = (NotificationManager) context.getSystemService("notification")) != null) {
            Intent intent = new Intent(context, (Class<?>) MainActivity.class);
            intent.setFlags(335544320);
            try {
                notificationManager.notify((int) (System.currentTimeMillis() & 65535), new Notification.Builder(context, K_MESAJ).setContentTitle(str).setContentText(str2).setSmallIcon(R.drawable.ikon_kucuk).setAutoCancel(true).setContentIntent(PendingIntent.getActivity(context, 0, intent, 201326592)).build());
            } catch (Exception unused) {
            }
        }
    }

    public static void arama(Context context, String str, String str2) {
        NotificationManager notificationManager;
        if (izinli(context) && (notificationManager = (NotificationManager) context.getSystemService("notification")) != null) {
            Intent intent = new Intent(context, (Class<?>) MainActivity.class);
            intent.setFlags(335544320);
            intent.putExtra("arama", str2);
            try {
                notificationManager.notify(2, new Notification.Builder(context, K_ARAMA).setContentTitle("Gelen arama").setContentText(str + " seni arıyor").setSmallIcon(R.drawable.ikon_kucuk).setOngoing(true).setContentIntent(PendingIntent.getActivity(context, 1, intent, 201326592)).build());
            } catch (Exception unused) {
            }
        }
    }

    public static void aramaIptal(Context context) {
        NotificationManager notificationManager = (NotificationManager) context.getSystemService("notification");
        if (notificationManager != null) {
            notificationManager.cancel(2);
        }
    }

    public static Notification aramaServisBildirimi(Context context) {
        Intent intent = new Intent(context, (Class<?>) MainActivity.class);
        intent.setFlags(335544320);
        return new Notification.Builder(context, K_ARAMA)
                .setContentTitle("Mühür — arama sürüyor")
                .setContentText("Uçtan uca şifreli arama · dokununca arama ekranı açılır")
                .setSmallIcon(R.drawable.ikon_kucuk)
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(context, 3, intent, 201326592))
                .build();
    }

    public static Notification servisBildirimi(Context context) {
        int bayrak = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 23) bayrak |= PendingIntent.FLAG_IMMUTABLE;
        Intent kapat = new Intent(context, (Class<?>) KapatAlimi.class);
        kapat.setAction(KapatAlimi.EYLEM);
        PendingIntent kapatPi = PendingIntent.getBroadcast(context, 4, kapat, bayrak);
        Notification.Builder b = new Notification.Builder(context, K_MESAJ)
                .setContentTitle("Mühür")
                .setContentText("Çalışıyor — mesajlar uçtan uca şifreli, sunucu yok")
                .setSmallIcon(R.drawable.ikon_kucuk)
                .setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(context, 2,
                        new Intent(context, (Class<?>) MainActivity.class), 201326592));
        try {
            b.addAction(new Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(context, R.drawable.ikon_kucuk),
                    "Mühürü kapat", kapatPi).build());
        } catch (Throwable ignored) {
        }
        return b.build();
    }
}
