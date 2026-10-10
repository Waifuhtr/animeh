# Roman ve MyAnimeList (Jikan)

Bu belge romanların uygulamaya nasıl girdiğini, EPUB / PDF / TXT içe aktarmanın
nasıl çalıştığını, bölüm metninin biçimini ve MyAnimeList entegrasyonunu
anlatıyor.

---

## 1. Roman, mangayla aynı yere oturdu

| Anime | Manga | Roman |
| --- | --- | --- |
| eser (`kind = anime`) | eser (`kind = manga`) | eser (`kind = novel`) |
| bölüm (`episodes`) | bölüm (`episodes`) | bölüm (`episodes`) |
| video (`sources`, `video`) | sayfa (`sources`, `page`) | **metin** (`chapter_texts`) + görsel (`sources`, `image`) |

Kitaplık, favoriler, geçmiş, "devam et", puanlar, sıralamalar ve yorumlar için
yeni bir şey yazılmadı: satırlar var olduğu an hepsi çalışıyor.

Roman bölümünün "süresi" (`episodes.duration_seconds`) **tahmini okuma
süresi**: dakikada 200 kelime, her görsel için +5 sn, en az 30 sn. Metin her
kaydedildiğinde sunucu bunu yeniden hesaplıyor. Okuyucu ilerlemeyi bu sürenin
oranı olarak bildiriyor; tamamlanma her şeyde olduğu gibi %70.

Bir roman bölümü bitirmek **10 puan** (manga bölümü gibi).

## 2. Bölüm metninin biçimi

Bölümler HTML olarak değil, telefonda da yazılabilecek küçük bir biçimde
saklanıyor:

```
# Başlık            (## ve ### daha küçük başlık)
boş satır           yeni paragraf
***  ya da  ---     sahne arası
> alıntı            alıntı
**kalın**  *eğik*   vurgu
![açıklama](img:42) görsel (kendi satırında)
```

Neden HTML değil: HTML'i okuyucuda temizlemek gerekir, düzenleyicide etiket
gösterir ve her içe aktarma yayıncının stilini de taşır. Uygulama bu işaretleri
kendisi çiziyor; yazı boyutu, satır aralığı, yazı tipi ve sayfa rengi okuyucunun.

`img:42` kaydedilmiş bir görselin kimliği. İçe aktarma sırasında görseller
`file:g001.jpg` diye anılıyor ve aynı istekte dosya olarak gönderiliyor;
sunucu dosyayı kovaya yükleyip referansı `img:<id>` yapıyor.

## 3. İçe aktarma: EPUB, PDF, TXT, düz metin

Dosya **telefonda** bölümlere ayrılıyor, sunucuya hazır bölümler gidiyor.
Böylece sonuç gönderilmeden önce görülüp düzeltilebiliyor.

| Kaynak | Nasıl ayrılıyor |
| --- | --- |
| **EPUB** | İçindekiler tablosuna göre (bir bölüm birkaç dosyaya bölünmüşse birleşir). İçindekiler yoksa her dosya bir bölüm. Resimler bölümün içinde, yerinde kalır. |
| **PDF — Metin + görseller** | Yer imleri varsa onlara göre, yoksa "kaç sayfada bir bölüm" ayarına göre. Satırlar paragraflara birleşir, satır sonu tirelemesi düzelir, sayfa numaraları atılır. Sayfadaki resimler sayfanın metninden sonra eklenir. |
| **PDF — Sayfa görseli** | Her sayfa olduğu gibi resim olarak eklenir. Taranmış PDF'ler ve düzeni önemli resimli sayfalar için. |
| **TXT** | "Bölüm 3", "BÖLÜM 3: …", "Chapter 3", "3. Bölüm", "# Başlık" satırlarından ayrılır (kapatılabilir). UTF-8 değilse Türkçe Windows (1254) olarak okunur. |
| **Düz metin** | Yapıştırılan metin, TXT ile aynı kurallar. |

Önizlemede:

- her bölüm **açılıp düzenlenebilir** (başlık, metin, görsel ekleme/çıkarma),
- bir bölüm bir öncekiyle **birleştirilebilir**,
- kapak/telif sayfası gibi görünenler tek dokunuşla çıkarılabilir,
- ilk bölüm numarası seçilir.

**Bölümler varsayılan olarak taslak yükleniyor.** Okuyucular taslakları
görmüyor; yöneticiler/moderatörler okuyucuda önizleyebiliyor. Bölüm listesinde
her bölümün yayın anahtarı ve "Tümünü yayınla" düğmesi var.

Büyük görseller telefonda 1400 px genişliğe küçültülüp JPEG'e çevriliyor:
çoğu barındırma bir istekte birkaç on MB'tan fazlasını kabul etmiyor.

## 4. Uç noktalar

