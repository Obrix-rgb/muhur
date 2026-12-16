package dev.obrix.muhur;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Collections;

/**
 * Kamera yakalama (Camera2 + ImageReader, başsız) — 720p / 30 fps hedefi.
 *
 * - Önizleme yüzeyi GEREKMEZ: kareler ImageReader'ın yüzeyine düşer.
 * - Sensör yönüne göre DÖNDÜRME BURADA YAPILMAZ: JPEG ham sensör yönünde gönderilir,
 *   yön (0/90/180/270) paket başlığında taşınır ve karşı taraf çizerken uygular.
 *   Böylece 720p'de kare başına piksel döngüsü harcanmaz.
 * - Bant genişliği için JPEG kalitesi KENDİLİĞİNDEN ayarlanır: kare hedef boyutu
 *   aşarsa kalite düşürülür, kare küçük kalırsa artırılır (~40 KB/kare × 30 fps ≈ 9,6 Mbit/s).
 */
public final class Kamera {
    public interface KareDinleyici {
        /** @param jpeg ham JPEG (sensör yönünde), @param yon sensör yönü (0/90/180/270) */
        void kare(byte[] jpeg, int yon);
    }

    private static final long ARALIK_MS = 33;    // 30 fps
    private static final int HEDEF_GENISLIK = 1280;
    private static final int HEDEF_YUKSEKLIK = 720;
    private static final int HEDEF_BOYUT = 40000;   // kare başına üst sınır (bayt)
    private static final int KUCUK_BOYUT = 18000;   // altındaysa kalite artırılır

    private static HandlerThread ip;
    private static Handler isleyici;
    private static CameraManager yonetici;
    private static CameraDevice cihaz;
    private static CameraCaptureSession oturum;
    private static ImageReader okuyucu;
    private static volatile KareDinleyici dinleyici;
    private static volatile String sonHata = "";
    private static volatile boolean acik;
    private static volatile boolean onKamera;
    private static volatile long kareSayisi;
    private static long sonGonderim;
    private static volatile int kalite = 45;
    private static int genislik = 1280;
    private static int yukseklik = 720;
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

    /** Şimdiye kadar kaç kare geldi (tanı için). */
    public static long kareSayisi() {
        return kareSayisi;
    }

    public static int yonDerece() {
        return yon;
    }

    public static synchronized void basla(Context ctx, KareDinleyici d) {
        if (acik || ip != null || cihaz != null) return;
        dinleyici = d;
        sonHata = "";
        kareSayisi = 0;
        sonGonderim = 0;
        kalite = 45;
        final Context app = ctx.getApplicationContext();
        ip = new HandlerThread("muhur-kamera");
        ip.start();
        isleyici = new Handler(ip.getLooper());
        isleyici.post(new Runnable() {
            @Override
            public void run() {
                ac(app);
            }
        });
    }

