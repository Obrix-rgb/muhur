package dev.obrix.muhur;

import android.graphics.Bitmap;
import android.view.View;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;

/**
 * Görüntülü arama ekranı (yerel katman, WebView'ın ALTINDA).
 *
 * - Uzak taraf: tam ekran VideoGorunum (yöne göre döndürülür, ekranı dolduracak şekilde kırpılır).
 * - Kendi kameramız: sağ üstte küçük pencere (PiP), ön kamerada aynalanır.
 */
public final class Goruntu {
    private static WeakReference<MainActivity> aktivite = new WeakReference<>(null);
    private static WeakReference<FrameLayout> katman = new WeakReference<>(null);
    private static WeakReference<VideoGorunum> uzak = new WeakReference<>(null);
    private static WeakReference<VideoGorunum> kendi = new WeakReference<>(null);

    private Goruntu() {
    }

    public static void bagla(MainActivity a, FrameLayout videoKatman, VideoGorunum uzakGorunum,
                             VideoGorunum kendiGorunum) {
        aktivite = new WeakReference<>(a);
        katman = new WeakReference<>(videoKatman);
        uzak = new WeakReference<>(uzakGorunum);
        kendi = new WeakReference<>(kendiGorunum);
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

    /** Karşı taraftan gelen kare → büyük ekran. yon: sensör yönü (0/90/180/270). */
    public static void kare(final Bitmap bmp, final int yon) {
        MainActivity a = aktivite.get();
        final VideoGorunum v = uzak.get();
        if (a == null || v == null) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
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
        final float ayna = Kamera.onMu() ? -1f : 1f;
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
        if (a == null) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (v != null) v.temizle();
                if (kv != null) {
                    kv.temizle();
                    kv.setVisibility(View.GONE);
                }
                if (k != null) k.setVisibility(View.GONE);
            }
        });
    }
}
