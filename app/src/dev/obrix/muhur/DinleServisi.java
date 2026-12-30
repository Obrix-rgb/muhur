package dev.obrix.muhur;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import java.util.Map;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class DinleServisi extends Service {
    @Override // android.app.Service
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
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

    @Override
    public int onStartCommand(Intent intent, int i, int i2) {
        final Cekirdek varsa = Cekirdek.varsa();
        if (varsa != null && varsa.acik()) {
            agBasla(varsa);
            return 1;
        }
        // Süreç yeniden başlatıldı (START_STICKY, açılış, bildirim): oturumu kendimiz açarız.
        // Saklı anahtar (Kasa/keystore) yoksa dinlenecek bir şey de yok → servisi kapat.
        final Context app = getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Cekirdek c = Cekirdek.al(app);
                    if (!c.acik()) {
                        if (!Kasa.varMi(app)) {
                            stopSelf();
                            return;
                        }
                        Map<String, Object> r = c.otomatikGiris();
                        if (!Json.alBool(r, "ok", false)) {
                            stopSelf();
                            return;
                        }
                    }
                    agBasla(c);
                } catch (Throwable x) {
                    stopSelf();
                }
            }
        }, "muhur-dinle-basla");
        t.setDaemon(true);
        t.start();
        return 1;
    }

    private static void agBasla(Cekirdek c) {
        if (c.ag != null) return;
        try {
            c.ag = new Ag(c.kimlik, c);
            c.ag.basla();
        } catch (Exception ignored) {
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
