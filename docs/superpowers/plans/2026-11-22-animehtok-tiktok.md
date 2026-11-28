# AnimehTok → TikTok seviyesi: Uygulama Planı (rev. 2)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** AnimehTok'u TikTok'un izleyici + yaratıcı özelliklerine (kapsam dışı listesi hariç) ve TikTok'a çok yakın bir arayüze kavuşturmak — paylaşımlı sunucuyu yormadan.

**Architecture:** Sunucu tarafı mevcut `ShortsController`/`ShortsRepository`/`ShortsSchema` üçlüsüne yeni tablolar ve uçlar ekler; büyüyen dosyalar konuya göre bölünür (`ShortsSocialController`, `ShortsFeedRanker`, `NotificationQueue`). Bildirimler istek içinde değil kuyruktan gönderilir. Android'de `ui/screens/shorts/` alt paketlere ayrılır (`feed/`, `create/`, `inbox/`, `profile/`, `search/`, `theme/`); Tok modu kendi alt çubuğuyla (`TokShell`) çalışır. Her faz tek başına derlenip yayınlanabilir.

**Tech Stack:** PHP 8.2 / WordPress REST (eklenti `animeh`), MySQL (dbDelta), Kotlin + Jetpack Compose, Hilt, Retrofit + kotlinx.serialization, Media3 1.5.1 (ExoPlayer, Transformer, Effect), CameraX (yeni, Faz E), Room, DataStore, FCM.

**Spec:** Kullanıcı isteği (2026-11-22) + iki karar turu: (1) performans önlemleri onaylandı; (2) filigran, düet, DM ve paylaşım yaprağı çıkarıldı; paylaşım yerine "hayalet bağlantı" (küçük statik bilgi sayfasıyla, kullanıcı "nasıl uygunsa" dedi); yeniden paylaşım (repost) kalıyor; yürütme: Native (superpowers:executing-plans). Başlama için kullanıcının ayrıca "başla" demesi bekleniyor. Mevcut durum: `docs/10-animehtok.md`.

---

## 0. Araştırma özeti ve kapsam kararları

**Eklenecekler:** Tok modu alt çubuğu (Ana Sayfa · Arkadaşlar · + · Gelen Kutusu · Profil), üstte Keşfet/Takip/Senin İçin, "daha fazla" açıklama, "Ara: …" çubuğu, uzun basma menüsü (İlgilenmiyorum, hız 0.5/1/1.5/2x, temiz ekran, otomatik kaydırma, favorilere ekle, videoyu kaydet, yeniden paylaş, bağlantıyı kopyala, şikâyet), kenarda basılı 2x, sola kaydırınca profil, yorum sıralaması/sabitleme/yaratıcı beğenisi/beğenmeme/@bahsetme/emoji çubuğu, yeniden paylaşım, favori koleksiyonları, oynatma listeleri, profil sekmeleri + 3 sabit video + profil görüntüleyenler, gelen kutusu filtreleri, video başına gizlilik + yorum/stitch/indirme izinleri, taslaklar, zamanlanmış paylaşım, kamera (çoklu klip, hız, zamanlayıcı), metin/çıkartma/filtre/kapak, bu sesi kullan, seslendirme, Stitch, izleme geçmişi, ilgi temelli akış, anahtar kelime filtresi, akışı sıfırla, engelleme, şikâyet kuyruğu, ekran süresi, veri tasarrufu, **hayalet bağlantı**.

**Kapsam DIŞI:**
- Kullanıcı kararıyla: **Düet**, **doğrudan mesajlar (DM)**, **paylaşım düğmesi/yaprağı** (QR, "arkadaşa gönder", dış uygulama satırı, paylaşım sayısı, Open Graph web sayfası), **filigran**.
- Teknik sebeple: CANLI yayın (paylaşımlı hosting RTMP/WebRTC çalıştıramaz), mağaza/Yakındakiler/STEM, AR yüz efektleri, otomatik altyazı (ASR), sesli/GIF yorum.
- Marka: TikTok adı, logosu, TikTok Sans kullanılmaz; yerleşim/davranış/renk dili benzetilir. Font: Inter (OFL).

**Görsel ölçüler (clone/Figma kitlerinden, yaklaşık):** akış zemini `#000000`, yaprak `#121212`, ikincil yazı `#8A8B8F`, vurgu `#FE2C55`, ikincil vurgu `#25F4EE`; alt çubuk 50 dp, ikon 26 dp, etiket 10 sp; "+" 44×30 dp, arkasında 4 dp sola camgöbeği / sağa kırmızı katman; ray sağdan 10 dp, aralık 18 dp, avatar 48 dp + 1.5 dp beyaz kenar, takip rozeti 20 dp; ray ikonu 34 dp, sayı 12 sp SemiBold; ses diski 46 dp (iç 28 dp); kullanıcı adı 16 sp Bold, açıklama 14/19 sp, ses yazısı 13 sp; açıklama genişliği %75; yorum yaprağı %70, köşe 14 dp; sekme alt çizgisi 28×3 dp; ilerleme çubuğu ≥ 15 sn videolarda sürekli.

**Sunucu sınırları (cPanel WH-3, ölçüldü):** 1 çekirdek, 20 eşzamanlı PHP süreci, 4 GB bellek, 5 MB/s G/Ç; riaslink.fun + oyunceviri + nhentr ortak. Plan bu sınıra göre: istek içinde dış HTTP yok, yoklama yok, istek anında ağır sıralama yok.

