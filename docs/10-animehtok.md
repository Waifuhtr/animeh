# AnimehTok

Kaydırmalı kısa video rafı. Aynı Animeh hesabı, aynı Backblaze kovası, ama
kendi tabloları ve kendi sayıları.

---

## 1. Neden kendi tabloları

Manga okuyucusu tersine kurulmuştu: bir bölüm bir `episodes` satırı, bir sayfa
bir saniye. Bu, kütüphaneyi, favorileri, geçmişi ve "devam et" özelliğini
bedavaya kazandırdı — ve her "izlenen" sayısını sessizce şişirdi, ta ki her
sorgu `kind` demeyi öğrenene kadar.

Aynı takas AnimehTok için ikinci kez teklif edildi. Cevap bu sefer hayır:

- Burada hiçbir şey `animeh_history`'ye yazmıyor.
- Burada hiçbir şey puan vermiyor.
- Burada hiçbir şey sıralama tablosuna girmiyor.
- Profilde **ayrı bir AnimehTok kartı** var: video sayısı, alınan beğeni,
  izlenme, takipçi. Kendi birimleriyle.

Bu bir yorum değil, **test edilen bir sözleşme**: duman koşucusunda bir kontrol
akış/video/görüntülenme uçlarını çalıştırıp `animeh_history`, `animeh_points`
ya da `animeh_user_lists` adı geçen tek bir sorgu veya yazma çıkarsa düşüyor.

---

## 2. Depolama düzeni

İstenildiği gibi:

```
animehtok/
└── kaan-7/                        ← kullanıcı adı + hesap kimliği
    ├── dans-videosu.mp4
    ├── dans-videosu-kapak.jpg
    ├── ikinci-video.mp4
    └── ikinci-video-kapak.jpg
```

Ad slug'a çevriliyor, çünkü bir görünen ad eğik çizgi taşıyabilir ve
anahtardaki bir eğik çizgi kimsenin kastetmediği bir klasördür. Hesap kimliği
ekleniyor, çünkü iki "kaan" aynı klasörü paylaşmamalı ve bir ad değişikliği
zaten yüklenmiş videoları öksüz bırakmamalı.

Kapak videonun yanında duruyor, ayrı bir klasörde değil: bir yaratıcının
klasörünü silmek kapaklarını da götürsün diye.

---

## 3. Yükleme yolu

Video **PHP'nin içinden geçmiyor**. Bölüm yükleyicisinin kanıtladığı aynı
şekil:

```
telefon                     eklenti                    Backblaze
   │                           │                           │
   ├─ POST /shorts/uploads ───►│                           │
   │  (ad, boyut, açıklama)    ├─ çok parçalı başlat ─────►│
   │◄── her parça için imzalı ─┤                           │
   │    URL + slug             │                           │
   │                           │                           │
   ├─ PUT parça 1 ─────────────┼──────────────────────────►│
   ├─ PUT parça 2 ─────────────┼──────────────────────────►│
   │                           │                           │
   ├─ POST /shorts/uploads/complete ──►│                    │
   │  (anahtar, upload_id, ETag'ler)   ├─ tamamla ─────────►│
   │◄── kaydedilmiş video ─────────────┤                    │
   │                                   │                    │
   ├─ POST /shorts/{id}/cover ────────►│  (küçük, JPEG)     │
```

Kırk megabaytlık bir video PHP'den geçerse başkasının sunucusunda sırasıyla
`upload_max_filesize`, bellek sınırı ve yürütme zaman aşımına çarpar.

**Tamamlama anahtarı doğruluyor.** Gelen anahtar hesabın kendi ön ekiyle
başlamıyorsa 403. Bu kontrol olmasa, giriş yapmış biri farklı bir anahtar
göndererek herhangi bir yaratıcının klasörüne yükleme bitirebilirdi.

Slug'ı **sunucu seçiyor**, telefon değil: slug hem kovadaki dosya adı hem de
videonun adresi, ve ikisi de istemcinin seçeceği şey değil.

### Sınırlar

| | |
| --- | --- |
| En uzun video | 3 dakika |
| En büyük dosya | 300 MB |
| En uzun açıklama | 2200 karakter |
| En uzun yorum | 1000 karakter |
| Bir açıklamadan alınan en fazla etiket | 20 |

Uzunluk ve boyut telefonda da kontrol ediliyor, yani üç saatlik bir film
üç yüz megabayt yüklendikten sonra değil, seçildiği anda reddediliyor.

### Kesme

Yükleme ekranında videonun uzunluğu boyunca iki tutamaklı bir çubuk var.
Dokunulmazsa videonun tamamı gider ve **yeniden kodlama hiç çalışmaz** —
kullanmadığın bir özellik için pil harcamıyorsun. Tutamaklardan biri
oynatıldığı anda kesme devreye giriyor.

Kesme `MediaItem.ClippingConfiguration` ile yapılıyor, yani oynatıcının
okuduğu aynı yapı. `startsAtKeyFrame` bilerek açılmadı: anahtar kareye
yuvarlamak daha ucuz olurdu ama telefon kayıtlarında anahtar kareler
saniyelerce aralıklı, ve tutamağı koyduğun yerden iki saniye uzakta biten
bir kesme senin istediğin kesme değil.

İki sonucu var:

* **Sınırlar kesilmiş uzunluğa bakıyor.** Dört dakikalık bir kaydın on beş
  saniyesini yükleyebilirsin; eskiden bütünüyle reddedilirdi. Boyut sınırı da
  aynı şekilde oranlanıyor — kesilen payın dosyanın kendi bit hızındaki
  karşılığı. Yeniden kodlama bunu daha da küçülttüğü için tahmin hep yukarı
  yanılıyor, ki bir sınır için doğru yön bu.
* **Kesme başarısız olursa yükleme durur.** Küçültme için "olmazsa orijinali
  gönder" doğru takas, kesme için değil: on beş saniye isteyip üç dakika
  yüklemiş olmayı ancak yayınladığın şeyi izleyerek fark ederdin.

Kapak karesi kesilmiş dosyadan alınıyor, orijinalden değil.

---

## 4. Özellikler

Tok modu kendi kabuğuyla (`TokShell`) açılır; alt çubuk **Ana sayfa · Arkadaşlar · Oluştur (+) · Gelen kutusu · Profil** sekmelerini taşır ve video akışlarında ekran süresi kapısı (`TokScreenTimeGate`) devrededir. Akış üç sekmeli: **Senin İçin** (`foryou`), **Takip** (`following`) ve **Arkadaşlar** (`friends` — karşılıklı takip; liste boşsa önerilen yaratıcılar `suggestions` ile döner).

| | |
| --- | --- |
| Beğeni | Ekranda anında, sunucuya sonra; reddedilirse geri alınır. |
| Yorum | Tek seviye yanıt, sıralama (`top`/`new`), sabitleme (yalnız video sahibi, video başına 1), yaratıcı beğenisi (`creator_liked`), özel beğenmeme (sayı gösterilmez, `top` sıralamasında düşürür), şikâyet, `@bahsetme` önerisi (`/shorts/users/suggest`), video başına yorum kapatma (`allow_comments = 0` → `403 animeh_comments_off`). |
| Uzun basma menüsü | Videonun ortasına uzun basınca video durur ve alt yaprak açılır: favori (kaydet), videoyu cihaza kaydet (filigransız indirme), repost, Stitch, koleksiyona ekle, bağlantı kopyala; altta oynatma hızı (`0.5x/1x/1.5x/2x`), temiz ekran, otomatik kaydırma, veri tasarrufu, İlgilenmiyorum, Şikâyet et (kendi videosunda Sil). |
| Hareketler | Kenarda basılı tutunca `2x` hız (bırakınca önceki hıza döner), sola kaydırınca yaratıcı profili, ilerleme çubuğunda sürükleme (`TokGestureArbiter`). |
| İzleme olayları | Room `tok_watch_events` kuyruğu → `POST /shorts/events`; 20 olayda veya arka plana geçince toplu gönderilir (en çok 50/istek, çevrimdışı tavan 1000). |
| Kütüphane ve profil | Favori koleksiyonları (`GET /me/shorts/collections?short_id=` ile `contains` bayrağı, gizli/herkese açık), sıralı oynatma listeleri (yalnız kendi videoların), en çok 3 sabitlenmiş video (`409 PIN_LIMIT`), beğenilenler sekmesi (`liked_public` / `animeh_tok_liked_public`, varsayılan gizli), karşılıklı profil görüntülemeleri (`profile_views` / `animeh_tok_profile_views`), izleme geçmişi. |
| Gizlilik ve güvenlik | Video başına `everyone` / `friends` (karşılıklı takip) / `self`; yorum/Stitch/indirme izin anahtarları; iki yönlü engelleme (`BLOCKED`); video/yorum şikâyeti ve yönetim panelinde hedef önizlemeli **Şikâyetler** sekmesi. |
| Oluşturma ve yayın | Uygulama içi çoklu klip kamera, metin/çıkartma/filtre/kapak düzenleyici, cihaz içi taslaklar (Room `tok_drafts`), planlı yayın (`publish_at` + 10 dk WP-Cron `animeh_tok_publish_due`), ses yeniden kullanımı (`sound_id`), Stitch (`stitch_of`). |
| Takip | **Tek yönlü**, onaysız. Karşılıklı takip `friends` gizliliğini ve Arkadaşlar akışını açar. |
| Ses | Her videonun bir sesi var; ses sayfasından "Bu sesi kullan" ile yeni video çekilebilir. |
| Etiket | Açıklamadaki `#etiket`'ler ayrıştırılıp indeksleniyor; Keşfet ızgarası, etiket sayfası ve öne çıkan etiketler. |
| Arama | `type=top|videos|tags|sounds|creators` sekmeleri ve yerel arama geçmişi. |
| Derin bağlantı | `https://<alan>/tok/<slug>` ve `animeh://tok/<slug>` + WordPress'e uğramayan statik `tok-ghost` sayfası. |
| Moderasyon | Yönetim panelinde **Videolar** ve **Şikâyetler** sekmeleri (`AdminShortsScreen`); silme zinciri tüm ilişkili satırları temizler. |

