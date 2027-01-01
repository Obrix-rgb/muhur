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
| Kripto | P-256 ECDH + HKDF + AES-256-GCM; oturum başına **geçici (ephemeral)** anahtar → ileri gizlilik; mesaj başına zincir anahtarı + AAD; **oturum içi DH ratchet** (64 çerçeve / 300 sn, şifreli tür 3 çerçeve) → sınırlı post-compromise güvenlik |

## Özellikler

- **Tor** gömülüdür (libtor.so), girişte kendiliğinden başlar; her cihaz kendi `.onion` gizli
  servisini kendisi barındırır.
- **Kişi ekleme**: davet kodu veya QR (`MHR1|…`), karşıda mesaj isteği → kabul edilince yazışma.
- **Gruplar** (Fluxer/Discord tarzı düzen): sol sunucu rayı + yan sütun, metin kanalları,
  üye listesi/davet, sesli oda girişi.
- **Sesli / görüntülü arama**: sinyalleşme Tor'dan, medya UDP + STUN deliklama ile doğrudan.
- **Sesli oda (çok katılımcılı)**: gruptaki her üyeyle ayrı, uçtan uca şifreli mesh ses kanalları
  (çift anahtarı ECDH(kimlik) + oda anahtarı ile türetilir). Odayı başlatan davet gönderir; katılanlar birbirine
  aday adreslerini iletir.
- **Arama geçmişi**: gelen/giden, sesli/görüntülü, süre ve sonuç kaydı (Ayarlar değil —
  Mesajlar yan sütunu → 🕘 Arama geçmişi).
- **Bildirimler**: uygulama **ekranda açıkken mesaj bildirimi / mesaj isteği / grup daveti bildirimi
  gösterilmez** (sohbet zaten önünde); arka plandayken veya kapalıyken gelir. İçerik yazılmaz:
  "Kartal · 3 yeni mesaj".
- **Grup yönetimi**: grubu kuran üye, üyeleri atabilir ya da yasaklayabilir (yasaklı üye
  QR/kodla geri giremez). Ayrıca bir üyeyi **15 dakikalık geçici susturmaya** alabilir
  (süre boyunca mesaj/dosya yazamaz; üyelere sinyalle dağıtılır, kurucu süreyi erken kaldırabilir).
  Yönetici, gruptaki **diğer üyelerin mesajlarını da her zaman herkesten silebilir** (imzalı).
- **Mesaj bilgisi**: kendi (giden) mesajına uzun bas → **ⓘ Bilgi** → kimler gördü / kimler
  görmedi (ad listesi + sayaç).
- **Bağlantılar**: mesajdaki `http(s)://` / `www.` adresleri altı çizili bağlantı olur; dokununca
  tarayıcıda açılır (köprü yalnız http/https kabul eder). Uzun basınca sistem metin seçimi kapalıdır.
- **Yöneticinin sildiği mesaj**: "🚫 Yönetici tarafından silindi" olarak görünür (gönderenin kendi
  silmesi "Bu mesaj silindi").
- **Yeni üyeye geçmiş**: gruba sonradan katılan üyeye, görünür kanalların son 100 metin mesajı
  `grup_gecmis` sinyaliyle aktarılır (mesajlarından haberdar olur).
- **Okundu/okunmamış kanal başına**: her kanal ve dal kendi okunmamış sayacını taşır; “genel”
  kanalı açmak diğer kanal/dalların sayacını sıfırlamaz.
- **Kanal / dal / grup silme (yönetici)**: sohbet menüsünden (🗑 Bu kanalı sil / Bu dalı sil /
  Grubu herkes için sil) ya da Kanal izinleri panelindeki 🗑 düğmesiyle. Silinen kanalın/dalın
  mesajları, medyaları ve kaydı **herkesin cihazından** silinir (`grup_kanal_sil` sinyali).
  Yönetici grubu silerse (`grup_sil`) üyeler otomatik gruptan atılır, grup ve verileri herkesten
  silinir. “Genel” kanal silinemez. İki sinyal de yalnız imzalı kurucudan kabul edilir.
- **Kanal içi dallar (thread)**: bir kanalın içinde ayrı alt başlık açılır (`↳ dal ekle`).
  Dalı **yalnız grup yöneticisi** açar; dalın görünürlük/yazma izni kayıtlı değilse **üst kanaldan
  devralınır**. Dalın mesajları kendi akar, yan sütunda kanalın altında girintili görünür
  (başlık: `# duyuru › dal-adı`). Yeni `grup_dal` sinyali de yalnız kurucudan gelirse kabul edilir.
