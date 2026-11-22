=== Animeh ===
Contributors: waifuhtr
Tags: video, player, hls, subtitles, ass
Requires at least: 6.0
Tested up to: 6.7
Requires PHP: 8.0
Stable tag: 0.1.0
License: GPLv2 or later
License URI: https://www.gnu.org/licenses/gpl-2.0.html

Animeh oynatıcısı için yönetim paneli: kaynak testi, altyazı fontları, Backblaze B2 depolama ve site taşıma.

== Description ==

Bu eklenti, Animeh projesinin özel video oynatıcısını WordPress içinden test etmek için kullanılır.

* HLS ve MKV kaynaklarını gerçek ortamda oynatır
* ASS/SSA altyazıları libass ile render eder
* Bir altyazının ihtiyaç duyduğu fontları tespit eder, eksik olanları raporlar
* Eksik fontlar panelden yüklenebilir ve oynatıcıya anında sunulur
* Bant genişliğini kısıtlayarak zayıf bağlantı davranışını ölçer
* Başlangıç süresi, yeniden tamponlama ve bant genişliği ölçümlerini kaydeder
* Backblaze B2 bucket'ını yapılandırır ve bağlantıyı sınar
* Bölümleri, WordPress'ten geçirmeden doğrudan bucket'a çok parçalı yükler
* Friendly URL yanıt vermezse oynatmayı S3 adresine devreder
* Kütüphane verisini bucket'a yedekler ve başka bir siteye taşır

Fontlar `wp-content/uploads/animeh-fonts/` altında saklanır ve dosya içeriğine
bakılarak doğrulanır; sitenin genel yükleme ayarları değiştirilmez.

Backblaze uygulama anahtarı şifrelenerek saklanır, hiçbir endpoint'ten geri
dönmez ve yedeklerin içine hiçbir zaman girmez.

== Installation ==

1. Eklentiyi `wp-content/plugins/animeh/` klasörüne kopyala veya zip olarak yükle.
2. Eklentiler ekranından etkinleştir.
3. Yönetim menüsünde **Animeh → Player Test** ekranını aç.
4. Depolama kullanacaksan **Animeh → Depolama** ekranından bucket bilgilerini gir ve **Bağlantıyı Sına** ile doğrula.
5. **Animeh → Yedek ve Taşıma** ekranından günlük yedeği aç.

== Frequently Asked Questions ==

= Hız kısıtlama neden sunucudan geçiyor? =

Zayıf bağlantı davranışı hızlı bir bağlantıda ölçülemez. Kısıtlama gerektiğinde
medya, yalnızca yetkili kullanıcılara açık bir proxy üzerinden akar. Kısıtlama
kapalıyken medya doğrudan kaynağından çekilir.

= Hangi adresler kullanılabilir? =

Yalnızca http ve https. Özel ağlara, loopback'e ve bulut metadata adreslerine
işaret eden adresler reddedilir. İstersen ayarlardan bir alan adı izin listesi
tanımlayabilirsin.

== Changelog ==

= 0.6.7 =
* Güvenlik: `/chapters/{id}/pages` taslak bölümleri ve taslak eserlerin bölümlerini artık yalnızca moderatörlere açıyor; diğerleri 404 alıyor.
* Güvenlik: AnimehTok yüklemesinde içerik türü sunucuda uzantıdan belirleniyor (istemcinin gönderdiği yok sayılıyor); yükleme bitince kovadaki gerçek boyut okunuyor, 300 MB'ı aşan dosya siliniyor; hesap başına günde 20 video / 40 yükleme oturumu sınırı (yöneticiler hariç).
* Güvenlik: `/wp-json/wp/v2/users`, `?author=N` taraması, kullanıcı site haritası ve oEmbed yazar adı dışarıya kapatıldı (yönetici kullanıcı adı artık görünmüyor).
* Profil renkleri: yeni varsayılan `shu` (zincifre); `amethyst` ve diğerleri geçerli kalıyor.

