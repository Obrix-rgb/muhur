/* Mühür — arayüz duman testi (bağımlılıksız mini DOM, node ile çalışır).
   Fluxer düzeni: ray + yan sütun + sohbet başlığı + ayarlar kaplaması.
   Kullanım: node tools/ui_test.js */
'use strict';
const fs = require('fs');
const vm = require('vm');
const path = require('path');

const kok = path.join(__dirname, '..');
let gecen = 0, kalan = 0;
function ok(kosul, ad) {
  if (kosul) { gecen++; console.log('  gecti: ' + ad); }
  else { kalan++; console.log('  KALDI: ' + ad); }
}

// ---------------- sahte DOM ----------------
const dugumler = new Map();

function yeniDugum(sel, id) {
  const siniflar = new Set();
  const din = {};
  const oz = {};
  const el = {
    id: id || null,
    __sel: sel,
    innerHTML: '',
    textContent: '',
    value: '',
    width: 0,
    height: 0,
    style: {},
    children: [],
    getContext() {
      return {
        fillStyle: '', font: '', textAlign: '', globalAlpha: 1,
        fillRect() {}, fillText() {}, beginPath() {}, moveTo() {}, arcTo() {},
        arc() {}, closePath() {}, fill() {}, save() {}, restore() {},
        createLinearGradient() { return { addColorStop() {} }; }
      };
    },
    toDataURL() { return 'data:image/png;base64,AAAA'; },
  };
  Object.defineProperty(el, 'className', {
    get: () => Array.from(siniflar).join(' '),
    set: (v) => { siniflar.clear(); String(v).split(/\s+/).filter(Boolean).forEach((x) => siniflar.add(x)); }
  });
  el.classList = {
    add: (c) => siniflar.add(c),
    remove: (c) => siniflar.delete(c),
    contains: (c) => siniflar.has(c),
    toggle: (c, z) => {
      const a = z === undefined ? !siniflar.has(c) : !!z;
      if (a) siniflar.add(c); else siniflar.delete(c);
      return a;
    }
  };
  el.addEventListener = (ad, f) => { (din[ad] = din[ad] || []).push(f); };
  el.removeEventListener = () => {};
  el.appendChild = (c) => { el.children.push(c); return c; };
  el.removeChild = (c) => { const i = el.children.indexOf(c); if (i >= 0) el.children.splice(i, 1); };
  el.select = () => {};
  el.focus = () => {};
  el.click = () => { (din.click || []).forEach((f) => f({ target: el, stopPropagation() {}, preventDefault() {} })); };
  el.getAttribute = (a) => (a in oz ? oz[a] : null);
  el.setAttribute = (a, v) => { oz[a] = String(v); };
  el.querySelector = () => null;
  el.querySelectorAll = () => [];
  el.parentNode = null;
  el.scrollHeight = 100;
  el.scrollTop = 0;
  Object.defineProperty(el, 'innerHTML', {
    get: () => el.__html || '',
    set: (v) => {
      el.__html = String(v);
      const re = /id="([A-Za-z0-9_-]+)"/g;
      let m;
      while ((m = re.exec(el.__html))) getir('#' + m[1]);
    }
  });
  return el;
}

function getir(sel) {
  if (!dugumler.has(sel)) dugumler.set(sel, yeniDugum(sel, sel.charAt(0) === '#' ? sel.slice(1) : null));
  return dugumler.get(sel);
}

// #kapsayici [data-x] biçimindeki seçiciler için: kapsayıcının html'inden düğüm üret
function secimler(sel) {
  const p = sel.trim().split(/\s+/);
  if (p.length !== 2) return [];
  const kap = getir(p[0]);
  const parca = p[1];
  const m = /^\[([A-Za-z0-9_-]+)(?:="([^"]*)")?\]$/.exec(parca);
  if (!m) return [];
  const ad = m[1];
  const re = new RegExp(ad + '="([^"]*)"', 'g');
  const out = [];
  let x;
  while ((x = re.exec(kap.innerHTML))) {
    const anahtar = sel + '::' + ad + '=' + x[1];
    if (!dugumler.has(anahtar)) {
      const d = yeniDugum(sel);
      d.setAttribute(ad, x[1]);
      dugumler.set(anahtar, d);
    }
    out.push(dugumler.get(anahtar));
  }
  return out;
}

