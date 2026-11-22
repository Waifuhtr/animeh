# Tasarım: Sumi & Zincifre (0.6.9)

Önceki palet Tailwind'in hazır 400/500 sırasıydı (violet-500 vurgu, teal-400
manga, amber-400 roman, mor tonlu siyah zeminler) ve birçok ekran aynı
hazır kalıplarla çizilmişti: gradyan yazı, renkli parıltı gölgeleri, dönen
gradyan halkalar, ✦/🎉/💜, "ikon + başlık + metin" kartları. Uygulama bu
yüzden "yapay zekâ üretmiş gibi" duruyordu.

Yeni dünya baskıdan geliyor: sıcak sumi mürekkebi zeminler, washi kâğıdı
yazı, mühür kırmızısı (zincifre) tek vurgu.

## Renkler (`ui/theme/Color.kt`)

| Rol | Değer |
|---|---|
| Zeminler | `#0F0E0D` `#171513` `#1F1C19` `#292522` |
| Yazı | `#F2EDE6` / `#B9B0A5` / `#968C80` (en soluk, overlay üstünde 4.5:1) |
| Vurgu (varsayılan) | `#E85D33` zincifre |
| Vurgu üstündeki yazı | `#0F0E0D` mürekkep — **hiçbir renk dolgusunun üstüne beyaz yazılmaz** |
| Manga | `#7FA6C9` (tram mavisi) |
| Roman | `#D3A13F` (eski kâğıt okru) |
| Durum | başarı `#7DB37A`, uyarı `#D9A441`, hata `#EB6A6E`, bilgi `#7FA6C9` |

Profil renkleri (`ProfileThemes.kt`) aynı aileye çekildi: benzer açıklık ve
doygunluk, hepsi kart üstünde yazı olarak ≥4.5:1, hepsinin üstüne mürekkep
yazılıyor. Varsayılan sunucuda `shu` (zincifre). `violet` artık seçilemiyor
ama seçmiş olanlarda çiziliyor (`RetiredThemes`).

## Kurallar

- **Tek vurgu.** Renk "buna dokunabilirsin" ya da "bu senin" demek. Süs
  için kullanılmaz. Ekranlarda sabit `AccentPrimary` yerine
  `MaterialTheme.colorScheme.primary` kullanılır, böylece kullanıcının
  seçtiği renk her yere uyar. Sabit zincifre yalnızca markada
  (`AnimehWordmark`, simge, açılış).
- **Parıltı yok, süs gradyanı yok.** Derinlik zemin basamaklarıyla verilir.
  Gradyan yalnızca bir iş görüyorsa: görsel üstünde yazıyı okutan karartma.
- **Kart içinde kart yok; aynı boyda kutu duvarı yok.** İstatistikler tür
  başlıklı tek şeritlerde (`StatGroup`).
- **Butonlar:** düz dolgu, 12dp köşe, mürekkep yazı. Gradyan, ok ikonu,
  renkli gölge yok.
- **Emoji/Unicode ikon yerine** Material ikonları.

## Değişen ekranlar

Açılış (mühürlü yazı + ince yükleme çizgisi, 350 ms en kısa süre), tanıtım
(kartlar yerine liste), giriş/kayıt (tek renk başlık, düz kart, düz buton),
güncelleme gerekli ekranı ve teşekkür penceresi, arkadaş davet penceresi
(Material liste + onay kutusu), Keşfet başlığı (✨ ikonları ve reklam
cümlesi kaldırıldı), profil (bant tek renk, puan kartı, istatistikler),
sıralama kürsüsü (dönen/nabız atan halkalar yerine düz madalya halkası),
özet kartı, uygulama simgesi (zincifre zemin, mürekkep ア) ve ana ekran
widget'ı.

Önce/sonra: `GALLERY_OUT=<klasör> bash ~/toolchain/build.sh testDebugUnitTest --tests 'com.animeh.app.gallery.GalleryTest'`