**Akış sıralaması:** olay ağırlıkları hızlı geçme (< 2 sn) −2, ilgilenmiyorum −10, beğeni +2, yorum +4, kaydetme +5, yeniden paylaşım +6, tam izleme (≥ %90) +8, tekrar izleme +12. Videonun genel `rank_score`'u olay geldikçe artımlı güncellenen sütun; istek anında `score = rank_score_norm + 0.6 * affinity(u, v)` ve `recency = 0.5^(yaş_saat/72)` SQL'de; aynı yaratıcıdan art arda ≤ 2; sayfanın %20'si keşif yuvası.

---

## Global Constraints

- **Sözleşme:** AnimehTok hiçbir sorguda `animeh_history`, `animeh_points`, `animeh_user_lists` adını geçirmez (duman testi düşürür).
- **Sunucu yükü:** REST isteği içinde Firebase'e/dış adrese HTTP çağrısı yapılmaz (yalnız `NotificationQueue::push`); istemci yoklaması yok; kullanıcı başına sıralama sonucu ≤ 10 dk önbellekte; yeni her sorgu indeksli sütun üzerinden.
- Her yeni rotada gerçek `permission_callback`; yazma uçları oturum ister; engellenen kullanıcı her yazma ucunda 403 `BLOCKED`.
- Gizlilik `privacy` ∈ {`everyone`, `friends`, `self`}; **arkadaş = karşılıklı takip**. Gizli video sahibi dışında hiçbir uçta, sayıda, bildirimde, ses/etiket sayfasında, aramada, profil sekmesinde, hayalet bağlantıda görünmez.
- Sınırlar: video ≤ 3 dk, ≤ 300 MB, açıklama ≤ 2200, yorum ≤ 1000; yeni: koleksiyon/oynatma listesi adı ≤ 40, sabit ≤ 3, kapak yazısı ≤ 60, anahtar kelime filtresi ≤ 50 adet × 40 karakter, bahsetme ≤ 20.
- Şema: `ShortsSchema::VERSION` Faz B'de `'4'`, Faz C'de `'5'`. Yeni tablolar `all()` ve `drop()`'a eklenir; `tests/sql` geçer.
- Sürüm: eklenti `0.7.0`, uygulama `versionName 0.7.0`, `versionCode 13`.
- Android: görünen her metin `strings.xml`'de Türkçe (`tok_` öneki); yeni ekranlar `DataChanges` + `Staleness` + `OnResumed`; `!!` yok; animasyonlar yalnız etkin sayfada çalışır.
- Video yeniden kodlaması yalnız gerçekten bir düzenleme (kesme, hız, filtre, metin, çıkartma, ses değişimi, stitch) varsa çalışır.
- Her uç değişikliğinden sonra `tools/checks/rest_routes.py`, `dto_payload_keys.py`, `php_imports.py`; Android değişikliğinden sonra `android_resources` + Kotlin yeni-hata farkı.
- Belgeler Türkçe; commit/push yalnız kullanıcı onayıyla.

## Review Focus

1. **Gizli videonun sızması** — `self`/`friends` video; akış, etiket, ses sayfası (kapağı dahil), arama, yaratıcı ızgarası, repost/favori/beğenilen sekmeleri, koleksiyon, bildirim, hayalet bağlantıyla açılış. Beklenen: sahibi dışında yok, sayılar saymaz, hayalet bağlantı "Bu video yok ya da gizli" der. → Task B2 smoke `privacy_leak_matrix`, Task B3 `by_slug_private_404`.
2. **Silinen video referansları** — repost/favori/koleksiyon/sabit/oynatma listesi/stitch kaynağı silinmiş videoyu gösterir. Beklenen: satırlar silmede temizlenir, stitch çipi "Kaynak video kaldırıldı" der, çökme yok. → Task B1 smoke `remove_cascades`.
3. **Engellenen kullanıcı** — engellediğin kişi seni akışta/aramada görmez; yorum, bahsetme, takip yapamaz; takip iki yönde silinir. → Task B5 smoke `block_matrix`.
4. **Hareketlerin çakışması** — uzun basma, kenarda 2x, çift dokunma, ilerleme çubuğu sürükleme, yatay ve dikey kaydırma. Beklenen: sürüklerken pager kaymaz, 2x bırakınca eski hıza döner, menü açıkken video durur. → Task A4 `TokGestureArbiterTest`.
5. **Kuyruk ve ağ kesintisi** — bildirim işi yarıda kesilir; izleme olayları uygulama kapanınca kaybolur. Beklenen: aynı bildirim iki kez gitmez, olaylar Room'da kalıp sonra gönderilir. → Task B0 `queue_claims_once`, Task C1 `WatchEventQueueTest`.

---

# FAZ A — TikTok arayüzü

### Task A1: Tok teması ve alt gezinme kabuğu

**Files:**
- Create: `android/app/src/main/java/com/animeh/app/ui/screens/shorts/theme/TokTheme.kt`, `shorts/TokShell.kt`
- Modify: `ui/navigation/Navigation.kt`, `ui/navigation/AnimehNavHost.kt:360-410`
- Move: `ShortsScreen.kt` → `shorts/feed/ShortsFeedScreen.kt`
- Test: `android/app/src/test/java/com/animeh/app/ui/shorts/TokTabsTest.kt`

