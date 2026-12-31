package dev.obrix.muhur;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Outline;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.view.TextureView;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.util.Map;

public final class MainActivity extends Activity implements Kopru.Yuva {
    private static WeakReference<MainActivity> acik = new WeakReference<>(null);
    private static String bekleyenSohbet;
    private static String bekleyenKanal;
    private static String bekleyenGrupFoto;

    private WebView web;
    private FrameLayout kok;
    private FrameLayout videoKatman;
    private TextureView avcGorunum;
    private VideoGorunum videoGorunum;
    private VideoGorunum kendiGorunum;
    private YerelSunucu sunucu;
    private Kopru kopru;
    private LinearLayout gifCubugu;
    private GifGirdi gifGirdi;
    private final Handler ana = new Handler(Looper.getMainLooper());
    private static volatile boolean arkaPlanda = false;
    private static volatile String gifSohbet, gifKanal;
    private static volatile String yedekParola;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        acik = new WeakReference<>(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        getWindow().setStatusBarColor(0xFF0D0C15);
        getWindow().setNavigationBarColor(0xFF0D0C15);
        Bildirim.kanallar(this);
        Izinler.bildirimIste(this, 11);

        Cekirdek cek = Cekirdek.al(this);
        kopru = new Kopru(cek, this);
        cek.kopruAyarla(kopru);

        web = new WebView(this);
        // Saydam zemin: görüntülü aramada HTML'in arkasındaki yerel video katmanı görünür.
        // Diğer ekranların zemini CSS'te (body) zaten opak koyu renk.
        web.setBackgroundColor(0x00000000);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setTextZoom(100);
        web.addJavascriptInterface(kopru, "Android");
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                return true;
            }
        });
        // Uzun basışta WebView'ın kendi metin seçimi / bağlam menüsü açılmasın (menüyü JS açar).
        web.setOnLongClickListener(v -> true);
        web.setOnCreateContextMenuListener((v, menu, info) -> { });

        kok = new FrameLayout(this);
        kok.setBackgroundColor(0xFF0D0C15);

        // ---- görüntülü arama katmanı: WebView'ın ALTINA eklenir ----
        videoKatman = new FrameLayout(this);
        videoKatman.setBackgroundColor(0xFF000000);
        videoKatman.setVisibility(View.GONE);
        // karşı taraf H.264 akışı: donanım çözücü doğrudan buraya çizer
        avcGorunum = new TextureView(this);
        videoKatman.addView(avcGorunum, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // karşı taraf (JPEG yedek yol): tam ekran, kırpılmış (WhatsApp gibi)
        videoGorunum = new VideoGorunum(this);
        videoKatman.addView(videoGorunum, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // kendi kameramız: sağ üstte küçük pencere
        kendiGorunum = new VideoGorunum(this);
        kendiGorunum.setBackgroundColor(0xFF111018);
        kendiGorunum.setVisibility(View.GONE);
        float yog = getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams kp = new FrameLayout.LayoutParams(
                Math.round(94 * yog), Math.round(130 * yog));
        kp.gravity = Gravity.TOP | Gravity.END;
        kp.topMargin = Math.round(30 * yog);
        kp.rightMargin = Math.round(10 * yog);
        try {
            kendiGorunum.setClipToOutline(true);
            kendiGorunum.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline o) {
                    if (v.getWidth() > 0 && v.getHeight() > 0) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 12 * yog);
                    }
                }
            });
        } catch (Throwable ignored) {
        }
        videoKatman.addView(kendiGorunum, kp);
        kok.addView(videoKatman, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        kok.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // ---- klavye GIF çubuğu (GIF seçimi için kısa süreli yerel giriş kutusu) ----
        float yogGif = getResources().getDisplayMetrics().density;
        gifCubugu = new LinearLayout(this);
        gifCubugu.setOrientation(LinearLayout.HORIZONTAL);
        gifCubugu.setBackgroundColor(0xFF1A1929);
        gifCubugu.setPadding(Math.round(8 * yogGif), Math.round(8 * yogGif),
                Math.round(8 * yogGif), Math.round(8 * yogGif));
        gifCubugu.setVisibility(View.GONE);
        gifGirdi = new GifGirdi(this);
        gifGirdi.setHint("Klavyedeki GIF düğmesinden GIF seç…");
        gifGirdi.setTextColor(0xFFECEBF5);
        gifGirdi.setHintTextColor(0xFF9694B0);
        gifGirdi.setTextSize(14);
        gifGirdi.setSingleLine(true);
        gifGirdi.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        gifGirdi.setIcerikDinleyici(new GifGirdi.IcerikDinleyici() {
            @Override
            public void icerik(final Uri uri, final String mime) {
                // URI izni klavye bağlantısı kapanınca biter: içeriği HEMEN kopyala
                java.io.File gecici = null;
                try {
                    String uzanti = "gif";
                    if (mime != null && mime.contains("png")) uzanti = "png";
                    else if (mime != null && mime.contains("jpeg")) uzanti = "jpg";
                    else if (mime != null && mime.contains("webp")) uzanti = "webp";
                    gecici = new java.io.File(getCacheDir(), "gif-" + System.currentTimeMillis() + "." + uzanti);
                    java.io.InputStream in = getContentResolver().openInputStream(uri);
                    if (in == null) {
                        if (kopru != null) kopru.olay("hata", "GIF açılamadı");
                        return;
                    }
                    try (java.io.OutputStream out = new java.io.FileOutputStream(gecici)) {
                        byte[] b = new byte[16 * 1024];
                        int r;
                        while ((r = in.read(b)) > 0) out.write(b, 0, r);
                    } finally {
                        try { in.close(); } catch (Throwable ignored) {}
                    }
                } catch (Throwable t) {
                    if (kopru != null) kopru.olay("hata", "GIF kopyalanamadı: " + t.getMessage());
                    return;
                }
                gifCubugu.setVisibility(View.GONE);
                klavyeKapat();
                final Cekirdek cek = Cekirdek.al(MainActivity.this);
                final String sohbet = gifSohbet;
                final String kanal = gifKanal;
                final Kopru kp = kopru;
                final java.io.File kaynak = gecici;
                final String gmime = (mime == null || mime.isEmpty()) ? "image/gif" : mime;
                final String gad = kaynak.getName();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        Map<String, Object> m = cek.dosyaGonderDosya(sohbet, kanal, kaynak, gad, gmime, "");
                        try { kaynak.delete(); } catch (Throwable ignored) {}
                        if (kp != null && !Json.alBool(m, "ok", false)) {
                            kp.olay("hata", Json.al(m, "hata", "GIF gönderilemedi"));
                        }
                    }
                }).start();
            }
        });
        gifCubugu.addView(gifGirdi, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.TextView gifKapat = new android.widget.TextView(this);
        gifKapat.setText("Kapat");
        gifKapat.setTextColor(0xFF9F9DB8);
        gifKapat.setPadding(Math.round(10 * yogGif), Math.round(8 * yogGif),
                Math.round(10 * yogGif), Math.round(8 * yogGif));
        gifKapat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                gifCubugu.setVisibility(View.GONE);
                klavyeKapat();
            }
        });
        gifCubugu.addView(gifKapat);
        FrameLayout.LayoutParams gifLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        kok.addView(gifCubugu, gifLp);

        setContentView(kok);
        Goruntu.bagla(this, videoKatman, avcGorunum, videoGorunum, kendiGorunum);


        sunucu = new YerelSunucu(this);
        try {
            sunucu.basla();
            web.loadUrl(sunucu.url());
        } catch (Exception e) {
            web.loadData("<h3 style='color:#fff;font-family:sans-serif'>Arayüz yüklenemedi: "
                    + e.getMessage() + "</h3>", "text/html", "utf-8");
        }
    }

    private void klavyeKapat() {
        try {
            InputMethodManager im = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null && gifGirdi != null) im.hideSoftInputFromWindow(gifGirdi.getWindowToken(), 0);
        } catch (Throwable ignored) {
        }
    }

    /** Şifreli yedek dosyası yazmak için dosya oluşturma seçicisini açar (.mhrb). */
    public static Map<String, Object> yedekKaydetAc(final String parola) {
        final MainActivity a = acik.get();
        if (a == null) return Cekirdek.hata("Uygulama açık değil");
        if (parola == null || parola.length() < 4) return Cekirdek.hata("Parola en az 4 karakter olmalı");
        yedekParola = parola;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/octet-stream");
                    java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US);
                    i.putExtra(Intent.EXTRA_TITLE, "muhur-yedek-" + f.format(new java.util.Date()) + ".mhrb");
                    a.startActivityForResult(i, 42);
                } catch (Exception e) {
                    if (a.kopru != null) a.kopru.olay("hata", "Dosya seçici açılamadı");
                }
            }
        });
        return Cekirdek.basarili("Kaydedilecek yeri seç");
    }

    /** Şifreli yedeği geri yüklemek için dosya seçicisini açar. */
    public static Map<String, Object> yedekYukleAc(final String parola) {
        final MainActivity a = acik.get();
        if (a == null) return Cekirdek.hata("Uygulama açık değil");
        if (parola == null || parola.isEmpty()) return Cekirdek.hata("Parola gerekli");
        yedekParola = parola;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    a.startActivityForResult(i, 43);
                } catch (Exception e) {
                    if (a.kopru != null) a.kopru.olay("hata", "Dosya seçici açılamadı");
                }
            }
        });
        return Cekirdek.basarili("Yedek dosyasını seç");
    }

    /** Yazı boyutu (yüzde: 85 / 100 / 115). */
    public static void yaziBoyut(final int yuzde) {
        final MainActivity a = acik.get();
        if (a == null) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (a.web != null) a.web.getSettings().setTextZoom(Math.max(70, Math.min(150, yuzde)));
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** Ekran koruması: FLAG_SECURE (ekran görüntüsü + son kullanılanlar önizlemesi engellenir). */
    public static void ekranKoruma(final boolean acikMi) {
        final MainActivity a = acik.get();
        if (a == null) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (acikMi) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                    else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** Arayüzden "GIF" düğmesi: GIF seçimi için klavyeyi bu çubukla açar. */
    public static Map<String, Object> klavyeGifAc(String sohbet, String kanal) {
        final MainActivity a = acik.get();
        if (a == null) return Cekirdek.hata("Uygulama açık değil");
        gifSohbet = sohbet;
        gifKanal = kanal;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    a.gifCubugu.setVisibility(View.VISIBLE);
                    a.gifGirdi.setText("");
                    a.gifGirdi.requestFocus();
                    InputMethodManager im = (InputMethodManager) a.getSystemService(INPUT_METHOD_SERVICE);
                    if (im != null) im.showSoftInput(a.gifGirdi, InputMethodManager.SHOW_IMPLICIT);
                } catch (Throwable ignored) {
                }
            }
        });
        return Cekirdek.basarili("Klavye açıldı — klavyedeki GIF düğmesine bas, GIF seç");
    }

    /** Görüntülü aramada ekranın kendiliğinden kapanmasını engeller. */
    public static void ekranAcikTut(final boolean acikTut) {
        final MainActivity a = acik.get();
        if (a == null) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (acikTut) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    public static boolean arkaPlandaMi() {
        return arkaPlanda;
    }

    /** Uygulama ŞU AN ekranda açık mı? (açıkken mesaj bildirimi gösterilmez) */
    public static boolean onPlandaMi() {
        return !arkaPlanda && acikMt() != null;
    }

    /** Ekranda canlı bir MainActivity var mı? (yoksa null) — saatlik uyanma bunu kullanır. */
    public static MainActivity acikMt() {
        MainActivity a = acik.get();
        if (a == null) return null;
        try {
            return (a.isFinishing() || a.isDestroyed()) ? null : a;
        } catch (Throwable t) {
            return a;
        }
    }

    public static boolean aramaSuruyorMu() {
        return !"yok".equals(Arama.durumDegeri()) && !"bitti".equals(Arama.durumDegeri());
    }

    @Override
    public void jsCalistir(final String kod) {
        ana.post(new Runnable() {
            @Override
            public void run() {
                if (web == null) return;
                try {
                    web.evaluateJavascript(kod, null);
                } catch (Exception ignored) {
                }
            }
        });
    }

    public static void izinIsteMikrofon() {
        final MainActivity a = acik.get();
        if (a != null) a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Izinler.mikrofonIste(a, 12);
            }
        });
    }

    /** QR okuma: kamera önizlemesini açar; yakalanan metin "qr" olayıyla gelir. */
    public static Map<String, Object> qrBaslat() {
        final MainActivity a = acik.get();
        if (a == null) return Cekirdek.hata("Uygulama açık değil");
        if (!Izinler.kameraVar(a)) {
            izinIsteKamera();
            return Cekirdek.hata("Kamera izni gerekiyor");
        }
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                a.qrAc();
            }
        });
        return Cekirdek.basarili("QR okuyucu açıldı");
    }

    private void qrAc() {
        if (kok == null) return;
        int h = getResources().getDisplayMetrics().heightPixels;
        Qr.basla(this, kok, h, new Qr.Dinleyici() {
            @Override
            public void bulundu(String metin) {
                if (kopru != null) kopru.olay("qr", metin);
            }

            @Override
            public void hata(String mesaj) {
                if (kopru != null) kopru.olay("qrHata", mesaj);
            }
        });
    }

    public static Map<String, Object> qrDurdur() {
        Qr.durdur();
        return Cekirdek.basarili("");
    }

    public static void izinIsteKamera() {
        final MainActivity a = acik.get();
        if (a != null) a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Izinler.kameraIste(a, 13);
            }
        });
    }

    public static void izinIsteArama(final boolean video) {
        final MainActivity a = acik.get();
        if (a != null) a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Izinler.aramaIzinleri(a, video, 12);
            }
        });
    }

    public static void grupResimSeciciBaslat(final String gid) {
        final MainActivity a = acik.get();
        if (a == null) return;
        bekleyenGrupFoto = gid;
        a.ana.post(new Runnable() {
            @Override
            public void run() {
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("image/*");
                    a.startActivityForResult(i, 44);
                } catch (Exception e) {
                    if (a.kopru != null) a.kopru.olay("toast", "Fotoğraf seçici açılamadı");
                }
            }
        });
    }

    public static void dosyaSeciciBaslat(final String sohbet, final String kanal) {
        final MainActivity a = acik.get();
        if (a == null) return;
        bekleyenSohbet = sohbet;
        bekleyenKanal = kanal;
        a.ana.post(new Runnable() {
            @Override
            public void run() {
                try {
                    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, false);
                    a.startActivityForResult(i, 41);
                } catch (Exception e) {
                    if (a.kopru != null) a.kopru.olay("hata", "Dosya seçici açılamadı");
                }
            }
        });
    }

    @Override
    protected void onActivityResult(int istek, int sonuc, Intent veri) {
        super.onActivityResult(istek, sonuc, veri);
        if (istek == 44 && sonuc == RESULT_OK && veri != null && veri.getData() != null) {
            final Uri uri = veri.getData();
            final String gid = bekleyenGrupFoto;
            bekleyenGrupFoto = null;
            final Cekirdek cek = Cekirdek.al(this);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    Map<String, Object> m = cek.grupResimAyarla(gid, uri.toString());
                    if (kopru != null) {
                        kopru.olay("toast", Json.alBool(m, "ok", false)
                                ? Json.al(m, "mesaj", "Grup fotoğrafı kaydedildi")
                                : Json.al(m, "hata", "Fotoğraf eklenemedi"));
                    }
                }
            }).start();
            return;
        }
        if ((istek == 42 || istek == 43) && sonuc == RESULT_OK && veri != null && veri.getData() != null) {
            final boolean kaydet = istek == 42;
            final Uri uri = veri.getData();
            final String parola = yedekParola;
            yedekParola = null;
            final Cekirdek cek = Cekirdek.al(this);
            final Kopru kp = kopru;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    Map<String, Object> m = kaydet ? cek.yedekKaydet(uri, parola) : cek.yedekGeriYukle(uri, parola);
                    if (kp != null) kp.olay("yedek", m);
                }
            }).start();
            return;
        }
        if (istek == 41 && sonuc == RESULT_OK && veri != null && veri.getData() != null) {
            final Uri uri = veri.getData();
            final String sohbet = bekleyenSohbet;
            final String kanal = bekleyenKanal;
            final Cekirdek cek = Cekirdek.al(this);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    Map<String, Object> m = cek.dosyaSecildi(sohbet, kanal, uri);
                    if (kopru != null) {
                        if (Json.alBool(m, "ok", false)) kopru.olay("dosyaSecildi", m);
                        else kopru.olay("hata", Json.al(m, "hata", "Dosya eklenemedi"));
                    }
                }
            }).start();
        }
    }

    @Override
    public void onRequestPermissionsResult(int kod, String[] izinler, int[] sonuc) {
        super.onRequestPermissionsResult(kod, izinler, sonuc);
        if (kod == 12) {
            boolean mikrofon = Izinler.mikrofonVar(this);
            boolean kamera = Izinler.kameraVar(this);
            if (kopru != null) {
                kopru.olay("izin", (mikrofon ? "mikrofon-verildi" : "mikrofon-yok")
                        + "|" + (kamera ? "kamera-verildi" : "kamera-yok"));
            }
        } else if (kod == 13) {
            if (kopru != null) {
                kopru.olay("izin", Izinler.kameraVar(this) ? "qr-kamera-verildi" : "qr-kamera-yok");
            }
        }
    }

    @Override
    public void onConfigurationChanged(Configuration yeni) {
        super.onConfigurationChanged(yeni);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.hasExtra("arama") && kopru != null) {
            kopru.olay("aramaEkran", null);
        }
    }

    @Override
    public void onBackPressed() {
        if (web == null) {
            super.onBackPressed();
            return;
        }
        web.evaluateJavascript("window.__geri?window.__geri():false",
                new android.webkit.ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String deger) {
                        if (!"true".equals(deger)) moveTaskToBack(true);
                    }
                });
    }

    // ---- arka planda (ayardaki süre) kalınca kendini kapat ----
    @Override
    protected void onStart() {
        super.onStart();
        arkaPlanda = false;
        OtoKapat.iptal(this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Ekran döndürme gibi geçici yeniden oluşturmada sayma
        if (!isChangingConfigurations()) {
            arkaPlanda = true;
            if (aramaSuruyorMu()) {
                // Arka planda arama sürüyor: 15 dk kapanması aramayı kesmesin
                OtoKapat.iptal(this);
            } else {
                OtoKapat.planla(this);
            }
        }
    }

    /** Süre doldu (AlarmManager) ya da bildirimdeki "Mühürü kapat": her şeyi durdur, çık. */
    public static void uygulamayiKapat(Context c) {
        try {
            Cekirdek cek = Cekirdek.varsa();
            if (cek != null && Arama.var()) Arama.al(c, cek).bitir("Uygulama kapatıldı");
        } catch (Throwable ignored) {
        }
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager)
                    c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(Bildirim.ID_ARAMA);
                nm.cancel(Bildirim.ID_SERVIS);
            }
        } catch (Throwable ignored) {
        }
        try {
            AramaServisi.durdur(c);
        } catch (Throwable ignored) {
        }
        try {
            Tor.al(c).durdur();
        } catch (Throwable ignored) {
        }
        try {
            DinleServisi.durdur(c);
        } catch (Throwable ignored) {
        }
        MainActivity a = acik.get();
        if (a != null) {
            try {
                a.finishAndRemoveTask();
            } catch (Throwable ignored) {
                try {
                    a.finish();
                } catch (Throwable ignored2) {
                }
            }
        }
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    android.os.Process.killProcess(android.os.Process.myPid());
                } catch (Throwable ignored) {
                }
            }
        }, 500);
    }

    @Override
    protected void onDestroy() {
        try {
            if (sunucu != null) sunucu.dur();
        } catch (Exception ignored) {
        }
        try {
            Cekirdek.varsa().kopruAyarla(null);
        } catch (Exception ignored) {
        }
        if (web != null) {
            web.removeJavascriptInterface("Android");
            web.loadUrl("about:blank");
            web.destroy();
        }
        super.onDestroy();
    }
}
