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

    /**
     * Güncellemeyi tarayıcıdan indirtir (viddown yöntemi): APK'nın GitHub adresi
     * tarayıcıda açılır, tarayıcı indirir; kullanıcı bildirimden dokunup kurar.
     * Uygulama içi otomatik indirme/kurulum yok (REQUEST_INSTALL_PACKAGES kaldırıldı).
     */
    public static Map<String, Object> indir(Context c, Cekirdek cek, String url) {
        try {
            String hedef = (url == null || url.isEmpty()) ? SURUM_SAYFASI : url;
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(hedef));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            Map<String, Object> m = Cekirdek.basarili("Tarayıcı açıldı — APK inince bildirime dokunup kur");
            if (cek != null) cek.olay("guncelleme", m);
            return m;
        } catch (Exception e) {
            return Cekirdek.hata("Tarayıcı açılamadı: " + e.getMessage());
        }
    }

    /** Artık kullanılmıyor: kurulum tarayıcıdan indirilen APK ile yapılır. */
    public static Map<String, Object> kur(Context c) {
        return Cekirdek.hata("Kurulumu tarayıcıdan indirdiğin APK'ya dokunarak yap");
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
