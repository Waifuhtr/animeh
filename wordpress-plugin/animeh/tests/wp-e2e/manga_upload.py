"""Manga page uploads under tight PHP limits: every lost file must be named.

Run against a server started with
  WP_PHP_ARGS="-d display_errors=0 -d max_file_uploads=3 -d upload_max_filesize=1M -d post_max_size=3M"
"""
import os, subprocess
from common import call, check, finish, admin_token, png

root = os.environ.get('WP_ROOT', '/tmp/wp')
php = os.environ.get('PHP', 'php')
subprocess.run([php, '../wp-cli.phar', 'eval', '\\Animeh\\Storage\\StorageSettings::save(array("key_id"=>"k","secret"=>"s","bucket"=>"kova","region"=>"eu-central-003","endpoint"=>"s3.eu-central-003.fake-b2.test","public_bucket"=>false));'], cwd=root + '/wordpress', check=True, capture_output=True)

admin = admin_token()

s, d = call('GET', '/admin/manga/upload-limits', None, admin)
check('sunucu sınırlarını bildiriyor', s == 200 and d['max_file_uploads'] == 3 and d['upload_max_bytes'] == 1048576 and d['post_max_bytes'] == 3145728, d)

s, d = call('POST', '/admin/works', {'kind': 'manga', 'title': 'Deneme Manhwa', 'published': True, 'format': 'Manhwa'}, admin)
work = d.get('work', d)['id']
s, d = call('POST', f'/admin/manga/works/{work}/chapters', {'number': 1, 'title': ''}, admin)
chapter = d['chapter']['id']

big = png(900, 900)                       # well over 1 MB uncompressed-ish PNG
big = big + b'\0' * max(0, 1_200_000 - len(big))
files = [
    ('file[]', '1.png', png(100, 150)),
    ('file[]', '2.png', big),             # over upload_max_filesize
    ('file[]', 'notlar.txt', b'merhaba'), # not an image
    ('file[]', '4.png', png(100, 150)),   # past max_file_uploads = 3
]
fields = {'replace': 'false', 'expected': '["1.png","2.png","notlar.txt","4.png"]',
          'client_skipped': '[{"name":"5.heic","reason":"telefonda okunamadı"}]'}
s, d = call('POST', f'/admin/manga/chapters/{chapter}/pages', None, admin, multipart=(fields, files))
check('geçerli sayfa yazıldı', s == 200 and d['written'] == 1 and d['pages'] == 1, (s, d))
reasons = {x['name']: x['reason'] for x in d.get('skipped', [])}
check('boyut sınırını aşan dosya nedeniyle raporlandı', 'upload_max_filesize' in reasons.get('2.png', ''), reasons)
check('görsel olmayan dosya nedeniyle raporlandı', 'Desteklenmeyen' in reasons.get('notlar.txt', ''), reasons)
check('dosya sayısı sınırında düşen dosya raporlandı', 'hiç ulaşmadı' in reasons.get('4.png', ''), reasons)
check('uygulamanın gönderemediği dosya da raporlandı', 'Uygulama gönderemedi' in reasons.get('5.heic', ''), reasons)

s, d = call('GET', '/admin/logs?per_page=20', None, admin)
rows = d.get('items', d.get('logs', [])) if isinstance(d, dict) else []
upload_rows = [r for r in rows if r.get('code') == 'MANGA_PAGES_UPLOAD']
check('yükleme günlüğe uyarı olarak yazıldı', upload_rows and upload_rows[0].get('level') == 'warning', rows[:2])
check('günlük satırı nedenleri içeriyor', upload_rows and '4.png' in str(upload_rows[0]) and 'upload_max_filesize' in str(upload_rows[0]), upload_rows[:1])

# Over post_max_size: PHP throws the body away; the server must still say so.
huge = [('file[]', f'{n}.png', b'\x89PNG' + b'\0' * 1_000_000) for n in range(10, 14)]
s, d = call('POST', f'/admin/manga/chapters/{chapter}/pages', None, admin, multipart=({'expected': '[]'}, huge))
check('post_max_size aşımı açıkça bildirildi', s == 413 and 'post_max_size' in str(d), (s, str(d)[:300]))
finish()
