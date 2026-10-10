"""Importing a chapter with pictures, against a fake bucket."""
import os, subprocess
from common import call, check, finish, admin_token, png

root = os.environ.get('WP_ROOT', '/tmp/wp')
php = os.environ.get('PHP', 'php')
subprocess.run([php, '../wp-cli.phar', 'eval', '\\Animeh\\Storage\\StorageSettings::save(array("key_id"=>"k","secret"=>"s","bucket"=>"kova","region"=>"eu-central-003","endpoint"=>"s3.eu-central-003.fake-b2.test","public_bucket"=>false));'], cwd=root + '/wordpress', check=True, capture_output=True)

admin = admin_token()
s, d = call('POST', '/admin/works', {'kind': 'novel', 'title': 'Resimli Roman', 'published': True}, admin)
work = d.get('work', d)['id']
body = '# Bölüm\n\nBir paragraf.\n\n![Harita](file:g001.png)\n\nİkinci paragraf.\n\n![](file:g002.jpg)\n\n![](file:g003.jpg)'
files = [('images[]', 'g001.png', png()), ('images[]', 'g002.jpg', b'<?php echo 1; ?>')]
s, d = call('POST', f'/admin/novel/works/{work}/chapters', None, admin, multipart=({'number': '1.0', 'title': 'Resimli', 'body': body, 'published': 'false', 'source': 'epub'}, files))
check('çok parçalı içe aktarma kabul edildi', s == 201, (s, d))
check('sahte görsel ve eksik dosya raporlandı', sorted(f['name'] for f in d.get('failed', [])) == ['g002.jpg', 'g003.jpg'], d.get('failed'))
ch = d['chapter']['id']
s, d = call('GET', f'/admin/novel/chapters/{ch}', None, admin)
check('file: referansı img: oldu, reddedilenler silindi', '![Harita](img:' in d['body'] and 'file:' not in d['body'] and '\n\n\n' not in d['body'], d['body'])
images = d['images']
check('görsel adresi üretildi (özel kova → imzalı)', len(images) == 1 and 'X-Amz-Signature' in list(images.values())[0]['url'], images)
check('görsel yüksekliği kaydedildi', list(images.values())[0]['height'] == 150, images)
stored = os.listdir(root + '/fakebucket')
check('kovaya roman yoluyla yazıldı', any(n.startswith('kova__roman__resimli-roman__bolum-0001__gorsel-') for n in stored), stored)
s, d = call('POST', f'/admin/novel/chapters/{ch}/images', None, admin, multipart=({}, [('file', 'gorsel.jpg', png(50, 40))]))
check('düzenleyiciden tek görsel', s == 201 and d['ref'].startswith('![](img:') and d['image']['url'], (s, d))
s, d = call('POST', f'/admin/novel/chapters/{ch}/images', None, admin, multipart=({}, [('file', 'x.jpg', b'not an image at all')]))
check('görsel olmayan dosya reddedildi', s >= 400, (s, d))
call('POST', f'/admin/novel/works/{work}/chapters', None, admin, multipart=({'number': '1', 'title': 'Resimli v2', 'body': 'Yeni metin', 'published': 'false', 'source': 'epub'}, []))
s, d = call('GET', f'/admin/novel/works/{work}/chapters', None, admin)
check('aynı numara ikinci kez: kopya yok, güncellendi', len(d['items']) == 1 and d['items'][0]['title'] == 'Resimli v2', d['items'])
finish()
