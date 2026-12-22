package dev.obrix.muhur;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** AlarmManager'ın zamanlayıcısı: süre doldu gelen yayın. */
public final class OtoKapatAlimi extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (!MainActivity.arkaPlandaMi()) return;
        if (MainActivity.aramaSuruyorMu()) return; // arama bitince Arama.bitir yeniden planlar
        MainActivity.uygulamayiKapat(c);
    }
}
