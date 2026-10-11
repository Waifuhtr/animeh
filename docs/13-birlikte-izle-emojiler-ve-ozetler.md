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

## 6. Zorunlu uygulama güncellemesi (uygulama 0.6.8, eklenti 0.6.6)

1. Yeni APK'yı derle ve bir yere yükle (aynı imzayla; yoksa eskinin üstüne kurulmaz).
2. WordPress → Animeh → Entegrasyonlar → **Uygulama güncellemesi**:
   - **Eski sürümleri güncellemeye zorla**: işaretle,
   - **En yeni sürüm**: örneğin `0.6.9`,
   - **İndirme bağlantısı**: APK'nın adresi,
   - **Yenilikler**: her satır bir madde,
   - **Nasıl güncellenir**: boş bırakırsan varsayılan adımlar.
3. Kaydet. Bu sürümden eski uygulamalarda kapatılamayan, uyarı işaretli
   güncelleme ekranı çıkar (geri tuşu çalışmaz, oynatıcı da kilitlenir).
   "Güncelle" bağlantıyı açar; yanındaki **Nasıl güncellenir?** adımları
   gösterir. Uygulama ayarları açılışta ve uygulama her öne geldiğinde (en
   fazla 10 dakikada bir) sorar; son cevap telefonda saklandığı için
   internetsiz açılışta da ekran çıkar.
4. Yeni sürümü kuran kullanıcıya ilk açılışta bir kez **teşekkür** penceresi
   ve yenilikler gösterilir.

Not: Bu özellik 0.6.8 ile geldi. 0.6.8'den eski telefonlar ekranı göremez;
onlara 0.6.8'i bir kez elle kurdurmak gerekir. Sonraki her sürümde bu
ekran kendiliğinden çıkar.