    private static void ac(Context ctx) {
        try {
            yonetici = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            if (yonetici == null) {
                sonHata = "Kamera servisi yok";
                return;
            }
            String[] kimlikler = yonetici.getCameraIdList();
            if (kimlikler == null || kimlikler.length == 0) {
                sonHata = "Cihazda kamera yok";
                return;
            }
            String sec = null;
            for (String id : kimlikler) {
                try {
                    Integer yf = yonetici.getCameraCharacteristics(id)
                            .get(CameraCharacteristics.LENS_FACING);
                    if (yf != null && yf == CameraCharacteristics.LENS_FACING_FRONT) {
                        sec = id;
                        break;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (sec == null) sec = kimlikler[0];
            CameraCharacteristics ch = yonetici.getCameraCharacteristics(sec);
            Integer yf = ch.get(CameraCharacteristics.LENS_FACING);
            onKamera = yf != null && yf == CameraCharacteristics.LENS_FACING_FRONT;
            Integer derece = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            yon = derece == null ? 0 : ((derece % 360) + 360) % 360;
            StreamConfigurationMap harita = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size boyut = harita == null ? null : secBoyut(harita.getOutputSizes(ImageFormat.YUV_420_888));
            if (boyut != null) {
                genislik = boyut.getWidth();
                yukseklik = boyut.getHeight();
            }
            final ImageReader r = ImageReader.newInstance(genislik, yukseklik,
                    ImageFormat.YUV_420_888, 2);
            okuyucu = r;
            r.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader reader) {
                    Image im = null;
                    try {
                        im = reader.acquireLatestImage();
                        if (im != null) kareIsle(im);
                    } catch (Throwable ignored) {
                    } finally {
                        if (im != null) {
                            try {
                                im.close();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
            }, isleyici);
            final Surface yuzey = r.getSurface();
            final String secId = sec;
            yonetici.openCamera(secId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(final CameraDevice c) {
                    cihaz = c;
                    try {
                        c.createCaptureSession(Collections.singletonList(yuzey),
                                new CameraCaptureSession.StateCallback() {
                                    @Override
                                    public void onConfigured(CameraCaptureSession s) {
                                        oturum = s;
                                        try {
                                            CaptureRequest.Builder b =
                                                    c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                            b.addTarget(yuzey);
                                            try {
                                                b.set(CaptureRequest.CONTROL_MODE,
                                                        CaptureRequest.CONTROL_MODE_AUTO);
                                            } catch (Throwable ignored) {
                                            }
                                            // 30 fps: sabit çerçeve süresi aralığı (desteklenirse)
                                            try {
                                                b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                                        new android.util.Range<>(30, 30));
                                            } catch (Throwable ignored) {
                                            }
                                            s.setRepeatingRequest(b.build(), null, isleyici);
                                            acik = true;
                                        } catch (Throwable e) {
                                            sonHata = "Kamera akışı başlatılamadı: " + e.getMessage();
                                        }
                                    }

                                    @Override
                                    public void onConfigureFailed(CameraCaptureSession s) {
                                        sonHata = "Kamera oturumu kurulamadı";
                                    }
                                }, isleyici);
                    } catch (Throwable e) {
                        sonHata = "Kamera oturumu başlatılamadı: " + e.getMessage();
                    }
                }

                @Override
                public void onDisconnected(CameraDevice c) {
                    sonHata = "Kamera bağlantısı kesildi";
                    kapat();
                }

                @Override
                public void onError(CameraDevice c, int kod) {
                    sonHata = "Kamera hatası (" + kod + ")";
                    kapat();
                }
            }, isleyici);
        } catch (Throwable e) {
            sonHata = "Kamera açılamadı: " + e.getMessage();
            kapat();
        }
    }

    private static void kareIsle(Image im) {
        long simdi = System.currentTimeMillis();
        if (simdi - sonGonderim < ARALIK_MS) return;
        sonGonderim = simdi;
        KareDinleyici d = dinleyici;
        if (d == null || !acik) return;
        byte[] nv;
        try {
            nv = nv21(im, genislik, yukseklik);
        } catch (Throwable e) {
            return;
        }
        kareSayisi++;
        try {
            int q = kalite;
            YuvImage yuv = new YuvImage(nv, ImageFormat.NV21, genislik, yukseklik, null);
            ByteArrayOutputStream bo = new ByteArrayOutputStream(65536);
            yuv.compressToJpeg(new Rect(0, 0, genislik, yukseklik), q, bo);
            byte[] jpeg = bo.toByteArray();
            if (jpeg.length == 0) return;
            // Bant genişliği uyarlaması: kare büyükse kaliteyi düşür, küçükse artır.
            if (jpeg.length > HEDEF_BOYUT) kalite = Math.max(15, q - 6);
            else if (jpeg.length < KUCUK_BOYUT) kalite = Math.min(65, q + 2);
            d.kare(jpeg, yon);
        } catch (Throwable ignored) {
        }
    }

    /** YUV_420_888 → NV21 (satır dolgusu / piksel adımı dikkate alınır). */
    private static byte[] nv21(Image im, int w, int h) {
        Image.Plane[] pl = im.getPlanes();
        byte[] out = new byte[w * h * 3 / 2];
        ByteBuffer yb = pl[0].getBuffer();
        int ys = pl[0].getRowStride();
        int yp = pl[0].getPixelStride();
        int pos = 0;
        for (int row = 0; row < h; row++) {
            int bas = row * ys;
            if (yp == 1) {
                yb.position(bas);
                yb.get(out, pos, w);
                pos += w;
            } else {
                for (int col = 0; col < w; col++) out[pos++] = yb.get(bas + col * yp);
            }
        }
        ByteBuffer ub = pl[1].getBuffer();
        ByteBuffer vb = pl[2].getBuffer();
        int us = pl[1].getRowStride();
        int vs = pl[2].getRowStride();
        int up = pl[1].getPixelStride();
        int vp = pl[2].getPixelStride();
        int cw = w / 2;
        int ch = h / 2;
        for (int row = 0; row < ch; row++) {
            for (int col = 0; col < cw; col++) {
                out[pos++] = vb.get(row * vs + col * vp);
                out[pos++] = ub.get(row * us + col * up);
            }
        }
        return out;
    }

    private static Size secBoyut(Size[] boyutlar) {
        if (boyutlar == null || boyutlar.length == 0) return null;
        Size en = null;
        long fark = Long.MAX_VALUE;
        for (Size s : boyutlar) {
            if (s.getWidth() > HEDEF_GENISLIK) continue;
            long d = Math.abs((long) s.getWidth() * s.getHeight()
                    - (long) HEDEF_GENISLIK * HEDEF_YUKSEKLIK);
            if (d < fark) {
                fark = d;
                en = s;
            }
        }
        if (en == null) {
            en = boyutlar[0];
            for (Size s : boyutlar) {
                if (s.getWidth() < en.getWidth()) en = s;
            }
        }
        return en;
    }

    private static void kapat() {
        acik = false;
        try {
            if (oturum != null) oturum.close();
        } catch (Throwable ignored) {
        }
        oturum = null;
        try {
            if (cihaz != null) cihaz.close();
        } catch (Throwable ignored) {
        }
        cihaz = null;
        try {
            if (okuyucu != null) okuyucu.close();
        } catch (Throwable ignored) {
        }
        okuyucu = null;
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