**Interfaces:**
- Produces: `object TokColors { Red = Color(0xFFFE2C55); Cyan = Color(0xFF25F4EE); Sheet = Color(0xFF121212); Muted = Color(0xFF8A8B8F) }`, `object TokDims { Rail = 18.dp; Avatar = 48.dp; RailIcon = 34.dp; BottomBar = 50.dp; CaptionWidthFraction = 0.75f; CommentSheetFraction = 0.70f }`, `enum class TokTab(val route: String, val isAction: Boolean = false) { Home("tok/home"), Friends("tok/friends"), Create("tok/create", true), Inbox("tok/inbox"), Profile("tok/me") }`, `@Composable fun TokShell(start: TokTab, onExit: () -> Unit, navController: NavHostController)`, `@Composable fun TokCreateButton(onClick: () -> Unit)`.
- `Routes.SHORTS` → `TokShell`; Create `Routes.SHORTS_UPLOAD`'a gider; Friends Faz C'ye kadar `tab=following`; Inbox mevcut bildirim ekranı; Profile kendi yaratıcı sayfan.

- [ ] Test: `createIsAction()` yalnız Create `isAction`; `routesUnique()`.
- [ ] `bash ~/toolchain/build.sh testDebugUnitTest --tests '*TokTabsTest*'` → FAIL.
- [ ] Uygula: akışta siyah alt çubuk, diğer sekmelerde `#121212`; akıştayken Ana Sayfa'ya tekrar basınca başa kaydır + yenile. Üst çubuk: sol "Animeh'e dön", orta `Keşfet · Takip · Senin İçin`, sağ arama; zil ve yükle üst çubuktan kalkar.
- [ ] Test PASS, `assembleDebug` başarılı.

### Task A2: Video sayfası katmanı — ray, açıklama, ses

**Files:** Modify `shorts/feed/ShortsFeedScreen.kt` (`ActionRail`, `Caption`, `SoundDisc`, `ProgressBar`); Create `shorts/feed/CaptionText.kt`; Test `.../ui/shorts/CaptionTextTest.kt`

**Interfaces:**
- Produces: `data class CaptionCut(val head: String, val truncated: Boolean)`, `fun collapseCaption(text: String, maxLines: Int = 2, charsPerLine: Int = 38): CaptionCut`, `fun shouldShowProgress(durationMs: Long, touched: Boolean): Boolean` (≥ 15 000 ms veya `touched`).
- Ray sırası: avatar+takip → beğeni → yorum → favori (yer imi, sayı `save_count`) → ses diski. **Paylaş düğmesi yok.**

- [ ] Testler: `collapseCaption("kısa").truncated == false`; 200 karakter → `truncated`, kelime ortasında kesmez; `shouldShowProgress(9_000,false)==false`, `(9_000,true)==true`, `(15_000,false)==true`.
- [ ] FAIL → uygula: 2 satır + "daha fazla"/"daha az", `@ad` 16 sp Bold + "· 3g", müzik notalı kayan ses satırı, diskten yükselen nota; disk dönüşü, nota ve kayan yazı yalnız `active && isPlaying` iken (`graphicsLayer` ile, yeniden kompozisyon yok).
- [ ] PASS + `assembleDebug`.

### Task A3: Uzun basma menüsü, hız, temiz ekran, otomatik kaydırma, veri tasarrufu

**Files:** Create `shorts/feed/TokLongPressSheet.kt`, `shorts/feed/TokPlaybackPrefs.kt`; Modify `shorts/ShortsPlayer.kt`, `data/prefs/SettingsStore.kt`; Test `.../ui/shorts/TokPlaybackPrefsTest.kt`

**Interfaces:**
- Produces: `data class TokPlaybackPrefs(val speed: Float = 1f, val autoScroll: Boolean = false, val dataSaver: Boolean = false)`, `val TOK_SPEEDS = listOf(0.5f, 1f, 1.5f, 2f)`, `fun sanitizeSpeed(raw: Float): Float`, `ShortsPlayer.setSpeed(speed: Float)`, `ShortsPlayer.onEnded: (() -> Unit)?`.
- SettingsStore: `tok_speed`, `tok_auto_scroll`, `tok_data_saver`. Temiz ekran sayfa başına, kalıcı değil.
- Menü: üstte ikon ızgarası (Favorilere ekle · Videoyu kaydet · Yeniden paylaş · Bağlantıyı kopyala), altta liste (İlgilenmiyorum · Oynatma hızı · Temiz ekran · Otomatik kaydırma · Şikâyet et). İlgili görev gelene kadar öğe gizli: kaydet B4, repost/bağlantı B3, şikâyet B6, İlgilenmiyorum C2.

- [ ] Testler: varsayılan 1f; `sanitizeSpeed(3f)==1f`; `autoScroll` açıkken bitişte sonraki sayfa isteği.
- [ ] Uygula: menü açılınca video durur, kapanınca devam; otomatik kaydırma `animateScrollToPage(page+1)`; veri tasarrufu `setMaxVideoSize(540, 960)`.
- [ ] PASS + `assembleDebug`.

### Task A4: Hareket hakemi — kenarda 2x, sola kaydırınca profil

**Files:** Create `shorts/feed/TokGestures.kt`; Test `.../ui/shorts/TokGestureArbiterTest.kt`

**Interfaces:**
- Produces: `enum class TokGesture { None, Tap, DoubleTap, LongPressMenu, EdgeHoldFast, Scrub, SwipeToProfile }`, `class TokGestureArbiter(edgeFraction: Float = 0.18f) { fun onDown(x: Float, width: Float, overScrubBar: Boolean); fun onLongPress(): TokGesture; fun onHorizontalDrag(dx: Float, width: Float): TokGesture; fun onUp(): TokGesture; val pagerLocked: Boolean }`.
- Kural: çubuk üstünde basma → `Scrub`; kenar %18'de uzun basma → `EdgeHoldFast` (bırakınca önceki hız); ortada → `LongPressMenu`; sola > %25 genişlik → `SwipeToProfile`.

