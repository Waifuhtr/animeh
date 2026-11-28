# AnimehTok API Sözleşmesi — Şikâyet (B6) ve Profil Kütüphanesi (B7)

**Tarih:** 2026-11-27  
**Taban:** `wp-json/animeh/v1` (`FontsController::NAMESPACE`)  
**Kontrolörler:** `Animeh\Rest\ShortsReportsController`, `Animeh\Rest\ShortsLibraryController`  
**Depo:** `Animeh\Storage\ShortsLibraryRepository`  
**Şema:** `ShortsSchema::VERSION = '4'` (`animeh_shorts.pinned_at`, `animeh_short_reports`, `animeh_short_collections`, `animeh_short_collection_items`, `animeh_short_playlists`, `animeh_short_playlist_items`, `animeh_short_profile_views`, `animeh_short_blocks`)

## Genel Kurallar

- Tüm JSON anahtarları `snake_case`.
- Zamanlar UTC `Y-m-d H:i:s` (profil görüntüleme günü `Y-m-d`).
- Hata gövdesi WordPress standardı: `{ "code": "...", "message": "...", "data": { "status": 4xx } }`.
- Oturum isteyen uçlarda kimlik doğrulama `AuthController::require_login`, moderatör uçlarında `Permissions::require_moderate` ile yapılır.
- Video listeleri `ShortsController` `ShortDto` biçimini döndürür; profil videolarında ek olarak `pinned` (`bool`) ve `pinned_at` (`string|null`), oynatma listesi öğelerinde `position` (`int`) yer alır.
- Gizlilik süzgeci `ShortsRepository::visible_sql()` (`public`, `followers`, `private` ve `publish_at`) üzerinden uygulanır; gizli videolar yabancıya hiçbir listede veya `item_count` sayacında görünmez.

---

## B6 — Şikâyet ve Moderasyon Kuyruğu

### Geçerli Şikâyet Nedenleri
`spam`, `nudity`, `violence`, `hate`, `harassment`, `spoiler`, `copyright`, `other`

### 1. `POST /shorts/{id}/report`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **Parametreler:**
  - Yol: `id` (int, zorunlu) — video kimliği
  - Gövde: `reason` (string, zorunlu), `note` (string, opsiyonel, ≤ 500 karakter)
- **Davranış:** Aynı kullanıcı aynı videoyu ikinci kez şikâyet ettiğinde yeni satır açılmaz (`UNIQUE KEY reporter_target`), mevcut kayıt `200` + `created: false` ile döner. Gizli/olmayan video `404`.
- **Örnek Yanıt (`201` ilk / `200` tekrar):**
```json
{
  "id": 12,
  "target_kind": "short",
  "target_id": 5,
  "reason": "spam",
  "note": "Reklam içeriği",
  "status": "open",
  "created": true,
  "created_at": "2026-11-27 23:20:00"
}
```
- **Hata Kodları:** `400 BAD_REASON`, `401`, `404 NOT_FOUND`

### 2. `POST /shorts/comments/{id}/report`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **Parametreler:**
  - Yol: `id` (int, zorunlu) — yorum kimliği
  - Gövde: `reason` (string, zorunlu), `note` (string, opsiyonel, ≤ 500 karakter)
- **Davranış:** Yorumun bağlı olduğu video izleyiciye görünmüyorsa `404` döner. Aynı kişi aynı yorumu ikinci kez şikâyet edince yeni satır açmaz.
- **Örnek Yanıt (`201` / `200`):**
```json
{
  "id": 13,
  "target_kind": "comment",
  "target_id": 44,
  "reason": "harassment",
  "note": "Hakaret",
  "status": "open",
  "created": true,
  "created_at": "2026-11-27 23:21:00"
}
```
- **Hata Kodları:** `400 BAD_REASON`, `401`, `404 NOT_FOUND`