**Kapsam dışı bırakılanlar** (Düet, DM, paylaşım yaprağı, filigran, CANLI vb.) ve nedenleri **§15**'te.

### Ses neden kendi dosyası değil

Bir ses, geldiği videonun sesidir. Ayrı bir kopya saklamak aynı baytlar için
faturayı ikiye katlardı. `origin_short_id` sesin çalındığı videoyu gösteriyor;
o video silinirse ses, kendisini kullanan bir sonraki videoya taşınıyor ve
başka kullanan kalmadıysa siliniyor.

### Türkçe etiketler

`Support/Hashtag` saf bir sınıf ve test edilmiş, çünkü aynı kuralı iki dil
uyguluyor: uygulama etiketin altını çizmek için, sunucu indekslemek için.

Var olma sebebi Türkçe: `strtolower("İZLE")` varsayılan Unicode kurallarıyla
birleşen noktalı bir dizge üretir ve `"izle"` ile **eşleşmez**. Yani etiket
sayfası, yazılışa göre bazen boş çıkardı. Sınıf noktalı/noktasız çifti açıkça
eşliyor, böylece `#İZLE`, `#izle` ve `#ızle` aynı sayfaya düşüyor.

---

## 5. Giriş noktası

AnimehTok bir sekme değil, bir **mod**. Ana sayfadayken **Ana Sayfa** sekmesine
tekrar basınca bir sayfa açılıyor:

> **AnimehTok**
> Kaydırarak izlenen kısa videolar. İzleme süresi ve puan buraya işlemez.
> [ Kısa video moduna geç ]
> [ Ana sayfada kal ]

Altıncı bir sekme olsaydı, hiç istemeyen birinin de her açılışta karşısında
olurdu. Profildeki AnimehTok kartından da açılıyor.

