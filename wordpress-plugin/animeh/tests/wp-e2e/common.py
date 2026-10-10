"""Small REST client and check helpers for the throwaway WordPress."""
import json, os, struct, urllib.error, urllib.request, uuid, zlib

BASE = os.environ.get('WP_BASE', 'http://127.0.0.1:8099') + '/wp-json/animeh/v1'
results = {'ok': 0, 'bad': 0}


def call(method, path, body=None, token=None, multipart=None):
    headers = {}
    if multipart:
        fields, files = multipart
        boundary = uuid.uuid4().hex
        out = b''
        for key, value in fields.items():
            out += f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n'.encode() + value.encode() + b'\r\n'
        for field, name, data in files:
            out += f'--{boundary}\r\nContent-Disposition: form-data; name="{field}"; filename="{name}"\r\nContent-Type: image/*\r\n\r\n'.encode() + data + b'\r\n'
        data = out + f'--{boundary}--\r\n'.encode()
        headers['Content-Type'] = 'multipart/form-data; boundary=' + boundary
    else:
        data = json.dumps(body).encode() if body is not None else None
        headers['Content-Type'] = 'application/json'
    request = urllib.request.Request(BASE + path, data=data, method=method, headers=headers)
    if token:
        request.add_header('Authorization', 'Bearer ' + token)
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            return response.status, json.loads(response.read() or b'null')
    except urllib.error.HTTPError as error:
        raw = error.read()
        try:
            return error.code, json.loads(raw)
        except Exception:
            return error.code, raw[:300]


def check(name, condition, extra=''):
    if condition:
        results['ok'] += 1
        print('  ok  ', name)
    else:
        results['bad'] += 1
        print('  FAIL', name, extra)


def finish():
    print(f"\n{results['ok']} geçti, {results['bad']} başarısız")
    raise SystemExit(1 if results['bad'] else 0)


def admin_token():
    return call('POST', '/auth/login', {'login': 'admin', 'password': 'adminpass123'})[1]['access_token']


def png(width=200, height=150):
    raw = b''.join(b'\x00' + b'\xff\x00\x00' * width for _ in range(height))
    def chunk(kind, data):
        return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data) & 0xffffffff)
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', width, height, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(raw)) + chunk(b'IEND', b'')
