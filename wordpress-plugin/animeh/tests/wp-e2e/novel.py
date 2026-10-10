"""Novels, points and MyAnimeList, end to end."""
import json, time
from common import call, check, finish, admin_token

admin = admin_token()
s, d = call('POST', '/admin/works', {'kind': 'novel', 'title': 'Deneme Romanı', 'author': 'Yazar', 'published': True, 'format': 'Light Novel'}, admin)
check('roman oluşturuldu', s in (200, 201) and d.get('work', d).get('kind') == 'novel', (s, d))
work = d.get('work', d)['id']
body = "# Birinci Bölüm\n\n" + ("Kelime " * 600).strip() + "\n\n***\n\n> Alıntı **kalın** *eğik*"
s, d = call('POST', f'/admin/novel/works/{work}/chapters', {'number': 1, 'title': 'Başlangıç', 'body': body}, admin)
check('taslak bölüm kaydedildi', s == 201 and d['chapter']['published'] is False, (s, d))
ch = d['chapter']['id']
check('kayıt yanıtı bu bölümü döndürüyor', d['chapter']['work_id'] == work and d['chapter']['title'] == 'Başlangıç', d['chapter'])
check('kelime sayısı', d['chapter']['word_count'] == 605, d['chapter'].get('word_count'))
s, d = call('GET', f'/admin/novel/works/{work}/chapters', None, admin)
check('yönetim listesinde taslak', s == 200 and len(d['items']) == 1 and d['items'][0]['duration_seconds'] >= 180, d)
s, d = call('POST', '/auth/register', {'username': 'okur1', 'email': 'okur1@example.com', 'password': 'okurpass123'})
check('okur kaydı', s in (200, 201), (s, d))
user = d['access_token']
s, d = call('GET', f'/chapters/{ch}/text', None, user)
check('taslak okura 404', s == 404, s)
s, d = call('GET', f'/chapters/{ch}/text', None, admin)
check('taslak yöneticiye açık', s == 200 and d['body'].startswith('# Birinci'), s)
check('görselsiz bölümde images bir nesne ({}), dizi değil', isinstance(d.get('images'), dict), d.get('images'))
s, d = call('PATCH', f'/admin/novel/chapters/{ch}', {'published': True}, admin)
check('yayınlandı', s == 200 and d['chapter']['published'] is True, (s, d))
s, d = call('GET', f'/chapters/{ch}/text', None, user)
check('okur artık okuyabiliyor', s == 200 and d['chapter']['work_kind'] == 'novel', (s, d))
duration = d['chapter']['duration_seconds']
s, d = call('GET', '/catalog/home')
check('ana sayfada roman rafları', any(w['id'] == work for w in d.get('novels', [])) and any(e['id'] == ch for e in d.get('latest_novel_chapters', [])), list(d.keys()))
s, d = call('GET', f'/catalog/works/{work}/episodes', None, user)
check('bölüm listesinde kelime sayısı', d['items'][0].get('word_count') == 605, d['items'][0])

def history_row(episode):
    rows = [r for r in call('GET', '/me/history', None, user)[1]['items'] if r['episode_id'] == episode]
    return rows[0] if rows else None

call('POST', '/me/history', {'episode_id': ch, 'position_seconds': 5, 'duration_seconds': 5, 'watched_seconds': 5}, user)
row = history_row(ch)
check('geçmiş listesi dolu (eski boş liste hatası)', row is not None)
check('yalan süre kabul edilmiyor', row and row['duration_seconds'] == duration and not row['completed'], row)
call('POST', '/me/history', {'episode_id': ch, 'position_seconds': duration, 'duration_seconds': duration, 'watched_seconds': duration}, user)
row = history_row(ch)
check('gerçek bildirimle bölüm bitti', row and row['completed'], row)
check('roman bölümü 10 puan', call('GET', '/me/points', None, user)[1].get('balance') == 10)