Tok moduna girilince `TokShell` devreye girer: siyah (diğer sekmelerde `#121212`)
alt çubukta **Ana sayfa · Arkadaşlar · Oluştur (+) · Gelen kutusu · Profil**
yer alır; ortadaki `+` sekme değiştirmez, kamerayı açar. Ana sayfa akışında
üst çubukta sola "Animeh'e dön", ortaya **Keşfet · Takip · Senin İçin**, sağa
arama düğmesi oturur. Video izlenen sekmelerde (`Ana sayfa`, `Arkadaşlar`)
`TokScreenTimeGate` günlük süre sınırını (PIN'li) ve mola hatırlatıcısını
uygular.

---

## 6. Oynatma

Akış tek bir ExoPlayer kullanıyor ve **tüm sayfa listesini ona çalma listesi
olarak veriyor**. Sayfa değişince `seekToDefaultPosition(sayfa)` çağrılıyor.

Bu, bir sonraki videonun anında başlamasının sebebi: ExoPlayer kendi
kendine ileriyi tamponluyor. Ayrıca bir telefonun kod çözücü sayısının, biri
bir dakikada yirmi videoyu geçerken ayakta kalabileceği tek düzen bu — her
sayfa için bir oynatıcı kurup yıkmak değil.

Döngü `REPEAT_MODE_ONE` ile **değil**, sona gelince başa sararak yapılıyor —
sebebi aşağıdaki 6.5'te. İlerlemek pager'ın işi, oynatıcının değil.

---

## 6.5 Hız: neden onlarca saniye sürüyordu

İlk sürümde videolar başlamadan önce onlarca saniye geçiyordu. Dört sebep
vardı ve en büyüğü hiç dokunmadığım bir varsayılandı.

### 1. ExoPlayer ilk kareden önce 2.5 saniyelik medya bekliyor

`bufferForPlaybackMs` varsayılanı 2500. Telefonla çekilmiş bir klip 10–25 Mbps
akıyor, yani 2.5 saniyesi **üç ila sekiz megabayt** — hiçbir şey görünmeden
önce yirmi saniyelik indirme. O varsayılan iki saatlik bir film için yazılmış:
jenerikten önceki fazladan bir saniye görünmez, ortadaki bir takılma görünür.
Kısa videoda denklem ters.

Artık **250 ms**. Kısa video on beş saniye ve kendi kendine baştan başlıyor;
korunacak derin bir ön yükleme yok.

### 2. `REPEAT_MODE_ONE` bütün ön yüklemeyi kapatıyordu

ExoPlayer zaman çizelgesindeki *bir sonraki pencereye* doğru tamponluyor.
Repeat-one altında bir sonraki pencere mevcut pencerenin kendisi — yani
oynatıcı sonraki videoya **hiç dokunmuyordu**. İkinci, üçüncü, onuncu videonun
da yavaş olmasının sebebi buydu; "yavaş" değil "bozuk" hissettiren kısım da bu.

Repeat artık kapalı; döngü sona gelince başa sarılarak yapılıyor. Çalma
listesi ileriye tamponlamakta serbest.

### 3. Hiçbir şey saklanmıyordu

Geri kaydırmak az önce izlenen videoyu yeniden indiriyordu. 256 MB'lık disk
önbelleği geri dönmeyi anlık yapıyor.

### 4. Akış yükü video başına beş sorgu yapıyordu

Ses, etiket, takip, yaratıcı ve sesin çalındığı video — hepsi döngünün içinde,
her video için ayrı. On videoluk bir sayfa, telefona tek bayt video verilmeden
önce elli sorgu ve kırk imza. Hepsi sayfa başına tek sorguya indi.

Ölçüldü: **1 video 4 sorgu, 8 video 4 sorgu.** Geri aldığımda 1 video 6,
8 video 20 oluyor. Duman koşucusundaki kontrol mutlak sayıyı değil, video
sayısıyla artan sorgu sayısını arıyor.

### 5. Hızlı kaydırma ön yüklemeyi aşıyordu

ExoPlayer kendi kendine ileriyi tamponluyor ama yalnızca **bir sonraki** öğeye,
ve ancak o andaki öğe dolduktan sonra. Düzenli bir kaydırma için yeterli, hızlı
bir kaydırma için değil: iki saniyede üç fiske ve dördüncü video sıfırdan
başlıyor — bir akışın "anında" hissini kaybettiği an tam olarak burası.

Artık sonraki **üç** videonun ilk birer megabaytı, oynatıcının okuduğu aynı
önbelleğe doğrudan yazılıyor (`CacheWriter`). Bir megabayt, 720p'ye yeniden
kodlanmış bir kısa videoda birkaç saniye — oynatıcının ilk kareyi göstermek
için beklediği çeyrek saniyenin kat kat üstünde. Ekrandaki video ilk 800
milisaniye bağlantıyı kendine alıyor, ondan sonra diğerleri başlıyor, ve her
kaydırma önceki ön yüklemeyi iptal ediyor.

### 6. Ön yükleme artık bağlantı hızına göre (0.6.9)

Sabit "sonraki üç videonun ilk 1 MB'ı" iki uçta da yanlıştı: hızlı bir
fiber hatta kaydırınca yine kısa bir bekleme oluyordu, yavaş bir mobil
hatta da ön yükleme ekrandaki videonun bant genişliğini yiyordu.
`ShortsPlayer.planFor(bit/sn)` artık hattın hızına göre plan seçiyor:

| Hız | Kaç video ileri | Sıradaki | Diğerleri | Bekleme |
|---|---|---|---|---|
| ≥ 20 Mbps | 4 | **tamamı** (en çok 24 MB) | 3 MB | 250 ms |
| 6–20 Mbps | 3 | 4 MB | 1.5 MB | 500 ms |
| 1.5–6 Mbps | 2 | 1.5 MB | 512 KB | 800 ms |
| < 1.5 Mbps ya da Veri Tasarrufu açık | 1 | 512 KB | — | 1.2 sn |

Hız iki kaynaktan okunuyor: ön yüklemenin kendi ölçtüğü aktarım hızı
(256 KB'tan büyük aktarımlar, yumuşatılmış) ve ExoPlayer'ın
`DefaultBandwidthMeter`'ı (süreç boyunca paylaşılan tek örnek, yani akışa
her girişte sıfırdan tahmin etmiyor). Hızlı hatta sıradaki video tamamen
diskte olduğu için kaydırma, ağdan değil önbellekten okuma oluyor.

İki hata da düzeltildi: bir video yazılmaya başlamadan "ısıtıldı" diye
işaretleniyordu, kaydırma yazmayı yarıda kesince bir daha hiç ısıtılmıyordu
— artık yalnızca yazma bitince işaretleniyor. Ve sıradaki videoların
kapak görselleri de (4 tane) önceden indiriliyor; önceden kapak ancak sayfa
çizilirken isteniyordu, hızlı kaydırmada önce siyah, sonra kapak, sonra
video görünüyordu.

### Ve asıl tavan: bit hızı

Yukarıdakiler ilk kare için gereken **bayt miktarını** düşürüyor ama **bit
hızını** düşürmüyor. 20 Mbps'lik bir dosya hiçbir ayarla mobil bağlantıda
akıcı olmaz — baytlar orada.

Bu yüzden video artık **yüklenmeden önce telefonda yeniden kodlanıyor**: kısa
kenar 720'ye kapatılıyor, yani 1080×1920 bir kayıt 720×1280 oluyor. Üç kez
ödüyor: izleyici baytların bir kısmını bekliyor, yükleyen yüklemenin bir
kısmını bekliyor, ve kova depolamanın ve çıkış trafiğinin bir kısmı için
faturalandırılıyor.

Kısa kenar, yükseklik değil. Telefon videosu dikey, yani yüksekliği uzun
kenarı: "720 yüksek" istemek 1080×1920'yi **405×720** yapardı — herkesin 720p
dediği şeyin dörtte bir genişliği, ve gözle görülür bulanık.

Bit hızı da artık burada hesaplanıyor. İlk sürüm onu Media3'e bırakıyordu —
bu yanlıştı ve dosyayı büyüttü; nedeni ve düzeltmesi **§6.17**'de.

Her şey **en iyi çaba**: kodlayıcısı reddeden bir cihaz, beklenmedik bir
codec, muxer'ın kabul etmediği bir dosya — hepsi orijinali yüklemeye geri
düşüyor, yani bu adım var olmadan önce ne oluyorsa o.

---

## 6.6 Ekrana yerleşme: yatay videonun yarısı neden kayboluyordu

İlk sürüm her videoyu `RESIZE_MODE_ZOOM` ile çiziyordu — yani ekranı
dolduruyor, taşanı kırpıyordu. Dikey bir video için doğru; yatay bir video
için görüntünün yarısını atmak demek.

Ama çözüm "her zaman sığdır" da değil. 9:16 bir klip 20:9 bir telefonda
genişliğinin yaklaşık beşte birini kenarlara veriyor, ve tam ekran izlensin
diye çekilmiş bir şeyi siyah çubuklara almak da yanlış cevap.

Bu yüzden sorulan soru **videonun ne kadarının kaybolacağı**, hangi yöne
uzun olduğu değil:

```
video  = yükseklik / genişlik
çerçeve = ekran yüksekliği / ekran genişliği

kayıp = 1 − min(video, çerçeve) / max(video, çerçeve)
```

`kayıp ≤ 0.25` ise doldur, değilse sığdır. Rakamlarla:

| video | 20:9 telefonda kayıp | sonuç |
| --- | --- | --- |
| 9:16 dikey | %20 | doldurur |
| 9:20 uzun dikey | %5 | doldurur |
| 1:1 kare | %55 | sığdırır |
| 16:9 yatay | %75 | sığdırır |

Boyutu bilinmeyen video sığdırılıyor: sunucunun ölçüsünü kaydetmediği bir
video 9:16 olmaktan çok alışılmadık bir şey olma ihtimalindedir, ve sığdırmak
hiçbir şeyi kesmeyen seçenek.

Kapak resmi de aynı kurala uyuyor, böylece ilk kare geldiğinde görüntü
yerinden oynamıyor.

### Yükleyenin seçimi

Bunun üstünde `fit_mode` sütunu var: `original` (varsayılan, yukarıdaki
kural) ya da `fill` (her zaman doldur, taşanı kes). Yükleme ekranında iki
çipli bir seçim.

**Piksellere dokunulmuyor.** Tercih videonun yanında duruyor ve oynatılırken
uygulanıyor — dosyaya işlenseydi fikir değiştirmenin bedeli videoyu yeniden
yüklemek olurdu. Tanımadığı bir değer `original`'a düşüyor: burada yanlış
tahmin etmenin bedeli kenarları kesilmiş bir video, o yüzden güvenli
varsayılan hiçbir şey kesmeyen.

Bu sütun `ShortsSchema::VERSION`'ı `1`'den `2`'ye çıkardı; eklenti yüklenince
`maybe_upgrade()` `ALTER TABLE` ile ekliyor.

---

## 6.7 İmzalı adresler ve hiç isabet etmeyen önbellek

6.5'te akışa 256 MB'lık bir disk önbelleği eklendi. **Bir kez bile isabet
etmedi.**

Videonun adresi imzalı bir bağlantı: imzalandığı anı ve o ana atılmış bir imzayı
taşıyor. Aynı akışı iki kez istediğinde her URL farklı geliyor — bayt bayt aynı
dosya, sadece sorgu dizesi oynuyor. Aşağıdaki her şey URL'e göre anahtarlanır:

* ExoPlayer'ın disk önbelleği → aynı videoyu iki kere yazdı, hiçbirini
  diskten servis etmedi.
* Coil'in görsel önbelleği → kapaklar her ekranda yeniden indi.

**Düzeltme tamamen istemcide.** Önbellek anahtarı artık URL'in tamamı değil:
video için `host + yol`, görsel için sorgu dizesi atılmış hâli. Kovadaki bir
nesne, orada durduğu sürece tek bir önbellek girdisi. İstek yine imzalı gidiyor
— değişen tek şey girdinin *adı*. Bir güvenlik kaybı yok: sorgu dizesi indirme
izninin kanıtı ve o izin baytlar çekilirken kontrol ediliyor, uygulamanın kendi
yazdığı bir önbellekten okurken değil.

### Sunucuda denenip geri alınan yol

Bir sürüm boyunca imza sunucuda pencereye sabitlenmişti: saat aşağı yuvarlanıp
ömür aynı kadar uzatılıyordu, böylece aynı nesne on beş dakika aynı adresi
alıyordu. Bütün önbelleklerin isabet etmesi için en temiz yol buydu ve **geri
alındı**: o sürümde videolar hiç açılmadı, ve imzanın `X-Amz-Date`'i geçmişe
taşıması tek makul şüpheliydi. AWS bunu kabul eder, Backblaze'in aynısını yapıp
yapmadığı buradan sınanamıyor — ve sınanamayan bir varsayım uğruna her medya
adresini riske atmaya değmez. İstemci tarafındaki anahtar aynı kazancı hiçbir
protokol riski olmadan veriyor.

Kapak resmi de küçüldü: 1080p bir kareden çıkan JPEG çeyrek megabayttı ve grid
onu satırda üçe gösteriyordu. Artık videonun kendisiyle aynı kısa kenara (720)
sığdırılıyor — bir küçük resim, temsil ettiği videodan büyük olmamalı.

---

## 6.8 Grid sayfaları: sayıp göstermemek

Etiket sayfası başlıkta "2 video" deyip altında hiçbir şey göstermiyordu.

Sorgular suçlu değildi — `tests/sql/run.php` bunu kanıtlıyor: eklentinin kendi
tabloları kuruluyor, satırlar kendi deposuyla yazılıyor, sayım ve liste kendi
sorgularıyla okunuyor, ve her yazımda, her sayfa sınırında, yayından kaldırılan
ve silinen videolarla birlikte aynı sayıyı veriyorlar.

Boş kalabilmesinin geriye kalan yolları kapatıldı:

* **Kapaksız video artık boş bir dikdörtgen değil.** Kapak en iyi çaba —
  video kovaya girdikten sonra telefonda çekiliyor — ve gelmediğinde kare
  düz bir renkti. Bir grid dolusu düz renk, "video yok" gibi okunuyor.
  Artık simge ve açıklamayla dolu.
* **Başarısız yükleme artık "henüz video yok" demiyor.** Snackbar dört
  saniyede gidiyordu, geriye hiç kullanılmamış bir etiket gibi görünen bir
  sayfa kalıyordu. Artık "yüklenemedi" diyor ve tekrar deneme sunuyor.
* **Sayıp gösteremediğinde bunu söylüyor.** Başlık iki video sayıp grid
  boşsa sayfa kendi kendisiyle çelişiyor demektir; altına "henüz video yok"
  yazmak bunun üstüne yalan söylemek olur. Artık ne olduğunu söylüyor ve
  tekrar deneme sunuyor — ve bir daha olursa hangi tarafın yanıldığı
  ekrandan okunabiliyor.
* **Sayfalama eklendi.** Üç grid sayfası da ilk 21 videoyu alıp duruyordu;
  artık sona iki satır kala bir sonrakini istiyorlar.

---

## 6.9 Türkçe etiket yolda nasıl kayboluyordu

`#keşfet` etiketine basınca açılan sayfanın başlığı **`#kefet`** yazıyor ve
altında hiçbir şey olmuyordu. `ş` yolda yok olmuştu.

`sanitize_text_field()` bulduğu **her `%XX` dizisini siler**. Bir yol
segmentindeki `ş` `%C5%9F`'tir. Etiket sunucuya hâlâ kodlanmış hâlde ulaştığında
sanitize onu `kefet`e çeviriyor, ve `kefet` kimsenin yazmadığı bir kelime —
sayfa doğru çalışıp doğru cevabı veriyordu: sıfır video.

Kodlamanın iki katmanı vardı: rota `Uri.encode` ile bir segment yapıyor,
Retrofit yol segmentini bir kez daha kodluyor. İkisi de düzeltildi:

* **İstemci** — `ShortTagViewModel` etiketi okurken `Uri.decode` ediyor. Zaten
  çözülmüş bir etikette hiçbir şey yapmıyor; bir etiket harf, rakam ve alt
  çizgiden ibaret olduğu için içindeki `%` her zaman bir kodlamadır.
* **Sunucu** — `Hashtag::from_path()` önce çözüyor (en fazla iki kat, ve ancak
  sonuç geçerli UTF-8 ise), sonra ayrıştırıcının kullandığı karakter sınıfını
  uyguluyor. Böylece `keşfet`, `ke%C5%9Ffet` ve `ke%25C5%259Ffet` aynı sayfaya
  çıkıyor.

Duman koşucusunun `sanitize_text_field` taklidi sadece `trim` yapıyordu, yani
bu hatayı asla gösteremezdi; artık gerçeğinin yaptığı gibi octet siliyor ve
`ShortsController` de rota kayıt listesinde — AnimehTok'un kırk küsur rotası o
listede hiç yokmuş.

---

## 6.10 Sessiz siyah ekran

Bir video açılmadığında akış hiçbir şey söylemiyordu: kovanın reddettiği bir
bağlantı, bu telefonun çözemediği bir kodek ve hâlâ inmekte olan bir video
ekranda birbirinin aynı siyah dikdörtgen. "Hiç yüklenmiyor" raporunun
arkasında hangisinin olduğunu anlamanın yolu yoktu.

Artık sebep ekranda, **HTTP kodu dahil**, ve yanında tekrar deneme var.

---

## 6.11 Paylaşmanın yavaşlığı

Yükleme parça boyutu 32 MB. İki gigabaytlık bir bölüm için doğru sayı — uzun
bir yüklemeyi on bin parça tavanının altında tutuyor. Bir kısa video için
**bütün dosyayı tek parça** yapıyordu: tek bir PUT, tek bağlantı, ve sıfırda
duran sonra bir anda dolan bir çubuk. Bir telefonun yükleme hattı tek
bağlantının taşıyabileceği kadar değil, ve tek bir parçanın paralelleştirilecek
hiçbir yanı yok.

Üç yerden düzeltildi:

* **Sunucu** — `B2Client::part_size()` çağıranın istediği boyutu kabul ediyor,
  iki uçtan da sınırlayarak: S3 son parça dışında beş megabaytın altını
  reddeder, ve parça sayısı istenen ne olursa olsun protokol tavanının altında
  tutulur. AnimehTok beş megabayt istiyor.
* **Uygulama** — parçalar artık **dörder dörder** gidiyor. Okuma tek iş
  parçacığında ve sırayla kalıyor (bir içerik sağlayıcısının konumlanabilir
  olması gerekmiyor, ve disk zaten yavaş taraf değil); her parça boşta olan
  yükleyiciye veriliyor. Bellek, havada olan parça kadar: üretici okumadan
  önce yer bekliyor.
* **Sıkıştırma atlanabiliyor** — yeniden kodlamanın amacı piksel değil,
  saniye başına bayt. Zaten hafif bir dosyayı yeniden kodlamak yükleyenin bir
  dakikasına ve bir nesil kaliteye mal olur, karşılığında hiçbir şey vermez.
  Ölçülen bit hızı üç megabitin altındaysa dosya olduğu gibi gidiyor.

Bir yan fayda: altı parça, çubuğu altı kez ilerletiyor — öncekinden beş fazla.

---

## 6.12 Keşfet ne öneriyor

İstenen kural tekti: **bir video ne kadar çok izleniyorsa o kadar çok
önerilsin.** Sıralama artık üç kademe:

1. **Görülmemişler önce.** Kaydırıp geçtiğin bir video yarın yeniden karşına
   çıkmıyor.
2. **Son üç günün videoları önce.** Yalnızca popülerliğe göre sıralanmış bir
   akış, hiçbir yeni şeyin popüler olamayacağı bir akıştır — çünkü hiçbir yeni
   şey gösterilmez. İlk yükleme ancak bu pencere sayesinde görülüyor.
3. **Sonra puan:** `izlenme + beğeni × 4 + kaydetme × 6 + yorum × 8`.

İzlenme ilk sırada çünkü sorulan soru o. Diğerleri bir izlenmeden ağır, çünkü
vermesi daha pahalı: bir izlenme kıpırdamayan bir parmak, bir beğeni bir karar,
bir yorum bir cümle.

Doğrusal ve açık yazılmış, logaritma değil: bu kodun çalıştığı her veritabanı
toplama yapabiliyor, ve okunabilen bir formül itiraz edilebilen bir formüldür.

---

## 6.13 Çan ve profil

**Çan türetilmiş, saklanmıyor.** Bir bildirim tablosu her takip, beğeni ve
yorumda bir yazma, her geri almada bir yazma daha isterdi — ve bir yol onu
güncellemeyi ilk unuttuğunda sessizce yanlışa düşerdi. Cevabı veren satırlar
zaten burada, her biri ne zaman olduğunu üstünde taşıyarak. Üç okuma ve bir
sıralama, doğruluğu kanıtlanamayan bir tablodan ucuz.

Okundu durumu tek bir zaman damgası: çanın en son ne zaman açıldığı,
kullanıcı meta'sında. Satır başına tutulacak bir şey yok, ve liste açıkken
gelen bir bildirim işaretten yeni olduğu için okunmamış kalıyor.

**Profil kendi profili.** Birinin kısa video izleyicisi için yazdığı şey anime
tarafı için yazdığı şey değil, ve ikisi birbirinin üstüne yazmamalı — bu yüzden
bio ve bağlantı AnimehTok'a ait iki ayrı meta alanında.

Bağlantı tek dikkat isteyen yer: yabancılara gösteriliyor ve bir kısmı ona
dokunuyor. Yalnızca `http` ve `https` hayatta kalıyor — bir profil alanındaki
`javascript:` bir profil alanının saldırıya dönüşme şekli — ve URL olmayan bir
şey metin olarak saklanmak yerine hiç saklanmıyor. Çıplak bir alan adı
tamamlanıyor, çünkü insanların yazdığı şey o.

---

## 6.14 Depolamaya ulaşamamak

Canlı bir hata: `POST /shorts/uploads` → 502,
`cURL error 28: Resolving timed out after 10002 milliseconds`.

Bu bir anahtar hatası değil, bir kova arızası da değil: **sitenin sunucusu
Backblaze'in adresini çözemedi**. İstek hiç kimseye ulaşmadı — ve dört
dokunuş ilerideki bir yükleme, kötü on saniye geçiren bir çözümleyici yüzünden
öldü.

Eklenti artık buna dayanıklı:

* **Hiç gitmemiş istekler yeniden deneniyor.** Güvenliğin tamamı bu ayrımda:
  yola çıkmamış bir istek ne çok parçalı bir yükleme başlatmış ne de bir nesne
  yazmış olabilir, yani ikinci kez göndermek hiçbir şeyi iki kez yapamaz.
  Baytlar gittikten *sonra* gelen bir zaman aşımı başka bir hayvan ve ona
  dokunulmuyor — cURL 6 ve 7, ve 28'in yalnızca "resolving"/"connection timed
  out" diyen hâli yeniden denenir.
* **İkinci deneme IPv4 istiyor.** Duyurulmuş ama ölü bir IPv6, bir çözümlemenin
  hata vermek yerine asılı kalmasının olağan sebebi, ve bu da olağan çözümü.
  İlk denemeye değil yeniden denemeye konuldu, ki gerçekten IPv6-only bir
  barındırıcı bundan zarar görmesin.
* **Bütçe barındırıcının sınırının altında.** İlk deneme zaten on saniye
  harcadı; yeniden denemelerin bağlanma süresi altı saniyeyle sınırlı, yani en
  kötü durum ~23 saniye. Paylaşımlı barındırmada `max_execution_time` otuz
  saniyedir, ve iki yirmi saniyelik bekleme temiz bir 502'yi okunacak hiçbir
  şeyi olmayan boş bir sayfaya çevirirdi.
* **Mesaj kimin sorunu olduğunu söylüyor.** "Depolamaya ulaşılamadı" tek başına
  bozuk bir anahtar gibi okunuyor; artık yanında DNS/giden bağlantı olduğunu ve
  barındırıcının ayarı olduğunu söylüyor.

Bu üç denemenin de düşmesi hâlâ mümkün, ve o zaman sorun gerçekten dışarıda:
barındırıcının çözümleyicisi ya da giden bağlantılara izin vermeyen bir güvenlik
duvarı.

---

## 6.15 Kırpılmış yükleme

`ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE`: oynatıcı, dosyanın kendi sonundan
ötesindeki bir baytı istedi. Yani kovadaki nesne, mp4 başlığının söylediğinden
**kısa** — video eksik yüklenmiş.

Sebep 6.11'deki parça boyutu değişikliğinin yan etkisi, ve benim hatam. Parça
sayısı `ceil(boyut / parça)` ile hesaplanıyor ve boyut uygulamanın bildirdiği
sayı. Otuz iki megabaytken bütün kısa video **tek parçaydı**, ve tek parça akış
bitene kadar okunur — yanlış bir boyut hiçbir şeyi bozmuyordu. Beş megabaytta
altı parça, ve altı bu sayıdan geliyor: boyut olduğundan küçükse plan kısa
kalıyor ve dosyanın kuyruğu hiç gönderilmiyor.

Boyut nereden geliyordu: içerik sağlayıcısının `SIZE` sütunu — yani dosya
hakkında birinin yazdığı sayı. Artık önce işletim sistemine soruluyor
(`statSize`), sütun ikinci sırada.

Ve bir ağ daha: bütün parçalar dolduğu hâlde akışta hâlâ bayt kaldıysa yükleme
tamamlanmıyor, hata veriyor. Kuyruğu eksik bir video kovaya koymak, hata
vermekten çok daha kötü — bir saniye oynayıp kendi sonunun ötesini istiyor, ve
"tekrar dene" onu asla kurtaramıyor. Oynatıcı da artık bu hatayı adıyla
söylüyor: silip yeniden yüklemek gerektiğini.

---

## 6.16 Yükledikten sonra görmek

Video yükleyince akış eskimiş oluyordu ve görmek için Tok modundan çıkıp
girmek gerekiyordu. Depo artık tek bir değişiklik sinyali yayınlıyor; akış ve
profil kartı onu dinliyor.

Ekran çiftleri arasına tek tek geri çağrı bağlamak yerine tek sinyal: yükleme
kimin dinlediğini bilmek zorunda değil, ve geri yığında olmayan bir ekran
zaten açılırken yeniden yükleniyor. Sinyalle birlikte sayılmış izlenmeler de
temizleniyor — yeni liste yeni bir liste.

---

## 6.17 Sıkıştırmanın dosyayı büyütmesi

50 MB'lık bir video kovaya **116 MB** olarak düştü. Sıkıştırma adımı, tam da
önlemek için var olduğu şeyi yapmıştı.

### Neden

Media3'ün `DefaultEncoderFactory` sınıfı, bit hızı istenmediğinde onu kendisi
seçiyor. Tek satır:

```java
return (int) (width * height * frameRate * 0.07 * 2);
```

Kush Gauge, hareket katsayısı **2**'ye sabitlenmiş. Aldığı üç şey var: genişlik,
yükseklik, kare hızı. **Girdi dosyasının bit hızına hiç bakmıyor.** Yani bu bir
sıkıştırma hedefi değil, bir kalite hedefi: "bu boyutta, bu kare hızında iyi bir
video şu kadar bit ister". Zaten sıkıştırılmış bir dosya verilirse, ondan
*daha fazlasını* istemekte hiçbir sakınca görmüyor.

Sayılar tam oturuyor. 1080×1920, **60 fps**, ~2 dakika, 50 MB (≈3.5 Mbps) bir
kayıt:

| | |
| --- | --- |
| Kısa kenar 720'ye kapandı | 720×1280 |
| Kare hızı olduğu gibi kaldı | 60 fps |
| Media3'ün istediği | 720 × 1280 × 60 × 0.07 × 2 = **7.74 Mbps** |
| 120 saniye × 7.74 Mbps | **≈ 116 MB** |

Çözünürlük yarıya indi ama piksel başına bit iki katına çıktı, ve kare hızı
hiç dokunulmadan 60'ta kaldı. Yarım piksel × iki kat bit × aynı kare sayısı =
daha büyük dosya.

Belgede duran "işi çözünürlük yapıyor" cümlesi bu yüzden yanlıştı: çözünürlük
işin yalnızca bir çarpanı, ve kendi başına hiçbir şeyi garanti etmiyor.

### Düzeltme — dört parça

**1. Bit hızını biz hesaplıyoruz.** Aynı formül, hareket katsayısı **2 yerine
1**. Amacı daha az bayt olan bir yeniden kodlama için dürüst olan sayı bu.
720×1280 / 30 fps → **1.94 Mbps**. Bu, dokunulmadan bırakma eşiğinin
(`LIGHT_ENOUGH_BPS` = 3 Mbps) altında; kural şu: *bu adım, dokunmayı
reddedeceği bir dosyayı üretemez.*

**2. Ayrıca kaynağın kendi bit hızını aşamıyor.** Kesme (trim) yolunda kareler
yeniden ölçeklenmiyor, yani hesaplanan sayı tam boy için çıkıyor ve zaten
sıkıştırılmış bir kaynağın *üstüne* oturabiliyordu. Artık istenen değer
`min(hesaplanan, kaynağın bit hızı)`. Kaynak `MIN_BITRATE`'in de altındaysa
oraya çekilmiyor — o ağırlıkta izlenebiliyorduysa, yükseltmek bu sınıfın
engellemek için var olduğu şeyi yapmak olurdu.

**3. Kare hızı 30'a tutuluyor.** `FrameDropEffect` ile; formüldeki kare hızı
çarpanı doğrusal, yani 60 fps'lik bir kayıt tam iki katını istiyordu. Hedefin
altındaki bir klibe dokunulmuyor.

**4. Çıktı girdiyle tartılıyor.** Dışa aktarma bitince sonuç orijinalin
**%90**'ından büyükse atılıyor ve orijinal yükleniyor. Kodlayıcı istenen ayarı
uygulamak zorunda değil ve her cihazınki farklı — bu yüzden güvenilmiyor,
ölçülüyor. Kesme istendiğinde uygulanmıyor: orada yeniden kodlama zaten amacın
kendisi, kesiğin baytlarda olması gerekiyor.

Aynı kayıt, düzeltmeden sonra: 30 fps, 1.94 Mbps, 120 saniye → **≈ 28 MB**.
50 MB'lık kaynağın yarısından az.

### Geri düşüş

`DefaultEncoderFactory`'nin `setEnableFallback` ayarı varsayılan olarak
**açık**: istenen ayarları kabul etmeyen bir cihaz hata vermek yerine
yapabildiğiyle kodluyor. Tümden başarısız olan bir cihaz da zaten orijinali
yüklemeye düşüyor — yani bu adım var olmadan önceki davranışa.

### Not

Düzeltme yalnızca **bundan sonra** yüklenen videolar için geçerli. Kovadaki
116 MB'lık dosya kendiliğinden küçülmez; silip yeniden yüklemek gerekiyor.

## 6.18 Arayüz 0.6.11: ilerleme çubuğu, ikonlar, kararlılık

- **İlerleme çubuğu:** etkin videonun altında 2 dp'lik çizgi (oynatılan +
  önbelleğe alınan). Basılı tutup sürükleyince 6 dp'ye büyür, tutamaç ve
  "0:05 / 0:14" süresi çıkar, bırakınca o noktaya sarar; dokunmak da sarar.
