package dev.obrix.muhur;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.PowerManager;

import java.util.Map;

/**
 * Saatlik kısa uyanma (JobScheduler).
 *
 * "Saatlik" kipte (bkz. ArkaPlan) saatte bir ~1 dakikalığına çalışır:
 *   1. Oturumu sessizce açar (saklı anahtar, Kasa)
 *   2. Tor'u başlatır, .onion hazır olana kadar bekler (en çok ~90 sn)
 *   3. Bilinen kişilere hemen bağlanmayı dener (Ag.tumunuDene), biriken mesajların
 *      gelmesini bekler (~20 sn) — gelen mesajlar kendiliğinden bildirim olur (Bildirim.goster)
 *   4. Her şeyi kapatır: Tor durur, dinleme biter, oturum kapanır (kilitlen)
 *   5. Süreç boştaysa sonlanır
 *
 * Aradaki sürede Tor, soket, servis ÇALIŞMAZ → pil tüketimi saatlik uyanınca harcananla sınırlı.
 * JobScheduler bu işi Doze'da da (ağ erişimi olan bakım pencerelerinde) çalıştırır; tam saat değil,
 * birkaç dakika sapabilir (Android'in zamanlaması böyledir).
 */
public final class UyanIsi extends JobService {
    private static final int IS_ID = 8021;
    private static final long ARALIK_MS = 60L * 60L * 1000L;   // 1 saat
    private static final long TOR_BEKLE_MS = 90_000L;          // Tor + onion hazır olana kadar en çok
    private static final long MESAJ_BEKLE_MS = 20_000L;        // bağlandıktan sonra mesaj penceresi

    /** Planı kurulur (veya tazelenir) — yalnız "saatlik" kipte etkin. */
    public static void zamanla(Context c) {
        try {
            if (!ArkaPlan.saatlikMi(c)) return;
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            JobInfo ji = new JobInfo.Builder(IS_ID, new ComponentName(c, UyanIsi.class))
                    .setPeriodic(ARALIK_MS)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build();
            js.schedule(ji);
        } catch (Throwable ignored) {
        }
    }

    /** Ayarı okuyup gerekliyse planı kurar (açılışta / önyüklemede çağrılır). */
    public static void kendiniZamanla(Context c) {
        try {
            if (ArkaPlan.saatlikMi(c)) zamanla(c);
            else iptal(c);
        } catch (Throwable ignored) {
        }
    }

    public static void iptal(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(IS_ID);
        } catch (Throwable ignored) {
        }
    }

    public static boolean planliMi(Context c) {
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return false;
            for (JobInfo j : js.getAllPendingJobs()) {
                if (j.getId() == IS_ID) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Son uyanma zamanı (ms); hiç olmadıysa 0. */
    public static long sonUyanma(Context c) {
        try {
            return Long.parseLong(Cekirdek.al(c).depo.ayar("son_uyanma", "0").trim());
        } catch (Throwable t) {
            return 0L;
        }
    }

    public static int uyanmaSayisi(Context c) {
        try {
            return Integer.parseInt(Cekirdek.al(c).depo.ayar("uyan_sayi", "0").trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    @Override
    public boolean onStartJob(final JobParameters p) {
        final Context app = getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                boolean bitti = false;
                try {
                    bitti = uyan(app);
                } catch (Throwable ignored) {
                }
                try {
                    jobFinished(p, false);
                } catch (Throwable ignored) {
                }
                // Uygulama ekranda değilse süreci de kapat (tam "kendini kapattı"): Tor zaten durdu.
                if (bitti && MainActivity.acikMt() == null) {
                    try {
                        Thread.sleep(400);
                    } catch (InterruptedException ignored) {
                    }
                    try {
                        android.os.Process.killProcess(android.os.Process.myPid());
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "muhur-uyan");
        t.setDaemon(true);
        t.start();
        return true;   // iş arka planda sürüyor
    }

    @Override
    public boolean onStopJob(JobParameters p) {
        return false;
    }

    /**
     * Bir uyanma turu. Döner: süreç kapatılabilir mi (evet = başka iş yok).
     */
    private static boolean uyan(Context app) {
        if (!ArkaPlan.saatlikMi(app)) return false;
        Cekirdek cek = Cekirdek.al(app);
        if (cek.acik() && cek.ag != null) return false;   // uygulama zaten açık, dinliyor
        if (MainActivity.acikMt() != null && !MainActivity.arkaPlandaMi()) return false;
        if (MainActivity.aramaSuruyorMu()) return false;  // arama sürüyor
        if (!Kasa.varMi(app)) return false;               // saklı oturum yok → uyandıracak şey yok

        PowerManager.WakeLock uyanik = null;
        try {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                uyanik = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "muhur:saatlik");
                uyanik.acquire(3 * 60 * 1000L);           // en çok 3 dk
            }
        } catch (Throwable ignored) {
        }
        try {
            Map<String, Object> r = cek.otomatikGiris();
            if (!Json.alBool(r, "ok", false)) return false;

            // 2) Tor + onion hazır olana kadar bekle
            Tor tor = Tor.al(app);
            long son = System.currentTimeMillis() + TOR_BEKLE_MS;
            boolean hazir = false;
            while (System.currentTimeMillis() < son) {
                if (tor.hazir() && !tor.onion().isEmpty()) { hazir = true; break; }
                if (!tor.calisiyor() && System.currentTimeMillis() > son - TOR_BEKLE_MS + 8000L) break;
                Thread.sleep(800L);
            }
            if (hazir && cek.ag != null) {
                cek.ag.tumunuDene();                      // bilinenlere hemen bağlan
                // 3) mesajların gelmesine fırsat ver (gelen mesaj → Bildirim.goster)
                long bitis = System.currentTimeMillis() + MESAJ_BEKLE_MS;
                while (System.currentTimeMillis() < bitis) {
                    Thread.sleep(1000L);
                }
            }
            try {
                cek.depo.ayarYaz("son_uyanma", String.valueOf(System.currentTimeMillis()));
                cek.depo.ayarYaz("uyan_sayi", String.valueOf(uyanmaSayisi(app) + 1));
            } catch (Throwable ignored) {
            }
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            // 4) her şeyi kapat
            try {
                cek.kilitlen();
            } catch (Throwable ignored) {
            }
            try {
                if (uyanik != null && uyanik.isHeld()) uyanik.release();
            } catch (Throwable ignored) {
            }
        }
    }
}
