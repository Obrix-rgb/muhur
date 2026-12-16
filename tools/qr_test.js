/* QR kodlayıcı testi: örnek metinleri matrise çevirip yap/qr-test/ altına yazar.
   Ardından tools/TestQr.java bu matrisleri ZXing ile ÇÖZER (gidiş-dönüş doğrulaması).
   Kullanım: node tools/qr_test.js */
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const kok = path.join(__dirname, '..');
const sandbox = { window: {} };
sandbox.window.window = sandbox.window;
vm.createContext(sandbox);
for (const dosya of ['app/assets/ui/qr-tablo.js', 'app/assets/ui/qr.js']) {
  vm.runInContext(fs.readFileSync(path.join(kok, dosya), 'utf8'), sandbox, { filename: dosya });
}

const ornekler = [
  '',
  'MÜHÜR',
  'merhaba dünya',
  'https://example.com/a?b=1&c=2',
  'MHR1|0123456789abcdef|gölge|' + 'A'.repeat(124) + '|abcdefghijklmnopqrstuvwxyz234567.onion|47111',
  'ğüşıöçĞÜŞİÖÇ 123 !@#$%^&*()',
  '😀 emoji testi 🚀',
  'a'.repeat(20),
  'b'.repeat(35),
  'c'.repeat(45),
  'd'.repeat(55),
  'e'.repeat(70),
  'f'.repeat(90),
  'x'.repeat(500),
  'y'.repeat(1200),
  'z'.repeat(2000),
  {metin: 'L seviyesi ' + 'q'.repeat(300), seviye: 'L'},
  {metin: 'Q seviyesi ' + 'w'.repeat(150), seviye: 'Q'},
  {metin: 'H seviyesi ' + 'e'.repeat(90), seviye: 'H'}
];

const cikti = path.join(kok, 'yap/qr-test');
fs.mkdirSync(cikti, { recursive: true });
const satirlar = [];
ornekler.forEach((metin, i) => {
  const sec = metin && metin.seviye ? metin.seviye : undefined;
  const asil = metin && metin.seviye ? metin.metin : metin;
  metin = asil;
  const sonuc = sandbox.window.QR.uret(metin, sec);
  const dosya = 'q' + i + '.txt';
  let govde = sonuc.boyut + '\n';
  for (let y = 0; y < sonuc.boyut; y++) {
    let s = '';
    for (let x = 0; x < sonuc.boyut; x++) s += sonuc.moduller[y * sonuc.boyut + x] ? '1' : '0';
    govde += s + '\n';
  }
  fs.writeFileSync(path.join(cikti, dosya), govde);
  satirlar.push(dosya + ' ' + Buffer.from(metin, 'utf8').toString('base64'));
  console.log('s' + i, 'sürüm=' + sonuc.surum, 'seviye=' + sonuc.seviye, 'boyut=' + sonuc.boyut,
    'bayt=' + sonuc.uzunluk, 'maske=' + sonuc.maske);
});
fs.writeFileSync(path.join(cikti, 'liste.txt'), satirlar.join('\n') + '\n');
console.log('yazildi:', cikti);
