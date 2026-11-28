# AnimehTok API sözleşmesi — 2026-11-27

Android şeridi bu dosyayı bekliyor. Her sunucu görevi bittiğinde buraya o görevin
**kesin** uçları, alanları ve hata kodları yazılır; buradaki ada uymayan istemci
kodu sunucuya uydurulur, tersi değil.

## Genel kurallar

- Taban: `wp-json/animeh/v1` (sabit `FontsController::NAMESPACE`).
- Oturum açmış kullanıcı = isteği yapan; gövdede `user_id` yok, başlıktan geliyor.
- Zamanlar UTC, `Y-m-d H:i:s` metni ya da ISO-8601; istemci yerel saate çevirir.
- Sayfalama: `limit` (en çok 50) + `offset` ya da `cursor`; cevap `has_more` taşır.
- Hata gövdesi WordPress standardı: `{ code, message, data: { status } }`.
  İstemci `code` ile karar verir, `message`'ı göstermez (çeviri istemcide).
- Video nesnesi (`ShortDto`) tek yerde tanımlı; yeni alanlar oraya eklenir.
  Sunucunun gerçekten döndürdüğü anahtarlar (`ShortDto::payloads()`):
  `id, slug, description, tags[], video_url, cover_url, duration_ms, width,
  height, fit_mode, adult, published, view_count, like_count, comment_count,
  save_count, liked, saved, created_at, following, is_mine, pinned, pinned_at,
  creator{id,username,display_name,avatar,bio,link},
  sound{id,title,author,use_count,origin_id,cover_url,is_mine}`.
  Paylaşım özelliği kaldırıldı: `share_url` yok ve eklenmeyecek.

## B0 — Bildirim kuyruğu (tamam)

API değişmiyor. Değişen davranış:

- Beğeni, yorum, takip, bahsetme bildirimleri artık isteğin içinde Firebase'e
  gitmiyor; `animeh_short_notify_queue` tablosuna satır yazılıyor.
- Satır, cevap istemciye gittikten sonra (`wp_doing_cron`/`shutdown`) ve ayrıca
  dakikalık cron'da gönderiliyor. Gecikme normalde < 1 sn, en kötü 1 dk.
- Deneme: 3. denemeden sonra satır düşer. 10 dakikadan eski sahiplenme geri alınır.
- İstemci tarafı: FCM mesajının gövdesi (`type, short_id, comment_id, actor_id`)
  aynı kaldı. Yeni bir uç yok.

## B1 — Şema 4 (tamam)

Yeni `animeh_shorts` kolonları:

| kolon | tip | varsayılan | anlam |
|---|---|---|---|
| `privacy` | varchar(12) | `everyone` | `everyone` / `friends` / `self`; `friends` = karşılıklı takip (B2). Eski `public`/`followers`/`private` değerleri okurken sırasıyla `everyone`/`friends`/`self` sayılır. |
| `allow_comments` | tinyint(1) | 1 | 0 → yorum ucu 403 `animeh_comments_off` (B2) |
| `allow_stitch` | tinyint(1) | 1 | 0 → bu videodan stitch edilemez |
| `allow_download` | tinyint(1) | 1 | 1 → indirme ucu imzalı adres verir (B4); 0 → 403 `animeh_download_off` |
| `repost_count` | bigint | 0 | repost sayısı |
| `rank_score` | double | 0 | keşfet sıralaması (A6) |
| `pinned_at` | datetime NULL | NULL | profilde tepeye sabitlenen video |
| `publish_at` | datetime NULL | NULL | zamanlanmış yayın; NULL = hemen |
| `cover_text` | varchar(191) | '' | kapak üstü metin |
| `stitch_of` | bigint | 0 | bu video hangi videodan dikildi |

`animeh_short_comments` yeni kolonları: `dislike_count`, `pinned`,
`creator_liked`.

Yeni tablolar (hepsi `{prefix}animeh_short_` önekli): `reposts`,
`collections`, `collection_items`, `playlists`, `playlist_items`, `blocks`,
`reports`, `mentions`, `comment_dislikes`, `profile_views`.

Silme zinciri: video silinince etiket, beğeni, kayıt, görüntüleme, repost,
koleksiyon/oynatma listesi satırı, bahsetme, videoya ve yorumlarına yazılmış
rapor satırı ve yorum beğeni/beğenmeme satırları silinir; bu videodan dikilmiş
videoların `stitch_of` değeri 0 olur. İstemci tarafında değişiklik yok.

