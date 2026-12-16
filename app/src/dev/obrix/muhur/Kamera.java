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

    // Ayarlardan seçilir (Kamera.hedefAyarla); varsayılan 720p / 30 fps.
    private static volatile int hedefGenislik = 1280;
    private static volatile int hedefYukseklik = 720;
    private static volatile int aralikMs = 33;
    private static volatile int fpsHedef = 30;

    /** Ayarlar: çözünürlük (ör. 1920×1080) ve kare hızı (30 / 60). Bir sonraki açılışta geçerli. */
    public static synchronized void hedefAyarla(int g, int y, int fps) {
        if (g < 160 || y < 120) return;
        hedefGenislik = g;
        hedefYukseklik = y;
        fpsHedef = fps >= 50 ? 60 : 30;
        aralikMs = fpsHedef == 60 ? 16 : 33;
        kalite = 45;
    }

    public static int hedefGenislik() { return hedefGenislik; }
    public static int hedefYukseklik() { return hedefYukseklik; }
    public static int hedefFps() { return fpsHedef; }

    /** Kare başına hedef boyut: 30 fps'te 40 KB, 60 fps'te 28 KB. */
    private static int hedefBoyut() {
        return fpsHedef == 60 ? 28000 : 40000;
    }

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
                                            // Kare hızı: cihazın desteklediği aralıklardan hedefe en yakın üst sınırı seç
                                            try {
                                                android.util.Range<Integer> secili =
                                                        fpsAraligi(ch, fpsHedef);
                                                if (secili != null) {
                                                    b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, secili);
                                                }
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
        if (simdi - sonGonderim < aralikMs) return;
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
            int hb = hedefBoyut();
            if (jpeg.length > hb) kalite = Math.max(10, q - 6);
            else if (jpeg.length < hb / 2) kalite = Math.min(70, q + 2);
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
        // Renk düzlemlerini toplu oku (ByteBuffer.get döngüsü 1080p'de çok yavaş kalıyor)
        byte[] ua = new byte[Math.min(ub.capacity(), Math.max(us * ch, cw * up))];
        byte[] va = new byte[Math.min(vb.capacity(), Math.max(vs * ch, cw * vp))];
        try {
            ub.position(0);
            ub.get(ua, 0, ua.length);
            vb.position(0);
            vb.get(va, 0, va.length);
        } catch (Throwable ignored) {
        }
        for (int row = 0; row < ch; row++) {
            int uo = row * us;
            int vo = row * vs;
            for (int col = 0; col < cw; col++) {
                out[pos++] = va[vo + col * vp];
                out[pos++] = ua[uo + col * up];
            }
        }
        return out;
    }

    /** Hedef fps'e en yakın (üst sınırı aşmayan) AE çerçeve hızı aralığı. */
    private static android.util.Range<Integer> fpsAraligi(CameraCharacteristics ch, int hedef) {
        try {
            android.util.Range<Integer>[] araliklar =
                    ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            if (araliklar == null) return null;
            android.util.Range<Integer> en = null;
            int enIyi = 0;
            for (android.util.Range<Integer> r : araliklar) {
                if (r == null) continue;
                int ust = r.getUpper();
                if (ust > hedef) continue;
                // önce sabit (alt=üst) aralık, yoksa en yüksek üst sınır
                boolean sabit = r.getLower().equals(ust);
                if (en == null || ust > enIyi || (ust == enIyi && sabit && !en.getLower().equals(en.getUpper()))) {
                    en = r;
                    enIyi = ust;
                }
            }
            return en;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Size secBoyut(Size[] boyutlar) {
        if (boyutlar == null || boyutlar.length == 0) return null;
        Size en = null;
        long fark = Long.MAX_VALUE;
        for (Size s : boyutlar) {
            if (s.getWidth() > hedefGenislik) continue;
            long d = Math.abs((long) s.getWidth() * s.getHeight()
                    - (long) hedefGenislik * hedefYukseklik);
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
