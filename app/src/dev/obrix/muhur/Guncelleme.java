package dev.obrix.muhur;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Güncelleme denetimi: GitHub Releases (Obrix-rgb/muhur).
 *
 * Yeni sürüm varsa uygulama kilitlenir; "İndir ve kur" ile yeni APK indirilip kurulur.
 * Sunucu olarak yalnız GitHub kullanılır (kendi sunucumuz yok, hesap yok).
 */
public final class Guncelleme {
    public static final String DEPO = "Obrix-rgb/muhur";
    public static final String API = "https://api.github.com/repos/" + DEPO + "/releases/latest";
    public static final String SURUM_SAYFASI = "https://github.com/" + DEPO + "/releases/latest";
    public static final String APK_AD = "guncelleme.apk";

    private Guncelleme() {
    }

    public static File apkYolu(Context c) {
        return new File(c.getFilesDir(), APK_AD);
    }

    /** "v1.3.0" → 10300 (versionCode ile aynı şema). */
    public static int kodCoz(String surum) {
        try {
            String s = surum.trim();
            if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
            int tire = s.indexOf('-');
            if (tire > 0) s = s.substring(0, tire);
            String[] p = s.split("\\.");
            int a = Integer.parseInt(p[0]);
            int b = p.length > 1 ? Integer.parseInt(p[1]) : 0;
            int d = p.length > 2 ? Integer.parseInt(p[2]) : 0;
            return a * 10000 + b * 100 + d;
        } catch (Exception e) {
            return 0;
        }
    }

