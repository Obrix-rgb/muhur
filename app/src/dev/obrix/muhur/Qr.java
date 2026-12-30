package dev.obrix.muhur;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import android.os.Looper;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.io.ByteArrayOutputStream;
import java.util.Collections;

/**
 * QR okuma — Camera2 + ImageReader + ZXing (önizleme yüzeyi zorunlu değil).
 *
 * Eski sürüm Camera1 + TextureView kullanıyordu; bazı cihazlarda Camera1 önizleme
 * geri çağrısı hiç gelmediği için QR okunamıyordu. Şimdi kareler doğrudan
 * ImageReader'dan gelir: her kare YUV→NV21→ZXing ile çözülür, ~5 fps'de
 * önizleme görüntüsü de (VideoGorunum) tazelenir.
 */
public final class Qr {
    public interface Dinleyici {
        void bulundu(String metin);

        void hata(String mesaj);
    }

    private static HandlerThread ip;
    private static Handler isleyici;
    private static CameraManager yonetici;
    private static CameraDevice cihaz;
    private static CameraCaptureSession oturum;
    private static ImageReader okuyucu;
    private static VideoGorunum onizleme;
    private static FrameLayout kabuk;
    private static Dinleyici dinleyici;
    private static volatile boolean calisiyor;
    private static int genislik = 640, yukseklik = 480, yon;
    private static long sonDeneme;
    private static final QRCodeReader OKUYUCU = new QRCodeReader();
    private static final Handler ANA = new Handler(Looper.getMainLooper());

    private Qr() {
    }

    public static synchronized boolean calisiyor() {
        return calisiyor;
    }

