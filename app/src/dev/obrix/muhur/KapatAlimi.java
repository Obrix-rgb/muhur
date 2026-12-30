package dev.obrix.muhur;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * "Mühür · Çalışıyor" kalıcı bildirimindeki **Mühürü kapat** düğmesi.
 * Uygulamayı tamamen kapatır: arama biter, Tor durur, dinleme servisi kapanır,
 * bildirimler silinir ve süreç sonlandırılır. (Arka planda çalış ayarına dokunmaz;
 * uygulamayı yeniden açınca dinleme yine başlar.)
 */
public final class KapatAlimi extends BroadcastReceiver {
    public static final String EYLEM = "dev.obrix.muhur.KAPAT";

    @Override
    public void onReceive(Context c, Intent i) {
        try {
            MainActivity.uygulamayiKapat(c);
        } catch (Throwable ignored) {
        }
    }
}
