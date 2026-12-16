import com.google.zxing.BinaryBitmap;
import com.google.zxing.LuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.List;

/**
 * QR gidiş-dönüş testi: tools/qr_test.js'in ürettiği matrisleri resme çevirip ZXing ile çözer.
 *   javac -cp app/libs/zxing-core-3.5.3.jar -d yap/testqr tools/TestQr.java
 *   java  -cp yap/testqr:app/libs/zxing-core-3.5.3.jar TestQr yap/qr-test
 */
public class TestQr {
    static final class Gri extends LuminanceSource {
        private final byte[] veri;

        Gri(byte[] veri, int g, int y) {
            super(g, y);
            this.veri = veri;
        }

        @Override
        public byte[] getRow(int satir, byte[] hedef) {
            int g = getWidth();
            if (hedef == null || hedef.length < g) hedef = new byte[g];
            System.arraycopy(veri, satir * g, hedef, 0, g);
            return hedef;
        }

        @Override
        public byte[] getMatrix() {
            return veri;
        }
    }

    public static void main(String[] a) throws Exception {
        File dizin = new File(a.length > 0 ? a[0] : "yap/qr-test");
        List<String> liste = Files.readAllLines(new File(dizin, "liste.txt").toPath(), StandardCharsets.UTF_8);
        int gecen = 0, kalan = 0;
        for (String satir : liste) {
            satir = satir.trim();
            if (satir.isEmpty()) continue;
            String[] p = satir.split(" ", 2);
            String beklenen = p.length > 1 && !p[1].isEmpty()
                    ? new String(Base64.getDecoder().decode(p[1]), StandardCharsets.UTF_8) : "";
            List<String> m = Files.readAllLines(new File(dizin, p[0]).toPath(), StandardCharsets.UTF_8);
            int boyut = Integer.parseInt(m.get(0).trim());
            int olcek = 4, sessiz = 4;
            int kenar = (boyut + 2 * sessiz) * olcek;
            byte[] gri = new byte[kenar * kenar];
            for (int i = 0; i < gri.length; i++) gri[i] = (byte) 255;
            for (int y = 0; y < boyut; y++) {
                String s = m.get(y + 1);
                for (int x = 0; x < boyut; x++) {
                    if (s.charAt(x) != '1') continue;
                    for (int dy = 0; dy < olcek; dy++) {
                        for (int dx = 0; dx < olcek; dx++) {
                            int px = (x + sessiz) * olcek + dx;
                            int py = (y + sessiz) * olcek + dy;
                            gri[py * kenar + px] = 0;
                        }
                    }
                }
            }
            String bulunan;
            try {
                Result r = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new Gri(gri, kenar, kenar))));
                bulunan = r.getText();
            } catch (Exception e) {
                bulunan = null;
            }
            boolean esit = beklenen.equals(bulunan);
            if (esit) gecen++; else kalan++;
            System.out.println((esit ? "  gecti: " : "  KALDI: ") + p[0] + " boyut=" + boyut
                    + " uzunluk=" + beklenen.length() + (esit ? "" : " bulunan=" + (bulunan == null ? "YOK" : "farkli")));
        }
        System.out.println("SONUC: " + gecen + " gecti, " + kalan + " kaldi");
        if (kalan > 0) System.exit(1);
    }
}
