package dev.obrix.muhur;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.YuvImage;
import android.hardware.Camera;
import android.os.Handler;
import android.os.HandlerThread;

import java.io.ByteArrayOutputStream;

/**
 * Kamera yakalama (Camera1 API).
 *
 * - Kendi Looper'lı iş parçacığında çalışır: önizleme geri çağrıları ve JPEG sıkıştırma
 *   ana (UI) iş parçacığını bloklamaz.
 * - Önizleme yüzeyi: SurfaceTexture(0) + setDefaultBufferSize(w,h). Android 10+ bazı
 *   cihazlarda 1x1 yüzeyde önizleme hiç başlamadığı için boyut açıkça verilir.
 * - Önce setPreviewCallbackWithBuffer (çerçeve tamponu yeniden kullanılır), olmazsa
 *   setPreviewCallback denenir.
 * - NV21 çerçevesi, sensör yönüne göre (90/180/270°) döndürülüp JPEG'e çevrilir (~7 fps).
 */
public final class Kamera {
    public interface KareDinleyici {
        void kare(byte[] jpeg);
    }

    private static final long ARALIK_MS = 200;   // 5 fps (paket yığılmasını önler)
    private static final int JPEG_KALITE = 40;
    private static final int HEDEF_GENISLIK = 480;

    private static Camera kamera;
    private static SurfaceTexture yuzey;
    private static HandlerThread ip;
    private static Handler isleyici;
    private static volatile KareDinleyici dinleyici;
    private static volatile String sonHata = "";
    private static volatile boolean acik;
    private static volatile boolean onKamera;
    private static volatile long kareSayisi;
    private static long sonGonderim;
    private static int genislik = 640;
    private static int yukseklik = 480;
    private static int yon;        // sensör yönü (0/90/180/270)

    private Kamera() {
    }

    /** Son kamera hatası (boşsa hata yok). */
    public static String sonHata() {
        return sonHata;
    }

    public static boolean acik() {
        return acik;
    }

    /** Ön kamera mı (yerel önizleme aynalanır). */
    public static boolean onMu() {
        return onKamera;
    }

    /** Şimdiye kadar önizleme geri çağrısı geldi mi (tanı için). */
    public static long kareSayisi() {
        return kareSayisi;
    }

    public static synchronized void basla(Context ctx, KareDinleyici d) {
        if (acik || ip != null) return;
        dinleyici = d;
        sonHata = "";
        kareSayisi = 0;
        ip = new HandlerThread("muhur-kamera");
        ip.start();
        isleyici = new Handler(ip.getLooper());
        isleyici.post(new Runnable() {
            @Override
            public void run() {
                ac();
            }
        });
    }

    private static void ac() {
        try {
            kamera = acKamera();
        } catch (Throwable e) {
            sonHata = "Kamera açılamadı: " + e.getMessage();
            kapat();
            return;
        }
        try {
            Camera.Parameters p = kamera.getParameters();
            Camera.Size s = secBoyut(p.getSupportedPreviewSizes());
            if (s != null) {
                genislik = s.width;
                yukseklik = s.height;
                p.setPreviewSize(genislik, yukseklik);
            }
            p.setPreviewFormat(ImageFormat.NV21);
            try {
                p.setPreviewFpsRange(10000, 15000);
            } catch (Throwable ignored) {
            }
            kamera.setParameters(p);
        } catch (Throwable e) {
            sonHata = "Kamera ayarlanamadı: " + e.getMessage();
        }
        try {
            yuzey = new SurfaceTexture(0);
            yuzey.setDefaultBufferSize(genislik, yukseklik);
            kamera.setPreviewTexture(yuzey);
        } catch (Throwable ignored) {
            // Yüzey kurulamadıysa yine de önizleme geri çağrısı denenir.
        }
        final int w = genislik;
        final int h = yukseklik;
        try {
            int boyut = w * h * 3 / 2 + 4096;
            kamera.addCallbackBuffer(new byte[boyut]);
            kamera.addCallbackBuffer(new byte[boyut]);
            kamera.setPreviewCallbackWithBuffer(new Camera.PreviewCallback() {
                @Override
                public void onPreviewFrame(byte[] veri, Camera kam) {
                    kareSayisi++;
                    try {
                        kareIsle(veri, w, h);
                    } catch (Throwable ignored) {
                    }
                    try {
                        kam.addCallbackBuffer(veri);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            try {
                kamera.setPreviewCallback(new Camera.PreviewCallback() {
                    @Override
                    public void onPreviewFrame(byte[] veri, Camera kam) {
                        kareSayisi++;
                        try {
                            kareIsle(veri, w, h);
                        } catch (Throwable ignored) {
                        }
                    }
                });
            } catch (Throwable e2) {
                sonHata = "Kamera geri çağrısı kurulamadı: " + e2.getMessage();
                kapat();
                return;
            }
        }
        try {
            kamera.startPreview();
            acik = true;
        } catch (Throwable e) {
            sonHata = "Önizleme başlatılamadı: " + e.getMessage();
            kapat();
            return;
        }
        // Bazı cihazlarda tamponlu geri çağrı hiç gelmez: 1,5 s içinde kare gelmezse
        // tamponsuz kiple yeniden dene.
        final Handler gec = isleyici;
        if (gec != null) {
            gec.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!acik || kareSayisi > 0) return;
                    try {
                        Camera k = kamera;
                        if (k == null) return;
                        k.stopPreview();
                        k.setPreviewCallbackWithBuffer(null);
                        k.setPreviewCallback(new Camera.PreviewCallback() {
                            @Override
                            public void onPreviewFrame(byte[] veri, Camera kam) {
                                kareSayisi++;
                                try {
                                    kareIsle(veri, genislik, yukseklik);
                                } catch (Throwable ignored) {
                                }
                            }
                        });
                        k.startPreview();
                    } catch (Throwable e) {
                        sonHata = "Önizleme yeniden başlatılamadı: " + e.getMessage();
                    }
                }
            }, 1500);
        }
    }