- **İkonlar:** `TokIcons.kt`, 24×24 SVG yol verisinden (`addPathNodes`)
  kurulmuş kendi ikon ailemiz; raydakiler dolu, diğerleri yuvarlak uçlu
  çizgi. Video üstünde `TokShadowIcon` (altında koyu kopya) ile okunur.
- **Kararlılık:** PlayerView'in siyah "shutter"ı şeffaf (kaydırırken siyah
  yanıp sönme bitti); sayfa ayrılınca `player = null` bırakılır; sayfadan
  çıkınca duraklatma işareti sıfırlanır; uygulama arka plana gidince video
  durur, dönünce yalnız oynuyorsa devam eder.
- **TikTok davranışları:** çift dokunma beğenir (zaten beğenildiyse yalnız
  kalp çıkar), dokunulan yerden kalp yükselir; beğeni düğmesi zıplar; ses
  diski video oynarken döner; uzun ses adı kayar.
- **Siyah kapaklar:** yüklemede kapak artık 1 sn, 2 sn, %25, %50, %15, %75 ve
  0. kareler içinden ilk karanlık olmayanla seçiliyor (`CoverFrames`). Var
  olan sesler için sunucu, ses sayfası açılınca kaynak videonun kapağı
  karanlıksa (GD ile ortalama parlaklık < 24) sesi kullanan en beğenilen
  diğer videoların kapaklarını dener, aydınlık olanı `sounds.cover_key`'e
  yazar (şema 3). Parlaklık sonucu kapak anahtarı başına 30 gün önbellekte;
  sesi kullanan bir video silinince seçim sıfırlanır.
