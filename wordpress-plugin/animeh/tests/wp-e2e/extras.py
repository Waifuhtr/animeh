"""Custom emojis, the release calendar, activity, privacy and the recap."""
from common import call, check, finish, admin_token, png

admin = admin_token()

s, d = call('GET', '/emojis')
check('emoji listesi herkese açık', s == 200 and isinstance(d.get('emojis'), list), (s, d))
version = d.get('version', 0)

s, d = call('POST', '/admin/emojis', token=None, multipart=({'name': 'x'}, [('file', 'a.png', png(64, 64))]))
check('girişsiz emoji eklenemiyor', s in (401, 403), s)

s, d = call('POST', '/admin/emojis', token=admin, multipart=({'name': 'Gülen Kedi'}, [('file', 'herhangi.png', png(64, 64))]))
added = (d.get('emojis') or [{}])[0] if isinstance(d, dict) else {}
check('tek emoji, yazılan adla', s == 201 and added.get('name') == 'gulen_kedi' and added.get('url', '').startswith('http'), (s, d))

s, d = call('POST', '/admin/emojis', token=admin, multipart=({}, [
    ('file[]', 'Süper Hype.png', png(96, 96)),
    ('file[]', 'gulen_kedi.png', png(64, 64)),
    ('file[]', 'minik.png', png(8, 8)),
]))
names = [e['name'] for e in d.get('emojis', [])] if isinstance(d, dict) else []
failed = d.get('failed', []) if isinstance(d, dict) else []
check('toplu yükleme: dosya adından ad', s == 201 and names == ['super_hype'], (s, d))
check('aynı ad ve çok küçük resim reddedildi, nedeniyle', len(failed) == 2 and all(f['message'] for f in failed), failed)

s, d = call('GET', '/emojis')
check('liste ve sürüm güncellendi', s == 200 and {'gulen_kedi', 'super_hype'} <= {e['name'] for e in d['emojis']} and d['version'] > version, d)

hype = next(e for e in d['emojis'] if e['name'] == 'super_hype')
s, r = call('POST', f"/admin/emojis/{hype['id']}", {'name': 'gulen_kedi'}, admin)
check('alınmış ada çevrilemiyor', s == 409, (s, r))
s, r = call('POST', f"/admin/emojis/{hype['id']}", {'name': 'Coşku'}, admin)
check('ad değiştirme', s == 200 and r['emoji']['name'] == 'cosku', (s, r))
s, r = call('DELETE', f"/admin/emojis/{hype['id']}", None, admin)
check('silme', s == 200 and r.get('deleted') is True, (s, r))
s, d = call('GET', '/emojis')
check('silinen listede yok', all(e['id'] != hype['id'] for e in d['emojis']))

s, d = call('GET', '/catalog/schedule')
check('takvim: yedi gün', s == 200 and [day['weekday'] for day in d['days']] == list(range(1, 8)), (s, str(d)[:200]))

s, d = call('GET', '/me/privacy', None, admin)
check('paylaşım varsayılan açık', s == 200 and d['share_activity'] is True, (s, d))
s, d = call('POST', '/me/privacy', {'share_activity': False}, admin)
s2, d2 = call('GET', '/me/privacy', None, admin)
check('paylaşım kapatılabiliyor', d['share_activity'] is False and d2['share_activity'] is False, (d, d2))
call('POST', '/me/privacy', {'share_activity': True}, admin)

s, d = call('GET', '/social/activity', None, admin)
check('arkadaş etkinliği', s == 200 and isinstance(d.get('items'), list), (s, d))
s, d = call('GET', '/social/activity')
check('etkinlik girişsiz kapalı', s in (401, 403), s)

for period in ('month', 'year'):
    s, d = call('GET', f'/me/recap?period={period}', None, admin)
    check(f'özet ({period})', s == 200 and d['period'] == period and 'seconds_watched' in d and 'top_genres' in d, (s, str(d)[:300]))

finish()