= 0.6.6 =
* Uygulama güncellemesi: Entegrasyonlar → Uygulama güncellemesi (en yeni sürüm, indirme bağlantısı, yenilikler, nasıl güncellenir). Daha eski uygulamalarda kapatılamayan güncelleme ekranı çıkar; `/config` içinde `update`.
* `/config`: boş `firebase`, `ads` ve `update` bölümleri artık `[]` değil `{}` olarak gidiyor (reklam kapalıyken uygulama ayarları okuyamıyordu).

= 0.6.5 =
* Özel emojiler: Yönetim → Emojiler (toplu yükleme, hareketli GIF/WebP/APNG), `/emojis`, `/admin/emojis`. Sohbette, tepkilerde ve eleştirilerde `:ad:` olarak kullanılır.
* Reklam öncesi not: metin ve süre Entegrasyonlar sayfasından; uygulamaya `ads.notice`, `ads.notice_seconds` olarak gider.
* Firebase oda kuralları eklentiden tek tıkla yüklenebiliyor (tepkiler, ortak reklam arası, "Hazır mısın?" için yeni yollar).
* Yayın takvimi (`/catalog/schedule`), arkadaş etkinliği ve paylaşım ayarı (`/social/activity`, `/me/privacy`), aylık/yıllık özet (`/me/recap`).
* Katalog şeması 13: `animeh_emojis` tablosu.

= 0.6.4 =
* Manga olmayan bir esere (anime, roman) yanlışlıkla bağlanmış sayfa kayıtları artık bölümün sayfa sayısı olarak gönderilmiyor. Uygulama bu sayıyı "okuyucuda aç" diye okuduğu için "Kaldığın yerden devam et" bazı animelerde bir manga bölümü açıyordu. Kayıtlar silinmedi.

= 0.6.3 =
* Manga sayfa yükleme: kullanılmayan her dosya nedeniyle birlikte yanıtta ve Yönetim → Loglar'da (MANGA_PAGES_UPLOAD). PHP'nin sessizce attığı dosyalar (max_file_uploads, upload_max_filesize, post_max_size) ayrıca tanınıyor.
* `/admin/manga/upload-limits`: sunucunun tek istekte kabul ettiği dosya sayısı ve boyutlar.
* Aynı adlı iki dosya artık birbirinin üzerine yazılmıyor.

= 0.6.2 =
* MangaBaka entegrasyonu: manga ve roman arama, içe aktarma, düzenleme formunu doldurma (Türkçe başlık, kapak, yazar/çizer, türler, durum, bölüm sayısı, yetişkin derecesi). Tüm içerik dereceleri isteniyor.
* MyAnimeList için de form doldurma ucu (`/admin/jikan/entry`).
* İçe aktarılan kapaklar, kapak kopyalama açıksa kovaya kopyalanıyor (Jikan içe aktarma dahil).
* `works.mangabaka_id` sütunu; aynı seri MyAnimeList'ten eklenmişse kopya değil güncelleme.

= 0.6.1 =
* Jikan roman araması her kaydı iki kez döndürüyordu (uygulamayı çökertiyordu); tek istek ve tekrar ayıklama.
* Jikan aramasında son sayfanın ötesi artık hata değil, boş liste.
* Roman bölümü yayınlanınca takipçilere bildirim gidiyor.

= 0.6.0 =
* Roman desteği: `kind = novel`, metin bölümleri (`chapter_texts` tablosu), bölüm içi görseller, okuma ve yönetim uçları.
* MyAnimeList (jikan-edge) entegrasyonu: anime, manga ve roman arama/içe aktarma.
* Puan hilesine karşı: izleme süresi gerçek zamana bağlı bir bütçeyle sınırlanıyor, manga sayfa sayısını sunucu sayıyor, günlük ödüllü bölüm sınırı.

= 0.1.0 =
* İlk sürüm: player test paneli, font kayıt defteri ve kısıtlama proxy'si.