    private static int mevcutKod(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String mevcutAd(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** GitHub Releases'ın son sürümünü denetler. Ağ yoksa guncel=true, ok=false döner. */
    public static Map<String, Object> kontrol(Context c) {
        Map<String, Object> sonuc = new LinkedHashMap<>();
        sonuc.put("ok", false);
        sonuc.put("guncel", true);
        sonuc.put("mevcut", mevcutAd(c));
        sonuc.put("mevcutKod", mevcutKod(c));
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(API).openConnection();
            h.setRequestMethod("GET");
            h.setConnectTimeout(10000);
            h.setReadTimeout(15000);
            h.setRequestProperty("Accept", "application/vnd.github+json");
            h.setRequestProperty("User-Agent", "Muhur-" + mevcutAd(c));
            int kod = h.getResponseCode();
            if (kod != 200) {
                sonuc.put("hata", "GitHub yanıtı: " + kod);
                return sonuc;
            }
            InputStream in = h.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int r;
            while ((r = in.read(b)) > 0) bo.write(b, 0, r);
            in.close();
            Map<String, Object> j = Json.nesneOku(new String(bo.toByteArray(), StandardCharsets.UTF_8));
            String etiket = Json.al(j, "tag_name", "");
            String surum = etiket.startsWith("v") || etiket.startsWith("V") ? etiket.substring(1) : etiket;
            int yeniKod = kodCoz(etiket);
            String url = "";
            long boyut = 0;
            for (Object o : Json.alDizi(j, "assets")) {
                if (!(o instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> a = (Map<String, Object>) o;
                String ad = Json.al(a, "name", "");
                if (ad.toLowerCase().endsWith(".apk")) {
                    url = Json.al(a, "browser_download_url", "");
                    boyut = Json.alSayi(a, "size", 0);
                    break;
                }
            }
            sonuc.put("ok", true);
            sonuc.put("surum", surum);
            sonuc.put("kod", yeniKod);
            sonuc.put("notlar", Json.al(j, "body", ""));
            sonuc.put("url", url);
            sonuc.put("sayfa", Json.al(j, "html_url", SURUM_SAYFASI));
            sonuc.put("boyut", boyut);
            sonuc.put("guncel", !(yeniKod > mevcutKod(c) && !url.isEmpty()));
            if (yeniKod > mevcutKod(c) && url.isEmpty()) sonuc.put("hata", "Yeni sürümde APK eki yok");
            return sonuc;
        } catch (Exception e) {
            sonuc.put("hata", e.getClass().getSimpleName() + ": " + e.getMessage());
            return sonuc;
        }
    }

    /** APK'yı indirir (files/guncelleme.apk). Yüzde bildirimi "guncelleme" olayıyla arayüze gider. */
    public static Map<String, Object> indir(Context c, Cekirdek cek, String url) {
        try {
            if (url == null || url.isEmpty()) url = SURUM_SAYFASI + "/download/Muhur.apk";
            File hedef = apkYolu(c);
            File gecici = new File(c.getFilesDir(), "guncelleme.indiriliyor");
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setInstanceFollowRedirects(true);
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            h.setRequestProperty("User-Agent", "Muhur-" + mevcutAd(c));
            int kod = h.getResponseCode();
            // GitHub asset'i başka bir alan adına yönlendirebilir: Location'ı elle izle
            for (int atlama = 0; atlama < 3 && kod >= 300 && kod < 400; atlama++) {
                String yeni = h.getHeaderField("Location");
                if (yeni == null || yeni.isEmpty()) break;
                HttpURLConnection h2 = (HttpURLConnection) new URL(yeni).openConnection();
                h2.setConnectTimeout(15000);
                h2.setReadTimeout(30000);
                h2.setRequestProperty("User-Agent", "Muhur-" + mevcutAd(c));
                h = h2;
                kod = h.getResponseCode();
            }
            if (kod != 200) {
                Map<String, Object> m = Cekirdek.hata("İndirme başarısız: HTTP " + kod);
                if (cek != null) cek.olay("guncelleme", m);
                return m;
            }
            long toplam = h.getContentLengthLong();
            try (InputStream in = h.getInputStream(); FileOutputStream out = new FileOutputStream(gecici)) {
                byte[] b = new byte[64 * 1024];
                int r;
                long yazilan = 0;
                long sonBildirim = 0;
                while ((r = in.read(b)) > 0) {
                    out.write(b, 0, r);
                    yazilan += r;
                    long simdi = System.currentTimeMillis();
                    if (cek != null && simdi - sonBildirim > 250) {
                        sonBildirim = simdi;
                        cek.olay("guncelleme", Json.nesne("durum", "indiriliyor", "yuzde",
                                toplam > 0 ? (int) (yazilan * 100 / toplam) : -1));
                    }
                }
            }
            if (gecici.length() < 10000) {
                gecici.delete();
                Map<String, Object> m = Cekirdek.hata("İnen dosya çok küçük");
                if (cek != null) cek.olay("guncelleme", m);
                return m;
            }
            if (hedef.exists()) hedef.delete();
            if (!gecici.renameTo(hedef)) {
                Map<String, Object> m = Cekirdek.hata("Dosya taşınamadı");
                if (cek != null) cek.olay("guncelleme", m);
                return m;
            }
            if (cek != null) cek.olay("guncelleme", Json.nesne("durum", "indirildi", "yuzde", 100));
            Map<String, Object> m = Cekirdek.basarili("Güncelleme indirildi");
            m.put("dosya", hedef.getAbsolutePath());
            m.put("boyut", hedef.length());
            return m;
        } catch (Exception e) {
            Map<String, Object> m = Cekirdek.hata("İndirme hatası: " + e.getMessage());
            if (cek != null) cek.olay("guncelleme", m);
            return m;
        }
    }

    /** İndirilen APK için sistem kurulum ekranını açar (ApkProvider üzerinden). */
    public static Map<String, Object> kur(Context c) {
        File f = apkYolu(c);
        if (!f.exists() || f.length() < 10000) return Cekirdek.hata("İndirilmiş güncelleme yok");
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26
                    && !c.getPackageManager().canRequestPackageInstalls()) {
                Intent ayar = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + c.getPackageName()));
                ayar.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(ayar);
                Map<String, Object> m = Cekirdek.hata("İzin gerekiyor: 'Bilinmeyen uygulamaları yükle' iznini aç, sonra tekrar dene");
                m.put("ayar", true);
                return m;
            }
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.parse("content://dev.obrix.muhur.apk/" + APK_AD),
                    "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            c.startActivity(i);
            return Cekirdek.basarili("Kurulum ekranı açıldı");
        } catch (Exception e) {
            return Cekirdek.hata("Kurulum açılamadı: " + e.getMessage());
        }
    }

    /** Google Play Protect ayarlarını açar (Play Store -> Play Protect). */
    public static Map<String, Object> playProtectAyarlari(Context c) {
        String[] adaylar = {
                "com.google.android.gms.security.settings.VerifyAppsSettingsActivity",
                "com.google.android.gms.security.settings.SecuritySettingsActivity"
        };
        for (String sinif : adaylar) {
            try {
                Intent i = new Intent();
                i.setClassName("com.google.android.gms", sinif);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
                return Cekirdek.basarili("Play Protect ayarları açıldı");
            } catch (Throwable ignored) {
            }
        }
        try {
            Intent i = new Intent(Settings.ACTION_SECURITY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return Cekirdek.basarili("Güvenlik ayarları açıldı");
        } catch (Throwable e) {
            return Cekirdek.hata("Ayarlar açılamadı");
        }
    }

    /** Güncelleme sayfasını tarayıcıda açar (yedek yol). */
    public static Map<String, Object> ac(Context c, String url) {
        try {
            String hedef = (url == null || url.isEmpty()) ? SURUM_SAYFASI : url;
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(hedef));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return Cekirdek.basarili("Güncelleme sayfası açıldı");
        } catch (Exception e) {
            return Cekirdek.hata("Tarayıcı açılamadı: " + e.getMessage());
        }
    }
}
