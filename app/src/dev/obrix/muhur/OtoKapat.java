package dev.obrix.muhur;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

/**
 * Arka planda (uygulamadan çıkıldıktan sonra) belirli süre sonra uygulamayı kapatma.
 * Handler ile değil AlarmManager ile çalışır: ekran kapalıyken/Doze'da da süre işler.
 * Süre Ayarlar'dan seçilir (ayar "oto_kapat_dk"; 0 = kapalı, varsayılan 15 dk).
 * Arka planda arama sürüyorsa kapatmaz; arama bitince yeniden planlar.
 */
public final class OtoKapat {
    private static final int ISTEK = 4411;
    public static final int VARSAYILAN_DK = 15;

    private OtoKapat() {
    }

    public static int dakika(Context c) {
        try {
            String s = Cekirdek.al(c).depo.ayar("oto_kapat_dk", String.valueOf(VARSAYILAN_DK));
            int d = Integer.parseInt(s.trim());
            if (d < 0) d = 0;
            if (d > 720) d = 720;
            return d;
        } catch (Throwable t) {
            return VARSAYILAN_DK;
        }
    }

    private static PendingIntent pi(Context c) {
        Intent i = new Intent(c, OtoKapatAlimi.class);
        i.setAction("dev.obrix.muhur.OTO_KAPAT");
        int bayrak = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 23) bayrak |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, ISTEK, i, bayrak);
    }

    /** Şu andan itibaren süre dolunca kapatmayı planlar (0 ise iptal eder). */
    public static void planla(Context c) {
        // "Arka planda çalış" açıkken kapanma yok: mesaj ve arama bildirimleri her zaman gelsin
        if (ArkaPlan.acik(c)) {
            iptal(c);
            return;
        }
        int dk = dakika(c);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        if (dk <= 0) {
            iptal(c);
            return;
        }
        long tetik = System.currentTimeMillis() + dk * 60_000L;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, tetik, pi(c));
            } else {
                am.set(AlarmManager.RTC_WAKEUP, tetik, pi(c));
            }
        } catch (Throwable t) {
            try {
                am.set(AlarmManager.RTC_WAKEUP, tetik, pi(c));
            } catch (Throwable ignored) {
            }
        }
    }

    public static void iptal(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        try {
            am.cancel(pi(c));
        } catch (Throwable ignored) {
        }
    }
}
