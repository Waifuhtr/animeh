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

= 0.7.2 =
* Düzeltme: Türkçe karakterli türlerle filtreleme hiç sonuç vermiyordu (`/catalog/works?genre=Tek kadın` → 0, oysa tür listesi 17 eser gösteriyordu). Türler `wp_json_encode` ile `"Tek kad\u0131n"` biçiminde saklanıyor, filtre düz yazımı arıyordu. Artık iki yazım da aranıyor (`Support/GenreMatch`); aynı hata "benzer eserler" sorgusunda da düzeltildi. Uygulamadaki tür filtresi de bundan etkileniyordu.
* `GET /catalog/genres` her öğede `value` alanı da döndürüyor (`{name, value, count}`): `genre=` filtresine gönderilecek değer.

= 0.7.1 =
* Web sitesi (KuroBox) desteği. Entegrasyonlar'a yeni "Web sitesi" bölümü: site adresi (varsayılan https://kurobox.xyz), CORS izinli köken listesi ve Cloudflare vekil anahtarı.
* CORS izinli liste: varsayılan `https://kurobox.xyz`, `https://www.kurobox.xyz`, `https://*.kurobox.pages.dev`, `https://kurobox-*.workers.dev`; sitenin kendi adresi hep izinli. Liste boşaltılırsa eski davranış (her `Origin` yansıtılır). `X-Animeh-Client` ve `If-None-Match` istek başlıkları, `ETag` yanıt başlığı CORS'a eklendi.
* Kenar önbelleği: açık katalog GET yanıtları (`/catalog/home` 60 sn, `/catalog/works*` 300 sn, `/catalog/genres` ve `/catalog/sitemap` 3600 sn, `/catalog/schedule` ve `/config` 300 sn) `Cache-Control: public, max-age=0, s-maxage=N` ve zayıf ETag taşıyor; `If-None-Match` eşleşirse gövdesiz 304. Token ya da WordPress oturumuyla gelen isteklerde `private, no-store`.
* Yeni açık uçlar: `GET /catalog/works/{slug|id}/episodes/{numara}` (ondalık numara, `?season=`; `{work, episode, next, previous}`) ve `GET /catalog/sitemap?kind=&page=` (yayımlanmış eserlerin `slug`, `kind`, `updated_at`'i, sayfa başı 1000).
* Web bağlantıları: `X-Animeh-Client: web` başlıklı isteklerde şifre sıfırlama e-postası `<site>/sifre-sifirla?key=…&login=…` adresine, oda davet bağlantısı `<site>/oda/KOD` adresine gidiyor. Sıfırlamayı bitirmek için yeni `POST /auth/password/reset {login, key, password}` (IP başına 15 dk'da 10 hatalı deneme; başarılıysa bütün oturumlar kapanır). `/config` yanıtına `web_url` eklendi.
* Giriş/kayıt hız sınırı: istek Cloudflare ağından geliyor ve `X-Animeh-Proxy-Key` kayıtlı vekil anahtarıyla eşleşiyorsa `CF-Connecting-IP` sayılır; anahtar yoksa davranış aynı (yalnız `REMOTE_ADDR`). Anahtarın yalnız HMAC özeti saklanır.
* Düzeltme: ondalık numaralı bölümlerde (ör. 10.5) "sonraki/önceki bölüm" numarayı tamsayıya çevirdiği için 10.5'in sonrası yine 10.5 çıkıyordu; artık tam numarayla karşılaştırılıyor.

= 0.7.0 =
* AnimehTok TikTok güncellemesi: `ShortsSchema` v4 (20 tablo) ve `ShortsFeedSchema` v1 (izleme olayları, etiket ilgisi, İlgilenmiyorum, anahtar kelime filtreleri).
* Kişiselleştirilmiş akış: `POST /shorts/events` toplu izleme olayları (≤ 50), `ShortsFeedRanker` (giriş yapmış kullanıcılarda 10 dk transient önbellekli), `tab=friends` (karşılıklı takip + boşsa öneriler), `GET /shorts/explore` (10 dk transient), `POST /shorts/{id}/not-interested`, `/me/shorts/keyword-filters`, `/me/shorts/feed/reset` ve `/me/shorts/history`.
* Gizlilik, güvenlik ve moderasyon: video başına `everyone`/`friends`/`self` görünürlük ve yorum/indirme/Stitch izin anahtarları (`animeh_comments_off`, `animeh_download_off`, `STITCH_OFF`), filigransız imzalı indirme (`GET /shorts/{id}/download`), iki yönlü engelleme (`BLOCKED`), video/yorum şikâyetleri ve hedef önizlemeli moderasyon kuyruğu (`/admin/shorts/reports`, `resolve`).
* Profil kütüphanesi ve yorumlar: repost, profilde sabitleme (≤ 3, `PIN_LIMIT`), koleksiyonlar (`?short_id=` ile `contains`), oynatma listeleri, `liked_public` ve karşılıklı `profile_views` ayarları; yorum sabitleme (yalnız video sahibi), özel beğenmeme, yaratıcı beğenisi ve `@bahsetme` önerileri (`/shorts/users/suggest`).
* Stüdyo, planlı yayın ve derin bağlantı: `publish_at` planlı yayın (10 dk–30 gün, `BAD_SCHEDULE`, 10 dk WP-Cron `animeh_tok_publish_due`), ses yeniden kullanımı (`sound_id`, `SOUND_OFF`), Stitch (`stitch_of`, `stitch_source`), `GET /shorts/by-slug/{slug}` ve Entegrasyonlar'dan site köküne (`tok/`) kopyalanan statik `tok-ghost` sayfası.
* Bildirim kuyruğu ve gelen kutusu: `NotificationQueue` (`animeh_short_notify_queue`, yanıt sonrası + dakikalık WP-Cron `animeh_notify_drain`, istek içinde Firebase HTTP çağrısı yok) ve `GET /me/shorts/notifications?kind=all|likes|comments|mentions|followers`.

= 0.6.9 =
* E-posta doğrulaması: uygulamadan açılan yeni hesaplara 6 haneli kod gönderiliyor (30 dk geçerli, kod başına 5 deneme, 60 sn bekleme, saatte en çok 5 gönderim). Doğrulamayan hesap giriş yapamaz; 7 gün içinde doğrulanmayanlar günlük temizlikte silinir. Yöneticiler ve moderatörler muaf; bu sürümden önce açılmış hesaplar doğrulanmış sayılır. E-posta değişince yeni adres de doğrulanır. Yeni uçlar: `POST /auth/verify-email`, `POST /auth/verify-email/resend`. Ayarlar > Entegrasyonlar'da aç/kapa, gönderen adres ve "kendime test e-postası gönder".
* E-posta gönderimi: sunucuda PHP mail() kapalıysa (canlı sunucuda kapalı) e-postalar yerel posta sunucusuna (localhost:25) veriliyor. Bu düzeltmeden önce şifre sıfırlama e-postaları da hiç gitmiyordu. Varsayılan gönderen `noreply@<site>`.
* AnimehTok: sesin sahibi sesini yeniden adlandırabiliyor (`POST /shorts/sounds/{id}/rename`). Ses kapakları siyahsa sesi kullanan diğer videoların kapaklarından aydınlık olanı seçiliyor (seçim saklanıyor, parlaklık ölçümü bir ay önbellekte).

= 0.6.8 =
* Altyazı fontları otomatik: ASS/SSA altyazı bölüme eklendiği anda taranıyor. Altyazının [Fonts] bölümüne gömülü fontlar çözülüp kütüphaneye ekleniyor; eksik aileler önce Google Fonts'ta (github.com/google/fonts), sonra Font Squirrel'da birebir aynı adla aranıp indiriliyor (yalnızca dağıtımı serbest lisanslı kaynaklar; benzer görünen başka bir font asla yerine konmuyor). Bulunamayanlar hemen "İstenen fontlar" listesine düşüyor ve kaydetme yanıtında `fonts` raporu olarak dönüyor.
* `POST /fonts/wanted/fetch`: eksik listesindeki her aileyi iki arşivde yeniden arar. Fontlar ekranında "yeniden ara" düğmesi.
* Kapatmak için: `add_filter( 'animeh_font_autofetch', '__return_false' );`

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