### 3. `GET /admin/shorts/reports`
- **Yetki:** Moderatör (`Permissions::require_moderate`)
- **Sorgu Parametreleri:**
  - `status`: `open` (varsayılan) | `dismissed` | `removed` | `all`
  - `offset`: int (varsayılan `0`)
  - `per_page`: int (varsayılan `30`, en çok `30`)
- **Örnek Yanıt (`200`):**
```json
{
  "items": [
    {
      "id": 12,
      "reporter_id": 7,
      "reporter": {
        "id": 7,
        "username": "kullanici7",
        "display_name": "Kullanıcı 7",
        "avatar": "https://example.test/avatar/7"
      },
      "target_kind": "short",
      "target_id": 5,
      "reason": "spam",
      "note": "Reklam içeriği",
      "status": "open",
      "created_at": "2026-11-27 23:20:00"
    }
  ],
  "total": 1,
  "has_more": false
}
```
- **Hata Kodları:** `401`, `403 FORBIDDEN` / `animeh_forbidden`

### 4. `POST /admin/shorts/reports/{id}/resolve`
- **Yetki:** Moderatör (`Permissions::require_moderate`)
- **Parametreler:**
  - Yol: `id` (int, zorunlu) — şikâyet kimliği
  - Gövde: `action` (`dismiss` | `remove`, zorunlu)
- **Davranış:**
  - `dismiss`: Yalnız ilgili açık şikâyeti `dismissed` yapar; içeriğe dokunmaz.
  - `remove`: `target_kind === 'short'` için `ShortsRepository::delete()`, `target_kind === 'comment'` için `ShortsRepository::delete_comment()` çağrılır ve hedefin kalan tüm `open` şikâyetleri `removed` olarak kapatılır.
- **Örnek Yanıt (`200`):**
```json
{
  "ok": true,
  "action": "remove",
  "status": "removed",
  "target_kind": "short",
  "target_id": 5,
  "closed_count": 0
}
```
- **Hata Kodları:** `400 BAD_ACTION`, `401`, `403 FORBIDDEN` / `animeh_forbidden`, `404 NOT_FOUND`

---

## B7 — Profil Kütüphanesi

### 5. `GET /shorts/users/{id}/videos`
- **Yetki:** Herkese açık (gizlilik izleyiciye göre süzülür)
- **Parametreler:**
  - Yol: `id` (int, zorunlu) — kullanıcı kimliği
  - Sorgu: `offset` (int, varsayılan `0`), `per_page` (int, varsayılan `21`, en çok `30`), `visibility` (`all` | `private`, varsayılan `all`; `private` yalnızca sahip için dolu döner)
- **Sıralama:** Sabitlenenler (`pinned_at IS NOT NULL`) en başta (`pinned_at DESC`), ardından `created_at DESC, id DESC`.
- **Örnek Yanıt (`200`):**
```json
{
  "items": [
    {
      "id": 5,
      "slug": "dans-7",
      "description": "Bu bir #anime klibi",
      "pinned": true,
      "pinned_at": "2026-11-27 23:10:00"
    }
  ],
  "has_more": false
}
```
- **Hata Kodları:** `404 NOT_FOUND`

