package dev.obrix.muhur;

import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.Map;

/** Davet kartı (PNG) paylaşımı ve galeriye kaydı. Arayüzden data URL (base64 PNG) gelir. */
public final class Paylas {
    public static final String KART_AD = "davet-karti.png";
    public static final String YETKI = "dev.obrix.muhur.kart";

    private Paylas() {
    }

    private static byte[] coz(String dataUrl) throws Exception {
        if (dataUrl == null || dataUrl.isEmpty()) throw new IllegalArgumentException("boş görüntü");
        int virgul = dataUrl.indexOf(',');
        String b64 = virgul >= 0 ? dataUrl.substring(virgul + 1) : dataUrl;
        return android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
    }

    private static File geciciDosya(Context c, byte[] veri) throws Exception {
        File hedef = new File(c.getCacheDir(), KART_AD);
        try (FileOutputStream f = new FileOutputStream(hedef)) {
            f.write(veri);
        }
        return hedef;
    }

    /** Sistem paylaşım penceresi (galeri, mesaj, sürücü...). */
    public static Map<String, Object> paylas(Context c, String dataUrl) {
        try {
            byte[] veri = coz(dataUrl);
            geciciDosya(c, veri);
            Uri uri = Uri.parse("content://" + YETKI + "/" + KART_AD);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("image/png");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.setClipData(ClipData.newRawUri("davet-karti", uri));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent sec = Intent.createChooser(i, "Davet kartını paylaş");
            sec.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            c.startActivity(sec);
            return Cekirdek.basarili("Paylaşım penceresi açıldı");
        } catch (Exception e) {
            return Cekirdek.hata("Paylaşılamadı: " + e.getMessage());
        }
    }

    /** Galeriye (Resimler/Mühür) kaydeder. */
    public static Map<String, Object> kaydet(Context c, String dataUrl) {
        try {
            byte[] veri = coz(dataUrl);
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, "muhur-davet-karti.png");
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Mühür");
                Uri uri = c.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return Cekirdek.hata("Galeriye kaydedilemedi");
                try (OutputStream o = c.getContentResolver().openOutputStream(uri)) {
                    if (o == null) return Cekirdek.hata("Galeriye kaydedilemedi");
                    o.write(veri);
                }
                return Cekirdek.basarili("Galeriye kaydedildi: Resimler/Mühür");
            }
            File dizin = c.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
            if (dizin == null) return Cekirdek.hata("Depolama yok");
            dizin.mkdirs();
            File hedef = new File(dizin, "muhur-davet-karti.png");
            try (FileOutputStream f = new FileOutputStream(hedef)) {
                f.write(veri);
            }
            return Cekirdek.basarili("Kaydedildi: " + hedef.getAbsolutePath());
        } catch (Exception e) {
            return Cekirdek.hata("Kaydedilemedi: " + e.getMessage());
        }
    }

    /** Bir medya dosyasını (fotoğraf/video/dosya) paylaşım penceresine açar. */
    public static Map<String, Object> medyaPaylas(Context c, String dosyaId, String mime, String ad) {
        try {
            File f = Cekirdek.al(c).medyaDosya(dosyaId);
            if (!f.exists()) return Cekirdek.hata("Dosya bulunamadı");
            Uri uri = Uri.parse("content://" + MedyaProvider.YETKI + "/" + dosyaId);
            String tur = (mime == null || mime.isEmpty()) ? "application/octet-stream" : mime;
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType(tur);
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.setClipData(ClipData.newRawUri(ad == null ? dosyaId : ad, uri));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent sec = Intent.createChooser(i, "Paylaş");
            sec.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            c.startActivity(sec);
            return Cekirdek.basarili("Paylaşım penceresi açıldı");
        } catch (Exception e) {
            return Cekirdek.hata("Paylaşılamadı: " + e.getMessage());
        }
    }

    /** Medyayı Download/Mühür klasörüne kaydeder (29+ API'de izin gerekmez). */
    public static Map<String, Object> medyaKaydet(Context c, String dosyaId, String mime, String ad) {
        try {
            File f = Cekirdek.al(c).medyaDosya(dosyaId);
            if (!f.exists()) return Cekirdek.hata("Dosya bulunamadı");
            String isim = (ad == null || ad.isEmpty()) ? dosyaId : ad.replaceAll("[^A-Za-z0-9_.çğıöşüÇĞİÖŞÜ -]", "_");
            String tur = (mime == null || mime.isEmpty()) ? "application/octet-stream" : mime;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, isim);
                v.put(MediaStore.Downloads.MIME_TYPE, tur);
                v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Mühür");
                Uri uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return Cekirdek.hata("Kaydedilemedi");
                try (java.io.InputStream in = new java.io.FileInputStream(f);
                     OutputStream o = c.getContentResolver().openOutputStream(uri)) {
                    if (o == null) return Cekirdek.hata("Kaydedilemedi");
                    byte[] b = new byte[64 * 1024];
                    int r;
                    while ((r = in.read(b)) > 0) o.write(b, 0, r);
                }
                return Cekirdek.basarili("Kaydedildi: Download/Mühür/" + isim);
            }
            File dizin = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), "Mühür");
            dizin.mkdirs();
            File hedef = new File(dizin, isim);
            try (java.io.InputStream in = new java.io.FileInputStream(f);
                 FileOutputStream o = new FileOutputStream(hedef)) {
                byte[] b = new byte[64 * 1024];
                int r;
                while ((r = in.read(b)) > 0) o.write(b, 0, r);
            }
            return Cekirdek.basarili("Kaydedildi: " + hedef.getAbsolutePath());
        } catch (Exception e) {
            return Cekirdek.hata("Kaydedilemedi: " + e.getMessage());
        }
    }
}
