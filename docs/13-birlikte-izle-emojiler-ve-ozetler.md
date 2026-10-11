# Birlikte izleme, özel emojiler, takvim ve özetler

Uygulama 0.6.6 / eklenti 0.6.5 ile gelenler.

## 1. Birlikte izleme artık bölüm ekranında

- **Oda açma:** Bölüm ekranında **Birlikte izle** düğmesi. Oda açılınca ekrandan
  çıkılmıyor; açan kişinin konumu hemen odaya yazılıyor.
- **Katılma:** Davet bağlantısı, bildirim ya da Odalar listesi doğrudan odanın
  bölümünü açıyor. Girilemezse ekranda nedeni yazıyor (eskiden sessizce ana
  sayfada kalıyordu).
- **Dikey ekran:** Videonun altında kişi sayısı ve avatarlar, oda kodu,
  **Hazır mısın? / Davet et / Bağlantı / Bölümler** düğmeleri ve sohbet.
- **Tam ekran:** Sağ üstte kişi sayısı (dokununca sağdan sohbet paneli açılır),
  sol altta son mesajlar birkaç saniye görünüp kaybolur.
- **Tepkiler:** Sohbetin üstündeki hızlı tepkiler ve **+ Tepki** ile özel
  emojiler; ekranda yukarı doğru uçarak herkese görünür.
- **Hazır mısın?:** Herkes durur; "Hazırım" diyenler sayılır, herkes hazır
  olunca (ya da soran "Şimdi başlat" deyince) 3-2-1 sonra herkes aynı saniyeden
  başlar.
- **Bölüm değişimi:** Odadaki biri başka bölüm açarsa herkes o bölüme geçer.

## 2. Reklamlar

- **Reklam öncesi not:** Her reklamdan önce, tek başına da birlikte izlerken de
  "Reklam N saniye içinde başlıyor" kartı ve yönetim panelinde yazılan not
  görünür (WordPress → Entegrasyonlar → Reklam öncesi not; süre 0 ise kart
  çıkmaz).
- **Birlikte izlerken:** Reklam arasını odanın tek bir telefonu başlatır
  (odadaki en küçük kullanıcı kimliği; o çıkarsa sıradaki). Herkesin oynatıcısı
  aynı anda durur, herkes kendi reklamını izler; bitiren "Diğerleri reklamı
  izliyor (2/3)" ekranında bekler. Herkes bitince birlikte devam edilir.
  Reklam gelmeyen ya da bağlantısı kopan kimseyi beklemez; en fazla 90 sn.
- **Düzeltme:** Reklam atlandıktan sonra bölüm artık kendiliğinden devam ediyor.

## 3. Firebase kuralları

Tepkiler, ortak reklam arası ve "Hazır mısın?" yeni yollar kullanıyor
(`reactions`, `ad`, `ready`). Kurallar güncellenmezse bu üçü çalışmaz, sohbet ve
senkron eskisi gibi çalışır. Güncellemek için Entegrasyonlar sayfasında **"Kaydederken oda
kurallarını Firebase'e yükle"** kutusunu işaretleyip kaydet (ayrıntı:
`07-firebase-kurulumu.md`).

## 4. Özel emojiler

- **Ekleme:** Yönetim → **Emojiler**. Bir ya da birden çok resim seçilir;
  PNG, GIF, WebP (hareketli olabilir), en fazla 512 KB ve 512×512.
- **Kısa ad:** Tek dosyada elle yazılır, toplu yüklemede dosya adından gelir
  (`Gülen Kedi.gif` → `:gulen_kedi:`). Sonradan değiştirilebilir ya da
  silinebilir. Yalnızca yöneticiler ekleyebilir.
- **Kullanım:** Birlikte izle sohbetinde, tepkilerde ve eleştirilerde 😊
  düğmesindeki seçiciyle eklenir; metinde `:ad:` olarak saklanır ve resim
  olarak çizilir. Silinen emoji düz yazı olarak kalır.
- **Sunucu:** `GET /emojis`, `GET/POST /admin/emojis`,
  `POST/DELETE /admin/emojis/{id}`. Dosyalar `uploads/animeh-emojis`.

## 5. Diğerleri

- **Yayın takvimi:** Keşfet → Takvim. Devam eden serilerin son bölümlerinin
  yüklendiği günlerden haftanın günü tahmin edilir; sıradaki tarih gösterilir
  (`GET /catalog/schedule`).
- **Arkadaş etkinliği:** Arkadaşlar → Etkinlik. Arkadaşların son iki haftada
  izledikleri / okudukları. "İzlediklerimi arkadaşlarım görsün" anahtarı
  kapatılınca kimsenin akışında çıkmazsın (`GET /social/activity`,
  `GET/POST /me/privacy`).
- **Rozetler:** Profilde; izlenen bölüm, saat, okunan manga/roman bölümleri ve
  favorilere göre telefonda hesaplanır.
- **Özetin:** Profil → Özetin. Bu ay / bu yıl izleme süresi, bölümler, aktif
  gün, en çok izlenenler ve türler; paylaş düğmesi kartı resim olarak paylaşır
  (`GET /me/recap?period=month|year`).
- **Uyku zamanlayıcısı:** Oynatıcı ayarlarında: bölüm bitince ya da
  15/30/45/60 dk sonra durur.
- **Tam siyah tema:** Ayarlar → Görünüm.
- **Ana ekran widget'ı:** "Animeh · Devam et". Son kaldığın bölüm; animede
  doğrudan oynatıcıyı, manga/romanda eserin sayfasını açar.
