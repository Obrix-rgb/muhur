# Mühür

**Sunucusuz, hesapsız, uçtan uca şifreli Android mesajlaşma uygulaması.**

Mühür'de sunucu, hesap veritabanı, e-posta, telefon numarası, mağaza veya bulut yoktur.
Hesap cihazda doğar (takma ad + hesap anahtarı), mesajlar Tor (.onion) üzerinden eşten eşe,
uçtan uca şifreli gider. Arama sinyalleşmesi Tor'dan, ses/görüntü doğrudan UDP (+STUN) ile
eşten eşe akar; her paket ayrıca AES-256-GCM ile şifrelenir.

## Hesap modeli

| | |
|---|---|
| Takma ad | Serbest etiket (tekil değil, değiştirilebilir) |
| Hesap numarası | **11 hane**, açık anahtardan türetilir: `sha256("muhur-hesap-no\|" + pub)` → 9 hane + TCKN tarzı 2 denetim hane |
| Hesap anahtarı | **50 karakter** (30 bayt / 240 bit tohum, base32, 10×5 grup + 2 denetim harfi). Özel anahtar doğrudan tohumdan türetilir → aynı anahtar her cihazda aynı hesabı açar |
| Kripto | P-256 ECDH + HKDF + AES-256-GCM; mesaj başına zincir anahtarı |

## Özellikler

- **Tor** gömülüdür (libtor.so), girişte kendiliğinden başlar; her cihaz kendi `.onion` gizli
  servisini kendisi barındırır.
- **Kişi ekleme**: davet kodu veya QR (`MHR1|…`), karşıda mesaj isteği → kabul edilince yazışma.
- **Gruplar** (Fluxer/Discord tarzı düzen): sol sunucu rayı + yan sütun, metin kanalları,
  üye listesi/davet, sesli oda girişi.
- **Sesli / görüntülü arama**: sinyalleşme Tor'dan, medya UDP + STUN deliklama ile doğrudan.
- **Grup daveti (QR / kod)**: grup ayarlarından üretilen `MHRG1…` kodu ya da QR okutulunca
  onay beklemeden doğrudan gruba katılınır (kanallar, üyeler ve bağlantı adresleri kodun içinde).
- **Görüntülü arama ekranı**: karşı taraf tam ekran, kendi kameran sağ üstte küçük pencerede;
  kareler Camera2 + ImageReader ile alınır, UDP'de XOR eşlikli parçalarla gider.
- **QR**: üretme (kendi ISO/IEC 18004 kodlayıcımız, `app/assets/ui/qr.js`) ve kamera ile okuma
  (ZXing core 3.5.3, Apache-2.0).
- **Davet kartı**: QR'lı PNG kart; paylaş veya galeriye kaydet.
- **Görüntülü arama**: **Ayarlar → Görüntülü arama kalitesi**'nden 1080p / 720p / 480p ve
  60 / 30 fps seçilir (varsayılan 720p · 30 fps). JPEG kalitesi bant genişliğine göre
  kendiliğinden ayarlanır (30 fps'te hedef 40 KB, 60 fps'te 28 KB/kare; kalite 10–70).
  Kare hızı cihazın desteklediği en yakın AE aralığına oturur; yön paket başlığında taşınır.
- **Otomatik kapanma**: uygulamadan çıktıktan 15 dakika sonra kendini kapatır (arama biter,
  Tor ve dinleme servisi durur, görev kaldırılır).
- **Güncelleme**: GitHub Releases (`releases/latest`) denetlenir; yeni sürüm varsa uygulama
  güncellenmeden kullanılamaz (engelleyici ekran + "İndir ve kur").

## Derleme

Gradle yoktur: `aapt2` + `javac` (17) + D8 (`r8.jar`) + `zipalign` + `apksigner`.

```sh
ANDROID_JAR_PATH=/yol/android-34/android.jar R8_JAR=/yol/r8.jar ./build.sh
# çıktı: ../Muhur-<sürüm>.apk
```

İmza anahtarı depoda yoktur (`keys/` `.gitignore` içinde); `build.sh` yoksa `keys/muhur.jks`
üretir. Aramalar için `app/src/main/jniLibs/{arm64-v8a,armeabi-v7a}/libtor.so` gerekir.

## Testler

```sh
node tools/ui_test.js                       # arayüz duman testi (mini DOM, 36 assert)
node tools/qr_test.js && \
  javac -cp app/libs/zxing-core-3.5.3.jar -d yap/testqr tools/TestQr.java && \
  java -cp yap/testqr:app/libs/zxing-core-3.5.3.jar TestQr yap/qr-test   # QR gidiş-dönüş (19)
javac -d yap/test app/src/dev/obrix/muhur/{Hesap,Kripto,Kimlik}.java tools/TestHesap.java && \
  java -cp yap/test dev.obrix.muhur.TestHesap                           # hesap no/anahtar (23)
```

## Lisans

AGPL-3.0-or-later — bkz. [LICENSE](LICENSE). Telif, kaynak ve uyarlama notları: [TELIF.md](TELIF.md).
