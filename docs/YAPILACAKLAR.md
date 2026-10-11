# Yapılacaklar (sonraya bırakılanlar)

2026-10-10'da konuşuldu; sırası kullanıcıyla birlikte belirlenecek.

## Düzeltmeler
1. `/chapters/{id}/pages` yayınlanmamış (taslak) bölüm ve eserleri giriş yapmış herkese açıyor — yayın kontrolü eklenmeli.
2. Shorts yüklemesi: istemcinin bildirdiği `content_type` B2'ye yazılıyor, boyut sınırı parça bağlantılarında imzalanmadığı için aşılabiliyor, kullanıcı başına yükleme sınırı yok.
3. Canlı sitede `/wp-json/wp/v2/users` yönetici kullanıcı adını gösteriyor — eklentiden kapatılmalı.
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

## Bilinçli olarak yapılmayan
- Alt menüde "Ana Sayfa"nın iki satıra bölünmesi yalnızca "Yönetim" sekmesi olan yönetici/moderatörlerde oluyor; normal kullanıcılarda sorun yok.
