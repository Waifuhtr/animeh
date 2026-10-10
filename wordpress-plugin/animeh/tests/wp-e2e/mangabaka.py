"""MangaBaka search, import and form fill, against the live MangaBaka API."""
from common import call, check, finish, admin_token

admin = admin_token()

s, d = call('GET', '/admin/mangabaka/search?q=solo%20leveling&kind=manga', None, admin)
items = d.get('items', []) if s == 200 else []
check('manga araması', s == 200 and items, (s, str(d)[:300]))
check('aramada aynı seri iki kez yok', len({i['id'] for i in items}) == len(items))
solo = next((i for i in items if i['id'] == 3397), items[0] if items else None)
check('arama sonucunda kapak ve tür var', solo and solo['poster_url'].startswith('https://') and solo['type'] == 'Manhwa', solo)

s, d = call('GET', '/admin/mangabaka/search?q=overlord&kind=novel', None, admin)
check('roman araması yalnızca roman getiriyor', s == 200 and d['items'] and all(i['kind'] == 'novel' for i in d['items']), (s, str(d)[:300]))

s, d = call('GET', '/admin/mangabaka/search?q=prison%20school&kind=manga', None, admin)
check('yetişkin dereceli seriler de geliyor', s == 200 and any(i['adult'] for i in d['items']), [(i['title'], i['adult']) for i in d.get('items', [])])

s, d = call('GET', '/admin/mangabaka/entry?id=3397', None, admin)
f = d.get('fields', {})
check('form doldurma alanları (kaydetmeden)', s == 200 and f.get('title') and f.get('synopsis') and f.get('poster_url') and f.get('author'), (s, str(d)[:400]))
s2, works = call('GET', '/admin/works?kind=manga', None, admin)
check('form doldurma hiçbir şey kaydetmedi', not any(w.get('mangabaka_id') == 3397 for w in works.get('items', [])))

s, d = call('POST', '/admin/mangabaka/import', {'id': 3397, 'publish': True}, admin)
work = d.get('work') or {}
check('içe aktarma: yeni eser', s == 201 and work.get('kind') == 'manga' and work.get('mangabaka_id') == 3397, (s, str(d)[:400]))
check('türkçe başlık ve ingilizce başlık', work.get('title') != '' and work.get('title_english') in ('', 'Solo Leveling'), (work.get('title'), work.get('title_english')))
check('kapak, yazar, türler, bölüm sayısı dolu', work.get('poster_url', '').startswith('https://') and work.get('author') and work.get('genres') and work.get('total_episodes', 0) > 0, work)
s, d = call('POST', '/admin/mangabaka/import', {'id': 3397}, admin)
check('ikinci içe aktarma günceller, kopya yok', s == 200 and d['created'] is False and d['work']['id'] == work.get('id'), (s, str(d)[:200]))
s, d = call('GET', '/admin/mangabaka/search?q=solo%20leveling&kind=manga', None, admin)
check('aramada "katalogda var"', any(i['id'] == 3397 and i['work_id'] == work.get('id') for i in d['items']))
s, d = call('GET', f"/catalog/works/{work.get('id')}")
check('herkese açık eser kaynağı bildiriyor (lisans notu için)', s == 200 and d.get('mangabaka_id') == 3397, (s, str(d)[:200]))

# A title first imported from MyAnimeList is the same work, not a second one.
s, d = call('GET', '/admin/mangabaka/entry?id=84805', None, admin)  # Overlord light novel
mal = d.get('fields', {}).get('mal_id', 0)
if mal:
    s, d = call('POST', '/admin/jikan/import', {'mal_id': mal, 'kind': 'novel'}, admin)
    first = (d.get('work') or {}).get('id')
    s, d = call('POST', '/admin/mangabaka/import', {'id': 84805}, admin)
    check('MyAnimeList ile eklenmiş roman aynı kayıtta güncellendi', s == 200 and d['work']['id'] == first and d['work']['mangabaka_id'] == 84805, (s, first, str(d)[:200]))
else:
    check('Overlord için MyAnimeList kimliği geldi', False, d)

s, d = call('GET', '/admin/jikan/entry?mal_id=1&kind=anime', None, admin)
check('MyAnimeList form doldurma ucu', s == 200 and d.get('fields', {}).get('title'), (s, str(d)[:200]))
finish()
