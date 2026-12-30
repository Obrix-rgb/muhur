package dev.obrix.muhur;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/* loaded from: /home/agora/work/apk/classes.dex */
public final class Kasa {
    private static final String ALIAS = "obrix-oturum";
    private static final String AYAR = "oto_anahtar";

    private Kasa() {
    }

    private static KeyStore ks() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        return keyStore;
    }

    private static SecretKey anahtar() throws Exception {
        KeyStore ks = ks();
        if (ks.containsAlias(ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
        }
        KeyGenerator keyGenerator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
        keyGenerator.init(new KeyGenParameterSpec.Builder(ALIAS, 3).setBlockModes("GCM").setEncryptionPaddings("NoPadding").setKeySize(256).setUserAuthenticationRequired(false).build());
        return keyGenerator.generateKey();
    }

    public static boolean varMi(Context context) {
        try {
            if (ks().containsAlias(ALIAS)) {
                return Cekirdek.al(context).depo.ayar(AYAR, "").length() > 20;
            }
            return false;
        } catch (Exception unused) {
            return false;
        }
    }

    public static boolean sakla(Context context, byte[] bArr) {
        // 2.5.2: keystore geçici hataları (cihaz kilidi/boot sonrası) için birkaç deneme.
        for (int deneme = 0; deneme < 3; deneme++) {
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(1, anahtar());
                byte[] doFinal = cipher.doFinal(bArr);
                byte[] iv = cipher.getIV();
                byte[] bArr2 = new byte[iv.length + doFinal.length];
                System.arraycopy(iv, 0, bArr2, 0, iv.length);
                System.arraycopy(doFinal, 0, bArr2, iv.length, doFinal.length);
                Cekirdek.al(context).depo.ayarYaz(AYAR, Kripto.b64(bArr2));
                return true;
            } catch (Exception unused) {
                try {
                    Thread.sleep(200L * (deneme + 1));
                } catch (InterruptedException e) {
                    break;
                }
            }
        }
        return false;
    }

    public static byte[] coz(Context context) {
        try {
            String ayar = Cekirdek.al(context).depo.ayar(AYAR, "");
            if (ayar.length() < 20) {
                return null;
            }
            byte[] b64c = Kripto.b64c(ayar);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(2, anahtar(), new GCMParameterSpec(128, b64c, 0, 12));
            return cipher.doFinal(b64c, 12, b64c.length - 12);
        } catch (Exception unused) {
            return null;
        }
    }

    public static void sil(Context context) {
        try {
            Cekirdek.al(context).depo.ayarYaz(AYAR, "");
        } catch (Exception unused) {
        }
        try {
            KeyStore ks = ks();
            if (ks.containsAlias(ALIAS)) {
                ks.deleteEntry(ALIAS);
            }
        } catch (Exception unused2) {
        }
    }
}