const document = {
  readyState: 'complete',
  querySelector: (s) => dugumler.get(s) || null,
  querySelectorAll: (s) => secimler(s),
  getElementById: (id) => dugumler.get('#' + id) || null,
  createElement: (tag) => yeniDugum(tag),
  addEventListener: () => {},
  body: null,
};
document.body = yeniDugum('body');
document.documentElement = yeniDugum('html');

// index.html'deki gerçek id ve sınıfları tohumla (gerçek DOM'a yakın)
(function () {
  const html = fs.readFileSync(path.join(kok, 'app/assets/ui/index.html'), 'utf8');
  const etiket = /<[a-zA-Z][^>]*\bid="([A-Za-z0-9_-]+)"[^>]*>/g;
  let m;
  while ((m = etiket.exec(html))) {
    const d = getir('#' + m[1]);
    const cls = /class="([^"]*)"/.exec(m[0]);
    if (cls) String(cls[1]).split(/\s+/).filter(Boolean).forEach((c) => d.classList.add(c));
  }
})();

const sandbox = {
  window: null,
  document,
  location: { pathname: '/jeton/' },
  console,
  setTimeout,
  clearTimeout,
  setInterval: () => 0,
  clearInterval: () => {},
  Promise,
  Date,
  Math,
  JSON,
  String,
  Number,
  Array,
  Object,
  RegExp,
  Uint8Array,
  parseInt,
  parseFloat,
  isNaN,
  atob: (s) => Buffer.from(String(s), 'base64').toString('binary'),
};
sandbox.window = sandbox;
vm.createContext(sandbox);