### 6. `GET /shorts/users/{id}/liked`
- **Yetki:** Herkese açık uç, içeride gizlilik denetimli (varsayılan yalnızca sahip; hedefin `animeh_tok_liked_public` user meta'sı `'1'` ise herkese açık). Listelenen videolar ayrıca izleyicinin gizlilik süzgecinden geçer.
- **Parametreler:** Yol `id`, sorgu `offset` (`0`), `per_page` (`21`).
- **Örnek Yanıt (`200`):**
```json
{
  "items": [],
  "is_public": true,
  "has_more": false
}
```
- **Hata Kodları:** `403 LIKED_PRIVATE`, `404 NOT_FOUND`

### 7. `POST /shorts/{id}/pin` ve `DELETE /shorts/{id}/pin`
- **Yetki:** Oturum gerekli (`AuthController::require_login`); yalnızca video sahibi.
- **Sınır:** Kullanıcı başına en çok `3` sabit video (`409 PIN_LIMIT`). Zaten sabitlenmiş videoyu tekrar sabitlemek idempotenttir.
- **Örnek Yanıt (`200`):**
```json
{
  "pinned": true,
  "pinned_at": "2026-11-27 23:15:00",
  "pinned_count": 2
}
```
(`DELETE` için `pinned: false`, `pinned_at: null`)
- **Hata Kodları:** `401`, `403 FORBIDDEN`, `404 NOT_FOUND`, `409 PIN_LIMIT`

### 8. `GET /me/shorts/collections` ve `POST /me/shorts/collections`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **`POST` Gövdesi:** `name` (string, zorunlu, 1..40 UTF-8 karakter), `is_public` (bool, varsayılan `false`)
- **Örnek Yanıt (`GET` `200`):**
```json
{
  "items": [
    {
      "id": 3,
      "user_id": 7,
      "name": "En İyi Sahneler",
      "is_public": true,
      "item_count": 4,
      "created_at": "2026-11-27 23:16:00"
    }
  ]
}
```
- **Örnek Yanıt (`POST` `201`):** tek `CollectionDto` nesnesi.
- **Hata Kodları:** `400 NAME_REQUIRED`, `400 NAME_TOO_LONG`, `401`

### 9. `PUT /me/shorts/collections/{id}` ve `DELETE /me/shorts/collections/{id}`
- **Yetki:** Oturum gerekli; yalnızca koleksiyon sahibi.
- **`PUT` Gövdesi:** `name` (opsiyonel, 1..40 karakter), `is_public` (opsiyonel bool).
- **Örnek Yanıt:** `PUT` `200` güncel `CollectionDto`; `DELETE` `200` `{ "ok": true }`.
- **Hata Kodları:** `400 NAME_REQUIRED`, `400 NAME_TOO_LONG`, `401`, `403 FORBIDDEN`, `404 NOT_FOUND`

### 10. `POST /me/shorts/collections/{id}/items/{short}` ve `DELETE /me/shorts/collections/{id}/items/{short}`
- **Yetki:** Oturum gerekli; yalnızca koleksiyon sahibi.
- **Davranış:** `POST` eklenen videonun izleyiciye görünür olduğunu doğrular ve engelleme (`BLOCKED`) kontrolü yapar; yinelenen ekleme `INSERT IGNORE` ile idempotenttir.
- **Örnek Yanıt (`200`):**
```json
{
  "ok": true,
  "collection_id": 3,
  "short_id": 5,
  "item_count": 1
}
```
- **Hata Kodları:** `401`, `403 FORBIDDEN`, `403 BLOCKED`, `404 NOT_FOUND`

### 11. `GET /shorts/users/{id}/collections`
- **Yetki:** Herkese açık; sahip tüm koleksiyonlarını, yabancılar yalnızca `is_public = 1` olanları görür. `item_count` yalnızca izleyiciye görünür videoları sayar.
- **Örnek Yanıt (`200`):** `{ "items": [ CollectionDto... ] }`
- **Hata Kodları:** `404 NOT_FOUND`

### 12. `GET /shorts/collections/{id}`
- **Yetki:** Herkese açık; gizli (`is_public = 0`) koleksiyon sahibi dışında `404` döner. Öğeler izleyici gizlilik süzgecinden geçer.
- **Parametreler:** Yol `id`, sorgu `offset` (`0`), `per_page` (`21`).
- **Örnek Yanıt (`200`):**
```json
{
  "collection": {
    "id": 3,
    "user_id": 7,
    "name": "En İyi Sahneler",
    "is_public": true,
    "item_count": 1,
    "created_at": "2026-11-27 23:16:00"
  },
  "items": [],
  "has_more": false
}
```
- **Hata Kodları:** `404 NOT_FOUND`

### 13. `GET /me/shorts/playlists` ve `POST /me/shorts/playlists`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **`POST` Gövdesi:** `name` (string, zorunlu, 1..40 UTF-8 karakter).
- **Örnek Yanıt (`GET` `200`):**
```json
{
  "items": [
    {
      "id": 2,
      "user_id": 7,
      "name": "Sezon 1 Klipleri",
      "item_count": 3,
      "created_at": "2026-11-27 23:17:00"
    }
  ]
}
```
- **Örnek Yanıt (`POST` `201`):** tek `PlaylistDto` nesnesi.
- **Hata Kodları:** `400 NAME_REQUIRED`, `400 NAME_TOO_LONG`, `401`

### 14. `POST /me/shorts/playlists/{id}/items` ve `DELETE /me/shorts/playlists/{id}/items/{short}`
- **Yetki:** Oturum gerekli; yalnızca oynatma listesi sahibi. `POST` yalnızca sahibinin **kendi videolarını** eklemeye izin verir (`403 NOT_YOUR_VIDEO`).
- **`POST` Gövdesi:** `short_id` (int, zorunlu), `position` (int, opsiyonel; verilmezse sona eklenir; video zaten listedeyse konumu güncellenir).
- **Örnek Yanıt (`200`):**
```json
{
  "ok": true,
  "playlist_id": 2,
  "short_id": 5,
  "position": 1,
  "item_count": 2
}
```
(`DELETE` yanıtında `position` alanı yoktur.)
- **Hata Kodları:** `401`, `403 FORBIDDEN`, `403 NOT_YOUR_VIDEO`, `404 NOT_FOUND`

### 15. `GET /shorts/playlists/{id}`
- **Yetki:** Herkese açık; öğeler `position ASC, id ASC` sırasında ve izleyici gizlilik süzgeciyle döner.
- **Parametreler:** Yol `id`, sorgu `offset` (`0`), `per_page` (`30`).
- **Örnek Yanıt (`200`):**
```json
{
  "playlist": {
    "id": 2,
    "user_id": 7,
    "name": "Sezon 1 Klipleri",
    "item_count": 2,
    "created_at": "2026-11-27 23:17:00"
  },
  "items": [],
  "has_more": false
}
```
- **Hata Kodları:** `404 NOT_FOUND`

### 16. `POST /shorts/users/{id}/view-profile`
- **Yetki:** Oturum gerekli (`AuthController::require_login`)
- **Davranış:** Yalnızca iki tarafın da `animeh_tok_profile_views` user meta'sı `'1'` ise (ve kişi kendi profiline bakmıyorsa) UTC günü başına bir kez `INSERT IGNORE` ile kaydedilir. Engelleme varsa `403 BLOCKED`.
- **Örnek Yanıt (`200`):**
```json
{
  "recorded": true,
  "day": "2026-11-27"
}
```
(Kayıt koşulları sağlanmıyorsa: `{ "recorded": false }`)
- **Hata Kodları:** `401`, `403 BLOCKED`, `404 NOT_FOUND`

### 17. `GET /me/shorts/profile-views`
- **Yetki:** Oturum gerekli (`AuthController::require_login`); yalnızca oturum sahibinin `animeh_tok_profile_views` meta'sı `'1'` ise erişilebilir.
- **Parametreler:** Sorgu `offset` (`0`), `per_page` (`30`).
- **Örnek Yanıt (`200`):**
```json
{
  "enabled": true,
  "items": [
    {
      "viewer": {
        "id": 8,
        "username": "kullanici8",
        "display_name": "Kullanıcı 8",
        "avatar": "https://example.test/avatar/8",
        "bio": "",
        "link": ""
      },
      "day": "2026-11-27"
    }
  ],
  "has_more": false
}
```
- **Hata Kodları:** `401`, `403 PROFILE_VIEWS_OFF`