- **Ses adlandırma:** sesin sahibi (veya moderatör) ses sayfasındaki kalem
  düğmesiyle adı değiştirir: `POST /shorts/sounds/{id}/rename {title}` (en
  çok 80 karakter). Ses verisinde `is_mine`, ses sayfasında `can_rename`.

---

## 7. REST yüzeyi

Namespace `animeh/v1`. **Her rotada gerçek bir `permission_callback`.** Uçlar
konuya göre beş kontrolörde toplanır: `ShortsController`,
`ShortsSocialController`, `ShortsLibraryController`, `ShortsReportsController`
ve `ShortsFeedController`.

### Giriş gerektirmeyenler

| | |
| --- | --- |
| `GET /shorts/feed?tab=foryou\|following\|friends` | akış (`friends` boşsa oturumluda `suggestions` döner) |
| `GET /shorts/explore` | Keşfet ızgarası (10 dk transient) |
| `GET /shorts/{id}` | tek video (planlı video yalnız sahibine açık) |
| `GET /shorts/by-slug/{slug}` | derin bağlantı çözümleme (gizli/yok aynı 404) |
| `GET /shorts/{id}/download` | 10 dk imzalı indirme URL'i (`allow_download=0` → `403 animeh_download_off`) |
| `GET /shorts/{id}/comments?sort=top\|new&parent=` | yorumlar ve yanıtlar (`comments_enabled` bayrağıyla) |
| `GET /shorts/tags`, `GET /shorts/tags/{tag}` | öne çıkan etiketler ve etiket sayfası |
| `GET /shorts/sounds/{id}` | ses sayfası |
| `GET /shorts/users/{id}` | yaratıcı özeti ve videoları |
| `GET /shorts/users/{id}/videos\|reposts\|liked\|collections\|playlists` | profil sekmeleri (gizlilik ve `liked_public` denetimli) |
| `GET /shorts/collections/{id}`, `GET /shorts/playlists/{id}` | koleksiyon ve oynatma listesi içeriği |
| `GET /shorts/search?q=&type=top\|videos\|tags\|sounds\|creators` | sekmeli arama |
| `POST /shorts/{id}/view` | tekil görüntülenme |
| `POST /shorts/events` | toplu izleme olayları (≤ 50; oturumsuzda yalnız `view_count`) |

