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
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * Görüntülü arama için Camera2 akışı → MediaCodec girdi yüzeyi (donanım H.264) + küçük PiP okuyucu.
 *
 * Kamera görüntüsü doğrudan kodlayıcının Surface'ine akar (kopyalama yok). PiP için ayrı
 * düşük çözünürlüklü ImageReader eklenir ve saniyede ~2-3 karelik JPEG üretilir.
 */
public final class KameraYuzey {
    public interface PipDinleyici {
        void kare(byte[] jpeg, int yon);
    }

    private static HandlerThread ip;
    private static Handler isleyici;
    private static CameraManager yonetici;
    private static CameraDevice cihaz;
    private static CameraCaptureSession oturum;
    private static ImageReader pipOkuyucu;
    private static volatile PipDinleyici pipDinleyici;
    private static volatile String sonHata = "";
    private static volatile boolean acik;
    private static volatile int yon;
    private static volatile boolean onKamera;
    private static volatile int pipGenislik, pipYukseklik;
    private static long sonPip;
    private static HandlerThread pipIp;
    private static Handler pipIsleyici;
    private static final java.util.concurrent.atomic.AtomicBoolean pipMesgul =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private KameraYuzey() {
    }

    public static String sonHata() {
        return sonHata;
    }

    public static boolean acik() {
        return acik;
    }

    public static int yonDerece() {
        return yon;
    }

    public static boolean onMu() {
        return onKamera;
    }

    /** Hedefe (ör. 1280×720) en yakın kamera çıkış boyutu. Kamera açılmadan sorulur. */
    public static Size boyutSec(Context ctx, int hedefW, int hedefH) {
        try {
            CameraManager ym = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            if (ym == null) return null;
            String[] kimlikler = ym.getCameraIdList();
            if (kimlikler == null || kimlikler.length == 0) return null;
            String sec = null;
            for (String id : kimlikler) {
                Integer yf = ym.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if (yf != null && yf == CameraCharacteristics.LENS_FACING_FRONT) {
                    sec = id;
                    break;
                }
            }
            if (sec == null) sec = kimlikler[0];
            StreamConfigurationMap harita = ym.getCameraCharacteristics(sec)
                    .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (harita == null) return null;
            Size[] boyutlar = harita.getOutputSizes(ImageFormat.YUV_420_888);
            if (boyutlar == null || boyutlar.length == 0) {
                boyutlar = harita.getOutputSizes(Surface.class);
            }
            if (boyutlar == null || boyutlar.length == 0) return null;
            Size en = null;
            long fark = Long.MAX_VALUE;
            for (Size s : boyutlar) {
                if (s.getWidth() > hedefW + 32) continue;
                long d = Math.abs((long) s.getWidth() * s.getHeight() - (long) hedefW * hedefH);
                if (d < fark) {
                    fark = d;
                    en = s;
                }
            }
            if (en == null) {
                en = boyutlar[0];
                for (Size s : boyutlar) if (s.getWidth() < en.getWidth()) en = s;
            }
            return en;
        } catch (Throwable t) {
            return null;
        }
    }

    public static synchronized void basla(Context ctx, Surface kodlayiciYuzeyi, int w, int h,
                                          int fpsHedef, PipDinleyici pip) {
        if (acik || ip != null) return;
        sonHata = "";
        pipDinleyici = pip;
        sonPip = 0;
        yon = 0;
        onKamera = false;
        pipGenislik = 0;
        pipYukseklik = 0;
        final Context app = ctx.getApplicationContext();
        final int fw = w;
        final int fh = h;
        final int fps = fpsHedef;
        ip = new HandlerThread("muhur-kam-yuzey");
        ip.start();
        isleyici = new Handler(ip.getLooper());
        isleyici.post(new Runnable() {
            @Override
            public void run() {
                ac(app, kodlayiciYuzeyi, fw, fh, fps);
            }
        });
    }

