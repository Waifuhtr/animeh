# Yapılacaklar (sonraya bırakılanlar)

2026-10-10'da konuşuldu; sırası kullanıcıyla birlikte belirlenecek.

## Düzeltmeler
1. ~~`/chapters/{id}/pages` taslakları açıyor~~ — 0.6.7'de kapatıldı.
2. ~~Shorts yüklemesi: içerik türü, boyut, kullanıcı başına sınır~~ — 0.6.7'de kapatıldı (tür sunucuda, gerçek boyut HEAD ile, günde 20 video).
3. ~~`/wp-json/wp/v2/users` yönetici adını gösteriyor~~ — 0.6.7'de kapatıldı (eklenti canlıya yüklenince etkin olur).
4. `roman-jikan-duzeltmeler` dalı GitHub'a gönderilip varsayılan dala birleştirilmeli (CI ve ekran testleri çalışsın).
5. Canlı sitede manga olmayan eserlerin bölümlerine bağlı sayfa kayıtları var (2026-10-11'de görüldü: "Overflow" bölümleri 13–20, "Love Me: Hide and Seek" bölümü 21). 0.6.4 eklentisi ve 0.6.5 uygulaması bunları yok sayıyor; kayıtların silinmesi kullanıcının onayını bekliyor.

## Özellikler
1. Çevrimdışı okuma (manga ve roman bölümlerini indirme).
2. Toplu manga yükleme (bir zip içinde birden çok bölüm klasörü → bölümler otomatik).
3. MangaBaka'dan toplu bilgi doldurma (eksik eserler için öneri + onay).
4. Okuyucu: manga için sayfa sayfa okuma ve yakınlaştırma; sonraki bölüme otomatik geçiş.
5. Bildirim tercihleri (anime / manga / roman ayrı ayrı).
6. Arama geçmişi ve "Sana önerilenler" rafı.
7. Galeriyi GitHub Pages'te yayınlamak.

## Kurulumda yapılacak (0.6.5 eklentisi)
- Entegrasyonlar sayfasında "Kaydederken oda kurallarını Firebase'e yükle" işaretlenip kaydedilmeli; yoksa tepkiler, ortak reklam arası ve "Hazır mısın?" çalışmaz.

## AnimehTok (TikTok güncellemesi — 0.7.0)

### Tamamlananlar
- [x] Faz A: `TokShell` (5 sekmeli alt çubuk), akış katmanı, uzun basma menüsü, hareket hakemi (`TokGestureArbiter`), TikTok yorum yaprağı, Keşfet ızgarası ve sekmeli arama.
- [x] Faz B: `NotificationQueue` (WP-Cron + yanıt sonrası drenaj), `ShortsSchema` v4, `everyone`/`friends`/`self` gizlilik, hayalet bağlantı (`/tok/` + `tok-ghost`), filigransız indirme, iki yönlü engelleme, şikâyet kuyruğu + admin Şikâyetler sekmesi (hedef önizlemeli), profil kütüphanesi (koleksiyonlar `contains`, oynatma listeleri, sabitlenmiş videolar, beğenilenler, profil görüntülemeleri), yorum sabitleme/beğenmeme/`@bahsetme`, cihaz içi taslaklar (Room v5) ve planlı yayın (`publish_at` + 10 dk WP-Cron).
- [x] Faz C: `WatchEventQueue` (Room `tok_watch_events` → `POST /shorts/events`), `ShortsFeedRanker` (10 dk transient), İlgilenmiyorum, anahtar kelime filtreleri, akışı sıfırla, Arkadaşlar akışı (+ öneriler), izleme geçmişi ve ekran süresi kapısı (`TokScreenTimeGate`).
- [x] Faz D: Gelen kutusu tür filtreleri (`all|likes|comments|mentions|followers`) ve yeni bildirim türleri.
- [x] Faz E: CameraX çoklu klip kamera, Media3 Transformer düzenleyici (metin/çıkartma/filtre/kapak), ses yeniden kullanımı (`sound_id`), seslendirme ve Stitch (`stitch_of`).
- [x] Faz F1 belgeleri: `docs/10-animehtok.md`, `docs/04-backend-api.md`, `docs/05-android-app.md`, `docs/YAPILACAKLAR.md`, `wordpress-plugin/animeh/readme.txt`.

### Açık kalanlar
- [ ] Kamera, Stitch ve Media3 Transformer akışları gerçek telefonda denenmeli.
- [ ] App Links (`https://<alan>/tok/*`) için release APK'sinin SHA-256 parmak izi Entegrasyonlar ekranına girilmeli.
- [ ] `tok-ghost` klasörünün canlı site köküne (`tok/`) kurulması (Entegrasyonlar'daki düğmeyle, kullanıcı onayıyla).
- [ ] `ShortsFeedRanker` sıralayıcısının canlı sunucu yükü (CPU, SQL ve 10 dk transient isabet oranı) izlenmeli.
- [ ] `SOUND_OFF`, `STITCH_OFF` ve `BAD_SCHEDULE` hata yolları için duman testi yok — eklenmeli.

## Bilinçli olarak yapılmayan
- Alt menüde "Ana Sayfa"nın iki satıra bölünmesi yalnızca "Yönetim" sekmesi olan yönetici/moderatörlerde oluyor; normal kullanıcılarda sorun yok.
- AnimehTok kapsam dışı bırakılanlar: Düet, doğrudan mesajlar (DM), paylaşım yaprağı/Open Graph, filigran, CANLI yayın, AR yüz efektleri, otomatik altyazı (ASR) ve sesli/GIF yorum (`docs/10-animehtok.md` §15).