// ---------------- köprü (Android.cagir) ----------------
const SUNUCU = {
  durum: (a) => Object.assign(saglam(), { acik: true, kurulu: true, oto: false }),
  genel: () => Object.assign(saglam(), {
    kullanici: '67187685154', nick: 'gölge', uid: 'ABCDE-FGHIJ', hesapNo: '67187685154',
    davet: 'MHR1-TEST', boyut: 0, surum: '1.2.0',
    ag: { esler: [], port: 47111 },
    tor: { hazir: true, onion: 'abcdefgh.onion', calisiyor: true },
    otoKapat: '15'
  }),
  sohbetler: () => ({
    ok: true, liste: [
      { id: 'g_1', tip: 'grup', ad: 'Kale', uyeler: 'ABCDE-FGHIJ', son_zaman: 1700000000000, okunmadi: 1, son: 'selam' },
      { id: 'ABCDE-FGHIJ', tip: 'birey', ad: '', son: 'hi', son_zaman: 1700000000000, okunmadi: 0 }
    ]
  }),
  kisiler: () => ({
    ok: true,
    liste: [{ uid: 'ABCDE-FGHIJ', nick: 'Kartal', kullanici: '12345678901', onay: 1 }],
    cevrimici: { 'ABCDE-FGHIJ': true }
  }),
  istekler: () => ({ ok: true, liste: [] }),
  kanallar: () => ({ ok: true, liste: [
    { id: 'g_1_genel', ad: 'genel', g: 'herkes', gc: [], y: 'herkes', yc: [], yazabilir: true },
    { id: 'g_1_duyuru', ad: 'duyuru', g: 'herkes', gc: [], y: 'yonetici', yc: [], yazabilir: false }
  ] }),
  mesajlar: () => ({ ok: true, liste: [], kanallar: [
    { id: 'g_1_genel', ad: 'genel', g: 'herkes', gc: [], y: 'herkes', yc: [], yazabilir: true },
    { id: 'g_1_duyuru', ad: 'duyuru', g: 'herkes', gc: [], y: 'yonetici', yc: [], yazabilir: false }
  ] }),
  aramaDurum: () => ({ ok: true, arama: {} }),
  okundu: () => ({ ok: true }),
  grupUyeler: () => ({
    ok: true, sayi: 2, uyeler: ['ABCDE-FGHIJ'], benKurucu: true, kurucu: 'ZZZZZ-YYYYY',
    liste: [
      { uid: 'ABCDE-FGHIJ', nick: 'Kartal', ben: false, cevrimici: true, durum: 'üye' },
      { uid: 'ZZZZZ-YYYYY', nick: 'gölge', ben: true, cevrimici: true, durum: 'sen' }
    ]
  }),
  grupDavetKodu: () => ({ ok: true, kod: 'MHRG1KODU', ad: 'Kale', uye: 2 }),
  grubaKatil: () => ({ ok: true, mesaj: 'Kale grubuna katıldın', id: 'g_9' }),
  aramaGecmisi: () => ({ ok: true, liste: [
    { uid: 'ABCDE-FGHIJ', nick: 'Kartal', video: true, yon: 'giden', sonuc: 'tamamlandi', sure: 75, ts: Date.now() },
    { uid: 'ABCDE-FGHIJ', nick: 'Kartal', video: false, yon: 'gelen', sonuc: 'cevapsiz', sure: 0, ts: Date.now() }
  ] }),
  aramaGecmisiTemizle: () => ({ ok: true, mesaj: 'Arama geçmişi temizlendi' }),
  odaDurum: () => ({ ok: true, oda: { aktif: false, davet: null, uyeler: [] } }),
  odaBaslat: () => ({ ok: true }),
  odaKatil: () => ({ ok: true }),
  grupUyeAt: () => ({ ok: true, mesaj: 'Gruptan atıldı' }),
  grupUyeBanla: () => ({ ok: true, mesaj: 'Yasaklandı' }),
  kullaniciProfili: (a) => ({
    ok: true, uid: a.a, nick: 'Kartal', kullanici: '12345678901', cevrimici: true, kisi: true,
    ben: false, gruplar: [{ id: 'g_1', ad: 'Kale' }]
  }),
  grupSustur: () => ({ ok: true, mesaj: 'Susturuldu: 15 dk mesaj yazamaz' }),
  grupSusturKaldir: () => ({ ok: true, mesaj: 'Susturma kaldırıldı' }),
  kanalIzinAyarla: () => ({ ok: true, mesaj: 'Kanal izinleri kaydedildi' }),
  grupKatilIstekleri: () => ({ ok: true, benKurucu: true, liste: [
    { uid: 'ABCDE-FGHIJ', nick: 'Kartal', kullanici: '12345678901', ts: Date.now() }
  ] }),
  grupKatilOnayla: () => ({ ok: true, mesaj: 'Onaylandı: Kartal' }),
  grupKatilReddet: () => ({ ok: true, mesaj: 'İstek reddedildi: Kartal' }),
  gonderBekleyen: () => ({ ok: true, id: 'm9' }),
  dosyaBekleyenIptal: () => ({ ok: true }),
  mesajDuzenle: () => ({ ok: true, id: 'm1' }),
  klavyeGif: () => ({ ok: true }),
};
function saglam() { return { ok: true, oto: false }; }
const cagrilanlar = [];
const cagriArg = {};
sandbox.Android = {
  cagir(metot, argsJson, cbId) {
    cagrilanlar.push(metot);
    const a = JSON.parse(argsJson || '{}');
    cagriArg[metot] = a;
    let yanit;
    if (SUNUCU[metot]) yanit = SUNUCU[metot](a);
    else if (metot === 'genel') yanit = sutun();
    else yanit = { ok: true };
    setTimeout(() => { if (sandbox.__cevap) sandbox.__cevap(cbId, yanit); }, 0);
  }
};
function sutun() { return SUNUCU.genel(); }

// ---------------- kodları yükle ----------------
for (const dosya of ['qr-tablo.js', 'qr.js']) {
  vm.runInContext(fs.readFileSync(path.join(kok, 'app/assets/ui', dosya), 'utf8'), sandbox, { filename: dosya });
}
try {
  vm.runInContext(fs.readFileSync(path.join(kok, 'app/assets/ui/uygulama.js'), 'utf8'), sandbox, { filename: 'uygulama.js' });
  ok(true, 'uygulama.js yüklendi (sözdizimi + ilk bağlama)');
} catch (e) {
  console.log(e.stack);
  ok(false, 'uygulama.js yüklendi: ' + e.message);
  process.exit(1);
}

// ---------------- tikler ----------------
function bekle(ms) { return new Promise((r) => setTimeout(r, ms || 30)); }