    /** Önizlemeyi başlatır (kamera izni önceden alınmış olmalı). */
    public static synchronized void basla(Context ctx, FrameLayout konteyner, int ekranYuksekligi,
                                          final Dinleyici din) {
        if (calisiyor) durdur();
        dinleyici = din;
        kabuk = konteyner;
        calisiyor = true;
        sonDeneme = 0;
        final Context app = ctx.getApplicationContext();
        // Önizleme: ekranın üst yarısı (VideoGorunum, yöne göre döndürür)
        final VideoGorunum v = new VideoGorunum(ctx);
        onizleme = v;
        int yuk = Math.max(360, (int) (ekranYuksekligi * 0.52f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, yuk, Gravity.TOP);
        v.setLayoutParams(lp);
        konteyner.addView(v);

        ip = new HandlerThread("muhur-qr");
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
                hata("Kamera servisi yok");
                return;
            }
            String[] kimlikler = yonetici.getCameraIdList();
            if (kimlikler == null || kimlikler.length == 0) {
                hata("Cihazda kamera yok");
                return;
            }
            String sec = null;
            for (String id : kimlikler) {
                Integer yf = yonetici.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if (yf != null && yf == CameraCharacteristics.LENS_FACING_BACK) {
                    sec = id;
                    break;
                }
            }
            if (sec == null) sec = kimlikler[0];
            CameraCharacteristics ch = yonetici.getCameraCharacteristics(sec);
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
                        if (im == null) return;
                        long simdi = System.currentTimeMillis();
                        if (simdi - sonDeneme < 120) return;
                        sonDeneme = simdi;
                        byte[] nv = Yuv.nv21(im, genislik, yukseklik);
                        // 1) ZXing ile çöz
                        String metin = null;
                        try {
                            PlanarYUVLuminanceSource kaynak = new PlanarYUVLuminanceSource(
                                    nv, genislik, yukseklik, 0, 0, genislik, yukseklik, false);
                            Result sr = OKUYUCU.decode(new BinaryBitmap(new HybridBinarizer(kaynak)));
                            if (sr != null) metin = sr.getText();
                        } catch (Exception ignored) {
                        }
                        if (metin != null && !metin.isEmpty()) {
                            final String sonuc = metin;
                            ANA.post(new Runnable() {
                                @Override
                                public void run() {
                                    durdur();
                                    Dinleyici d = dinleyici;
                                    if (d != null) d.bulundu(sonuc);
                                }
                            });
                            return;
                        }
                        // 2) Önizleme: ~5 fps JPEG → VideoGorunum
                        if (simdi - sonOnizleme >= 200) {
                            sonOnizleme = simdi;
                            try {
                                YuvImage yuv = new YuvImage(nv, ImageFormat.NV21, genislik, yukseklik, null);
                                ByteArrayOutputStream bo = new ByteArrayOutputStream(32768);
                                yuv.compressToJpeg(new Rect(0, 0, genislik, yukseklik), 40, bo);
                                byte[] jpeg = bo.toByteArray();
                                Bitmap bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
                                if (bmp != null) {
                                    final Bitmap kb = bmp;
                                    final int yn = yon;
                                    ANA.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            VideoGorunum v = onizleme;
                                            if (v != null) v.ayarla(kb, yn);
                                        }
                                    });
                                }
                            } catch (Throwable ignored) {
                            }
                        }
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
            final String secId = sec;
            yonetici.openCamera(secId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(final CameraDevice c) {
                    cihaz = c;
                    try {
                        c.createCaptureSession(Collections.singletonList(r.getSurface()),
                                new CameraCaptureSession.StateCallback() {
                                    @Override
                                    public void onConfigured(CameraCaptureSession s) {
                                        oturum = s;
                                        try {
                                            CaptureRequest.Builder b =
                                                    c.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                            b.addTarget(r.getSurface());
                                            try {
                                                b.set(CaptureRequest.CONTROL_MODE,
                                                        CaptureRequest.CONTROL_MODE_AUTO);
                                            } catch (Throwable ignored) {
                                            }
                                            try {
                                                b.set(CaptureRequest.CONTROL_AF_MODE,
                                                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                                            } catch (Throwable ignored) {
                                            }
                                            s.setRepeatingRequest(b.build(), null, isleyici);
                                        } catch (Throwable e) {
                                            hata("Kamera akışı başlatılamadı: " + e.getMessage());
                                        }
                                    }

                                    @Override
                                    public void onConfigureFailed(CameraCaptureSession s) {
                                        hata("Kamera oturumu kurulamadı");
                                    }
                                }, isleyici);
                    } catch (Throwable e) {
                        hata("Kamera oturumu başlatılamadı: " + e.getMessage());
                    }
                }

                @Override
                public void onDisconnected(CameraDevice c) {
                    hata("Kamera bağlantısı kesildi");
                }

                @Override
                public void onError(CameraDevice c, int kod) {
                    hata("Kamera hatası (" + kod + ")");
                }
            }, isleyici);
        } catch (Throwable e) {
            hata("Kamera açılamadı: " + e.getMessage());
        }
    }

    private static long sonOnizleme;

    private static void hata(final String mesaj) {
        ANA.post(new Runnable() {
            @Override
            public void run() {
                durdur();
                Dinleyici d = dinleyici;
                if (d != null) d.hata(mesaj);
            }
        });
    }

    private static Size secBoyut(Size[] boyutlar) {
        if (boyutlar == null || boyutlar.length == 0) return null;
        Size en = null;
        long fark = Long.MAX_VALUE;
        for (Size s : boyutlar) {
            if (s.getWidth() > 1280) continue;
            long d = Math.abs((long) s.getWidth() * s.getHeight() - 960L * 720L);
            if (d < fark) {
                fark = d;
                en = s;
            }
        }
        if (en == null) en = boyutlar[0];
        return en;
    }

    public static synchronized void durdur() {
        calisiyor = false;
        final CameraDevice c = cihaz;
        final CameraCaptureSession s = oturum;
        final ImageReader r = okuyucu;
        cihaz = null;
        oturum = null;
        okuyucu = null;
        Handler h = isleyici;
        HandlerThread t = ip;
        isleyici = null;
        ip = null;
        if (h != null) {
            h.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (s != null) s.close();
                    } catch (Throwable ignored) {
                    }
                    try {
                        if (c != null) c.close();
                    } catch (Throwable ignored) {
                    }
                    try {
                        if (r != null) r.close();
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
        if (t != null) t.quitSafely();
        final VideoGorunum v = onizleme;
        final FrameLayout k = kabuk;
        onizleme = null;
        kabuk = null;
        if (v != null && k != null) {
            ANA.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        k.removeView(v);
                    } catch (Exception ignored) {
                    }
                }
            });
        }
    }
}