- **NSFW (18+) işareti**: grup ya da kanal (ör. “18+”, “uygunsuz”) olarak işaretlenebilir
  (sohbet başlığı ⋮ → 🔞). İşaretli kanala/gruba girince **18+ uyarısı** çıkar; kabul etmeden içerik
  bulanık kalır. Uyarıda “Bu kanal/grup için uyarıyı bir daha gösterme” kutusu vardır (onay
  `localStorage`'da tutulur). Yalnız grup yöneticisi işaretleyebilir; `grup_nsfw` ve
  `grup_kanal_izin` (nsfw alanı) sinyalleriyle üyelere yayılır; dal, üst kanalın işaretini devralır.
  Yan sütunda/başlıkta 🔞 görünür.
- **Grup fotoğrafı (yönetici)**: sohbet başlığı ⋮ → 🖼 Grup fotoğrafı (ve "Kaldır"). Seçilen görsel
  200×200 JPEG'e küçültülüp `data:image/jpeg;base64,…` olarak saklanır, imzalı `grup_resim` sinyaliyle
  üyelere yayılır; ray simgesinde, yan sütun başlığında ve sohbet başlığında görünür. Yeni katılan
  üyeye onay (`grup_katil_onay`) ile birlikte gelir. Yalnız grup yöneticisi değiştirebilir.
- **Kanal izinleri (yönetici)**: her kanal için görünürlük (herkes / yalnız yönetici / seçili üyeler)
  ve yazma izni ayrı ayrı ayarlanır; değişiklikler gruptaki herkese yayınlanır, yetkisiz yazılan
  mesajlar karşı tarafta kabul edilmez. Görünmeyen kanallar yan sütunda hiç görünmez.
- **Üye panelinde davet**: davet edilebilecek kişi satırına **dokunmak yalnız profili açar**;
  davet göndermek için satırdaki **＋ Davet** düğmesine basmak gerekir. Gönderilen davetler
  üyeler listesinde "davet gönderildi" olarak görünür ve yanındaki **↩️ Geri al** ile geri alınır
  (`grupDavetGeriAl` → davetlinin isteği silinir, `grup_davet_iptal` gider). Üye daveti de artık
  yalnız grup yöneticisine açık.
- **Kullanıcı profili**: üyeye/kişiye dokununca takma ad, 11 haneli hesap numarası, çevrimiçi
  durumu ve ortak gruplar; oradan mesaj gönderme, sesli/görüntülü arama ve (yönetici isen)
  susturma/atma/banlama.
- **Mesaj düzenleme (5 dk)**: kendi metin mesajını 5 dakika içinde düzenleyebilirsin; eski hâller
  "düzenlendi" etiketine dokununca tarih/saatleriyle görülür. Değişiklik karşı tarafa `msg_duzenle`
  sinyaliyle gider. **Herkesten sil** de gönderen için 5 dakika ile sınırlı (DM ve grup); süre
  geçince yalnız "Benden sil" kalır. **Grup yöneticisi** herhangi bir mesajı süresiz herkesten
  silebilir.
- **Medya gönderimi (WhatsApp usulü)**: fotoğraf/video/dosya seçilince hemen gitmez; önizleme
  çubuğunda bekler, istediğin yazıyı ekleyip (ya da boş) gönderirsin. Yazı da iletilir.
- **GIF**: yazı çubuğundaki **GIF** düğmesi klavyedeki (Gboard) GIF/çıkartma seçicisini açar;
  seçilen GIF görsel olarak gönderilir.
- **Okundu/ulaştı**: ✓ gönderildi · ✓✓ ulaştı · mavi ✓✓ okundu; her mesajın altında tarih + saat.
- **Arama küçültme**: görüntülü/sesli aramada "▾ Küçült" ile uygulamada dolaşılabilir; üstteki
  çubuktan geri dönülür. Arama ön plan servisiyle (camera+microphone) arka planda sürer.
- **Otomatik kapanma**: Ayarlar → Otomatik kapanma (5/15/30/60 dk / Kapalı). AlarmManager ile
  çalışır (ekran kapalıyken de işler); arka planda arama sürerken kapatmaz.
- **Gruba katılma onayı**: QR/kod ile katılmak isteyen kişi doğrudan giremez; yöneticiye düşen
  istek "Gruba katılmak isteyenler" bölümünden onaylanır ya da reddedilir.
- **Şifreli yedekleme (.mhrb)**: tüm tablolar + medya, PBKDF2 + AES-256-GCM ile tek dosya.
- **Mesaj eylemleri**: yanıtla (alıntı), emoji tepki, ilet, "benden sil" / "herkesten sil",
  sesli mesaj, sohbet içi arama, taslak, okunmamış ayırıcı, bağlanınca otomatik giden kuyruk (⚠️).
- **Sohbet ayarları**: sabitle, arşivle, sessize al, kaybolan mesajlar (1 saat / 24 saat / 7 gün).
- **Güvenlik**: kişi engelleme, güvenlik numarası + doğrulandı işareti, anahtar değişim uyarısı,
  doğrulanmamış sohbette uyarı şeridi, okundu/çevrimiçi gizliliği,
  bildirim metnini gizleme, ekran görüntüsü koruması (FLAG_SECURE), tema (koyu/açık) + yazı boyutu.
- **Arama**: simetrik NAT ise ses Tor üzerinden devam eder; kbps istatistiği; kulaklık/Bluetooth yönlendirme.
- **Medya**: kaydet (Download/Mühür) / paylaş.
- **Grup daveti (QR / kod)**: grup ayarlarından üretilen `MHRG1…` kodu ya da QR okutulunca
  onay beklemeden doğrudan gruba katılınır (kanallar, üyeler ve bağlantı adresleri kodun içinde).
- **Görüntülü arama ekranı**: karşı taraf tam ekran, kendi kameran sağ üstte küçük pencerede;
  kareler Camera2 + ImageReader ile alınır, UDP'de XOR eşlikli parçalarla gider.
- **QR okuma**: Camera2 + ImageReader + ZXing (önizleme yüzeyi gerekmez).
- **QR**: üretme (kendi ISO/IEC 18004 kodlayıcımız, `app/assets/ui/qr.js`) ve kamera ile okuma
  (ZXing core 3.5.3, Apache-2.0).
- **Davet kartı**: QR'lı PNG kart; paylaş veya galeriye kaydet.
- **Görüntülü arama (gerçek video)**: H.264/AVC donanım kodlayıcı (MediaCodec Surface) → UDP
  erişim birimleri → karşı tarafta donanım çözücü (TextureView). Ayarlar'dan 1080p/720p/480p ve
  60/30 fps seçilir; bitrate çözünürlük×fps'e göre 0,5–5 Mbit/s. Cihaz H.264 kodlayamazsa
  otomatik olarak JPEG kare yoluna düşer (uyumluluk).
- **Otomatik kapanma**: uygulamadan çıktıktan 15 dakika sonra kendini kapatır (arama biter,
  Tor ve dinleme servisi durur, görev kaldırılır).
- **Güncelleme**: GitHub Releases (`releases/latest`) denetlenir; yeni sürüm varsa uygulama
  güncellenmeden kullanılamaz (engelleyici ekran). **"APK'yı indir (tarayıcı)"** düğmesi APK
  adresini tarayıcıda açar; tarayıcı indirir, kullanıcı dosyaya dokunup kurar (viddown yöntemi).
  Uygulama içi otomatik indirme/kurulum yoktur (REQUEST_INSTALL_PACKAGES kaldırıldı).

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
  java -cp yap/test dev.obrix.muhur.TestHesap                           # hesap no/anahtar (25)
javac -d yap/test app/src/dev/obrix/muhur/{Hesap,Kripto,Kimlik,Json,Zincir,Ratchet,Kanca}.java \
  tools/TestKanca.java && \
  java -cp yap/test dev.obrix.muhur.TestKanca                           # kanca v4 + ratchet (42)
```

**Uyumluluk:** protokol v4 (2.6.0) 2.5.2 ve öncesiyle çalışmaz — el sıkışmadaki `v` alanı
`v=2` ve `v=3` için bağlantı açıkça reddedilir. İki cihazın da 2.6.0 olması gerekir.

## Lisans

AGPL-3.0-or-later — bkz. [LICENSE](LICENSE). Telif, kaynak ve uyarlama notları: [TELIF.md](TELIF.md).