## B2 — Gizlilik, yorum ve zamanlama (tamam)

- Gizlilik: `everyone` | `friends` | `self`. `friends` **karşılıklı** takiptir
  (izleyici yaratıcıyı, yaratıcı da izleyiciyi takip eder); tek yönlü takip
  videoyu açmaz. Eski `public` / `followers` / `private` değerleri okurken
  sırasıyla `everyone` / `friends` / `self` sayılır.
- Sahip, zamanlanmış (`publish_at` gelecekte) videosunu `GET /shorts/{id}` ile
  önizler (`is_mine: true`); başka biri 404 alır.
- `POST /shorts/{id}/comments` — gövde `body` (≤500), `parent` (0 ya da yorum
  kimliği). Yorumlar kapalıysa 403 `animeh_comments_off`; boş gövde 400
  `animeh_empty_comment`.
- `GET /shorts/{id}/comments?sort=top|new&offset=&per_page=` →
  `{items[], total, comments_enabled}`. `items[]` anahtarları: `id, short_id,
  parent_id, body, like_count, reply_count, liked, is_mine, is_creator,
  created_at, author{id,username,display_name,avatar,bio,link}`. `sort=top`
  beğeniye göre, `sort=new` yeniden eskiye; yanıtlar her zaman eskiden yeniye.
- `GET /shorts/explore?offset=&per_page=` → `items[]` (ShortDto).
- `GET /shorts/search?type=top|videos|tags|sounds|creators` → her zaman dört
  anahtar döner: `videos[], tags[], sounds[], creators[]`; kullanılmayanlar boş.

## B3 — Slug, repost (tamam)

- `GET /shorts/by-slug/{slug}` → ShortDto; gizli ya da olmayan slug 404
  `animeh_not_found` (ikisi aynı yanıt).
- `POST /shorts/{id}/repost` → `{reposted: true, added, repost_count}`;
  `DELETE /shorts/{id}/repost` → `{reposted: false, repost_count}`.
  Giriş yoksa 401 `animeh_unauthorized`.
- `GET /shorts/users/{id}/reposts?offset=&per_page=` → `{items[]}`; her öğe
  ShortDto ve `reposted_at`.

## B4 — İndirme (tamam)

- `GET /shorts/{id}/download` → 200 `{url, filename: "animeh-<id>.mp4", mime,
  expires_in}`. `url` imzalıdır, `expires_in` saniyedir.
- Video yok ya da yayında değil → 404 `animeh_short_not_found`.
- `allow_download = 0` → 403 `animeh_download_off`.
- Depo ayarlanmamış → 503 `animeh_storage_unconfigured`.

## B5 — Engelleme (tamam)

- `POST /shorts/users/{id}/block` → `{blocked: true}`;
  `DELETE /shorts/users/{id}/block` → `{blocked: false}`. Kendini engelleme
  400 `animeh_block_self`; giriş yoksa 401 `animeh_unauthorized`.
- `GET /me/shorts/blocked` → `{items: [{user_id, name, blocked_at}]}`.
- Engel **iki yönlüdür**: engelleyen de engellenen de diğerinin videolarını
  listelerde görmez (`visible_sql`), videoyu açamaz (`visible_to`), yorum
  yazamaz ve takip edemez (403 `BLOCKED`). Engel yazılırken iki yönlü takip
  satırları silinir.
- @bahsetme bildirimi B8'de gelecek; `mentions` satırları henüz yazılmıyor,
  bu yüzden bahsetme için ayrı bir kapı yok.

## B8 — Bahsetme, sabitleme, beğenmeme, öneri (tamam)

- `Support/Mention.php`: `Mention::handles('selam @Kaan_7 ve @İrem.')` →
  `['kaan_7','irem']`. Türkçe katlama Hashtag ile aynı, ama `_` ve `.` korunur
  (kullanıcı adı olabilir). E-postadaki `@` sayılmaz (look-behind), en çok 20,
  tekrarsız. `ABSPATH` kapısı bilerek yok: WordPress'siz birim koşucusu bu
  sınıfı yüklüyor, kapı süreci sessizce 0 ile bitirirdi.
- `add_comment`, `update` (açıklama) ve `complete_upload` `sync_mentions()`
  çağırır: satır `animeh_short_mentions`'a yazılır, kuyruğa `type=mention`
  gider. Kendi kendine bahsetme, olmayan hesap ve engelli çift sessizce atlanır.