- [ ] Testler: `edgeHoldRestoresSpeed`, `scrubBlocksLongPress`, `centerLongPressOpensMenu`, `leftSwipeQuarterOpensProfile`, `rightSwipeDoesNothing`, `pagerLockedWhileScrubbing`.
- [ ] Uygula, `ShortPage`'e bağla; profil geçişi `onCreator(id)` + kayma animasyonu.
- [ ] PASS + `assembleDebug`.

### Task A5: Yorum yaprağı TikTok düzeni

**Files:** Move `CommentsSheet`/`CommentRow` → `shorts/feed/TokCommentsSheet.kt`; Modify `ShortsRepository.php::comments()`, `ShortsController.php::comments()`; Test smoke + `.../ui/shorts/TokCommentsTest.kt`

**Interfaces:**
- API: `GET /shorts/{id}/comments?sort=top|new&parent=` (varsayılan `top`: beğeni, eşitlikte yeni).
- Produces: `fun quickEmojis(): List<String>` = `listOf("😂","😍","🥰","😭","🔥","👏","😮","🙏")`.

- [ ] Testler: smoke `comments sort=new` en yeni ilk; `quickEmojis().size == 8`.
- [ ] Uygula: yaprak %70, `#121212`, "N yorum" + sıralama + X; "N yanıtı görüntüle ⌄"; video sahibinin yorumunda "Yaratıcı" etiketi.
- [ ] PASS: `php wordpress-plugin/animeh/tests/smoke/run.php`, Android testleri, `rest_routes.py`.

### Task A6: Keşfet ızgarası ve arama

**Files:** Create `shorts/search/TokExploreScreen.kt`, `shorts/search/TokSearchHistory.kt`; Move `ShortSearchScreen` → `shorts/search/TokSearchScreen.kt`; Modify `ShortsController::search()` (`type=top|videos|users|sounds|tags`, `offset`); Create `GET /shorts/explore`; Test smoke + `TokSearchHistoryTest.kt`

**Interfaces:**
- `GET /shorts/explore` → `{ tags: [{tag, items: ShortDto×6}], items: [ShortDto] }`, sonuç 10 dk transient (herkes için aynı; gizlilik filtresi `everyone`).
- Produces: `class TokSearchHistory(store: SettingsStore) { suspend fun add(q: String); fun recent(): Flow<List<String>>; suspend fun clear() }` (≤ 10, tekrar başa, kırpılmış); `fun searchHint(short: ShortDto): String?` (ilk etiket → ses adı → null).
- Izgara yalnız kapak resmi gösterir, video oynatmaz.

- [ ] Testler: geçmiş tekilleşir/10'da kesilir; `searchHint` kuralları; smoke explore iki alanı döndürür ve ikinci çağrı sorgu atmaz.
- [ ] Uygula: arama sekmeleri (Popüler · Videolar · Kullanıcılar · Sesler · Etiketler), geçmiş + gündem; Keşfet etiket şeritleri + 2 sütun ızgara.
- [ ] PASS + denetimler.

---

# FAZ B — Etkileşim ve yaratıcı kontrolleri

### Task B0: Bildirim kuyruğu

