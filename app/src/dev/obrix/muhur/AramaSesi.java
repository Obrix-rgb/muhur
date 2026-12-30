package dev.obrix.muhur;

import android.content.Context;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Gelen arama zili: sistem zil sesi (döngüde) + titreşim.
 * Bildirim kanalı sessizdir; bu sınıf gerçek "telefon çalıyor" hissini verir.
 */
public final class AramaSesi {
    private static Ringtone zil;
    private static Vibrator titresim;
    private static Thread dongu;
    private static volatile boolean caliyor;
    private static android.os.PowerManager.WakeLock uyanik;

    private AramaSesi() {
    }

    public static synchronized void cal(Context ctx) {
        dur(ctx);
        final Context app = ctx.getApplicationContext();
        // Ekran kapalıyken zil kesilmesin: kısa süreli kısmi uyanıklık (10 dk tavan)
        try {
            android.os.PowerManager pm = (android.os.PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                uyanik = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "muhur:arama-zili");
                uyanik.acquire(600_000L);
            }
        } catch (Throwable ignored) {
        }
        try {
            Uri ses = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            if (ses == null) ses = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (ses != null) {
                Ringtone r = RingtoneManager.getRingtone(app, ses);
                if (r != null) {
                    try {
                        if (Build.VERSION.SDK_INT >= 28) r.setLooping(true);
                    } catch (Throwable ignored) {
                    }
                    r.play();
                    zil = r;
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                // Zil sesi sıfırsa (sessizde) duyulması için en azından düşük seviyeye çek
                try {
                    int enAz = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_RING) / 4);
                    if (am.getStreamVolume(AudioManager.STREAM_RING) < enAz) {
                        am.setStreamVolume(AudioManager.STREAM_RING, enAz, 0);
                    }
                } catch (Throwable ignored) {
                }
                try {
                    am.setMode(AudioManager.MODE_RINGTONE);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            Vibrator v = (Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) {
                long[] desen = {0, 700, 600};
                if (Build.VERSION.SDK_INT >= 26) {
                    v.vibrate(VibrationEffect.createWaveform(desen, 0));
                } else {
                    v.vibrate(desen, 0);
                }
                titresim = v;
            }
        } catch (Throwable ignored) {
        }
        // API 26-27'de Ringtone.setLooping yok: çalmadıysa yeniden başlat
        caliyor = true;
        if (Build.VERSION.SDK_INT < 28) {
            dongu = new Thread(() -> {
                while (caliyor) {
                    try {
                        Thread.sleep(1500);
                    } catch (InterruptedException e) {
                        return;
                    }
                    Ringtone r = zil;
                    if (r != null && !r.isPlaying()) {
                        try {
                            r.play();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }, "arama-zili");
            dongu.setDaemon(true);
            dongu.start();
        }
    }

    public static synchronized void dur(Context ctx) {
        caliyor = false;
        try {
            if (zil != null) zil.stop();
        } catch (Throwable ignored) {
        }
        zil = null;
        try {
            if (titresim != null) titresim.cancel();
        } catch (Throwable ignored) {
        }
        titresim = null;
        try {
            if (uyanik != null && uyanik.isHeld()) uyanik.release();
        } catch (Throwable ignored) {
        }
        uyanik = null;
    }

    public static boolean caliyorMu() {
        return caliyor;
    }
}