Katalog gibi açık: ilk videonun önündeki duvar, hesap açma sebebinin önündeki
duvardır. Yazma işlemleri hesap istiyor.

### Oturum gerektirenler

| | |
| --- | --- |
| `POST /shorts/uploads`, `POST /shorts/uploads/complete` | parça imzalama ve kayıt (`privacy`, `allow_*`, `sound_id`, `stitch_of`, `publish_at`, `cover_text`) |
| `POST /shorts/{id}/cover` | kapak (ham JPEG gövde) |
| `PUT/DELETE /shorts/{id}` | açıklama/gizlilik güncelleme / silme (ilişkili tüm satırları temizler) |
| `POST/DELETE /shorts/{id}/like`, `save`, `repost`, `pin` | beğeni, favori, repost, profilde sabitleme (≤ 3) |
| `POST /shorts/{id}/not-interested` | İlgilenmiyorum (akış önbelleğini sıfırlar) |
| `POST /shorts/{id}/report`, `POST /shorts/comments/{id}/report` | şikâyet (hedef başına tek kayıt) |
| `POST /shorts/{id}/comments`, `DELETE /shorts/comments/{id}` | yorum yazma / silme |
| `POST/DELETE /shorts/comments/{id}/like`, `dislike`, `pin` | yorum beğenisi, özel beğenmeme, sabitleme (yalnız video sahibi) |
| `POST /shorts/sounds/{id}/rename` | ses adlandırma (sahip veya moderatör) |
| `POST/DELETE /shorts/users/{id}/follow`, `block` | takip ve iki yönlü engelleme |
| `POST /shorts/users/{id}/view-profile` | karşılıklı profil görüntüleme kaydı (günde bir) |
| `GET /shorts/users/suggest?q=` | `@bahsetme` / takip önerileri (≤ 8) |
| `GET /me/shorts`, `saved`, `stats`, `blocked`, `profile-views` | kişisel listeler ve istatistik |
| `GET/POST /me/shorts/profile` | bio, bağlantı, `liked_public`, `profile_views` |
| `GET /me/shorts/notifications?kind=`, `POST .../seen` | gelen kutusu (`all\|likes\|comments\|mentions\|followers`) |
| `GET/POST /me/shorts/collections`, `PUT/DELETE .../collections/{id}`, `POST/DELETE .../items/{short}` | koleksiyon yönetimi (`?short_id=` ile `contains` bayrağı) |
| `GET/POST /me/shorts/playlists`, `POST .../items`, `DELETE .../items/{short}` | oynatma listesi yönetimi |
| `GET/POST/DELETE /me/shorts/keyword-filters`, `POST /me/shorts/feed/reset` | anahtar kelime filtresi (≤ 50) ve akış sıfırlama |
| `GET/DELETE /me/shorts/history` | izleme geçmişi listeleme ve temizleme |

### Yönetim

| | |
| --- | --- |
| `GET /admin/shorts`, `DELETE /admin/shorts/{id}` | tüm videolar ve silme (satır + video + kapak) |
| `GET /admin/shorts/reports?status=` | şikâyet kuyruğu (`open\|dismissed\|removed\|all`, hedef önizlemeli `target`) |
| `POST /admin/shorts/reports/{id}/resolve` | şikâyet çözümleme (`action: dismiss\|remove`) |

---

## 8. Akış nasıl sıralanıyor

Giriş yapmış kullanıcılar için **Senin İçin** (`tab=foryou`) sekmesi
`ShortsFeedRanker::page()` üzerinden kişiselleştirilir; girişsiz izleyicilerde
veya son 30 günde sıralanacak aday yoksa önceki tazelik + etkileşim kuralına
(`görülmemişler önce → son 3 gün → izlenme + beğeni×4 + kaydetme×6 + yorum×8`)
düşülür.

### İzleme olayları ve artımlı puanlama

Uygulama her video izlenişini `WatchSample(shortId, watchedMs, durationMs, loops)`
olarak yerel Room tablosuna (`tok_watch_events`, sürüm 5) yazar; **20 olay**
birikince ya da uygulama arka plana geçince `WatchEventQueue` en fazla 50'şerlik
paketlerle `POST /shorts/events` ucuna gönderir (çevrimdışı tavan **1000 olay**).
Sunucu tek istekte en fazla 3 toplu sorgu grubuyla `animeh_short_watch` (180 gün
sonra günlük temizlikte budanır), `animeh_shorts.rank_score` ve kullanıcının en
güçlü 30 etiketini tutan `animeh_short_tag_affinity` tablolarını günceller.

Olay ağırlıkları (`Support\FeedScore`):

| Olay | Ağırlık |
| --- | --- |
| Hızlı geçme (`< 2 sn` ve tamamlanmadı) | `−2` |
| İlgilenmiyorum | `−10` |
| Beğeni / Yorum / Kaydetme / Repost | `+2` / `+4` / `+5` / `+6` |
| Tam izleme (`≥ %90`) | `+8` |
| Tekrar izleme (`loops > 0`) | `+12` |

### Tek SQL aday seçimi ve 10 dakikalık önbellek

Önbellek ıskasında `ShortsFeedRanker` tek bir indeksli sorguyla
(`KEY rank_score_idx (published, privacy, rank_score)`) son 30 günden en çok 200
aday çeker; gizlilik (`visible_sql`), engelleme (`animeh_short_blocks`),
`animeh_short_not_interested` ve kullanıcının susturduğu anahtar kelimeler
(`animeh_short_keyword_filters`, açıklama ve kapak metninde) SQL içinde elenir.
Puanlama SQL'de hesaplanır:

```
feed_score = (normalise_rank(rank_score) + 0.6 × etiket_ilgisi) × 0.5^(yaş_saat / 72)
```

PHP tarafında yalnızca iki hafif son işlem yapılır: sayfanın `%20`'si keşif
yuvasına (`ceil(0.2 × n)`) ayrılır ve aynı yaratıcıdan art arda en fazla 2 video
gelir (`FeedScore::diversify`).

**Sunucu yükü notu:** Sıralayıcı sonucu kullanıcı başına **10 dakika** boyunca
transient'ta (`animeh_tok_feed_u{id}`) saklanır; sonraki sayfalar yeni sıralama
sorgusu atmadan bu listeden dilimlenir. "İlgilenmiyorum", anahtar kelime
filtresi veya `POST /me/shorts/feed/reset` çağrısı önbelleği anında temizler.

