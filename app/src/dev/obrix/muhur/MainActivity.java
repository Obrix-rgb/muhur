package dev.obrix.muhur;

import android.app.Activity;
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

    private WebView web;
    private FrameLayout kok;
    private FrameLayout videoKatman;
    private TextureView avcGorunum;
    private VideoGorunum videoGorunum;
    private VideoGorunum kendiGorunum;
    private YerelSunucu sunucu;
    private Kopru kopru;
    private final Handler ana = new Handler(Looper.getMainLooper());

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
        if (istek == 41 && sonuc == RESULT_OK && veri != null && veri.getData() != null) {
            final Uri uri = veri.getData();
            final String sohbet = bekleyenSohbet;
            final String kanal = bekleyenKanal;
            final Cekirdek cek = Cekirdek.al(this);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    Map<String, Object> m = cek.dosyaGonder(sohbet, kanal, uri);
                    if (!Json.alBool(m, "ok", false) && kopru != null) {
                        kopru.olay("hata", Json.al(m, "hata", "Dosya eklenemedi"));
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

    // ---- 15 dakika arka planda kalınca kendini kapat ----
    private static final long OTO_KAPAT_MS = 15L * 60 * 1000;
    private final Runnable otoKapatGorevi = new Runnable() {
        @Override
        public void run() {
            uygulamayiKapat();
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        ana.removeCallbacks(otoKapatGorevi);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Ekran döndürme gibi geçici yeniden oluşturmada sayma
        if (!isChangingConfigurations()) {
            ana.removeCallbacks(otoKapatGorevi);
            ana.postDelayed(otoKapatGorevi, OTO_KAPAT_MS);
        }
    }

    /** 15 dakika boyunca uygulamaya dönülmediyse: aramayı bitir, Tor'u durdur, servisi kapat, çık. */
    private void uygulamayiKapat() {
        try {
            Cekirdek cek = Cekirdek.varsa();
            if (cek != null && Arama.var()) Arama.al(this, cek).bitir("Uygulama kapatıldı");
        } catch (Throwable ignored) {
        }
        try {
            Tor.al(this).durdur();
        } catch (Throwable ignored) {
        }
        try {
            DinleServisi.durdur(this);
        } catch (Throwable ignored) {
        }
        try {
            finishAndRemoveTask();
        } catch (Throwable ignored) {
            try {
                finish();
            } catch (Throwable ignored2) {
            }
        }
        ana.postDelayed(new Runnable() {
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