| | |
| --- | --- |
| `GET /chapters/{id}/text` | Okuma (giriş gerekli; taslağı yalnızca moderatör görür) |
| `GET /admin/novel/works/{id}/chapters` | Bölüm listesi (taslaklar dahil, kelime sayılarıyla) |
| `POST /admin/novel/works/{id}/chapters` | Bölüm oluştur/değiştir. JSON (düzenleyici) ya da multipart (içe aktarma, `images[]` dosyalarıyla) |
| `GET /admin/novel/chapters/{id}` | Düzenleyici için bölüm ve metni |
| `PATCH /admin/novel/chapters/{id}` | Yalnızca yayınla / gizle |
| `DELETE /admin/novel/chapters/{id}` | Bölümü, metnini ve görsel kayıtlarını sil (kovadaki dosyalar kalır) |
| `POST /admin/novel/chapters/{id}/images` | Düzenleyiciden tek görsel |

## 5. MyAnimeList — jikan-edge

[jikan-edge](https://github.com/LucasHenriqueDiniz/jikan-edge), Jikan uyumlu,
anahtar istemeyen bir MyAnimeList API'si (Cloudflare Workers, MIT). Varsayılan
adres yazarın genel kurulumu: `https://jikan.lucashdo.com`. Kendi kurulumun
olursa **Yönetim → MyAnimeList (Jikan) → ⚙** ekranından adresi değiştirebilirsin
(yalnızca https).

- Anime, Manga ve Roman sekmelerinde arama. Roman sekmesi MyAnimeList'in
  "Light Novel" ve "Novel" türlerini birlikte arıyor.
- İçe aktarma eseri doğru rafa koyuyor (`novel` / `manga` / `anime`), yazar
  adını "Soyad, Ad" → "Ad Soyad" çeviriyor, "Hentai"/"Erotica" türlerinde ya da
  "Rx" derecesinde yetişkin uyarısını açıyor.
- Aynı başlık ikinci kez aktarılırsa **güncelleniyor**: adres, yayın durumu,
  elle konmuş poster ve açılmış yetişkin işareti korunuyor.
- Yanıtlar sunucuda bir gün önbellekte tutuluyor.

`GET /admin/jikan/search?q=&kind=&page=`, `POST /admin/jikan/import`,
`GET/POST /admin/jikan/settings` (ayarlar yalnızca yönetici).

## 6. MangaBaka

[MangaBaka](https://mangabaka.org), AniList, MyAnimeList, MangaUpdates,
Kitsu gibi kaynakları seri başına tek kayıtta birleştiren açık bir manga ve
roman veritabanı. Anahtar istemeyen bir API'si var (`https://api.mangabaka.org`,
IP başına dakikada 180 istek); manga ve roman rafının bilgileri buradan
doluyor.

- **Gelen alanlar:** Türkçe başlık (varsa resmî olanı başlık olur, uluslararası
  başlık İngilizce alana geçer), özgün başlık, diğer Türkçe adlar, açıklama
  (işaretlerden temizlenmiş), kapak (350 px @2x), yazar ve çizer, türler,
  durum, yıl, puan (0–10), bölüm sayısı, tür (Manga/Manhwa/Manhua/OEL/Novel),
  yetişkin derecesi, MyAnimeList kimliği.
- **Yetişkin içerik:** arama dört içerik derecesini (safe, suggestive,
  erotica, pornographic) açıkça istiyor. MangaBaka bazı kayıtları anonim API'ye
  hiç göstermiyor (`excluded_count`); onlar gelmez.
- **Panelde iki yol:**
  - **Yönetim → Bilgi içe aktar:** Manga ve Roman sekmelerinde varsayılan
    kaynak MangaBaka; eser oluşturur ya da günceller.
  - **Eser düzenleme → Bilgileri doldur:** var olan eseri başlığıyla arayıp
    "Boşları doldur" ya da "Hepsini değiştir". Kaydedilene kadar hiçbir şey
    yazılmaz.
- **Kopya yok:** aynı seri MangaBaka kimliğiyle ya da daha önce MyAnimeList'ten
  eklendiyse MyAnimeList kimliğiyle bulunur ve güncellenir.
- **Lisans:** MangaBaka verisi CC BY-NC-SA 4.0. Aylık geliri 150 doları geçmeyen
  küçük projeler için kaynak gösterilerek ücretsiz; üstü için "ne kadar
  istersen" ticari lisans (önerilen: gelirin ~%2'si). MangaBaka'dan gelen
  eserlerin sayfasında kaynak notu görünür.

## 7. MangaDex ve comix.to neden yok

- **MangaDex:** API kuralları reklam ya da ücretli hizmet içeren uygulamalarda
  kullanımı — yalnızca bilgi çekmek için bile — yasaklıyor.
- **comix.to:** herkese açık bir API'si yok, otomatik istekleri Cloudflare bot
  korumasıyla engelliyor; veri almak korumayı aşmayı gerektirir.