---

## 9. Bildirimler

Gelen kutusu (`GET /me/shorts/notifications?kind=`) `all`, `likes`
(`like` + `comment_like`), `comments` (`comment` + `comment_reply`), `mentions`
(`mention`) ve `followers` (`follow`) filtrelerini destekler; `repost` ve `pin`
türleri `all` altında listelenir. Planlı yayın açıldığında takipçilere giden
`scheduled_live` yalnız push kuyruğu türüdür.

Push gönderimleri artık REST isteğinin içinde Firebase'e yapılmaz; ayrıntı
**§14**'te. Kendi videonu beğenmen veya kendine `@bahsetme` yazman bildirim
üretmez.

---

## 10. Burada doğrulanan / doğrulanamayan

**Doğrulandı:**

- `Support/Hashtag` — 8 birim testi: sırayla çıkarma, tekrarları saymama,
  boşluk ve noktalamada bitme, Türkçe `İ`/`ı` katlaması, sayı ve uzunluk
  sınırları.
- `StorageKey` AnimehTok düzeni — 5 birim testi: klasör şekli, iki aynı adlı
  hesabın ayrılması, `../../gizli` gibi bir adın klasörden kaçamaması,
  tanınmayan uzantının mp4 sayılması, adsız hesap.
- **Uçlar gerçekten koşuldu** — duman koşucusunda akış (iki sekme), tek video,
  404, etiket sayfası, ses sayfası, yaratıcı sayfası, yorumlar ve arama sahte
  satırlarla baştan sona çalışıyor.
- **Sözleşme kontrolü** — yukarıdaki, `animeh_history` / `animeh_points` /
  `animeh_user_lists` sözü geçen tek bir sorgu ya da yazma çıkarsa düşen bir
  adım.
- **Tablolar dbDelta'nın gözünden** — AnimehTok'un dokuz tablosu kataloğunkiyle
  aynı üç kontrolden geçiyor: her sütun dbDelta'ya görünüyor mu, sütun olmayan
  bir şey sütun sanılıyor mu, ifadenin içinde yorum ya da noktalı virgül var mı.
- **Yol denetimi** — uygulamanın çağırdığı 149 yolun hepsinin eklentide bir
  rotası var (`tools/checks/rest_routes.py`).
- **Alan denetimi** — 519 DTO anahtarının hepsini sunucu gerçekten yazıyor
  (`tools/checks/dto_payload_keys.py`).
- **Sorgular gerçekten koşuldu** — `tests/sql/run.php`: eklentinin kendi
  tabloları SQLite'ta kuruluyor, satırlar kendi deposuyla yazılıyor, okumalar
  kendi sorgularıyla yapılıyor. 9 kontrol; `by_tag`'i yazılmış etikete
  bakacak şekilde bozmak ve silmenin etiket satırını bırakması, ikisi de
  düşürerek doğrulandı.
- **Yoldan gelen etiket** — 3 birim + 1 duman testi: `keşfet`, `ke%C5%9Ffet` ve
  `ke%25C5%259Ffet` aynı anahtara düşüyor, çözülen `%2F` etikette kalmıyor, ve
  rotanın gerçekten bu geri çağrıyı kullandığı kontrol ediliyor.
  `sanitize_text_field`'a geri dönerek düşürüldü — ve duman koşucusundaki
  taklidi artık gerçeğinin yaptığı gibi octet siliyor, yoksa bu hatayı
  gösteremezdi.
- **`ShortsController` rota kaydı** — kırk küsur rota artık duman koşusunda
  gerçekten kaydediliyor; listede hiç yokmuş.
- **Öneri sıralaması** — 2 SQL kontrolü gerçek satırlarla: aynı yaştaki iki
  videodan izleneni öne geçiyor, ve bugün yüklenen bir video eski bir hitin
  arkasında kalmıyor. Skoru ve tazelik penceresini ayrı ayrı kaldırarak
  düşürüldü.
- **Profil bağlantısı** — `javascript:`, `intent:`, `data:` ve `ftp:` şemaları
  boşa düşüyor; çıplak alan adı tamamlanıyor.
- **Çan** — üç tabloyu da sorduğu ve kendi eylemlerini dışarıda bıraktığı
  kontrol ediliyor.
- **Depolamaya ulaşamamak** — 2 duman kontrolü: çözülemeyen bir adres yeniden
  deneniyor ve sebebi söyleniyor, cevap verdikten sonra düşen bir istek
  denenmiyor. İkisi de ilgili yarısını kaldırarak düşürüldü. Koşucunun
  `wp_remote_*` taklidi artık istenen bir taşıma hatasını da verebiliyor;
  önceden yalnızca durum kodu verebiliyordu, yani bu yol hiç koşulamazdı.
- **Ekrana yerleşme tercihi** — iki duman adımı: `fit_mode` akışa geçiyor, ve
  tanımadığı bir değer (`''`, `zoom`, `crop`, `FILL`) kırpmayan moda düşüyor.
  İkisi de hatayı geri koyarak düşürüldü.
- Kotlin fark taraması: bu değişiklikle gelen 223 hatanın tamamı, aynı hata
  metninin halihazırda çalışan dosyalarda da çıktığı gösterilerek androidx'in
  bu ortamda görünmemesine bağlandı. İki tanesi **gerçekti** ve düzeltildi:
  `androidx.annotation.OptIn`'in üyesi `markerClass` adında olduğu için
  konumsal argüman derlenmezdi (ve media3'ün opt-in'i zaten uyarı seviyesinde,
  yani hiç gerekmiyordu), ve genel `UiState.Success` için tip argümansız bir
  `as?` dönüşümü.

**Doğrulanamadı — ilk gerçek çalıştırma sende olacak:**

- Gerçek bir cihazda kaydırma akıcılığı ve ilk kare süresi. Tampon eşiği,
  ön yükleme ve önbellek doğru düzen ama burada ölçülemedi.
- Yeniden kodlama ve kesme. Transformer API'si belgelere karşı doğrulandı ama
  tek bir cihazda koşulmadı: hangi telefonun kodlayıcısının ne kabul ettiği
  burada denenemez. Küçültme başarısız olursa orijinal yükleniyor — en kötü
  durum bu adımın olmadığı hali. Kesme başarısız olursa yükleme hata veriyor,
  çünkü sessizce kesilmemiş videoyu göndermek daha kötü.
- **İstenen bit hızının ve 30 fps sınırının gerçekten uygulanması** (§6.17).
  Dört API'nin imzası media3 **1.5.1** etiketinin kaynağından okundu —
  `VideoEncoderSettings.Builder.setBitrate(int)`,
  `FrameDropEffect.createDefaultFrameDropEffect(float)`,
  `DefaultEncoderFactory.Builder.setRequestedVideoEncoderSettings(...)`,
  `Transformer.Builder.setEncoderFactory(...)` — ve Media3'ün varsayılan
  formülü aynı kaynaktan birebir alıntılandı. Ama bir kodlayıcının istenen bit
  hızını ne kadar tutturduğu cihaza göre değişir ve burada ölçülemez. Bu yüzden
  sonuç ölçülüyor: çıktı orijinalin %90'ından büyükse atılıyor. Yani en kötü
  durumda gene bu adımın olmadığı hâle düşülüyor — hata bu kez sessizce
  büyütmek yerine sessizce dokunmamak oluyor.
- Kesme çubuğunun ve `fit_mode` çiplerinin ekrandaki görünümü. Compose
  burada derlenemiyor; iki kontrol de projede zaten kullanılan bileşenlerden
  (`RangeSlider` imzası resmi API referansına karşı doğrulandı).
- `MediaMetadataRetriever` ile kare alma ve süre okuma: her içerik
  sağlayıcısının her alana cevap vermesi zorunlu değil, o yüzden her alan
  düşüyor ama hangi telefonun ne verdiği burada denenemedi.
- Backblaze'e çok parçalı doğrudan yükleme: aynı kod yolu bölüm yükleyicisinde
  çalışıyor, ama bu uçla birlikte hiç koşulmadı.

---

## 11. Gizlilik, engelleme, indirme ve şikâyet

### Gizlilik ve izinler

Her video üç görünürlük değerinden birini taşır (`Support\ShortPrivacy`):

- `everyone`: herkese açık.
- `friends`: **karşılıklı takip** (izleyici yaratıcıyı, yaratıcı da izleyiciyi
  takip ediyor olmalı; tek yönlü takip açmaz).
- `self`: yalnız video sahibi.

Eski `public`/`followers`/`private` değerleri okurken sırasıyla
`everyone`/`friends`/`self` olarak katlanır. `ShortsRepository::visible_sql()`
tüm akış, etiket, ses, arama, profil, koleksiyon, oynatma listesi ve derin
bağlantı sorgularına uygulanır: gizli veya zamanı gelmemiş bir video sahibi
dışında hiçbir listede ve sayaçta görünmez.

