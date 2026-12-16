import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.google.zxing.qrcode.decoder.Version;

/**
 * QR blok tablosunu ZXing'in Version sınıfından okuyup JS sabiti üretir.
 * Yalnızca QR standardındaki sayılar aktarılır (kod kopyalanmaz).
 *   javac -cp app/libs/zxing-core-3.5.3.jar -d yap/tablo tools/QrTablo.java
 *   java -cp yap/tablo:app/libs/zxing-core-3.5.3.jar QrTablo > app/assets/ui/qr-tablo.js
 */
public class QrTablo {
    public static void main(String[] a) {
        ErrorCorrectionLevel[] seviyeler = {ErrorCorrectionLevel.L, ErrorCorrectionLevel.M,
                ErrorCorrectionLevel.Q, ErrorCorrectionLevel.H};
        StringBuilder sb = new StringBuilder();
        sb.append("/* QR blok yapi ve hizalama tablolari - QR standardi (ISO/IEC 18004) sayilari.\n");
        sb.append("   Uretim: tools/QrTablo.java (ZXing core Version tablosundan okunur). */\n");
        sb.append("window.QR_TABLO = {\n");
        for (int v = 1; v <= 40; v++) {
            Version ver = Version.getVersionForNumber(v);
            sb.append("  ").append(v).append(": {h:[");
            int[] hiza = ver.getAlignmentPatternCenters();
            for (int i = 0; i < hiza.length; i++) {
                if (i > 0) sb.append(",");
                sb.append(hiza[i]);
            }
            sb.append("],b:[");
            for (int s = 0; s < seviyeler.length; s++) {
                Version.ECBlocks eb = ver.getECBlocksForLevel(seviyeler[s]);
                sb.append("[").append(eb.getECCodewordsPerBlock()).append(",[");
                Version.ECB[] bl = eb.getECBlocks();
                for (int i = 0; i < bl.length; i++) {
                    if (i > 0) sb.append(",");
                    sb.append("[").append(bl[i].getCount()).append(",").append(bl[i].getDataCodewords()).append("]");
                }
                sb.append("]]");
                if (s < seviyeler.length - 1) sb.append(",");
            }
            sb.append("]}");
            if (v < 40) sb.append(",");
            sb.append("\n");
        }
        sb.append("};\n");
        System.out.print(sb);
    }
}