s, d = call('POST', '/admin/works', {'kind': 'anime', 'title': 'Deneme Anime', 'published': True}, admin)
anime = d.get('work', d)['id']
episodes = []
for n in (1, 2):
    s, d = call('POST', f'/admin/works/{anime}/episodes', {'number': n, 'title': f'B{n}', 'duration_seconds': 1440, 'published': True}, admin)
    episodes.append(d.get('episode', d)['id'])
    check(f'ilk bölüm kaydı doğru kimliği döndürüyor (B{n})', d.get('episode', d)['title'] == f'B{n}', d)
for e in episodes:
    call('POST', '/me/history', {'episode_id': e, 'position_seconds': 1440, 'duration_seconds': 1440, 'watched_seconds': 1440}, user)
check('ilk bölüm (yeni hesap bütçesiyle) bitti', history_row(episodes[0])['completed'])
check('ikinci bölüm anında bitirilemedi', not history_row(episodes[1])['completed'])
check('puan yalnızca 20+10', call('GET', '/me/points', None, user)[1].get('balance') == 30)
s, d = call('POST', f'/admin/works/{anime}/episodes', {'number': 3, 'title': 'B3', 'published': True}, admin)
e3 = d.get('episode', d)['id']
time.sleep(3)
call('POST', '/me/history', {'episode_id': e3, 'position_seconds': 5, 'duration_seconds': 5, 'watched_seconds': 5}, user)
r3 = history_row(e3)
check('5 saniyelik sahte bölüm bitmiş sayılmıyor', r3['duration_seconds'] == 60 and not r3['completed'], r3)

s, d = call('POST', f'/admin/novel/works/{work}/chapters', {'number': 2, 'title': 'Resimli', 'body': 'Metin\n\n![](file:g001.jpg)'}, admin)
check('depolama yokken görselli bölüm açık hata veriyor', s == 400 and 'depolama' in json.dumps(d, ensure_ascii=False).lower(), (s, d))
check('...ve arkada boş bölüm bırakmıyor', len(call('GET', f'/admin/novel/works/{work}/chapters', None, admin)[1]['items']) == 1)

s, d = call('GET', '/admin/jikan/search?q=overlord&kind=novel', None, admin)
ids = [i['mal_id'] for i in d.get('items', [])]
check('jikan roman araması', s == 200 and ids and all(i['kind'] == 'novel' for i in d['items']), (s, str(d)[:300]))
check('jikan roman aramasında aynı kayıt iki kez yok', len(ids) == len(set(ids)), ids)
if ids:
    s, d = call('POST', '/admin/jikan/import', {'mal_id': ids[0], 'kind': 'novel'}, admin)
    check('jikan içe aktarma (yeni)', s == 201 and d['work']['kind'] == 'novel', (s, str(d)[:300]))
    s, d = call('POST', '/admin/jikan/import', {'mal_id': ids[0], 'kind': 'novel'}, admin)
    check('jikan içe aktarma (güncelleme)', s == 200 and d['created'] is False, (s, str(d)[:200]))
    s, d = call('GET', '/admin/jikan/search?q=overlord&kind=novel&page=2', None, admin)
    check('jikan 2. sayfa çalışıyor', s == 200, (s, str(d)[:200]))
s, d = call('GET', '/admin/jikan/search?q=bebop&kind=anime', None, admin)
check('jikan anime araması', s == 200 and d['items'] and d['items'][0]['kind'] == 'anime', (s, str(d)[:200]))
check('okur jikan ayarlarını göremiyor', call('GET', '/admin/jikan/settings', None, user)[0] in (401, 403))
stats = call('GET', '/me', None, user)[1].get('stats', {})
check('profilde roman istatistiği', stats.get('novel', {}).get('chapters_completed') == 1, stats)
check('bölüm silindi', call('DELETE', f'/admin/novel/chapters/{ch}', None, admin)[0] == 200)
check('silinen bölüm 404', call('GET', f'/chapters/{ch}/text', None, admin)[0] == 404)
finish()