- `POST|DELETE /shorts/comments/{id}/pin`: yalnız video sahibi (403), video
  başına tek (önce diğerleri `pinned=0`). `sort=top` sırası:
  `pinned DESC, (CAST(like_count AS SIGNED) - CAST(dislike_count AS SIGNED)) DESC`
  — işaretsiz çıkarma taşıp beğenilmeyen yorumu tepeye çıkarırdı.
- `POST|DELETE /shorts/comments/{id}/dislike`: `animeh_short_comment_dislikes`
  + `dislike_count`. Yanıtta `disliked` var, sayı yok.
- Video sahibi bir yorumu beğenince `creator_liked=1` (beğeni geri alınınca 0).
- `GET /shorts/users/suggest?q=`: arkadaşlarının takip ettiklerinden, izleyenin
  takip etmedikleri; en çok ortak arkadaş önce, ≤8, `{items:[creator]}`.
- Yorum DTO'su: `pinned`, `creator_liked`, `disliked` (+ mevcut `is_creator`).

## B9 — Planlı yayın (tamam)

- `complete_upload` `publish_at` alanını kabul eder (ISO 8601 ya da MySQL
  biçimi); pencere 10 dakika – 30 gün. Dışı ya da çözülemeyen değer → `400
  BAD_SCHEDULE`. Sınırlar `Support/Schedule::normalize()` içinde, controller
  yalnızca sarmalar.
- Görünürlük cron'a bağlı değil: `visible_sql()` satırı sahibi dışında
  `publish_at` gelene kadar gizler.
- `ShortsRepository::register_publish_cron()` (`Plugin.php:151`): `cron_schedules`
  ile `animeh_ten_minutes` (WordPress yalnız saatlik/günlük verir),
  `animeh_tok_publish_due` kancası.
- `publish_due()`: zamanı gelen satırları açar (tur başına ≤100), takipçiler
  için kuyruğa `scheduled_live` bırakır (gönderim drenaja ait), sonra
  `publish_at = NULL` — ikinci tur aynı telefonları tekrar çalmaz.

## D1 — Bildirim türü filtresi (tamam)

- `GET /me/notifications?kind=` enum: `all|likes|comments|mentions|followers`.
- Gruplar uygulamadaki sekme adlarıyla: likes → `like`+`comment_like`,
  comments → `comment`+`comment_reply`, mentions → `mention`, followers → `follow`.
- Yeni satır türleri: `mention`, `repost`, `comment_reply`, `comment_like`, `pin`.
  `repost` ve `pin` hiçbir grupta değil — yalnız `all` altında görünür, çünkü
  tarayıcıda karşılığı olan bir sekme yok.
- `scheduled_live` bir kuyruk türüdür, `notifications()` satırı değildir; okuma
  tarafında filtresi yoktur.

## E3 — Ses yeniden kullanımı (tamam)

- `complete_upload` `sound_id` ile var olan sesi kullanır: `use_count` artar,
  `origin_short_id` ilk kaynağı korur (ikinci kullanım onu ezmez).
- Kaynak video artık görünmüyorsa (özel/engelli) → `403 SOUND_OFF`; ses arka
  kapıdan dağıtılmaz.

## E4 — Dikiş (tamam)

- `complete_upload` `stitch_of` alanını alır ve `shorts.stitch_of` kolonuna
  yazar. `allow_stitch` şema varsayılanı `1`.
- Kaynak yoksa ya da `allow_stitch = 0` ise → `403 STITCH_OFF`.
- Video DTO'sunda `stitch_source`: `{id, slug, creator}` ya da `null`; kaynak
  video silinince alan temizlenir.

## C3 — Arkadaş akışı (tamam)

- `GET /shorts/feed?tab=friends`: iki yönlü takip (karşılıklı `EXISTS`),
  `visible_sql()` uygulanır. `tab` enum artık `foryou|following|friends`.
- Arkadaş sekmesi boşsa ve izleyen girişliyse yanıta `suggestions`
  (`suggest_creators`, ≤5) eklenir.

## Ekler (Gemini'nin istekleri)

### (a) `for_you()` → `ShortsFeedRanker`