**Files:**
- Create: `wordpress-plugin/animeh/src/Storage/NotificationQueue.php`; tablo `animeh_notify_queue(id, user_ids text, title, body, data text, attempts tinyint, claimed_at datetime NULL, created_at)` (şema 4, `ShortsSchema`'da)
- Modify: `ShortsController::notify()` ve diğer `Notifier::to_users` çağıranlar → `NotificationQueue::push()`; `Plugin.php` WP-Cron `animeh_notify_drain` (her dakika) + yanıt gönderildikten sonra `shutdown` kancasında `fastcgi_finish_request()` varsa tek parti
- Test: `tests/cases.php` `describe('NotificationQueue')`, smoke

**Interfaces:**
- Produces: `NotificationQueue::push(array $user_ids, string $title, string $body, array $data): void` (HTTP yok), `NotificationQueue::drain(int $max_jobs = 20, int $budget_seconds = 20): int` (iş başına `UPDATE … SET claimed_at=NOW() WHERE id=? AND claimed_at IS NULL` ile sahiplenir, `Notifier`'ı çağırır, satırı siler; 3 denemede düşer; 10 dk'dan eski `claimed_at` yeniden alınabilir).
- `FirebaseClient` zaman aşımı 15 → 5 sn.

- [ ] Testler: `push` hiç HTTP yapmaz (stub sayaç 0); `queue_claims_once` — iki `drain` aynı işi iki kez göndermez; 3 başarısız denemede iş silinir; bütçe aşılınca durur.
- [ ] FAIL → uygula → PASS; smoke'ta beğeni/yorum/takip uçlarının artık kuyruğa yazdığı doğrulanır.

### Task B1: Şema 4 — yeni tablolar ve silme zinciri

**Files:** Modify `Storage/ShortsSchema.php` (VERSION `'4'`), `ShortsRepository.php::delete()`, `ShortsController::remove()`; Test `tests/sql`, smoke `remove_cascades`

**Interfaces:**
- `animeh_shorts` yeni sütunlar: `privacy varchar(10) DEFAULT 'everyone'`, `allow_comments tinyint(1) DEFAULT 1`, `allow_stitch tinyint(1) DEFAULT 1`, `allow_download tinyint(1) DEFAULT 1`, `repost_count bigint DEFAULT 0`, `rank_score float DEFAULT 0`, `pinned_at datetime NULL`, `publish_at datetime NULL`, `cover_text varchar(60) DEFAULT ''`, `stitch_of bigint DEFAULT 0`; indeksler `KEY rank (published, privacy, rank_score)`, `KEY schedule (publish_at)`.
- Yeni tablolar: `shorts_reposts(short_id, user_id)` UQ; `shorts_collections(user_id, name varchar(40), is_public tinyint)`; `shorts_collection_items(collection_id, short_id)` UQ; `shorts_playlists(user_id, name varchar(40))`; `shorts_playlist_items(playlist_id, short_id, position int)` UQ(playlist, short); `shorts_blocks(blocker_id, blocked_id)` UQ + KEY blocked; `shorts_reports(reporter_id, target_kind varchar(8), target_id, reason varchar(32), note varchar(500), status varchar(10) DEFAULT 'open')` UQ(reporter, kind, target); `shorts_mentions(short_id, comment_id, user_id)`; `shorts_comment_dislikes(comment_id, user_id)` UQ; `shorts_profile_views(viewer_id, owner_id, day date)` UQ(viewer, owner, day). `shorts_comments`'a `pinned tinyint DEFAULT 0`, `creator_liked tinyint DEFAULT 0`.

- [ ] `tests/sql`'e tabloları ekle → FAIL → şemayı yaz → PASS.
- [ ] Smoke `remove_cascades`: silmede repost/koleksiyon/oynatma listesi/mention/rapor satırlarına `DELETE`, `stitch_of`'a `UPDATE … = 0` → FAIL → uygula → PASS.

### Task B2: Gizlilik ve izinler

**Files:** Create `wordpress-plugin/animeh/src/Support/ShortPrivacy.php`; Modify `ShortsRepository.php` (`for_you`, `following_feed`, `by_user`, `by_tag`, `by_sound`, `search*`, `find`, `find_many`, `tag_summary`, `stats`, `notifications`, `sound_cover_key` adayları), `ShortsController::update()`, `complete_upload`; Android `ShortDto` (`privacy`, `allowComments`, `allowStitch`, `allowDownload`, `repostCount`, `reposted`, `pinned`, `coverText`, `stitchOf`), yükleme ekranı "Kimler izleyebilir" + 3 anahtar; Test `describe('ShortPrivacy')`, smoke `privacy_leak_matrix`

**Interfaces:**
- `ShortPrivacy::visible_sql(string $alias, int $viewer_id): string`, `ShortPrivacy::can_view(array $row, int $viewer_id, bool $is_friend): bool`, `ShortPrivacy::normalise(string $raw): string`.
- `allow_comments=0` → `POST /shorts/{id}/comments` 403 `COMMENTS_OFF`; uygulamada "Yorumlar kapalı".

- [ ] Birim: `can_view` 3×3 matris; `normalise('x')=='everyone'`; gelecekteki `publish_at` sahibine görünür, başkasına değil.
- [ ] Smoke `privacy_leak_matrix`: `self` video yabancıya feed/tag/sound/search/creator'da boş, SQL'de `privacy` koşulu var.
- [ ] Uygula → PASS; `dto_payload_keys.py` temiz.

### Task B3: Hayalet bağlantı ve yeniden paylaşım

**Fikir (kullanıcının):** Bağlantının web'de gerçek bir sayfası yok. Uygulama yüklüyse Android bağlantıyı sunucuya hiç gitmeden doğrudan uygulamaya verir (App Links; eklentide `AppLinks` + `assetlinks.json` zaten var). Uygulama yoksa tarayıcı PHP çalıştırmayan tek bir statik dosya görür.

**Files:**
- Create (sunucu): `wordpress-plugin/animeh/assets/tok-ghost/index.html` (≈ 2 KB, yazı: "Bu video Animeh uygulamasında açılır" + uygulamayı indir bağlantısı; `<meta name="robots" content="noindex">`) ve `.htaccess` (`FallbackResource /tok/index.html`); `Admin/IntegrationsPage.php`'ye "Hayalet bağlantı klasörünü kur" düğmesi — `ABSPATH . 'tok/'`'a iki dosyayı kopyalar (WordPress'e hiç uğramaz)
- Create: `GET /shorts/by-slug/{slug}` (görünmüyorsa 404 `NOT_FOUND`, gizli ile yok aynı yanıt), `POST|DELETE /shorts/{id}/repost`, `GET /shorts/users/{id}/reposts` — `Rest/ShortsSocialController.php`
- Modify: `AndroidManifest.xml` (`https://${roomLinkHost}/tok/*` `autoVerify`, `animeh://tok/*`), `MainActivity` deep link; uygulama içi metinlerde (açıklama/yorum) `…/tok/slug` dokununca doğrudan gezinme
- Create (Android): `shorts/feed/GhostVideoScreen.kt` ("Bu video yok ya da gizli" + akışa dön)
- Test: smoke `by_slug_private_404`, `by_slug_deleted_404`, `repost_counts_once`; `TokLinkTest.kt`

**Interfaces:**
- Produces: `fun shortLink(host: String, slug: String): String = "https://$host/tok/$slug"`, `fun parseShortLink(uri: Uri, host: String): String?` (yalnız `/tok/[a-z0-9-]+`), `Routes.shortsSingle(slug: String) = "shorts/v/$slug"`, `sealed interface TokFeedSource { data class Tab(val tab: String) : TokFeedSource; data class Ids(val ids: List<Long>, val start: Int) : TokFeedSource; data class Slug(val slug: String) : TokFeedSource }`, `ShortsFeedScreen(source: TokFeedSource)`.
- "Bağlantıyı kopyala" panoya `shortLink` koyar + "Bağlantı kopyalandı". "Yeniden paylaş" uzun basma menüsünde.
- Ön koşul (belgeye): Entegrasyonlar'a APK'nin SHA-256 parmak izi girilmiş olmalı; girilmemişse bağlantı statik sayfayı açar, oradaki "Uygulamada aç" düğmesi `intent://tok/{slug}` çağırır.

- [ ] Testler: `parseShortLink` doğru/yanlış yollar (`/tok/abc-1` ✓, `/tok/../x` ✗, başka host ✗); smoke'lar → FAIL → uygula → PASS.

### Task B4: Videoyu cihaza kaydetme (filigransız)

**Files:** Create `data/repository/ShortDownloader.kt` (imzalı URL'den akışla `MediaStore.Video` → `Movies/Animeh`, `IS_PENDING`; yeniden kodlama yok); Create `GET /shorts/{id}/download` (görünmez veya `allow_download=0` → 403 `DOWNLOAD_OFF`; 10 dk imzalı URL); Test smoke `download_respects_flag`, `ShortDownloaderTest.fileNameFor()`
- `fun fileNameFor(slug: String): String` = `"animeh-$slug.mp4"`, `/` ve `\` temizlenir.
- [ ] FAIL → uygula (ilerleme bildirimi + "Galeriye kaydedildi") → PASS.

### Task B5: Engelleme

**Files:** `ShortsSocialController.php` (`POST|DELETE /shorts/users/{id}/block`, `GET /me/shorts/blocked`), `ShortsRepository::blocked_between(int $a, int $b): bool`, akış/arama sorgularına `NOT EXISTS (blocks)`; Android yaratıcı sayfası ⋯ "Engelle", Ayarlar > AnimehTok > Engellenenler.
- Test smoke `block_matrix`: engellenen engelleyenin videosunu akışta/aramada görmez; yorum/takip/bahsetme 403 `BLOCKED`; takip iki yönde silinir.
- [ ] FAIL → uygula → PASS.

### Task B6: Şikâyet ve moderasyon kuyruğu

**Files:** `ShortsSocialController.php` (`POST /shorts/{id}/report`, `POST /shorts/comments/{id}/report`), `GET /admin/shorts/reports`, `POST /admin/shorts/reports/{id}/resolve {action: dismiss|remove}`; `AdminShortsScreen.kt` "Şikâyetler" sekmesi.
- Nedenler: `spam`, `nudity`, `violence`, `hate`, `harassment`, `spoiler`, `copyright`, `other`.
- Test: ikinci şikâyet yeni satır açmaz; `remove` videoyu siler ve açık raporları kapatır; moderatör olmayan 403.
- [ ] FAIL → uygula → PASS.

### Task B7: Profil — sekmeler, sabit, koleksiyon, oynatma listesi, görüntüleyenler

**Files:** Create `shorts/profile/TokProfileScreen.kt`, `TokProfileViewModel.kt`, `CollectionsScreen.kt`; Modify `creator()` yükü.
- API: `GET /shorts/users/{id}/videos|reposts|liked`, `POST|DELETE /shorts/{id}/pin` (> 3 → 409 `PIN_LIMIT`), `GET|POST /me/shorts/collections`, `PUT|DELETE /me/shorts/collections/{id}`, `POST|DELETE /me/shorts/collections/{id}/items/{short}`, `GET|POST /me/shorts/playlists`, `POST /me/shorts/playlists/{id}/items`, `GET /shorts/playlists/{id}`, `GET /me/shorts/profile-views`, `POST /shorts/users/{id}/view-profile` (günde bir `INSERT IGNORE`).
- Sekmeler: Videolar · Gizli (sahip) · Yeniden paylaşılanlar · Favoriler (sahip ya da herkese açık koleksiyon) · Beğenilenler (varsayılan yalnız sahip; user meta `animeh_tok_liked_public`). Profil görüntüleyenler karşılıklı (user meta `animeh_tok_profile_views`).
- UI: avatar 96 dp, @ad, Takip · Takipçi · Beğeni, biyografi, bağlantı, "Profili düzenle"/"Takip et"; 3 sütun 3:4 ızgara, "Sabitlendi" etiketi, izlenme sayısı, oynatma listesi çipleri; listeden açınca `TokFeedSource.Ids`.
- Test smoke: `pin_limit`, `liked_tab_private_by_default`, `collection_items_privacy`, `profile_views_mutual`.
- [ ] FAIL → uygula → PASS.

### Task B8: Yorum — sabitleme, yaratıcı beğenisi, beğenmeme, @bahsetme

**Files:** Create `Support/Mention.php` (`Hashtag`'in Türkçe katlamasıyla); Modify `add_comment`, `update`, `complete_upload` (bahsetme → `shorts_mentions` + kuyruktan `mention` bildirimi), `POST|DELETE /shorts/comments/{id}/pin` (yalnız video sahibi, video başına 1), `POST|DELETE /shorts/comments/{id}/dislike` (sayı gösterilmez, sıralamada −1); `GET /shorts/users/suggest?q=` (takip ettiklerin, ≤ 8); Android `@` önerileri, bahsetmeler tıklanabilir.
- Test `describe('Mention')`: `Mention::handles('selam @Kaan_7 ve @İrem.') === ['kaan_7','irem']`; `a@b.com` sayılmaz; ≤ 20. Smoke: sabit yorum `sort=top`'ta ilk; yaratıcı beğenince `creator_liked=1`.
- [ ] FAIL → uygula → PASS.

### Task B9: Taslaklar ve zamanlanmış paylaşım

**Files:** Create `data/local/entity/TokDraftEntity.kt`, DAO, `AnimehDatabase` sürüm +1 (migration), `shorts/create/DraftsScreen.kt`, `shorts/create/DraftMapper.kt`; Modify `complete_upload` (`publish_at`: ≥ 10 dk, ≤ 30 gün; dışı 400 `BAD_SCHEDULE`); WP-Cron `animeh_tok_publish_due` (10 dk) zamanı gelenlerin takipçi bildirimini **kuyruğa** yazar.
- Test: `DraftMapperTest` gidiş-dönüş (uri, açıklama, kesme, gizlilik, düzenlemeler); smoke `schedule_bounds`, `scheduled_hidden_until_due`.
- Taslak yalnız cihazda; `takePersistableUriPermission`; kaynak kaybolursa "Kaynak video bulunamadı".
- [ ] FAIL → uygula → PASS.

---

# FAZ C — Akış sıralaması ve izleyici kontrolleri

### Task C1: İzleme olayları

**Files:** tablo `shorts_watch(short_id, user_id, watch_ms, loops, completed, skipped, day date)` UQ(short, user, day) (şema 5; 180 günde budanır, mevcut `prune_views` cron'una eklenir); `POST /shorts/events` (≤ 50 olay tek istekte; oturumsuz → yalnız `view_count`); `rank_score`'u aynı istekte artımlı `UPDATE … SET rank_score = rank_score + ?`; Android `data/repository/WatchEventQueue.kt` (Room `tok_watch_events`; 20 olayda ya da arka plana geçince gönder), `WatchSample`.
- `data class WatchSample(val shortId: Long, val watchedMs: Long, val durationMs: Long, val loops: Int) { val skipped get() = watchedMs < 2000; val completed get() = watchedMs >= 0.9 * durationMs || loops > 0 }`.
- Test: `WatchEventQueueTest` — başarısızlıkta silinmez, başarıda silinir, 50'den fazlası parçalanır; `WatchSampleTest`; smoke `events_batch_single_request` (50 olay ≤ 3 sorgu grubu).
- [ ] FAIL → uygula → PASS.

### Task C2: Sıralayıcı, İlgilenmiyorum, anahtar kelime filtresi, akışı sıfırla

**Files:** Create `Support/FeedScore.php` (saf: ağırlıklar, `recency`, `diversify`, keşif yuvası), `Storage/ShortsFeedRanker.php`; tablolar (şema 5) `shorts_not_interested(user_id, short_id)` UQ, `shorts_tag_affinity(user_id, tag_key, score float)` UQ (kullanıcı başına en iyi 30 tutulur), `shorts_keyword_filters(user_id, keyword varchar(40))`; API `POST /shorts/{id}/not-interested`, `GET|POST|DELETE /me/shorts/keyword-filters`, `POST /me/shorts/feed/reset`; Modify `ShortsRepository::for_you()` → `ShortsFeedRanker::page()` (aday yoksa eski kural).
- Ranker: tek SQL — `rank (published, privacy, rank_score)` indeksinden son 30 gün ≤ 200 aday, kullanıcının 30 etiketiyle `LEFT JOIN tags` toplamı, `recency` SQL'de; PHP'de yalnız `diversify` + keşif yuvası; sonuç kullanıcı başına 10 dk transient (sayfalar bu listeden kesilir).
- Test `describe('FeedScore')`: tam izleme > beğeni; ilgilenmiyorum etiketi olan aynı ilgideki diğerinden düşük; 72 saatte `recency == 0.5`; `diversify` 3. aynı yaratıcıyı iter; keşif `ceil(0.2*n)`. Smoke: filtre kelimesi geçen video akışta yok; önbellekli ikinci sayfa yeni sıralama sorgusu atmaz.
- [ ] FAIL → uygula → PASS; `docs/10` §8 yeniden yazılır.

### Task C3: Arkadaşlar akışı, izleme geçmişi, ekran süresi

**Files:** `feed()` `tab=friends` (karşılıklı takip; boşsa "Arkadaşlarının takip ettikleri" önerileri); `GET /me/shorts/history?offset=`, `DELETE /me/shorts/history`; Android `shorts/profile/WatchHistoryScreen.kt`, `shorts/wellbeing/ScreenTime.kt` (günlük sınır 40/60/90/120 dk PIN'li, mola hatırlatıcısı 10/20/30 dk, `tok_minutes_<yyyy-MM-dd>`).
- Test `ScreenTimeTest`: gün değişince sıfır; sınırda `shouldBlock()`; hatırlatıcı N dakikada bir kez.
- [ ] FAIL → uygula → PASS.

---

# FAZ D — Gelen kutusu

### Task D1: Etkinlik filtreleri

**Files:** `notifications()` `kind=all|likes|comments|mentions|followers`; Android `shorts/inbox/TokInboxScreen.kt` (filtre çipleri, tür ikonları, okunmamış noktası); yeni türler: `mention`, `repost`, `comment_reply`, `comment_like`, `pin`, `scheduled_live` (hepsi kuyruktan).
- Test smoke: `kind=mentions` yalnız bahsetmeler.
- [ ] FAIL → uygula → PASS.

---

# FAZ E — Oluşturma stüdyosu

### Task E1: Uygulama içi kamera

**Files:** `libs.versions.toml` (`camerax = "1.4.1"`: core, camera2, lifecycle, video, view), `AndroidManifest.xml` (`CAMERA`, `RECORD_AUDIO`), Create `shorts/create/TokCameraScreen.kt`, `shorts/create/ClipStack.kt`.
- `class ClipStack(maxMs: Long = 180_000) { fun push(clip: RecordedClip): Boolean; fun undo(): RecordedClip?; val totalMs: Long; val segments: List<Float> }`, `data class RecordedClip(val uri: Uri, val durationMs: Long, val speed: Float)`; hızlar `listOf(0.3f, 0.5f, 1f, 2f, 3f)`; zamanlayıcı 3/10 sn; çevir, flaş; basılı tut/dokun kayıt; parça çubuğu; "Galeri" mevcut seçiciye.
- Birleştirme: tek klip ve hız 1x ise dosya olduğu gibi gider; aksi `Composition(EditedMediaItemSequence)` + `SpeedChangeEffect`.
- Test `ClipStackTest`: 180 sn aşımı reddedilir; `undo` son parçayı çıkarır; `segments` toplamı `totalMs/maxMs`; `needsEncode()` tek 1x klipte false.
- [ ] FAIL → uygula → PASS; kamera telefonda denenecek.

### Task E2: Düzenleyici — metin, çıkartma, filtre, kapak

**Files:** Create `shorts/create/TokEditorScreen.kt`, `shorts/create/TokEdits.kt`.
- `data class TokEdits(val texts: List<TextLayer> = emptyList(), val stickers: List<StickerLayer> = emptyList(), val filter: TokFilter = TokFilter.None, val coverMs: Long = -1, val coverText: String = "") { val needsEncode: Boolean }` (kapak alanları yeniden kodlama gerektirmez); `enum class TokFilter { None, Warm, Cool, Mono, Vivid, Fade }`; `TextLayer(text, xFrac, yFrac, scale, color, startMs, endMs)`; `fun TokEdits.toEffects(w: Int, h: Int): List<Effect>` (`OverlayEffect` + `TextOverlay`/`BitmapOverlay`, `RgbMatrix`/`Contrast`).
- Kapak: zaman şeridi + kapak yazısı (≤ 60); `CoverFrames` karanlık kare kuralı varsayılan.
- Test `TokEditsTest`: boş düzenleme `needsEncode == false` ve efekt yok; yalnız kapak yazısı `needsEncode == false`; kesirler 0..1'e kırpılır; kapak yazısı 60'ta kesilir.
- [ ] FAIL → uygula → PASS.

### Task E3: Bu sesi kullan ve seslendirme

**Files:** ses sayfasında "Bu sesi kullan" → kamera; kaynak sesi Transformer ile ses-only çıkarılıp kayıtta çalınır, sonuçta video sesi değiştirilir; `complete_upload` `sound_id` alır (yeni ses açmaz, `use_count` +1); düzenleyicide mikrofon seslendirmesi + orijinal ses seviyesi 0–100.
- Test smoke: `sound_id` ile yükleme yeni ses açmaz; gizli kaynağın sesi 403.
- [ ] FAIL → uygula → PASS.

### Task E4: Stitch

**Files:** Create `shorts/create/Stitch.kt`; kaynak videonun seçilen 1–5 sn'si + yeni kayıt, sıralı `EditedMediaItemSequence`; sunucu `stitch_of` doğrulaması (`allow_stitch=0` ya da görünmez → 403 `STITCH_OFF`); videoda "@kaynak videosundan Stitch" çipi.
- Test: smoke `stitch_respects_flag`; `StitchPlanTest` — kaynak kesiti 1000..5000 ms'e kırpılır.
- [ ] FAIL → uygula → PASS.

---

# FAZ F — Bitiş

### Task F1: Belgeler, sürüm, derleme

- [ ] `docs/10-animehtok.md`: §4 tablo, §7 REST, §8 sıralama, yeni §11 Gizlilik, §12 Hayalet bağlantı (parmak izi ön koşulu + statik klasör), §13 Stüdyo, §14 Bildirim kuyruğu ve sunucu sınırları, §15 Kapsam dışı ve nedenleri.
- [ ] `docs/04-backend-api.md`, `docs/05-android-app.md`, readme, `docs/YAPILACAKLAR.md` (ASR, sesli yorum, CANLI, DM, Düet ileride).
- [ ] Sürümler: eklenti 0.7.0, uygulama 0.7.0 / 13.
- [ ] Tümü: `php tests/run.php`, `php tests/smoke/run.php`, `php tests/sql/run.php`, `tools/checks/*`, `bash ~/toolchain/build.sh assembleDebug testDebugUnitTest`, `tools/build-plugin.sh`.
- [ ] Çıktı: `cikti/animeh-0.7.0.apk`, `cikti/animeh-eklenti-0.7.0.zip`. Canlıya kurulum, hayalet klasörün kurulması ve commit/push kullanıcı onayıyla.

---

## Sıra ve bağımlılıklar

A1 → (A2…A6) → B0 → B1 → B2 → (B3…B9) → C1 → C2 → C3 → D1 → E1 → E2 → E3 → E4 → F1.
Her faz sonunda APK + eklenti zip'i telefonda denenebilir.

**Büyüklük:** 25 görev; sunucuda ~30 yeni uç, 13 yeni tablo + 1 kuyruk; Android'de ~16 yeni ekran/bileşen.
