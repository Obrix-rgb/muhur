package dev.obrix.muhur;

import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;

/**
 * Görüntülü arama ekranı (yerel katman, WebView'ın ALTINDA).
 *
 * - Karşı taraf: TextureView (H.264 donanım çözücü doğrudan buraya çizer) —
 *   boyut ve döndürme içeriğe göre ayarlanır (CENTER_CROP). H.264 yoksa eski JPEG yolu
 *   VideoGorunum'a çizer.
 * - Kendi kameramız: sağ üstte küçük pencere (PiP, VideoGorunum + JPEG), ön kamerada aynalı.
 */
public final class Goruntu {
    public interface YuzeyDinleyici {
        void yuzeyHazir(SurfaceTexture st);

        void yuzeyGitti();
    }

    private static WeakReference<MainActivity> aktivite = new WeakReference<>(null);
    private static WeakReference<FrameLayout> katman = new WeakReference<>(null);
    private static WeakReference<VideoGorunum> uzak = new WeakReference<>(null);
    private static WeakReference<VideoGorunum> kendi = new WeakReference<>(null);
    private static WeakReference<TextureView> avc = new WeakReference<>(null);
    private static volatile SurfaceTexture avcYuzey;
    private static volatile YuzeyDinleyici yuzeyDinleyici;

    private Goruntu() {
    }

    public static void bagla(MainActivity a, FrameLayout videoKatman, TextureView avcGorunum,
                             VideoGorunum uzakGorunum, VideoGorunum kendiGorunum) {
        aktivite = new WeakReference<>(a);
        katman = new WeakReference<>(videoKatman);
        avc = new WeakReference<>(avcGorunum);
        uzak = new WeakReference<>(uzakGorunum);
        kendi = new WeakReference<>(kendiGorunum);
        avcYuzey = null;
        if (avcGorunum != null) {
            avcGorunum.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                    avcYuzey = st;
                    YuzeyDinleyici d = yuzeyDinleyici;
                    if (d != null) {
                        try {
                            d.yuzeyHazir(st);
                        } catch (Throwable ignored) {
                        }
                    }
                }

                @Override
                public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
                }

                @Override
                public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                    avcYuzey = null;
                    YuzeyDinleyici d = yuzeyDinleyici;
                    if (d != null) {
                        try {
                            d.yuzeyGitti();
                        } catch (Throwable ignored) {
                        }
                    }
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(SurfaceTexture st) {
                }
            });
        }
    }

    public static void yuzeyDinleyiciAyarla(YuzeyDinleyici d) {
        yuzeyDinleyici = d;
    }

    public static SurfaceTexture yuzey() {
        return avcYuzey;
    }

    /** Görüntülü arama bağlandı: video katmanı görünür. */
    public static void ac() {
        MainActivity a = aktivite.get();
        final FrameLayout k = katman.get();
        if (a == null || k == null) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (k.getVisibility() != View.VISIBLE) k.setVisibility(View.VISIBLE);
            }
        });
    }

    /** H.264 akışı başladı: TextureView görünür, JPEG görünümü GİZLENİR (altındaki TextureView'ı kapatmasın). */
    public static void avcAc() {
        MainActivity a = aktivite.get();
        final TextureView tv = avc.get();
        final VideoGorunum u = uzak.get();
        if (a == null) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (u != null) {
                    u.temizle();
                    if (u.getVisibility() != View.GONE) u.setVisibility(View.GONE);
                }
                if (tv != null && tv.getVisibility() != View.VISIBLE) tv.setVisibility(View.VISIBLE);
            }
        });
    }

    /** TextureView boyutu ve döndürmesi: içeriği ekrana sığdırıp kırpar (CENTER_CROP). */
    public static void avcYerlesim(final int bw, final int bh, final int yon) {
        MainActivity a = aktivite.get();
        final TextureView tv = avc.get();
        final FrameLayout k = katman.get();
        if (a == null || tv == null || k == null || bw <= 0 || bh <= 0) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                int vw = k.getWidth();
                int vh = k.getHeight();
                if (vw <= 0 || vh <= 0) {
                    vw = a.getResources().getDisplayMetrics().widthPixels;
                    vh = a.getResources().getDisplayMetrics().heightPixels;
                }
                int y = ((yon % 360) + 360) % 360;
                float katsayi;
                if (y == 90 || y == 270) {
                    katsayi = Math.max(vw / (float) bh, vh / (float) bw);
                } else {
                    katsayi = Math.max(vw / (float) bw, vh / (float) bh);
                }
                int w = Math.max(1, Math.round(bw * katsayi));
                int h = Math.max(1, Math.round(bh * katsayi));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
                if (tv.getWidth() != w || tv.getHeight() != h) tv.setLayoutParams(lp);
                if (tv.getRotation() != y) tv.setRotation(y);
            }
        });
    }

    /** Kendi kamera penceresi (sağ üstteki küçük kare). */
    public static void kendiGoster(final boolean gorunur) {
        MainActivity a = aktivite.get();
        final VideoGorunum v = kendi.get();
        if (a == null || v == null) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (gorunur) {
                    if (v.getVisibility() != View.VISIBLE) v.setVisibility(View.VISIBLE);
                } else {
                    v.temizle();
                    v.setVisibility(View.GONE);
                }
            }
        });
    }

    /** Karşı taraftan gelen JPEG (eski yol) → büyük ekran. */
    public static void kare(final Bitmap bmp, final int yon) {
        MainActivity a = aktivite.get();
        final VideoGorunum v = uzak.get();
        final TextureView tv = avc.get();
        if (a == null || v == null) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (tv != null && tv.getVisibility() == View.VISIBLE) tv.setVisibility(View.GONE);
                v.ayarla(bmp, yon);
                if (v.getVisibility() != View.VISIBLE) v.setVisibility(View.VISIBLE);
            }
        });
    }

    /** Kendi kameramızdan gelen kare → küçük pencere. */
    public static void kendiKare(final Bitmap bmp, final int yon) {
        MainActivity a = aktivite.get();
        final VideoGorunum v = kendi.get();
        if (a == null || v == null) return;
        final float ayna = (Kamera.onMu() || KameraYuzey.onMu()) ? -1f : 1f;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                v.setScaleX(ayna);
                v.ayarla(bmp, yon);
                if (v.getVisibility() != View.VISIBLE) v.setVisibility(View.VISIBLE);
            }
        });
    }

    public static void kapat() {
        MainActivity a = aktivite.get();
        final FrameLayout k = katman.get();
        final VideoGorunum v = uzak.get();
        final VideoGorunum kv = kendi.get();
        final TextureView tv = avc.get();
        if (a == null) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (v != null) v.temizle();
                if (kv != null) {
                    kv.temizle();
                    kv.setVisibility(View.GONE);
                }
                if (tv != null) {
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER);
                    tv.setLayoutParams(lp);
                    if (tv.getRotation() != 0) tv.setRotation(0);
                }
                if (k != null) k.setVisibility(View.GONE);
            }
        });
    }
}
