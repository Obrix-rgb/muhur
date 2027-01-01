# Mühür — Güvenlik ve protokol notları

Bu belge Mühür'ün tehdit modelini, anahtar türetimini, taşıma katmanını ve bilinen sınırları özetler.

## 1. Tehdit modeli

| Aktör | Görebildiği | Göremediği |
|---|---|---|
| Ağ operatörü / ISS | Hangi IP'lerin konuştuğu (Tor'da yalnız Tor köprüsü), UDP portları, süre, yaklaşık hacim | Mesaj ve çağrı içeriği (AES-256-GCM), kişi listesi |
| Tor çıkış/onion düğümleri | Şifreli sinyalleşme baytları (uçtan uca şifreli) | Düz metin |
| STUN sunucusu (Google/Cloudflare) | Cihazın dış IP:port'u (adres yansıtma) | Veri (medya STUN'dan geçmez) |
| Kötü niyetli eş (TOFU öncesi) | İlk karşılaşmada araya girebilir | İki cihaz güvenlik numarasını karşılaştırınca yakalanır |
| Google Play Protect | APK dosyası (sunucu tarafı tarama) | — |

Sunucu yoktur: hesap veritabanı, e-posta, telefon numarası, bulut yedek yoktur.

## 2. Kimlik ve anahtarlar

- **Hesap anahtarı**: 240 bit (30 bayt) rastgele tohum → 50 karakter base32 (2 denetim harfi).
  Özel anahtar doğrudan tohumdan türetilir (HKDF → mod n, secp256r1).
- **Hesap numarası**: `sha256("muhur-hesap-no|" + pub)` → 9 hane + TCKN tarzı 2 denetim hane (11 hane).
- **Oturum anahtarı (protokol v4)**: iki ECDH'nin birleşimi — kimlik anahtarları arası (kimlik doğrulama) +
  oturum başına üretilen **geçici (ephemeral)** anahtar çiftleri arası (ileri gizlilik).
  `HKDF(ECDH_kimlik ‖ ECDH_geçici, tuz = transkript özeti)` → iki yönlü zincir anahtarı;
  her mesajda HMAC zinciri ilerler (mesaj başına anahtar). Geçici özel anahtar yalnız bellekte
  tutulur ve bağlantı kurulunca atılır.
