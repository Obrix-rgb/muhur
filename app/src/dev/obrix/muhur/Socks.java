package dev.obrix.muhur;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Socks {
    public static final int ORBOT_SOCKS = 9050;
    public static final int TOR_SOCKS = 9151;
    private static volatile int zorlaProxy;

    private Socks() {
    }

    public static void proxyPortuAyarla(int i) {
        zorlaProxy = i;
    }

    public static boolean onionMu(String str) {
        return str != null && str.toLowerCase().endsWith(".onion");
    }

    public static boolean portAcik(int i) {
        try {
            Socket socket = new Socket();
            try {
                socket.connect(new InetSocketAddress("127.0.0.1", i), 700);
                socket.close();
                return true;
            } finally {
            }
        } catch (Exception unused) {
            return false;
        }
    }

    public static Socket ac(String str, int i, int i2) throws IOException {
        int i3;
        if (zorlaProxy > 0) {
            i3 = zorlaProxy;
        } else {
            i3 = TOR_SOCKS;
            if (!portAcik(TOR_SOCKS)) {
                i3 = ORBOT_SOCKS;
                if (!portAcik(ORBOT_SOCKS)) {
                    i3 = -1;
                }
            }
        }
        if (i3 < 0) {
            throw new IOException("Tor SOCKS bulunamadı (Tor kapalı)");
        }
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress("127.0.0.1", i3), Math.max(2000, i2));
            socket.setSoTimeout(Math.max(5000, i2));
            socket.setTcpNoDelay(true);
            OutputStream outputStream = socket.getOutputStream();
            InputStream inputStream = socket.getInputStream();
            outputStream.write(new byte[]{5, 1, 0});
            outputStream.flush();
            byte[] oku = oku(inputStream, 2);
            if (oku[0] != 5 || oku[1] != 0) {
                throw new IOException("SOCKS el sıkışma reddi");
            }
            byte[] bytes = str.getBytes(StandardCharsets.UTF_8);
            if (bytes.length > 255) {
                throw new IOException("adres çok uzun");
            }
            byte[] bArr = new byte[bytes.length + 7];
            bArr[0] = 5;
            bArr[1] = 1;
            bArr[2] = 0;
            bArr[3] = 3;
            bArr[4] = (byte) bytes.length;
            System.arraycopy(bytes, 0, bArr, 5, bytes.length);
            bArr[bytes.length + 5] = (byte) (i >> 8);
            bArr[bytes.length + 6] = (byte) i;
            outputStream.write(bArr);
            outputStream.flush();
            byte[] oku2 = oku(inputStream, 4);
            if (oku2[0] != 5) {
                throw new IOException("SOCKS sürüm hatası");
            }
            if (oku2[1] != 0) {
                throw new IOException("SOCKS bağlantı reddi (kod " + ((int) oku2[1]) + ")");
            }
            byte b = oku2[3];
            if (b == 1) {
                oku(inputStream, 4);
            } else if (b == 3) {
                oku(inputStream, oku(inputStream, 1)[0] & 255);
            } else if (b == 4) {
                oku(inputStream, 16);
            } else {
                throw new IOException("SOCKS adres türü bilinmiyor");
            }
            oku(inputStream, 2);
            socket.setSoTimeout(0);
            return socket;
        } catch (IOException e) {
            try {
                socket.close();
            } catch (IOException unused) {
            }
            throw e;
        }
    }

    private static byte[] oku(InputStream inputStream, int i) throws IOException {
        byte[] bArr = new byte[i];
        int i2 = 0;
        while (i2 < i) {
            int read = inputStream.read(bArr, i2, i - i2);
            if (read < 0) {
                throw new IOException("SOCKS bağlantısı kapandı");
            }
            i2 += read;
        }
        return bArr;
    }
}
