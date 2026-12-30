package dev.obrix.muhur;

import android.media.Image;

import java.nio.ByteBuffer;

/** YUV_420_888 → NV21 dönüşümü (satır dolgusu / piksel adımı dikkate alınır, toplu okuma). */
public final class Yuv {
    private Yuv() {
    }

    public static byte[] nv21(Image im, int w, int h) {
        Image.Plane[] pl = im.getPlanes();
        byte[] out = new byte[w * h * 3 / 2];
        ByteBuffer yb = pl[0].getBuffer();
        int ys = pl[0].getRowStride();
        int yp = pl[0].getPixelStride();
        int pos = 0;
        if (yp == 1) {
            byte[] ya = new byte[w * h];
            try {
                yb.position(0);
                if (ys == w) {
                    yb.get(ya, 0, w * h);
                } else {
                    for (int row = 0; row < h; row++) {
                        yb.position(row * ys);
                        yb.get(ya, row * w, w);
                    }
                }
                System.arraycopy(ya, 0, out, 0, w * h);
                pos = w * h;
            } catch (Throwable t) {
                pos = 0;
                for (int row = 0; row < h; row++) {
                    int bas = row * ys;
                    for (int col = 0; col < w; col++) out[pos++] = yb.get(bas + col);
                }
            }
        } else {
            for (int row = 0; row < h; row++) {
                int bas = row * ys;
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
        byte[] ua = new byte[Math.max(us * ch, cw * up)];
        byte[] va = new byte[Math.max(vs * ch, cw * vp)];
        try {
            ub.position(0);
            ub.get(ua, 0, Math.min(ua.length, ub.capacity()));
            vb.position(0);
            vb.get(va, 0, Math.min(va.length, vb.capacity()));
            for (int row = 0; row < ch; row++) {
                int uo = row * us;
                int vo = row * vs;
                for (int col = 0; col < cw; col++) {
                    out[pos++] = va[vo + col * vp];
                    out[pos++] = ua[uo + col * up];
                }
            }
        } catch (Throwable t) {
            for (int row = 0; row < ch; row++) {
                for (int col = 0; col < cw; col++) {
                    out[pos++] = vb.get(row * vs + col * vp);
                    out[pos++] = ub.get(row * us + col * up);
                }
            }
        }
        return out;
    }
}