- **Oturum içi DH ratchet (protokol v4)**: bağlantı kopmadan yeni bir ECDH girdisi eklenir.
  Gönderen 64 çerçevede bir (ya da 300 sn) yeni bir geçici anahtar çifti üretir, açık anahtarını
  **şifreli tür 3 çerçevede** (`{"t":"ratchet","dh":…}`, AAD türü 3'ü bağlar) yollar ve
  `root' = HKDF(ECDH(yeni özel, eşin anahtarı), tuz = root ‖ eşin anahtarı, "obx4-ratchet|a|b")`
  ile yeni **gönderme** zincirine geçer; alıcı aynı kutuya kendi özel anahtarıyla girip aynı kökü
  ve yeni **alma** zincirini türetir, eski alma zincirini bırakır. Kök `obx-root` HMAC etiketiyle
  oturum anahtarından türetilir; ratchet durumu yalnız bellekte tutulur, diske yazılmaz.
- **Çerçeve şifreleme**: AES-256-GCM, mesaj başına rastgele 12 bayt nonce; AAD = çerçeve türü +
  iki tarafın uid'si (`obx4-aad|…`) — tür/kişi değiştirilemez.
- **Çerçeve sağlamlığı**: sayaç atlaması 1024 adedi geçerse ya da GCM tutmazsa çerçeve **sessizce
  düşürülür** (bağlantı kapanmaz, hata yanıtı üretilmez — oracle yok); yalnız el sıkışma/akış
  hatalarında bağlantı kapanır. Şifresiz (tür 0) çerçeve reddedilir.
- **Anahtar değişimi**: bağlantıda el sıkışmada kanıtlanan açık anahtar, kişi kaydındakinden farklıysa
  kullanıcıya "güvenlik anahtarı değişti" uyarısı gösterilir, kayıtlı anahtar güncellenir ve
  "doğrulandı" işareti sıfırlanır.
- **Yerel kasa**: tohum Android Keystore'daki AES anahtarıyla sarılıp `ayar` tablosunda saklanır; veritabanı içeriği (mesaj gövdesi, dosya adı) aynı tohumdan türetilen bir anahtarla şifreli tutulur.

## 3. Taşıma

- **Mesajlar ve sinyalleşme**: her cihaz kendi `.onion` gizli servisini barındırır (gömülü Tor).
  Eşler birbirine Tor üzerinden (TCP, uçtan uca şifreli) bağlanır. Onion adresi Tor veri klasöründeki anahtarlardan gelir.
- **Aramalar**: sinyalleşme Tor'dan; ses/görüntü doğrudan UDP (STUN ile adres keşfi + delikleme).
  Her paket AES-256-GCM (arama başına rastgele 32 baytlık anahtar + 12 baytlık nonce).
- **Simetrik NAT**: 20 sn içinde doğrudan UDP kurulamazsa görüntü kapanır, **ses Tor üzerinden** (16 kHz mono PCM) devam eder; arada röle sunucusu yoktur.
- **Grup sesli oda**: mesh; çift anahtarı `HKDF(ECDH(kimlikA, kimlikB), tuz = oda anahtarı, "oda|A|B")` —
  oda anahtarını bilen bir üye, başka iki üyenin trafiğini çözemez (kimlik anahtarı yoksa eski HMAC yoluna düşülür).

## 4. Sinyaller (özet)

| Sinyal | Yön | İçerik |
|---|---|---|
| `istek` / `istek_kabul` / `istek_red` | eş | kişi ekleme isteği |
| `msg` | eş → eş | mesaj (gövde istemcide şifreli), `yanit` (alıntı) |
| `msg_duzenle` / `msg_sil` | eş | 5 dk içinde düzenleme / herkesten silme (gönderen); grup yöneticisi herkesinkini süresiz silebilir (imzalı `fs`) |
| `msg_tepki` | eş | emoji tepkisi |
| `dosya_bas` / `parca` / `dosya_son` | eş | medya (256 KB parça) |
| `grup_*` | eş | davet, üyeler, kanal, kanal izni, susturma, at/ban, katılma isteği/onayı/reddi |
| `arama*`, `kamera` | eş | arama sinyalleşmesi (Tor) |
| `oda_*` | eş | sesli oda |
| `okundu` / `ack` | eş | okundu / teslim |

Bütün uyumluluk-temelli sinyaller sürüm alanı (`sv`) ile yayınlanır; karşı taraf eskiyse bir kez uyarı gösterilir.

## 5. Güvenlik numarası

İki tarafın açık anahtarlarından türetilen 60 haneli numara (12 × 5 hane):
(`sha256(sha256("muhur-guvenlik|") || min(pubA,pubB) || max(pubA,pubB))`).
İki cihazda aynı numara görünüyorsa aradaki anahtar doğrudur; farklıysa araya giren biri olabilir.
"Doğrulandı" işareti kişiye özel olarak `ayar` tablosunda tutulur. Anahtar değişirse bu işaret
sıfırlanır ve uyarı şeridi çıkar (birebir sohbette "güvenlik numarası doğrulanmadı").

## 5b. Grup yönetimi: imzalı sertifika ve şifreli saklama (2.3.1)

- **Kurucu sertifikası**: grup oluşturulurken kurucunun kimlik anahtarıyla imzalanır:
  `sig = ECDSA-P256-SHA256("muhur-grup-kurucu|" + gid + "|" + kurucuUid)`.
  Kayıt `grup_kurucu_<gid>` = `uid|imza` biçiminde, cihazdaki kasa anahtarıyla (hesap tohumundan
  türetilir, diskte durmaz) **AES-256-GCM ile şifreli** saklanır.
- Başka bir cihazdan gelen kurucu bildirimi (`f` alanı) **imza doğrulanmadan yazılmaz**:
  gönderenin/iddia edilen kurucunun açık anahtarıyla imza doğrulanır, ayrıca kayıtlı kurucu
  değiştirilemez. Böylece uygulama kodu değiştirilse bile başkası kurucunun özel anahtarı olmadan
  grup yöneticiliğini ele geçiremez.
- Yönetici sinyalleri (`grup_kanal`, `grup_dal`, `grup_kanal_izin`, `grup_kanal_sil`, `grup_sil`,
  `grup_sustur`, `grup_at`, `grup_katil`, `grup_katil_onay`) hem taşıma kimliği (`uid == sha256(pub)`
  el sıkışmada kanıtlı) hem de `fs` imzasıyla kabul edilir.
- **Kurucu kaydının imzası okurken de doğrulanır (2.7.0)**: `grup_kurucu_<gid>` kaydındaki imza
  kurucunun kendi açık anahtarıyla tutmuyorsa o kayıt **yönetici hakkı vermez** (boş sayılır).
  Açık anahtar elde yoksa (ör. yeni eklenen kişi) kayıt korunur — imzasız eski kayıtlar da geçerli.
- **Kanal / dal silme herkesten**: `grup_kanal_sil` sinyaliyle karşı cihazlar da o kanalın (ve
  dallarının) mesajlarını, medya dosyalarını ve kanal kaydını siler. **Grup silme**: `grup_sil`
  sinyali alan cihaz grubu ve tüm verilerini siler (üye otomatik atılmış olur). İki sinyal de
  yalnız imzalı kurucudan kabul edilir; yetkisiz cihazlar silme yayınlayamaz.
- **Yöneticinin başkasının mesajını silmesi (2.8.0)**: `msg_sil` gönderenin kendi mesajı değilse
  alıcı cihaz yalnız **imzalı kurucu** bildirimini kabul eder (`fs` doğrulanır). Sıradan bir üye
  başkasının mesajını herkesten silemez.
- **Grup geçmişi (2.8.0)**: `grup_gecmis` sinyali yalnız grubun **üyesi** olan bir göndericiden
  kabul edilir; alıcı her mesajı yalnız o kişinin görebildiği kanallardan alır (`kanalGorunur`).
  Var olan mesaj id'leri yeniden yazılmaz (idempotent).
- **NSFW işareti (2.8.6)**: `grup_nsfw_<gid>` ve `kanal_nsfw_<gid>_<kanal>` ayarları kasa anahtarıyla
  şifreli saklanır. `grup_nsfw` sinyali yalnız imzalı kurucudan kabul edilir; kanal işareti mevcut
  `grup_kanal_izin` sinyalinin `nsfw` alanıyla taşınır (o sinyal de yalnız imzalı kurucudan geçer).
- **Grup fotoğrafı (2.8.4)**: `grup_resim` sinyali yalnız **imzalı kurucudan** (`fs`) kabul edilir;
  içerik `data:image/…` (≤400 KB) olmalıdır. Kayıt `grup_resim_<gid>` ayarında (SQLite `ayar`,
  düz metin — görsel kamuya açık bir simgedir). Görsel 200×200 JPEG'e küçültülür.
- Yasak listesi (`grup_ban_<gid>`), susturma (`sustur_<gid>`), kanal izinleri
  (`kanal_izin_<gid>_<kanal>`) da aynı kasa anahtarıyla şifreli saklanır (2.3.1'den önce düz
  metindi; okuma eski kayıtları geriye uyumlu destekler).
- Uyumluluk: ≤2.3.0 cihazlar imza (`fs`) göndermez; kurucu henüz kayıtlı değilse ilk bildirim
  kabul edilir (geçiş), kayıtlıysa değiştirilmez.

## 6. Yedekleme (.mhrb)

Biçim (yeni): `"MHRB2" | tuz(16) | nonce(12) | AES-256-GCM( JSON{ tablolar, medya } )`.
Anahtar: PBKDF2-HMAC-SHA256(parola, tuz, 600.000 iterasyon) → 32 bayt.
Eski `"MHRB1"` yedekleri 150.000 iterasyonla okunur (geriye dönük uyum).
Yedek içinde `oto_anahtar` (keystore sarmalı) yoktur; geri yükleme sonrası hesap anahtarı ile giriş gerekir.

## 7. Bilinen sınırlar (dürüst liste)

- **TOFU**: ilk karşılaşmada eşin anahtarı kaydedilir; güvenlik numarası karşılaştırılmadıkça ilk bağlantıda MITM mümkündür.
  Sonradan anahtar değişirse uyarı verilir ve doğrulama sıfırlanır, ama ilk bağlantı sessizdir.
- **Ratchet tek-geçmiş ve eşikli**: oturum içi DH ratchet vardır (yukarıda §2), ama Signal'in tam
  çift ratchet'ından iki yönde farklıdır: (a) ratchet yalnız **gönderenin** sayacı/süresiyle tetiklenir
  (alıcı yeni DH başlatmaz, kendi gönderimiyle başlatır), (b) **eski zincir ileri taşınmaz** — ele
  geçirilen bir zincir anahtarı, bir sonraki ratchete kadar (en çok 64 çerçeve / 300 sn) o zincirin
  mesajlarını okumaya devam eder; ratchettan sonraki mesajlar yeni ECDH'yi bilmeyen saldırgana kapalıdır.
  Kaçan/geciken çerçeveler için ayrı anahtar saklama yoktur (TCP sıralı akış varsayılır).
- **Sürüm alanı imzalı değil**: v2 ve v3 el sıkışmaları bu sürümde tümden reddedilir (`v=4` zorunlu);
  iki cihazın da 2.6.0 olması gerekir.
- **TURN yok** — simetrik NAT'ta arama düşük kaliteye (Tor üzerinden ses) iner; grup görüntülü/screen-share yok.
- **"Çevrimiçi görün" ayarı** şu an yalnız yerel bir tercihtir; karşı tarafın gördüğü çevrimiçi durumunu (bağlantı varlığı) değiştirmez.
- **Uygulama kilidi (biyometrik/PIN)** henüz yok; yalnız ekran görüntüsü koruması (FLAG_SECURE) vardır.
- **Bağlantı önizleme** (URL başlığı) yok — dışarı istek atmamak için bilinçli olarak kapalı.
- **Onion adresi yenileme** yok (adres Tor anahtarlarından gelir; yenilemek kişileri yeniden davet gerektirir).
- **Çoklu seçim** (birden çok mesajı birlikte silme) yok.
- Yedek dışı: hesap anahtarı = tek yedek; kaybedilirse hesap gider.
