package dev.obrix.muhur;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Bundle;
import android.view.Surface;

import java.nio.ByteBuffer;

/**
 * H.264 (AVC) donanım kodlayıcı — MediaCodec Surface girdisi.
 *
 * Kamera görüntüsü doğrudan kodlayıcının Surface'ine akar (kopyalama yok).
 * Her çıktı bir erişim birimidir (Annex-B). SPS/PPS (codec config) saklanır ve
 * her anahtar kareden (IDR) önce eklenir; alıcı geç katılsa bile akışı çözebilir.
 */
public final class AvcGonderici {
    public interface Dinleyici {
        void au(byte[] veri, boolean idr, long seq);

        void hata(String mesaj);
    }

    private MediaCodec kod;
    private Surface yuzey;
    private volatile boolean calisiyor;
    private Thread isci;
    private byte[] csd;
    private long seq;
    private final Dinleyici dinleyici;
    private volatile String hataMesaji = "";

    public AvcGonderici(Dinleyici dinleyici) {
        this.dinleyici = dinleyici;
    }

    /**
     * Donanım kodlayıcının desteklediği en iyi (w,h,fps): istenen çözünürlük/kare hızı
     * desteklenmiyorsa fps'i (60→30) ve gerekirse çözünürlüğü (1080p→720p→480p) düşürür.
     * @return {genislik, yukseklik, fps} ya da null (kodlayıcı yok)
     */
    public static int[] uygunHedef(int w, int h, int fps) {
        try {
            android.media.MediaCodecList liste =
                    new android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS);
            for (android.media.MediaCodecInfo info : liste.getCodecInfos()) {
                if (!info.isEncoder()) continue;
                for (String tur : info.getSupportedTypes()) {
                    if (!"video/avc".equalsIgnoreCase(tur)) continue;
                    try {
                        android.media.MediaCodecInfo.VideoCapabilities vc =
                                info.getCapabilitiesForType(tur).getVideoCapabilities();
                        int[] boyutlar = {w, h, 1280, 720, 854, 480};
                        int[] fpsler = {fps, 60, 30, 15};
                        int[] sonuc = new int[]{w, h, 30};
                        for (int i = 0; i < boyutlar.length; i += 2) {
                            int cw = boyutlar[i];
                            int ch = boyutlar[i + 1];
                            for (int f : fpsler) {
                                if (f > fps) continue;
                                try {
                                    if (vc.areSizeAndRateSupported(cw, ch, f)) {
                                        return new int[]{cw, ch, f};
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                        return sonuc;
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public String sonHata() {
        return hataMesaji;
    }

    /** Kodlayıcıyı başlatır ve kamera için girdi Surface'ini döndürür (null = başarısız). */
    public Surface basla(int w, int h, int fps, int bitrate) {
        try {
            MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, h);
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            f.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            f.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
            try {
                f.setInteger(MediaFormat.KEY_BITRATE_MODE,
                        android.media.MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
            } catch (Throwable ignored) {
            }
            try {
                f.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000L / Math.max(1, fps));
            } catch (Throwable ignored) {
            }
            kod = MediaCodec.createEncoderByType("video/avc");
            kod.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            yuzey = kod.createInputSurface();
            kod.start();
            calisiyor = true;
            isci = new Thread(this::dongu, "avc-kod");
            isci.setDaemon(true);
            isci.start();
            return yuzey;
        } catch (Throwable t) {
            hataMesaji = "Kodlayıcı açılamadı: " + t.getMessage();
            durdur();
            return null;
        }
    }

    /** Bir sonraki kareyi anahtar kare (IDR) olarak kodlamasını ister. */
    public void idrIste() {
        MediaCodec k = kod;
        if (k == null) return;
        try {
            Bundle b = new Bundle();
            b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
            k.setParameters(b);
        } catch (Throwable ignored) {
        }
    }

    private void dongu() {
        MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
        while (calisiyor) {
            try {
                MediaCodec k = kod;
                if (k == null) return;
                int i = k.dequeueOutputBuffer(bi, 10_000);
                if (i == MediaCodec.INFO_TRY_AGAIN_LATER) continue;
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue;
                if (i < 0) continue;
                if (bi.size > 0) {
                    ByteBuffer b = k.getOutputBuffer(i);
                    if (b != null) {
                        byte[] veri = new byte[bi.size];
                        b.position(bi.offset);
                        b.get(veri, 0, bi.size);
                        boolean ayar = (bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                        if (ayar) {
                            csd = veri;
                        } else {
                            boolean idr = (bi.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                            byte[] au;
                            if (idr && csd != null && csd.length > 0) {
                                au = new byte[csd.length + veri.length];
                                System.arraycopy(csd, 0, au, 0, csd.length);
                                System.arraycopy(veri, 0, au, csd.length, veri.length);
                            } else {
                                au = veri;
                            }
                            seq++;
                            try {
                                dinleyici.au(au, idr, seq);
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
                k.releaseOutputBuffer(i, false);
            } catch (Throwable t) {
                if (calisiyor) {
                    hataMesaji = "Kodlama hatası: " + t.getMessage();
                    try {
                        dinleyici.hata(hataMesaji);
                    } catch (Throwable ignored) {
                    }
                }
                return;
            }
        }
    }

    public void durdur() {
        calisiyor = false;
        MediaCodec k = kod;
        kod = null;
        try {
            if (k != null) {
                try {
                    k.stop();
                } catch (Throwable ignored) {
                }
                try {
                    k.release();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            if (yuzey != null) yuzey.release();
        } catch (Throwable ignored) {
        }
        yuzey = null;
    }
}