    private static void ac(Context ctx, final Surface kodlayiciYuzeyi, final int w, final int h,
                           final int fpsHedef) {
        try {
            yonetici = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            if (yonetici == null) {
                sonHata = "Kamera servisi yok";
                return;
            }
            final String[] kimlikler = yonetici.getCameraIdList();
            if (kimlikler == null || kimlikler.length == 0) {
                sonHata = "Cihazda kamera yok";
                return;
            }
            String sec = null;
            for (String id : kimlikler) {
                Integer yf = yonetici.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                if (yf != null && yf == CameraCharacteristics.LENS_FACING_FRONT) {
                    sec = id;
                    break;
                }
            }
            if (sec == null) sec = kimlikler[0];
            final CameraCharacteristics ch = yonetici.getCameraCharacteristics(sec);
            Integer yf = ch.get(CameraCharacteristics.LENS_FACING);
            onKamera = yf != null && yf == CameraCharacteristics.LENS_FACING_FRONT;
            Integer derece = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            yon = derece == null ? 0 : ((derece % 360) + 360) % 360;
            // PiP okuyucu: kameranın desteklediği çıkış boyutlarından küçük bir tanesi
            int pw = 320;
            int ph = Math.max(160, Math.round(320f * h / Math.max(1, w)));
            try {
                StreamConfigurationMap hm = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size[] cikislar = hm == null ? null : hm.getOutputSizes(ImageFormat.YUV_420_888);
                if (cikislar != null && cikislar.length > 0) {
                    Size en = null;
                    long fark = Long.MAX_VALUE;
                    for (Size s : cikislar) {
                        if (s.getWidth() > 480) continue;
                        long d = Math.abs((long) s.getWidth() * s.getHeight() - (long) pw * ph);
                        if (d < fark) {
                            fark = d;
                            en = s;
                        }
                    }
                    if (en == null) {
                        en = cikislar[0];
                        for (Size s : cikislar) if (s.getWidth() < en.getWidth()) en = s;
                    }
                    pw = en.getWidth();
                    ph = en.getHeight();
                }
            } catch (Throwable ignored) {
            }
            // PiP kareleri AYRI iş parçacığında işlenir: JPEG sıkıştırma kameranın
            // komut işleyicisini (isleyici) bloke edip akışı dondurmasın.
            if (pipIp == null) {
                pipIp = new HandlerThread("muhur-kam-pip");
                pipIp.start();
                pipIsleyici = new Handler(pipIp.getLooper());
            }
            final Handler pipH = pipIsleyici;
            final ImageReader pip = ImageReader.newInstance(pw, ph, ImageFormat.YUV_420_888, 2);
            pipGenislik = pw;
            pipYukseklik = ph;
            pipOkuyucu = pip;
            pip.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader reader) {
                    Image im = null;
                    try {
                        im = reader.acquireLatestImage();
                        if (im == null) return;
                        long simdi = System.currentTimeMillis();
                        if (simdi - sonPip < 380) return;
                        // Önceki kare hâlâ işleniyorsa atla (birikme olmasın)
                        if (!pipMesgul.compareAndSet(false, true)) return;
                        sonPip = simdi;
                        PipDinleyici d = pipDinleyici;
                        if (d == null) {
                            pipMesgul.set(false);
                            return;
                        }
                        byte[] nv = Yuv.nv21(im, pipGenislik, pipYukseklik);
                        YuvImage yuv = new YuvImage(nv, ImageFormat.NV21, pipGenislik, pipYukseklik, null);
                        ByteArrayOutputStream bo = new ByteArrayOutputStream(16384);
                        yuv.compressToJpeg(new Rect(0, 0, pipGenislik, pipYukseklik), 45, bo);
                        byte[] jpeg = bo.toByteArray();
                        pipMesgul.set(false);
                        if (jpeg.length > 0) d.kare(jpeg, yon);
                    } catch (Throwable ignored) {
                        pipMesgul.set(false);
                    } finally {
                        if (im != null) {
                            try {
                                im.close();
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
            }, pipH);

            final Surface pipYuzey = pip.getSurface();
            yonetici.openCamera(sec, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(final CameraDevice c) {
                    cihaz = c;
                    try {
                        final java.util.List<Surface> hedefler = new java.util.ArrayList<>();
                        hedefler.add(kodlayiciYuzeyi);
                        if (pipYuzey != null) hedefler.add(pipYuzey);
                        oturumKur(c, hedefler, kodlayiciYuzeyi, pipYuzey, ch, fpsHedef, w, h, true);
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

    private static void oturumKur(final CameraDevice c, final java.util.List<Surface> hedefler,
                                  final Surface kodlayiciYuzeyi, final Surface pipYuzey,
                                  final CameraCharacteristics ch, final int fpsHedef,
                                  final int w, final int h, final boolean pipDenemesi) {
        try {
            c.createCaptureSession(hedefler,
                                new CameraCaptureSession.StateCallback() {
                                    @Override
                                    public void onConfigured(CameraCaptureSession s) {
                                        oturum = s;
                                        try {
                                            CaptureRequest.Builder b =
                                                    c.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                                            b.addTarget(kodlayiciYuzeyi);
                                            if (pipYuzey != null) b.addTarget(pipYuzey);
                                            try {
                                                b.set(CaptureRequest.CONTROL_MODE,
                                                        CaptureRequest.CONTROL_MODE_AUTO);
                                            } catch (Throwable ignored) {
                                            }
                                            try {
                                                Range<Integer> ar = fpsAraligi(ch, fpsHedef);
                                                if (ar != null) {
                                                    b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, ar);
                                                }
                                            } catch (Throwable ignored) {
                                            }
                                            try {
                                                b.set(CaptureRequest.CONTROL_AF_MODE,
                                                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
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
                                        if (pipDenemesi) {
                                            // PiP akışı sığmadı: yalnız kodlayıcı yüzeyiyle dene
                                            try {
                                                java.util.List<Surface> tek = new java.util.ArrayList<>();
                                                tek.add(kodlayiciYuzeyi);
                                                oturumKur(c, tek, kodlayiciYuzeyi, null, ch, fpsHedef, w, h, false);
                                                return;
                                            } catch (Throwable ignored) {
                                            }
                                        }
                                        sonHata = "Kamera oturumu kurulamadı (" + w + "×" + h + ")";
                                    }
                                }, isleyici);
        } catch (Throwable e) {
            sonHata = "Kamera oturumu başlatılamadı: " + e.getMessage();
        }
    }

    private static Range<Integer> fpsAraligi(CameraCharacteristics ch, int hedef) {
        try {
            Range<Integer>[] araliklar =
                    ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            if (araliklar == null) return null;
            Range<Integer> en = null;
            int enIyi = 0;
            for (Range<Integer> r : araliklar) {
                if (r == null) continue;
                int ust = r.getUpper();
                if (ust > hedef) continue;
                boolean sabit = r.getLower().equals(ust);
                if (en == null || ust > enIyi
                        || (ust == enIyi && sabit && !en.getLower().equals(en.getUpper()))) {
                    en = r;
                    enIyi = ust;
                }
            }
            return en;
        } catch (Throwable t) {
            return null;
        }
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
            if (pipOkuyucu != null) pipOkuyucu.close();
        } catch (Throwable ignored) {
        }
        pipOkuyucu = null;
    }

    public static synchronized void durdur() {
        pipDinleyici = null;
        acik = false;
        final Handler h = isleyici;
        final HandlerThread t = ip;
        isleyici = null;
        ip = null;
        pipMesgul.set(false);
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
        if (t != null) t.quitSafely();
        final HandlerThread ph = pipIp;
        pipIp = null;
        pipIsleyici = null;
        if (ph != null) ph.quitSafely();
    }
}
