package dev.obrix.muhur;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Telefon açılınca (ve uygulama güncellenince) dinlemeyi kendiliğinden başlatır.
 * Yalnız "Arka planda çalış" açıksa ve saklı oturum anahtarı varsa; açılışta bir bildirim
 * gelmesi için bu gerekli. Sunucu yok — cihaz kendi .onion servisini dinlemeye döner.
 */
public final class BaslaAlimi extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        try {
            if (i == null) return;
            String a = i.getAction();
            if (!Intent.ACTION_BOOT_COMPLETED.equals(a)
                    && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)
                    && !"android.intent.action.QUICKBOOT_POWERON".equals(a)) return;
            if (!ArkaPlan.acik(c)) {
                // "saatlik uyanma" kipi: JobScheduler planını tazele (yeniden başlatmadan sonra)
                UyanIsi.kendiniZamanla(c);
                return;
            }
            if (!Kasa.varMi(c)) return;
            DinleServisi.baslat(c);
        } catch (Throwable ignored) {
        }
    }
}
