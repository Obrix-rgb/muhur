package dev.obrix.muhur;

import android.content.Context;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Şifreli yedekleme dosyası (.mhrb):
 *   "MHRB1" | tuz(16) | nonce(12) | AES-256-GCM( JSON{ t: tablolar, m: {medyaKimlik: base64} } )
 * Anahtar: PBKDF2-HMAC-SHA256(parola, tuz, 600.000) → 32 bayt (yeni biçim MHRB2).
 * Eski MHRB1 yedekleri 150.000 iterasyonla okunur (geriye dönük uyum).
 * Tek dosya; içinde kişiler, gruplar, kanallar, mesajlar, ayarlar, arama geçmişi ve medya var.
 */
public final class Yedek {
    private static final byte[] IMB1 = "MHRB1".getBytes(StandardCharsets.UTF_8);
    private static final byte[] IMB2 = "MHRB2".getBytes(StandardCharsets.UTF_8);
    private static final int ITER1 = 150_000;
    private static final int ITER2 = 600_000;
    private static final long MEDYA_SINIRI = 80L * 1024 * 1024;

    private Yedek() {
    }

    private static byte[] anahtar(String parola, byte[] tuz, int iter) throws Exception {
        SecretKeyFactory f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
        return f.generateSecret(new PBEKeySpec(parola.toCharArray(), tuz, iter, 256)).getEncoded();
    }

    private static boolean basiEsit(byte[] ham, byte[] imza) {
        if (ham.length < imza.length) return false;
        for (int i = 0; i < imza.length; i++) {
            if (ham[i] != imza[i]) return false;
        }
        return true;
    }

    private static byte[] oku(Uri uri, Context c) throws Exception {
        try (InputStream in = c.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("Dosya açılamadı");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[64 * 1024];
            int r;
            while ((r = in.read(b)) > 0) bo.write(b, 0, r);
            return bo.toByteArray();
        }
    }

    /** Yedeği yazar (hedef Uri: SAF ile seçilen dosya). */
    public static Map<String, Object> kaydet(Context c, Uri hedef, String parola) {
        try {
            if (parola == null || parola.length() < 4) return Cekirdek.hata("Parola en az 4 karakter olmalı");
            if (hedef == null) return Cekirdek.hata("Hedef dosya seçilmedi");
            Cekirdek cek = Cekirdek.al(c);
            Map<String, Object> kok = new LinkedHashMap<>();
            kok.put("v", 2);
            kok.put("t", cek.depo.disariAktar());
            Map<String, Object> medya = new LinkedHashMap<>();
            long toplam = 0;
            int atlanan = 0;
            File[] fs = cek.medyaDir().listFiles();
            if (fs != null) {
                for (File f : fs) {
                    if (!f.isFile()) continue;
                    if (toplam + f.length() > MEDYA_SINIRI) {
                        atlanan++;
                        continue;
                    }
                    try (InputStream in = new java.io.FileInputStream(f)) {
                        ByteArrayOutputStream bo = new ByteArrayOutputStream((int) f.length());
                        byte[] b = new byte[64 * 1024];
                        int r;
                        while ((r = in.read(b)) > 0) bo.write(b, 0, r);
                        medya.put(f.getName(), Kripto.b64(bo.toByteArray()));
                        toplam += f.length();
                    } catch (Throwable ignored) {
                        atlanan++;
                    }
                }
            }
            kok.put("m", medya);
            byte[] acik = Json.yaz(kok).getBytes(StandardCharsets.UTF_8);
            byte[] tuz = Kripto.rastgele(16);
            byte[] nonce = Kripto.rastgele(12);
            byte[] anahtar = anahtar(parola, tuz, ITER2);
            byte[] ct = Kripto.sifrele(anahtar, nonce, acik);
            try (OutputStream out = c.getContentResolver().openOutputStream(hedef, "wt")) {
                if (out == null) return Cekirdek.hata("Dosya yazılamadı");
                out.write(IMB2);
                out.write(tuz);
                out.write(nonce);
                out.write(ct);
            }
            Map<String, Object> m = Cekirdek.basarili("Yedek kaydedildi");
            m.put("boyut", (long) IMB2.length + tuz.length + nonce.length + ct.length);
            m.put("medya", medya.size());
            m.put("atlanan", atlanan);
            return m;
        } catch (Exception e) {
            return Cekirdek.hata("Yedek yazılamadı: " + e.getMessage());
        }
    }

    /** Yedeği okur, açar ve geri yükler. Mevcut verinin yerine geçer. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> geriYukle(Context c, Uri kaynak, String parola) {
        try {
            if (parola == null || parola.isEmpty()) return Cekirdek.hata("Parola gerekli");
            byte[] ham = oku(kaynak, c);
            if (ham.length < IMB1.length + 32) return Cekirdek.hata("Dosya çok küçük");
            int iter;
            if (basiEsit(ham, IMB2)) {
                iter = ITER2;
            } else if (basiEsit(ham, IMB1)) {
                iter = ITER1; // eski yedek (2.2.x ve öncesi)
            } else {
                return Cekirdek.hata("Bu dosya bir Mühür yedeği değil (.mhrb)");
            }
            int p = IMB1.length;
            byte[] tuz = new byte[16];
            System.arraycopy(ham, p, tuz, 0, 16);
            p += 16;
            byte[] nonce = new byte[12];
            System.arraycopy(ham, p, nonce, 0, 12);
            p += 12;
            byte[] ct = new byte[ham.length - p];
            System.arraycopy(ham, p, ct, 0, ct.length);
            byte[] anahtar = anahtar(parola, tuz, iter);
            byte[] acik;
            try {
                acik = Kripto.coz(anahtar, nonce, ct);
            } catch (Exception e) {
                return Cekirdek.hata("Parola yanlış ya da yedek bozuk");
            }
            Map<String, Object> kok = Json.nesneOku(new String(acik, StandardCharsets.UTF_8));
            Map<String, Object> tablolar = Json.alNesne(kok, "t");
            if (tablolar.isEmpty()) return Cekirdek.hata("Yedek içeriği okunamadı");
            Cekirdek cek = Cekirdek.al(c);
            cek.depo.geriYukle(tablolar);
            // medya dosyaları
            int medya = 0;
            Map<String, Object> mm = Json.alNesne(kok, "m");
            for (Map.Entry<String, Object> e : mm.entrySet()) {
                String ad = e.getKey();
                if (ad == null || ad.contains("/") || ad.contains("..")) continue;
                try {
                    byte[] veri = Kripto.b64c(String.valueOf(e.getValue()));
                    if (veri == null) continue;
                    try (FileOutputStream fo = new FileOutputStream(new File(cek.medyaDir(), ad))) {
                        fo.write(veri);
                        medya++;
                    }
                } catch (Throwable ignored) {
                }
            }
            Map<String, Object> m = Cekirdek.basarili("Yedek geri yüklendi: " + medya + " medya dosyası. "
                    + "Hesap anahtarınla yeniden giriş yap.");
            m.put("medya", medya);
            return m;
        } catch (Exception e) {
            return Cekirdek.hata("Geri yüklenemedi: " + e.getMessage());
        }
    }
}
