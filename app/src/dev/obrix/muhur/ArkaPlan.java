package dev.obrix.muhur;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.PowerManager;

/**
 * Arka planda bildirim kipi.
 *
 * Sunucu olmadığı için bildirimi taşıyan bir ara birim yok: mesaj/arama ancak cihaz
 * kendi .onion servisini dinlerse gelir. Üç kip vardır (ayar "arka_plan_mod"):
 *
 *   surekli — 7/24 dinleme: DinleServisi + Tor ayakta kalır, otomatik kapanma uygulanmaz.
 *   saatlik — HER SAAT başı kısa uyanma: uygulama birkaç on saniyeliğine kendini açar,
 *             Tor'a bağlanır, biriken mesajları alıp bildirim olarak iletir ve kapanır
 *             (bkz. UyanIsi — JobScheduler). Aradaki sürede hiçbir şey çalışmaz.
 *   kapali  — hiçbiri: arka planda kapanma süresi (OtoKapat) uygulanır, bildirim gelmez.
 */
public final class ArkaPlan {
    public static final String ANAHTAR = "arka_plan";        // eski (1/0) — geriye uyumluluk
    public static final String MOD = "arka_plan_mod";
    public static final String SUREKLI = "surekli";
    public static final String SAATLIK = "saatlik";
    public static final String KAPALI = "kapali";

    private ArkaPlan() {
    }

    /** Etkin kip (eski arka_plan 1/0 ayarından da türetilir). */
    public static String mod(Context c) {
        try {
            Cekirdek cek = Cekirdek.al(c);
            String m = cek.depo.ayar(MOD, "");
            if (SUREKLI.equals(m) || SAATLIK.equals(m) || KAPALI.equals(m)) return m;
            return "0".equals(cek.depo.ayar(ANAHTAR, "1")) ? KAPALI : SUREKLI;
        } catch (Throwable t) {
            return SUREKLI;
        }
    }

    /** 7/24 sürekli dinleme açık mı? (OtoKapat bunu görünce kapatmaz) */
    public static boolean acik(Context c) {
        return SUREKLI.equals(mod(c));
    }

    /** Saatlik kısa uyanma kipi mi? */
    public static boolean saatlikMi(Context c) {
        return SAATLIK.equals(mod(c));
    }

    public static void modAyarla(Context c, String m) {
        if (!SUREKLI.equals(m) && !SAATLIK.equals(m) && !KAPALI.equals(m)) m = KAPALI;
        try {
            Cekirdek.al(c).depo.ayarYaz(MOD, m);
            Cekirdek.al(c).depo.ayarYaz(ANAHTAR, SUREKLI.equals(m) ? "1" : "0");
        } catch (Throwable ignored) {
        }
        if (SUREKLI.equals(m)) {
            UyanIsi.iptal(c);
            OtoKapat.iptal(c);
            DinleServisi.baslat(c);
        } else if (SAATLIK.equals(m)) {
            // Dinleme servisi kapatılır; iş saatlik uyanmaya devredilir
            DinleServisi.durdur(c);
            UyanIsi.zamanla(c);
            if (MainActivity.arkaPlandaMi()) OtoKapat.planla(c);
        } else {
            UyanIsi.iptal(c);
            if (MainActivity.arkaPlandaMi()) OtoKapat.planla(c);
        }
    }

    /** Eski bool arayüz (köprü "arkaPlanAyarla"): aç → sürekli, kapa → kapalı. */
    public static void ayarla(Context c, boolean acik) {
        modAyarla(c, acik ? SUREKLI : KAPALI);
    }

    /** Pil optimizasyonundan muaf mı? (değilse Doze ağı keser, bildirim gecikir/gelmez) */
    public static boolean pilMuaf(Context c) {
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    public static void pilMuafIste(Context c) {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + c.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return;
        } catch (Throwable ignored) {
        }
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Throwable ignored) {
        }
    }
}
