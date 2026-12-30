package dev.obrix.muhur;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Arama süresince çalışan ön plan servisi (tür: camera + microphone).
 * Android 9+ arka plandaki uygulamaların kameraya/mikrofona erişimini kısıtlar;
 * bu servis + bildirim aramayı uygulama arka plandayken de yaşatır.
 */
public final class AramaServisi extends Service {
    private static volatile boolean acik;

    public static boolean acik() {
        return acik;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        acik = true;
        Notification n = Bildirim.aramaServisBildirimi(this);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(4, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                        | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else if (Build.VERSION.SDK_INT >= 29) {
                startForeground(4, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                        | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(4, n);
            }
        } catch (Throwable t) {
            try {
                startForeground(4, n);
            } catch (Throwable ignored) {
            }
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        acik = false;
        super.onDestroy();
    }

    public static void baslat(Context c) {
        if (acik) return;
        try {
            Intent i = new Intent(c, AramaServisi.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
            acik = true;
        } catch (Throwable ignored) {
        }
    }

    public static void durdur(Context c) {
        acik = false;
        try {
            c.stopService(new Intent(c, AramaServisi.class));
        } catch (Throwable ignored) {
        }
    }
}
