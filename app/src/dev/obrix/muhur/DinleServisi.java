package dev.obrix.muhur;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class DinleServisi extends Service {
    @Override // android.app.Service
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override // android.app.Service
    public void onCreate() {
        super.onCreate();
        Bildirim.kanallar(this);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(3, Bildirim.servisBildirimi(this), 1);
            } else {
                startForeground(3, Bildirim.servisBildirimi(this));
            }
        } catch (Exception unused) {
        }
    }

    @Override // android.app.Service
    public int onStartCommand(Intent intent, int i, int i2) {
        Cekirdek varsa = Cekirdek.varsa();
        if (varsa == null || !varsa.acik() || varsa.ag != null) {
            return 1;
        }
        try {
            varsa.ag = new Ag(varsa.kimlik, varsa);
            varsa.ag.basla();
            return 1;
        } catch (Exception unused) {
            return 1;
        }
    }

    public static void baslat(Context context) {
        try {
            context.startForegroundService(new Intent(context, (Class<?>) DinleServisi.class));
        } catch (Exception unused) {
        }
    }

    public static void durdur(Context context) {
        try {
            context.stopService(new Intent(context, (Class<?>) DinleServisi.class));
        } catch (Exception unused) {
        }
    }
}