    private static void kareIsle(byte[] veri, int w, int h) {
        long simdi = System.currentTimeMillis();
        if (simdi - sonGonderim < ARALIK_MS) return;
        sonGonderim = simdi;
        KareDinleyici d = dinleyici;
        if (d == null || !acik) return;
        byte[] nv = veri;
        int nw = w;
        int nh = h;
        if (yon == 90 || yon == 180 || yon == 270) {
            Dondurulmus r = dondur(veri, w, h, yon);
            nv = r.veri;
            nw = r.w;
            nh = r.h;
        }
        YuvImage yuv = new YuvImage(nv, ImageFormat.NV21, nw, nh, null);
        ByteArrayOutputStream bo = new ByteArrayOutputStream(32768);
        yuv.compressToJpeg(new Rect(0, 0, nw, nh), JPEG_KALITE, bo);
        byte[] jpeg = bo.toByteArray();
        if (jpeg.length > 0) d.kare(jpeg);
    }

    private static final class Dondurulmus {
        byte[] veri;
        int w;
        int h;
    }

    /** NV21 çerçeveyi saat yönünde 90/180/270 derece döndürür. */
    private static Dondurulmus dondur(byte[] nv, int w, int h, int derece) {
        byte[] out = new byte[nv.length];
        int nw;
        int nh;
        if (derece == 180) {
            nw = w;
            nh = h;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    out[y * w + x] = nv[(h - 1 - y) * w + (w - 1 - x)];
                }
            }
            int ofs = w * h;
            int cw = w / 2;
            int ch = h / 2;
            for (int y = 0; y < ch; y++) {
                for (int x = 0; x < cw; x++) {
                    int s = ofs + (y * cw + x) * 2;
                    int q = ofs + ((ch - 1 - y) * cw + (cw - 1 - x)) * 2;
                    out[q] = nv[s];
                    out[q + 1] = nv[s + 1];
                }
            }
        } else {
            nw = h;
            nh = w;
            int cw = w / 2;
            int ch = h / 2;
            int ofs = w * h;
            int nofs = nw * nh;
            if (derece == 90) {
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        out[(h - 1 - y) + x * h] = nv[y * w + x];
                    }
                }
                for (int y = 0; y < ch; y++) {
                    for (int x = 0; x < cw; x++) {
                        int s = ofs + (y * cw + x) * 2;
                        int q = nofs + ((ch - 1 - y) + x * ch) * 2;
                        out[q] = nv[s];
                        out[q + 1] = nv[s + 1];
                    }
                }
            } else { // 270
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        out[y + (w - 1 - x) * h] = nv[y * w + x];
                    }
                }
                for (int y = 0; y < ch; y++) {
                    for (int x = 0; x < cw; x++) {
                        int s = ofs + (y * cw + x) * 2;
                        int q = nofs + (y + (cw - 1 - x) * ch) * 2;
                        out[q] = nv[s];
                        out[q + 1] = nv[s + 1];
                    }
                }
            }
        }
        Dondurulmus d = new Dondurulmus();
        d.veri = out;
        d.w = nw;
        d.h = nh;
        return d;
    }

    private static Camera acKamera() {
        Camera.CameraInfo bilgi = new Camera.CameraInfo();
        int sayi = Camera.getNumberOfCameras();
        int sec = -1;
        for (int i = 0; i < sayi; i++) {
            Camera.getCameraInfo(i, bilgi);
            if (bilgi.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
                sec = i;
                break;
            }
        }
        if (sec < 0) sec = 0;
        Camera.getCameraInfo(sec, bilgi);
        onKamera = bilgi.facing == Camera.CameraInfo.CAMERA_FACING_FRONT;
        yon = ((bilgi.orientation % 360) + 360) % 360;
        return Camera.open(sec);
    }

    private static Camera.Size secBoyut(java.util.List<Camera.Size> boyutlar) {
        if (boyutlar == null || boyutlar.isEmpty()) return null;
        Camera.Size en = null;
        long fark = Long.MAX_VALUE;
        for (Camera.Size s : boyutlar) {
            if (s.width > HEDEF_GENISLIK) continue;
            long d = Math.abs((long) s.width * s.height - (long) HEDEF_GENISLIK * 480);
            if (d < fark) {
                fark = d;
                en = s;
            }
        }
        return en == null ? boyutlar.get(0) : en;
    }

    private static void kapat() {
        acik = false;
        try {
            if (kamera != null) {
                try {
                    kamera.setPreviewCallback(null);
                } catch (Throwable ignored) {
                }
                try {
                    kamera.stopPreview();
                } catch (Throwable ignored) {
                }
                try {
                    kamera.release();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        kamera = null;
        try {
            if (yuzey != null) yuzey.release();
        } catch (Throwable ignored) {
        }
        yuzey = null;
    }

    public static synchronized void durdur() {
        dinleyici = null;
        acik = false;
        final Handler h = isleyici;
        final HandlerThread t = ip;
        isleyici = null;
        ip = null;
        if (h != null) {
            h.post(new Runnable() {
                @Override
                public void run() {
                    kapat();
                }
            });
        } else {
            kapat();
        }
        if (t != null) {
            t.quitSafely();
        }
    }
}
