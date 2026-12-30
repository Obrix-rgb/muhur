package dev.obrix.muhur;

import android.app.Application;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Uygulama extends Application {
    @Override // android.app.Application
    public void onCreate() {
        super.onCreate();
        Bildirim.kanallar(this);
        Cekirdek.al(this);
        // "saatlik uyanma" kipi seçiliyse JobScheduler planını tazele (iptallerden sonra kendini onarır)
        UyanIsi.kendiniZamanla(this);
    }
}