- `for_you()` yalnızca `$user_id > 0` iken
  `( new ShortsFeedRanker( $this ) )->page( $user_id, $offset, $limit )` çağırır;
  `null` dönerse eski tazelik kuralına düşer. Girişsiz izleyende çağrılmaz:
  ranker'ın transient önbelleği eski sayfayı servis edip "ekrana yerleşme
  tercihi akışa geçiyor" smoke kontrolünü bozuyordu.

### (b) Profil bayrakları — `/me/shorts/profile`

- `liked_public`, `profile_views` bool alanları. Meta:
  `animeh_tok_liked_public`, `animeh_tok_profile_views`; varsayılan `true`.
- Okuma her zaman iki alanı verir. `save_profile` yalnızca parametre geldiğinde
  yazar (`rest_sanitize_boolean`), sonra güncel profili döner.

### (c) `GET /shorts/users/{id}/playlists`

- `permission_callback => '__return_true'`; içeride
  `ShortsLibraryRepository::playlists_by_user()` çağrılır (tüm listeler herkese
  açık, `is_public` kolonu yok). Yanıt `{items:[{id,name,created_at}]}`.
  Bilinmeyen kullanıcı → `404 animeh_short_not_found`.

### (d) `/me/shorts/collections?short_id=` → `contains`

- Gemini'nin controller'ı; bu şeritte o dosyaya dokunulmadı.

## İlerleme

- 2026-11-27 · B0/B1 — iskelet ve şema 4 (önceki oturum).
- 2026-11-27 · B2 — gizlilik `everyone`/`friends`/`self` (karşılıklı takip),
  eski adların çevrilmesi, yorum sıralaması, zamanlanmış önizleme. Doğrulama:
  smoke 205/205; birim 295/296 (tek hata `imagejpeg` — statik PHP derlemesinde
  JPEG yok, kod hatası değil).
- 2026-11-27 · B3 — `/shorts/by-slug/{slug}`, repost uçları, tok-ghost sayfası
  ve Integrations kurulum düğmesi. Smoke adımları yeşil (aynı 205/205 koşusu).
- 2026-11-27 · B4 — `/shorts/{id}/download` (403/503/imzalı adres). Smoke yeşil.
- 2026-11-27 · B5 — iki yönlü engelleme, `BLOCKED` kapıları, `/me/shorts/blocked`.
  Smoke yeşil.
- Açık iş (Gemini şeridi): `ShortsLibraryRepository` "private" filtresi
  `s.privacy = 'private'` sabitini kullanıyor; yeni değer `self`. Filtre
  `IN ('self','private')` olmalı, yoksa yeni özel videolar o sekmede görünmez.
- Sırada: B6/B7 (Gemini tamamladı), B8 ve planın kalan görevleri.
- 2026-11-28 · B8 — Mention yardımcısı, üç yazma yolunda bahsetme, yorum
  sabitleme, gizli beğenmeme, `creator_liked`, `/shorts/users/suggest`.
  Doğrulama: birim 301/301 (2 atlandı), smoke 212/212 (5 yeni smoke adımı
  `tests/smoke/tok_phase2.php` içinde).
- 2026-11-28 · B9/D1/E3/E4/C3 + ekler — planlı yayın (`publish_at`, 10 dk–30 gün,
  `BAD_SCHEDULE`, `animeh_tok_publish_due` 10 dakikalık cron, `scheduled_live`
  bildirimi bir kez); bildirim `kind` filtresi (likes/comments/mentions/followers,
  yeni türler `mention`/`repost`/`comment_reply`/`comment_like`/`pin`); ses
  yeniden kullanımı (`use_count`, `origin_short_id`, `SOUND_OFF`); dikiş
  (`stitch_of`, `allow_stitch` varsayılan 1, `STITCH_OFF`, DTO `stitch_source`);
  `tab=friends` + `suggestions`; `for_you()` → `ShortsFeedRanker` (yalnız girişli
  izleyende); profil `liked_public`/`profile_views`;
  `GET /shorts/users/{id}/playlists`. Doğrulama: smoke **238/238**, SQL **25/25**,
  birim **310/311** (3 atlandı; tek hata `ImageBrightness › tells a black frame
  from a picture` — bu PHP derlemesinde GD yok, `imagejpeg` tanımsız; kod hatası
  değil), `php_imports.py` 128 dosya 0 sorun, `rest_routes.py` yeşil. Yeni smoke
  adımları `tests/smoke/tok_phase3.php`; yayın sınırı birim testleri
  `tests/cases.php` içinde (`Schedule`).
