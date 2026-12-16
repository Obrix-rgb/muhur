package dev.obrix.muhur;

import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.TextureView;
import android.widget.FrameLayout;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.util.List;

/**
 * QR okuma: arka kamera önizlemesi (TextureView) + ZXing çekirdeği.
 * Önizleme WebView'in üstünde, ekranın üst yarısında görünür; yakalanan metin
 * "qr" olayıyla arayüze geri gönderilir. Kamera izni çağıran tarafta istenir.
 */
public final class Qr {
    public interface Dinleyici {
        void bulundu(String metin);

        void hata(String mesaj);
    }

    private static Camera kamera;
    private static TextureView yuzey;
    private static FrameLayout kabuk;
    private static Dinleyici dinleyici;
    private static boolean calisiyor;
    private static int genislik = 640, yukseklik = 480;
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
        TextureView tv = new TextureView(ctx);
        yuzey = tv;
        int yuk = Math.max(360, (int) (ekranYuksekligi * 0.52f));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, yuk, Gravity.TOP);
        tv.setLayoutParams(lp);
        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
                kameraAc(st);
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture st) {
            }
        });
        konteyner.addView(tv);
    }

    private static void kameraAc(SurfaceTexture st) {
        try {
            kamera = Camera.open(arkaKamera());
            Camera.Parameters p = kamera.getParameters();
            Camera.Size secili = enYakin(p.getSupportedPreviewSizes(), 960, 720);
            if (secili != null) {
                genislik = secili.width;
                yukseklik = secili.height;
                p.setPreviewSize(genislik, yukseklik);
            }
            p.setPreviewFormat(ImageFormat.NV21);
            try {
                List<String> odak = p.getSupportedFocusModes();
                if (odak != null && odak.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                    p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                }
            } catch (Exception ignored) {
            }
            kamera.setParameters(p);
            try {
                kamera.setDisplayOrientation(90);
            } catch (Exception ignored) {
            }
            kamera.setPreviewTexture(st);
            final int g = genislik, y = yukseklik;
            kamera.setPreviewCallback(new Camera.PreviewCallback() {
                @Override
                public void onPreviewFrame(final byte[] veri, Camera kam) {
                    long simdi = System.currentTimeMillis();
                    if (simdi - sonDeneme < 110) return;
                    sonDeneme = simdi;
                    String metin = null;
                    try {
                        PlanarYUVLuminanceSource kaynak = new PlanarYUVLuminanceSource(veri, g, y, 0, 0, g, y, false);
                        Result r = OKUYUCU.decode(new BinaryBitmap(new HybridBinarizer(kaynak)));
                        if (r != null) metin = r.getText();
                    } catch (Exception ignored) {
                    }
                    if (metin == null) return;
                    final String sonuc = metin;
                    ANA.post(new Runnable() {
                        @Override
                        public void run() {
                            durdur();
                            Dinleyici d = dinleyici;
                            if (d != null) d.bulundu(sonuc);
                        }
                    });
                }
            });
            kamera.startPreview();
        } catch (final Exception e) {
            ANA.post(new Runnable() {
                @Override
                public void run() {
                    durdur();
                    Dinleyici d = dinleyici;
                    if (d != null) d.hata("Kamera açılamadı: " + e.getMessage());
                }
            });
        }
    }

    public static synchronized void durdur() {
        calisiyor = false;
        if (kamera != null) {
            try {
                kamera.setPreviewCallback(null);
                kamera.stopPreview();
            } catch (Exception ignored) {
            }
            try {
                kamera.release();
            } catch (Exception ignored) {
            }
            kamera = null;
        }
        final TextureView y = yuzey;
        final FrameLayout k = kabuk;
        yuzey = null;
        kabuk = null;
        if (y != null && k != null) {
            ANA.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        k.removeView(y);
                    } catch (Exception ignored) {
                    }
                }
            });
        }
    }

    private static int arkaKamera() {
        try {
            Camera.CameraInfo bilgi = new Camera.CameraInfo();
            int sayi = Camera.getNumberOfCameras();
            for (int i = 0; i < sayi; i++) {
                Camera.getCameraInfo(i, bilgi);
                if (bilgi.facing == Camera.CameraInfo.CAMERA_FACING_BACK) return i;
            }
        } catch (Exception ignored) {
        }
        return 0;
    }

    private static Camera.Size enYakin(List<Camera.Size> boyutlar, int g, int y) {
        if (boyutlar == null || boyutlar.isEmpty()) return null;
        Camera.Size en = null;
        long hedef = (long) g * y;
        long fark = Long.MAX_VALUE;
        for (Camera.Size s : boyutlar) {
            if (s.width > 1600) continue;
            long d = Math.abs((long) s.width * s.height - hedef);
            if (d < fark) {
                fark = d;
                en = s;
            }
        }
        return en == null ? boyutlar.get(0) : en;
    }
}
