# AnimehTok API Sözleşmesi — Akış Sıralaması, İzleme Olayları ve Geçmiş (Faz C: C1, C2, C3)

**Tarih:** 2026-11-27  
**Taban:** `wp-json/animeh/v1` (`FontsController::NAMESPACE`)  
**Kontrolör:** `Animeh\Rest\ShortsFeedController`  
**Depo / Sıralayıcı:** `Animeh\Storage\ShortsFeedRanker`  
**Saf Puanlama:** `Animeh\Support\FeedScore`  
**Şema:** `Animeh\Storage\ShortsFeedSchema` (`VERSION = '1'`, option `animeh_shorts_feed_version`)  
**Tablolar:** `animeh_short_watch`, `animeh_short_tag_affinity`, `animeh_short_not_interested`, `animeh_short_keyword_filters`

## Genel Kurallar

- Tüm JSON anahtarları `snake_case`.
- Zamanlar UTC `Y-m-d H:i:s` (günlük izleme sütunu `day` UTC `Y-m-d`).
- Hata gövdesi WordPress standardı: `{ "code": "...", "message": "...", "data": { "status": 4xx } }`.
- Oturum isteyen uçlarda kimlik doğrulama `AuthController::require_login` ile yapılır.
- Hiçbir sorguda `animeh_history`, `animeh_points`, `animeh_user_lists` geçmez; hiçbir istekte dış HTTP yapılmaz.
- Günlük budama: `ShortsFeedSchema::maybe_upgrade()` içinde `ShortsFeedRanker::prune_watch` yöntemi `Plugin::CLEANUP_HOOK` (`animeh_cleanup_event`) cron kancasına `add_action` ile bağlanır ve 180 günden eski `animeh_short_watch` satırlarını siler.

---

## C1 — İzleme Olayları ve Artımlı Puanlama

### Ağırlıklar (`FeedScore`)
- Hızlı geçme (`watched_ms < 2000` ve tamamlanmadı): `−2`
- İlgilenmiyorum: `−10`
- Beğeni: `+2`, Yorum: `+4`, Kaydetme: `+5`, Yeniden paylaşım: `+6`
- Tam izleme (`duration_ms > 0 && watched_ms >= 0.9 * duration_ms`): `+8`
- Tekrar izleme (`loops > 0`): `+12`

### 1. `POST /shorts/events`
- **Yetki:** Herkese açık (`__return_true`); oturumsuz ve oturumlu davranış ayrılır.
- **Gövde:**
```json
{
  "events": [
    {
      "short_id": 42,
      "watched_ms": 11500,
      "duration_ms": 12000,
      "loops": 0
    }
  ]
}
```
- **Sınır:** Tek istekte en çok `50` olay (`> 50` → `400 TOO_MANY_EVENTS`).
- **Oturumsuz davranış:** Yalnızca `UPDATE animeh_shorts SET view_count = view_count + 1 WHERE id IN (...) AND published = 1` (tek hafif sorgu); izleme geçmişi ve `rank_score` yazılmaz.
- **Oturumlu davranış (≤ 3 sorgu grubu):**
  1. `animeh_short_watch` tablosuna tek toplu `INSERT ... ON DUPLICATE KEY UPDATE` (`UNIQUE KEY short_user_day (short_id, user_id, day)`).
  2. `animeh_shorts.rank_score` için tek toplu artımlı `UPDATE ... SET rank_score = rank_score + CASE id WHEN ... END WHERE id IN (...)`.
  3. `animeh_short_tag_affinity` için izlenen videoların etiketlerine tek toplu `INSERT ... SELECT ... ON DUPLICATE KEY UPDATE`. Kullanıcı başına en güçlü `30` etiket (`ABS(score)`) tutulur.
- **Yanıt (`200`):**
```json
{
  "ok": true,
  "accepted": 1
}
```
- **Android uyumu:** `AnimehApi.sendShortEvents(ShortWatchEventsRequest)` → `OkDto`.
- **Hata Kodları:** `400 BAD_EVENTS`, `400 TOO_MANY_EVENTS`

---

## C2 — Sıralayıcı, İlgilenmiyorum, Anahtar Kelime Filtresi ve Sıfırlama

### Sıralama Akışı (`ShortsFeedRanker::page(int $viewer, int $offset, int $limit): ?array`)
- **Önbellek:** Kullanıcı başına `10 dk` (`600 sn`) transient (`animeh_tok_feed_u{viewer}`). Önbellek varken `page()` yeni SQL sorgusu atmaz, doğrudan dilim (`array_slice`) döndürür.
- **Tek SQL (önbellek ıskasında):**
  - `animeh_shorts` üzerindeki `KEY rank_score_idx (published, privacy, rank_score)` indeksinden son `30` gün içindeki en fazla `200` adayı çeker.
  - Gizlilik (`ShortsRepository::visible_sql`), engelleme (`NOT EXISTS (animeh_short_blocks)`), `animeh_short_not_interested` ve `animeh_short_keyword_filters` (`description` ve `cover_text` üzerinde) SQL içinde dışlanır.
  - Kullanıcının en güçlü `30` etiket ilgisi (`animeh_short_tag_affinity`) `animeh_short_tags` ile `LEFT JOIN` edilip toplanır.
  - Puan ve tazelik (`recency = 0.5^(yaş_saat / 72)`) SQL içinde hesaplanır:
    `feed_score = (normalise_rank(rank_score) + 0.6 * tag_affinity) * recency`.