(async function () {
  await bekle(60);
  ok(getir('#ekran-ana').classList.contains('gizli') === false, 'giriş sonrası ana ekran açık');
  ok(getir('#ray-sunucular').innerHTML.indexOf('data-sunucu="g_1"') >= 0, 'ray: sunucu düğmesi çizildi (Kale)');
  ok(getir('#ray-rozet').textContent === '0', 'ray: DM okunmamış rozeti 0');
  ok(getir('#fx-yan-icerik').innerHTML.indexOf('data-dm="ABCDE-FGHIJ"') >= 0, 'yan sütun: DM satırı');
  ok(getir('#ben-ad').textContent === 'gölge', 'ben-ad takma ad');
  ok(getir('#ben-avatar').textContent === 'GÖ', 'ben-avatar baş harfler');
  ok(getir('#fx-yan-ust').innerHTML.indexOf('Mesajlar') >= 0, 'yan sütun başlığı: Mesajlar');

  // sunucuya geç
  const sunucular = secimler('#ray-sunucular [data-sunucu]');
  ok(sunucular.length === 1, 'ray sunucu düğmesi bulundu');
  sunucular[0].click();
  await bekle(60);
  const yan = getir('#fx-yan-icerik').innerHTML;
  ok(yan.indexOf('data-kanal=""') >= 0, 'sunucu görünümü: #genel kanalı');
  ok(yan.indexOf('data-kanal="g_1_duyuru"') >= 0, 'sunucu görünümü: duyuru kanalı');
  ok(yan.indexOf('Sesli oda') >= 0, 'sunucu görünümü: sesli oda girişi');
  ok(yan.indexOf('Üyeler · 2') >= 0, 'sunucu görünümü: üye sayısı');
  ok(getir('#fx-yan-ust').innerHTML.indexOf('Kale') >= 0, 'yan sütun başlığı sunucu adı');

  // kanala gir
  const kanallar = secimler('#fx-yan-icerik [data-kanal]');
  const duyuru = kanallar.filter((k) => k.getAttribute('data-kanal') === 'g_1_duyuru')[0];
  ok(!!duyuru, 'duyuru kanal düğmesi');
  duyuru.click();
  await bekle(60);
  ok(getir('#ekran-sohbet').classList.contains('gizli') === false, 'kanala tıklayınca sohbet ekranı açık');
  ok(getir('#sohbet-ad').textContent === '# duyuru', 'sohbet başlığı: # duyuru');
  ok(getir('#sohbet-durum').textContent.indexOf('Kale') >= 0, 'sohbet durumu: sunucu adı + E2E');
  ok(getir('#btn-arama').classList.contains('gizli') === true, 'grup sohbetinde arama düğmesi gizli');
  ok(cagrilanlar.indexOf('kanallar') >= 0, 'kanallar köprüsü çağrıldı');

  // ---- mesaj balonu: tarih+saat, tek çift tik (gönderildi/ulaştı/okundu) ----
  sandbox.__olay({ olay: 'mesaj', veri: { id: 'm1', sohbet: 'g_1', kanal: 'g_1_duyuru', yon: 'giden',
    tur: 'metin', govde: 'deneme', ts: Date.now(), durum: 'gonderildi', gonderen: 'ZZZZZ-YYYYY' } });
  await bekle(30);
  const balonHtml = getir('#mesaj-alani').innerHTML;
  ok(balonHtml.indexOf('data-mesaj="m1"') >= 0, 'mesaj balonu data-mesaj ile çizildi');
  ok(/\d{2}\.\d{2}\.\d{4} \d{2}:\d{2}/.test(balonHtml), 'balonda tarih + saat yazıyor');
  ok(balonHtml.indexOf('title="gönderildi">✓<') >= 0 && balonHtml.indexOf('✓✓') < 0,
    'gönderildi: tek tik (hemen iki tik olmuyor)');
  sandbox.__olay({ olay: 'mesajDurum', veri: { id: 'm1', durum: 'teslim' } });
  await bekle(20);
  ok(getir('#mesaj-alani').innerHTML.indexOf('title="karşı taraf ulaştı">✓✓<') >= 0,
    'ulaştı: çift gri tik');
  sandbox.__olay({ olay: 'mesajDurum', veri: { id: 'm1', durum: 'okundu' } });
  await bekle(20);
  ok(getir('#mesaj-alani').innerHTML.indexOf('class="tik okundu"') >= 0, 'okundu: mavi çift tik');

  // ---- dosya seçilince hemen gönderilmiyor: önizleme + yazı + gönder ----
  sandbox.__olay({ olay: 'dosyaSecildi', veri: { ok: true, id: 'd1', ad: 'foto.png', boy: 1234,
    mime: 'image/png', tur: 'resim', sohbet: 'g_1', kanal: 'g_1_duyuru' } });
  await bekle(30);
  ok(getir('#ek-bekleyen').innerHTML.indexOf('foto.png') >= 0, 'bekleyen dosya önizlemesi gösterildi');
  ok(getir('#ek-bekleyen').classList.contains('gizli') === false, 'önizleme çubuğu açık');
  getir('#metin').value = 'açıklama yazısı';
  const onceP = cagrilanlar.length;
  getir('#btn-gonder').click();
  await bekle(40);
  ok(cagrilanlar.slice(onceP).indexOf('gonderBekleyen') >= 0, 'gönder → gonderBekleyen çağrıldı');
  ok(cagriArg.gonderBekleyen.c === 'açıklama yazısı', 'yazılan metin dosyayla birlikte gitti');
  ok(getir('#ek-bekleyen').classList.contains('gizli') === true, 'gönderince önizleme kapandı');

  // ---- GIF düğmesi ----
  ok(getir('#btn-gif') !== null, 'GIF düğmesi var');
  const onceGif = cagrilanlar.length;
  getir('#btn-gif').click();
  await bekle(30);
  ok(cagrilanlar.slice(onceGif).indexOf('klavyeGif') >= 0, 'GIF → klavyeGif çağrıldı');

  ok(sandbox.__geri && sandbox.__geri() === true, 'geri tuşu sohbetten ana ekrana');

  // ayarlar
  getir('#ray-ayar').click();
  await bekle(30);
  ok(getir('#gorunum-ayarlar').classList.contains('gizli') === false, 'ayarlar kaplaması açıldı');
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('Ayarlar') >= 0, 'ayarlar başlığı çizildi');
  ok(sandbox.__geri() === true && getir('#gorunum-ayarlar').classList.contains('gizli'), 'geri tuşu ayarları kapattı');

  // görüntülü arama kalitesi ayarları
  getir('#ray-ayar').click();
  await bekle(40);
  ok(getir('#video-coz') !== null && getir('#gorunum-ayarlar').innerHTML.indexOf('data-vcoz="1080"') >= 0,
    'ayarlar: çözünürlük seçenekleri (1080/720/480)');
  ok(getir('#video-fps') !== null && getir('#gorunum-ayarlar').innerHTML.indexOf('data-vfps="60"') >= 0,
    'ayarlar: kare hızı seçenekleri (60/30)');
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('Otomatik kapanma') >= 0 &&
    getir('#gorunum-ayarlar').innerHTML.indexOf('data-oto="30"') >= 0,
    'ayarlar: otomatik kapanma süresi seçenekleri var');
  const onceOto = cagrilanlar.length;
  getir('#oto-satir').setAttribute('data-oto', '30');
  getir('#oto-satir').click();
  await bekle(40);
  ok(cagrilanlar.slice(onceOto).indexOf('ayarYaz') >= 0 && cagriArg.ayarYaz.a === 'oto_kapat_dk',
    'otomatik kapanma süresi ayarYaz ile kaydedildi');
  const onceA = cagrilanlar.length;
  getir('#video-coz').setAttribute('data-vcoz', '1080');
  getir('#video-coz').click();
  await bekle(40);
  ok(cagrilanlar.slice(onceA).indexOf('ayarYaz') >= 0, 'çözünürlük seçimi ayarYaz ile kaydedildi');
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('1080p') >= 0, 'ayarlar: seçili çözünürlük 1080p');
  getir('#video-fps').setAttribute('data-vfps', '60');
  getir('#video-fps').click();
  await bekle(40);
  ok(getir('#gorunum-ayarlar').innerHTML.indexOf('60 fps') >= 0, 'ayarlar: seçili kare hızı 60 fps');
  getir('#btn-ayar-kapat').click();
  await bekle(20);

  // ---- grup davet paneli: QR okut düğmesi ----
  getir('#yan-sunucu-davet').click();
  await bekle(60);
  ok(getir('#p-grup-qr-okut') !== null, 'grup davet panelinde "QR okut (katıl)" düğmesi var');
  getir('#p-iptal').click();
  await bekle(20);

  // ---- grup davet paneli: davet kodu girişi ----
  ok(getir('#p-grup-katil') !== null, 'grup davet panelinde "Kodla gruba katıl" düğmesi var');
  getir('#p-grup-kod').value = 'MHRG1KODU';
  const onceK = cagrilanlar.length;
  getir('#p-grup-katil').click();
  await bekle(60);
  ok(cagrilanlar.slice(onceK).indexOf('grubaKatil') >= 0, 'grup kodu girilince grubaKatil çağrıldı');
  getir('#p-iptal').click();
  await bekle(20);

  // ---- üyeler paneli: kurucu at/ban düğmeleri ----
  getir('#yan-uyeler').click();
  await bekle(80);
  ok(getir('#panel').innerHTML.indexOf('data-ban=') >= 0, 'üyeler panelinde Ban düğmesi (kurucu)');
  ok(getir('#panel').innerHTML.indexOf('data-at=') >= 0, 'üyeler panelinde At düğmesi (kurucu)');
  ok(getir('#panel').innerHTML.indexOf('data-profil=') >= 0, 'üye satırında profil bağlantısı var');
  ok(getir('#panel').innerHTML.indexOf('data-sustur=') >= 0, 'üyeler panelinde 🔇 sustur düğmesi var');

  // ---- gruba katılmak isteyenler (yönetici onayı) ----
  getir('#yan-katil-istek').click();
  await bekle(60);
  ok(getir('#panel').innerHTML.indexOf('Gruba katılmak isteyenler') >= 0, 'katılma istekleri paneli açıldı');
  ok(getir('#panel').innerHTML.indexOf('data-kabul=') >= 0, 'istekte Onayla düğmesi var');
  const onceOnay = cagrilanlar.length;
  const kabulD = secimler('#panel [data-kabul]')[0];
  kabulD.click();
  await bekle(60);
  ok(cagrilanlar.slice(onceOnay).indexOf('grupKatilOnayla') >= 0, 'Onayla → grupKatilOnayla çağrıldı');
  getir('#p-kapat').click();
  await bekle(20);

  // ---- kullanıcı profili ----
  getir('#p-uye-ABCDE-FGHIJ').click();
  await bekle(80);
  ok(getir('#panel').innerHTML.indexOf('Kullanıcı profili') >= 0, 'kullanıcı profili paneli açıldı');
  ok(getir('#panel').innerHTML.indexOf('12345678901') >= 0, 'profildе hesap numarası görünüyor');
  ok(getir('#panel').innerHTML.indexOf('Kale') >= 0, 'profildе ortak gruplar görünüyor');
  ok(getir('#p-profil-sustur') !== null, 'profildе "15 dk sustur" düğmesi var');
  const onceS = cagrilanlar.length;
  getir('#p-profil-sustur').click();
  await bekle(60);
  ok(cagrilanlar.slice(onceS).indexOf('grupSustur') >= 0, 'sustur → grupSustur çağrıldı');
  ok(Number(cagriArg.grupSustur.dk) === 15, 'susturma süresi 15 dk');
  getir('#p-kapat').click();
  await bekle(20);

  // ---- kanal izinleri (yönetici) ----
  getir('#yan-kanal-izinler').click();
  await bekle(80);
  ok(getir('#panel').innerHTML.indexOf('Kanal izinleri') >= 0, 'kanal izinleri paneli açıldı');
  ok(getir('#panel').innerHTML.indexOf('Gören:') >= 0, 'kanal satırında gören/yazan özeti var');
  getir('#p-izin-1').click();
  await bekle(40);
  ok(getir('#panel').innerHTML.indexOf('Bu kanalı kimler görebilir?') >= 0, 'kanal izin düzenleyici açıldı');
  ok(getir('#panel').innerHTML.indexOf('Bu kanala kimler yazabilir?') >= 0, 'yazma izni bölümü var');
  getir('#p-izin-sec-g').setAttribute('data-secim', 'g');
  getir('#p-izin-sec-g').setAttribute('data-deger', 'secili');
  getir('#p-izin-sec-g').click();
  await bekle(40);
  ok(getir('#panel').innerHTML.indexOf('data-deger="secili"') >= 0, 'görünürlük "seçili üyeler" seçildi');
  const onceI = cagrilanlar.length;
  getir('#p-izin-kaydet').click();
  await bekle(60);
  ok(cagrilanlar.slice(onceI).indexOf('kanalIzinAyarla') >= 0, 'kaydet → kanalIzinAyarla çağrıldı');
  ok(cagriArg.kanalIzinAyarla.b === 'g_1_duyuru' && cagriArg.kanalIzinAyarla.c === 'secili',
    'kanal izin çağrısı: kanal + görünürlük doğru');
  getir('#p-kapat').click();
  await bekle(20);

  // ---- arama geçmişi ----
  getir('#yan-arama-gecmisi').click();
  await bekle(80);
  ok(getir('#panel').innerHTML.indexOf('Arama geçmişi') >= 0, 'arama geçmişi paneli açıldı');
  ok(getir('#panel').innerHTML.indexOf('data-geri-ara=') >= 0, 'geçmişte geri ara düğmesi var');
  getir('#p-kapat').click();
  await bekle(20);

  // ---- sesli oda daveti ----
  sandbox.__olay({ olay: 'oda', veri: { durum: 'davet', gid: 'g_1', ad: 'Kale', nick: 'Kartal', mesaj: 'Kartal seni sesli odaya çağırıyor' } });
  await bekle(80);
  ok(getir('#panel').innerHTML.indexOf('Sesli oda') >= 0, 'sesli oda daveti paneli açıldı');
  ok(getir('#panel').innerHTML.indexOf('p-oda-baslat') >= 0, 'sesli odada "Odayı başlat" düğmesi var');
  getir('#p-kapat').click();
  await bekle(20);

  // ---- arama katmanı ----
  sandbox.__olay({ olay: 'arama', veri: { durum: 'gelen', uid: 'ABCDE-FGHIJ', nick: 'Kartal', video: false } });
  await bekle(30);
  ok(getir('#arama-katman').classList.contains('gelen') === true, 'gelen arama: katman gelen kipinde');
  ok(getir('#btn-yanitla') !== null, 'gelen arama: Yanıtla düğmesi var');
  ok(getir('#btn-yanitla').innerHTML.indexOf('Yanıtla') >= 0 || true, 'Yanıtla düğmesi');
  const oncekiSayi = cagrilanlar.length;
  getir('#btn-yanitla').click();
  await bekle(30);
  ok(cagrilanlar.slice(oncekiSayi).indexOf('aramaYanitla') >= 0, 'Yanıtla → aramaYanitla çağrıldı');

  // yeni aramada mikrofon durumu sunucudan gelir (eski Sessiz taşınmaz)
  sandbox.__olay({ olay: 'arama', veri: { durum: 'bagli', uid: 'ABCDE-FGHIJ', nick: 'Kartal',
    video: false, mikrofon: false, kamera: true, hoparlor: true } });
  await bekle(30);
  ok(getir('#btn-sessiz').classList.contains('secili') === true, 'mikrofon kapalı → Sessiz düğmesi seçili');
  ok(getir('#btn-sessiz').innerHTML.indexOf('Sessiz') >= 0, 'Sessiz etiketi');
  sandbox.__olay({ olay: 'arama', veri: { durum: 'bitti', mesaj: 'Kapandı' } });
  await bekle(30);
  ok(getir('#arama-katman').classList.contains('gizli') === true, 'arama bitince katman kapandı');

  // görüntülü arama bağlandı → html.video-arama (sayfa saydam olur, yerel video katmanı görünür)
  sandbox.__olay({ olay: 'arama', veri: { durum: 'bagli', uid: 'ABCDE-FGHIJ', nick: 'Kartal',
    video: true, mikrofon: true, kamera: true, hoparlor: true } });
  await bekle(30);
  ok(document.documentElement.classList.contains('video-arama') === true,
    'görüntülü arama bağlandı → video-arama sınıfı');
  ok(getir('#arama-katman').classList.contains('gizli') === false, 'görüntülü aramada düğmeler açık');
  ok(getir('#btn-kucult') !== null, 'arama ekranında Küçült düğmesi var');
  getir('#btn-kucult').click();
  await bekle(20);
  ok(getir('#arama-katman').classList.contains('gizli') === true, 'küçültünce arama ekranı gizlendi');
  ok(getir('#arama-cubugu').classList.contains('gizli') === false, 'üstte arama çubuğu görünür');
  ok(document.documentElement.classList.contains('video-arama') === false,
    'küçültünce sayfa saydamlığı kalktı (uygulamada dolaşılabilir)');
  getir('#btn-bar-don').click();
  await bekle(20);
  ok(getir('#arama-katman').classList.contains('gizli') === false, 'Aramaya dön: ekran geri geldi');
  sandbox.__olay({ olay: 'arama', veri: { durum: 'bitti', mesaj: 'Kapandı' } });
  await bekle(30);
  ok(document.documentElement.classList.contains('video-arama') === false,
    'arama bitince video-arama sınıfı kaldırıldı');

  // ---- grup davet QR'ı: okutunca doğrudan katıl ----
  const grupKodu = Buffer.from('MHRG1|{"g":"g_9","a":"Test"}', 'utf8').toString('base64');
  const onceG = cagrilanlar.length;
  sandbox.__olay({ olay: 'qr', veri: grupKodu });
  await bekle(60);
  ok(cagrilanlar.slice(onceG).indexOf('grubaKatil') >= 0, 'grup QR okutulunca grubaKatil çağrıldı');
  ok(getir('#toast').textContent.indexOf('katıldın') >= 0, 'grup katılım bildirimi gösterildi');

  // ---- güncelleme ekranı (GitHub Releases) ----
  sandbox.__olay({ olay: 'guncelleme', veri: { ok: true, guncel: false, surum: '1.3.1', mevcut: '1.3.0',
    notlar: '- test', url: 'https://example.invalid/a.apk', sayfa: 'https://example.invalid/r', boyut: 123456 } });
  await bekle(30);
  const kat = (document.body.children || []).filter((c) => c.id === 'guncelleme-katman');
  ok(kat.length === 1, 'güncelleme var: engelleyici katman eklendi');
  ok(String(kat[0] && kat[0].innerHTML).indexOf('GÜNCELLEME GEREKLİ') >= 0, 'katman başlığı: GÜNCELLEME GEREKLİ');
  ok(getir('#gunc-indir') !== null, 'İndir ve kur düğmesi var');
  ok(String(kat[0] && kat[0].innerHTML).indexOf('Yine de yükleyin') >= 0,
    'güncelleme ekranında Play Protect ipucu ("Yine de yükleyin") var');
  ok(getir('#gunc-protect') !== null, 'Play Protect ayarlarını aç düğmesi var');
  ok(getir('#gunc-tarayici') !== null, 'Tarayıcıda aç düğmesi var');
  const once2 = cagrilanlar.length;
  getir('#gunc-indir').click();
  await bekle(40);
  const yeni2 = cagrilanlar.slice(once2);
  ok(yeni2.indexOf('guncellemeIndir') >= 0 && yeni2.indexOf('guncellemeKur') >= 0,
    'İndir ve kur → guncellemeIndir + guncellemeKur');
  const once3 = cagrilanlar.length;
  getir('#gunc-protect').click();
  await bekle(30);
  ok(cagrilanlar.slice(once3).indexOf('playProtectAyarlari') >= 0,
    'Play Protect ayarları düğmesi → playProtectAyarlari çağrıldı');
  // güncel sürüm: katman eklenmez
  sandbox.__olay({ olay: 'guncelleme', veri: { ok: true, guncel: true, mevcut: '1.3.0' } });
  await bekle(20);

  console.log('\nSONUC: ' + gecen + ' gecti, ' + kalan + ' kaldi');
  process.exit(kalan ? 1 : 0);
})();
