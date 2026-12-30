package dev.obrix.muhur;

import android.content.Context;
import android.media.MediaRecorder;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/** Sesli mesaj kaydı (MediaRecorder, AAC .m4a). */
public final class SesKayit {
    private static MediaRecorder rec;
    private static File dosya;
    private static volatile long basla;

    private SesKayit() {
    }

    public static boolean calisiyor() {
        return rec != null;
    }

    public static Map<String, Object> baslat(Context c) {
        durdur();
        try {
            File f = new File(c.getCacheDir(), "seskayit_" + System.currentTimeMillis() + ".m4a");
            MediaRecorder r = new MediaRecorder();
            r.setAudioSource(MediaRecorder.AudioSource.MIC);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioEncodingBitRate(64000);
            r.setAudioSamplingRate(44100);
            r.setOutputFile(f.getAbsolutePath());
            r.prepare();
            r.start();
            rec = r;
            dosya = f;
            basla = System.currentTimeMillis();
            Map<String, Object> m = Cekirdek.basarili("Kayıt başladı");
            return m;
        } catch (Exception e) {
            durdur();
            return Cekirdek.hata("Kayıt başlatılamadı: " + e.getMessage());
        }
    }

    public static Map<String, Object> bitir() {
        if (rec == null) return Cekirdek.hata("Kayıt yok");
        long sure = (System.currentTimeMillis() - basla) / 1000;
        File f = dosya;
        durdur();
        if (f == null || !f.exists() || f.length() < 1000) {
            if (f != null) f.delete();
            return Cekirdek.hata("Kayıt çok kısa");
        }
        Map<String, Object> m = Cekirdek.basarili("Sesli mesaj hazır");
        m.put("dosya", f.getAbsolutePath());
        m.put("boy", f.length());
        m.put("sure", sure);
        return m;
    }

    public static Map<String, Object> iptal() {
        File f = dosya;
        durdur();
        if (f != null) f.delete();
        return Cekirdek.basarili("");
    }

    public static File sonDosya() {
        return dosya;
    }

    private static void durdur() {
        MediaRecorder r = rec;
        rec = null;
        if (r != null) {
            try {
                r.stop();
            } catch (Throwable ignored) {
            }
            try {
                r.release();
            } catch (Throwable ignored) {
            }
        }
    }
}