Video başına üç izin bayrağı saklanır: `allow_comments` (kapalıysa `403
animeh_comments_off`), `allow_download` (kapalıysa `403 animeh_download_off`) ve
`allow_stitch` (kapalıysa `403 STITCH_OFF`).

### Filigransız indirme

`GET /shorts/{id}/download` görünürlük ve `allow_download` denetiminden sonra 10
dakika geçerli imzalı URL döndürür. Android'de `ShortDownloader` videoyu yeniden
kodlamadan akışla `MediaStore.Video` (`Movies/Animeh`) altına kaydeder.

### İki yönlü engelleme

`POST /shorts/users/{id}/block` tek satır yazar (`animeh_short_blocks`) ve iki
yönlü takip ilişkilerini siler. Engel her iki yönde işler: iki kullanıcı
birbirinin videolarını listelerde ve aramada göremez; yorum, takip, koleksiyon
ekleme ve profil görüntüleme yazma uçları `403 BLOCKED` döndürür, `@bahsetme`
bildirimi sessizce atlanır.

### Şikâyet ve yönetim kuyruğu

Oturumlu kullanıcılar video (`POST /shorts/{id}/report`) veya yorum
(`POST /shorts/comments/{id}/report`) şikâyet edebilir; geçerli nedenler
`spam`, `nudity`, `violence`, `hate`, `harassment`, `spoiler`, `copyright`,
`other`. Aynı hedefe ikinci şikâyet yeni satır açmaz (`created: false`).

Yönetim panelindeki `AdminShortsScreen` artık **Videolar** ve **Şikâyetler**
sekmeli. `GET /admin/shorts/reports` her satırda şikâyetçi bilgisiyle birlikte
`target` önizlemesi döndürür (video için kapak URL'i, açıklama özeti ve yaratıcı
adı; yorum için metin özeti ve yazar adı; hedef silinmişse `null`). Moderatör
`POST /admin/shorts/reports/{id}/resolve` ile `dismiss` (yalnız o şikâyeti
kapatır) veya `remove` (videoyu/yorumu siler ve hedefin açık tüm şikâyetlerini
`removed` olarak kapatır) uygular.

---

## 12. Hayalet bağlantı (`/tok/`)

Paylaşım yaprağı ve Open Graph web sayfası yerine **hayalet bağlantı** modeli
kullanılır:

- Bağlantı biçimi `https://<alan>/tok/<slug>` (uygulama içi özel şema
  `animeh://tok/<slug>`). Uzun basma menüsündeki "Bağlantıyı kopyala" bu adresi
  panoya koyar.
- Android `AndroidManifest.xml` içinde `https://${roomLinkHost}/tok/*`
  (`autoVerify=true`) ve `animeh://tok/*` tanımlıdır. Uygulama kuruluysa Android
  bağlantıyı sunucuya gitmeden doğrudan açar; uygulama `GET /shorts/by-slug/{slug}`
  ile videoyu çeker. Gizli veya olmayan slug aynı `404 animeh_not_found` yanıtını
  verir ve `GhostVideoScreen` ("Bu video yok ya da gizli") gösterilir.
- Uygulama kurulu değilse tarayıcı WordPress'e **hiç uğramadan** statik
  `tok-ghost` sayfasına düşer (`wordpress-plugin/animeh/assets/tok-ghost/`:
  `index.html` + `.htaccess`, `noindex`, `Cache-Control: no-store`). Sayfa
  Android'de `intent://tok/<slug>` ile uygulamayı açmayı dener, kurulu değilse
  `/app` kurulum sayfasına yönlendirir.
- **Kurulum ve ön koşul:** WordPress'te **Animeh → Entegrasyonlar** ekranındaki
  "Dosyaları site köküne kopyala" düğmesi iki dosyayı `ABSPATH/tok/` klasörüne
  kopyalar. Otomatik uygulama eşleşmesi (App Links) için aynı ekrana release
  APK'sinin SHA-256 parmak izinin girilmiş olması gerekir.

---

## 13. Oluşturma stüdyosu, taslaklar, ses ve Stitch

- **Kamera (`TokCameraScreen`, `ClipStack`):** CameraX `1.4.1` ile çoklu klip
  çekim (toplam ≤ 180 sn), `0.3x/0.5x/1x/2x/3x` hız, 3/10 sn zamanlayıcı,
  ön/arka kamera, flaş ve galeri seçimi. Tek 1x klipte yeniden kodlama atlanır.
- **Düzenleyici (`TokEditorScreen`, `TokEdits`):** metin katmanları, çıkartma,
  renk filtresi (`None/Warm/Cool/Mono/Vivid/Fade`), zaman şeridinden kapak karesi
  ve kapak yazısı (≤ 60 karakter). Yalnız kapak seçimi/yazısı yeniden kodlama
  tetiklemez; gerçek video düzenlemesi varsa Media3 `Transformer` çalışır.
- **Taslaklar (`DraftsScreen`, Room `tok_drafts`):** Yalnız cihazda saklanır;
  `AnimehDatabase` sürüm 5 (`MIGRATION_4_5`) ile `tok_watch_events` ve
  `tok_drafts` tabloları önbellek olmadığı için yıkıcı olmayan geçişle eklenir.
- **Ses yeniden kullanımı:** Ses sayfasındaki "Bu sesi kullan" kamerayı o sesle
  açar; düzenleyicide mikrofon seslendirmesi ve orijinal ses seviyesi ayarlanır.
  `complete_upload` `sound_id` aldığında yeni ses kaydı açmaz, `use_count`'u
  artırır ve `origin_short_id`'yi korur. Kaynak video gizliyse veya engelliyse
  `403 SOUND_OFF` döner.
- **Stitch (`StitchScreen`, `StitchPlan`):** Kaynak videodan 1–5 saniyelik kesit
  seçilip yeni kayıtla sıralı (`EditedMediaItemSequence`) birleştirilir.
  `complete_upload` `stitch_of` alanını doğrular; kaynak yoksa veya
  `allow_stitch = 0` ise `403 STITCH_OFF` döner. Video DTO'sundaki `stitch_source`
  (`{id, slug, creator}`) akışta kaynak çipini gösterir; kaynak video silinince
  `stitch_of = 0` olur ve çip düşer.

---

## 14. Bildirim kuyruğu, planlı yayın ve sunucu sınırları

Paylaşımlı barındırma sınırları (1 çekirdek, 20 eşzamanlı PHP süreci, sınırlı
G/Ç) gereği REST istekleri içinde dış HTTP çağrısı ve istemci yoklaması
yapılmaz:

- **Bildirim kuyruğu (`Storage\NotificationQueue`):** Beğeni, yorum, takip,
  bahsetme, repost, sabitleme ve planlı yayın bildirimleri istek anında
  `animeh_short_notify_queue` tablosuna yazılır. Gönderim yanıt kapandıktan sonra
  (`fastcgi_finish_request()` varsa `shutdown` kancasında, tek parti ≤ 20 satır)
  ve dakikalık WP-Cron (`animeh_notify_drain`) ile yapılır. Her satır
  `claimed_at` ile tek kez sahiplenilir; 10 dakikadan eski yarım kalmış
  sahiplenmeler geri alınır, 3 başarısız denemede satır düşer. `FirebaseClient`
  zaman aşımı 5 saniyedir.
- **Planlı yayın (`Support\Schedule`):** `complete_upload` `publish_at` değerini
  10 dakika ile 30 gün arasında kabul eder (dışı `400 BAD_SCHEDULE`). Görünürlük
  cron'a değil `visible_sql()` zaman kontrolüne bağlıdır. 10 dakikalık WP-Cron
  (`animeh_tok_publish_due`, `animeh_ten_minutes`) zamanı gelen videoların
  takipçileri için kuyruğa `scheduled_live` bırakır (tur başına ≤ 100) ve
  tekrarlamaması için `publish_at = NULL` yapar.
- **Veritabanı şemaları:** `ShortsSchema::VERSION = '4'` (20 tablo) ve
  `ShortsFeedSchema::VERSION = '1'` (4 Faz C tablosu: `watch`, `tag_affinity`,
  `not_interested`, `keyword_filters`). Önbellekler: `ShortsFeedRanker` kullanıcı
  başına 10 dk transient, `GET /shorts/explore` ortak 10 dk transient.

---

## 15. Kapsam dışı ve nedenleri

- **Düet, doğrudan mesajlar (DM), paylaşım yaprağı (QR/dış uygulama/Open Graph),
  filigran:** Kullanıcı kararıyla kapsam dışı bırakıldı; paylaşım yerine hayalet
  bağlantı, etkileşim için repost kullanılıyor.
- **CANLI yayın:** Paylaşımlı hosting RTMP/WebRTC akışı çalıştıramıyor.
- **AR yüz efektleri, otomatik altyazı (ASR), sesli/GIF yorum:** Sunucu veya
  cihaz maliyeti ve bakım yükü nedeniyle ertelendi.
- **Marka:** TikTok adı, logosu ve yazı tipi kullanılmaz.