- **PHP son işlem:** Yalnız keşif yuvası (`FeedScore::exploration_slots(n) = ceil(0.2 * n)`) + yaratıcı çeşitlendirme (`FeedScore::diversify($list, 2)` — aynı yaratıcı art arda ≤ 2).
- **Geri dönüş:** 30 günlük pencerede hiç aday yoksa `null` döner (`ShortsRepository::for_you()` eski sıralama kuralına düşer).

### 2. `POST /shorts/{id}/not-interested`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **Parametreler:** Yol `id` (int, zorunlu)
- **Davranış:**
  - Video görünmüyorsa veya yayında değilse `404 NOT_FOUND`.
  - `animeh_short_not_interested` tablosuna idempotent `INSERT IGNORE` ekler.
  - İlk işaretlemede videonun `rank_score` değerinden `10` düşer ve videonun tüm etiketleri için kullanıcının `animeh_short_tag_affinity` puanından `10` düşer (en iyi 30'a budar).
  - Kullanıcının 10 dk akış transient'ini siler (`ShortsFeedRanker::invalidate`).
- **Yanıt (`200`):**
```json
{
  "ok": true
}
```
- **Android uyumu:** `AnimehApi.markShortNotInterested(id)` → `OkDto`.
- **Hata Kodları:** `401`, `404 NOT_FOUND`

### 3. `GET /me/shorts/keyword-filters`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **Yanıt (`200`):**
```json
{
  "items": [
    {
      "id": 4,
      "keyword": "spoiler",
      "created_at": "2026-11-27 23:45:00"
    }
  ]
}
```
- **Android uyumu:** `AnimehApi.shortKeywordFilters()` → `ShortKeywordFilterListDto`.

### 4. `POST /me/shorts/keyword-filters`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **Gövde:** `{ "keyword": "spoiler" }` (kırpılır, Türkçe güvenli küçük harfe çevrilir, `1..40` UTF-8 karakter).
- **Sınır:** Kullanıcı başına en çok `50` filtre (`409 KEYWORD_LIMIT`). Aynı kelime tekrar eklenirse mevcut kayıt `200` ile döner. Yeni eklemede akış transient'i temizlenir.
- **Yanıt (`201` yeni / `200` mevcut):**
```json
{
  "id": 4,
  "keyword": "spoiler",
  "created_at": "2026-11-27 23:45:00"
}
```
- **Android uyumu:** `AnimehApi.addShortKeywordFilter(ShortKeywordFilterRequest)` → `ShortKeywordFilterDto`.
- **Hata Kodları:** `400 KEYWORD_REQUIRED`, `400 KEYWORD_TOO_LONG`, `401`, `409 KEYWORD_LIMIT`

### 5. `DELETE /me/shorts/keyword-filters`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **Sorgu Parametreleri:** `id` (int, opsiyonel) veya `keyword` (string, opsiyonel; en az biri zorunlu).
- **Davranış:** İlgili filtreyi siler ve kullanıcının akış transient'ini temizler.
- **Yanıt (`200`):** `{ "ok": true }`
- **Android uyumu:** `AnimehApi.deleteShortKeywordFilter(id, keyword)` → `OkDto`.
- **Hata Kodları:** `400 KEYWORD_REQUIRED`, `401`

### 6. `POST /me/shorts/feed/reset`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **Davranış:** Kullanıcının tüm `animeh_short_tag_affinity` ve `animeh_short_not_interested` satırlarını siler ve akış transient'ini temizler (`keyword_filters` ve izleme geçmişine dokunmaz).
- **Yanıt (`200`):** `{ "ok": true }`
- **Android uyumu:** `AnimehApi.resetShortFeed()` → `OkDto`.

---

## C3 — İzleme Geçmişi

### 7. `GET /me/shorts/history`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **Sorgu Parametreleri:** `offset` (int, varsayılan `0`), `per_page` (int, varsayılan `21`, en çok `30`).
- **Davranış:** `animeh_short_watch` tablosundan kullanıcının izlediği ve hâlâ görünür (`published = 1` + `ShortsRepository::visible_sql`) olan videoları tekilleştirerek en yeni izleme günü önce olacak biçimde (`MAX(day) DESC, MAX(updated_at) DESC`) döndürür. Öğeler `ShortsController::payloads()` ile `ShortDto` biçiminde hazırlanır.
- **Yanıt (`200`):**
```json
{
  "items": [],
  "has_more": false
}
```
- **Android uyumu:** `AnimehApi.shortWatchHistory(offset, perPage)` → `ShortPageDto`.

### 8. `DELETE /me/shorts/history`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **Davranış:** Yalnız oturum sahibinin `animeh_short_watch` satırlarını siler.
- **Yanıt (`200`):** `{ "ok": true }`
- **Android uyumu:** `AnimehApi.clearShortWatchHistory()` → `OkDto`.

---

## ML AI İçin Bağlantı İsteği

`ShortsRepository::for_you()` başında `ShortsFeedRanker::page()` dene; `null` dönerse eski kurala düş:

```php
$ranked = ( new ShortsFeedRanker( $this ) )->page( $user_id, $offset, $limit );
if ( null !== $ranked ) {
    return $ranked;
}
```
