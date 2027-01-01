import os, tempfile
os.environ['DATABASE_URL'] = 'sqlite:///' + tempfile.mktemp(suffix='.db')
os.environ['DEV_MODE'] = 'true'
os.environ['ADMIN_PASSWORD'] = 'test-admin-pass'
os.environ['ADMIN_TOKEN'] = 'test-admin-token'
from fastapi.testclient import TestClient
from app.main import app
ADMIN = {'X-Admin-Token': 'test-admin-token'}
def make_invite(c, **kw):
    r = c.post('/admin/api/invites', json=kw, headers=ADMIN)
    assert r.status_code == 200, r.text
    return r.json()
def login(c, phone, name, invite=''):
    r = c.post('/auth/request-otp', json={'phone': phone, 'invite_code': invite})
    assert r.status_code == 200, r.text
    code = r.json()['dev_code']
    r = c.post('/auth/verify-otp', json={'phone': phone, 'code': code, 'name': name})
    assert r.status_code == 200, r.text
    return r.json()['token'], r.json()['user']
def test_invite_required_and_admin():
    with TestClient(app) as c:
        assert c.get('/health').json()['ok']
        assert c.post('/auth/request-otp', json={'phone': '09120000001'}).status_code == 403
        assert c.post('/auth/request-otp', json={'phone': '09120000001', 'invite_code': 'NOPE'}).status_code == 403
        assert c.get('/admin/api/stats').status_code == 401
        assert c.post('/admin/api/login', json={'password': 'wrong'}).status_code == 401
        assert c.post('/admin/api/login', json={'password': 'test-admin-pass'}).json()['token'] == 'test-admin-token'
        page = c.get('/admin')
        assert page.status_code == 200 and 'Vazirmatn' in page.text and 'dir="rtl"' in page.text
        assert 'English' in page.text and 'max-age=3600' in page.headers.get('cache-control', '')
        inv = make_invite(c, code='WELCOME1', max_uses=2, expires_days=7, note='first')
        assert inv['active'] and inv['used_count'] == 0
        t1, u1 = login(c, '09120000001', 'Reza', 'WELCOME1')
        t2, u2 = login(c, '09120000002', 'Farnaz', 'WELCOME1')
        assert c.post('/auth/request-otp', json={'phone': '09120000003', 'invite_code': 'WELCOME1'}).status_code == 403
        login(c, '09120000001', 'Reza')
        inv2 = make_invite(c, code='REVOKE1')
        assert c.post(f"/admin/api/invites/{inv2['id']}/revoke", headers=ADMIN).json()['revoked']
        assert c.post('/auth/request-otp', json={'phone': '09120000004', 'invite_code': 'REVOKE1'}).status_code == 403
        inv3 = make_invite(c, code='OLD1', expires_days=-1)
        assert not inv3['active']
        assert c.post('/auth/request-otp', json={'phone': '09120000005', 'invite_code': 'OLD1'}).status_code == 403
        stats = c.get('/admin/api/stats', headers=ADMIN).json()
        assert stats['users'] == 2 and stats['invites'] == 3
        assert len(c.get('/admin/api/users?limit=1&offset=0', headers=ADMIN).json()) == 1
        assert c.get('/admin/api/users?q=Reza', headers=ADMIN).json()[0]['name'] == 'Reza'
        h1 = {'Authorization': f'Bearer {t1}'}; h2 = {'Authorization': f'Bearer {t2}'}
        assert c.post('/contacts', json={'phone': '09120000002', 'name': 'Farnaz'}, headers=h1).status_code == 200
        chat = c.post('/chats/direct', json={'user_id': u2['id']}, headers=h1).json()
        for i in range(3):
            assert c.post(f"/chats/{chat['id']}/messages", json={'body': f'hello {i}'}, headers=h1).status_code == 200
        page1 = c.get(f"/chats/{chat['id']}/messages?limit=2", headers=h2).json()
        assert [m['body'] for m in page1] == ['hello 1', 'hello 2']
        page0 = c.get(f"/chats/{chat['id']}/messages?limit=2&before_id={page1[0]['id']}", headers=h2).json()
        assert [m['body'] for m in page0] == ['hello 0']
        chats = c.get('/chats?limit=1&offset=0', headers=h2).json()
        assert len(chats) == 1 and chats[0]['unread'] == 3
        assert c.post(f"/chats/{chat['id']}/read", headers=h2).json()['ok']
        assert c.post('/chats/group', json={'title': 'Group', 'member_ids': [u2['id']]}, headers=h1).status_code == 200
        assert c.get('/admin/api/stats', headers=ADMIN).json()['chats'] == 2
        with c.websocket_connect(f'/ws?token={t1}') as ws:
            ws.send_json({'type': 'ping'})

def test_e2ee_ciphertext_only_and_security_headers():
    import base64
    with TestClient(app) as c:
        inv = make_invite(c, code='E2EE1', max_uses=2)
        t1, u1 = login(c, '09120000011', 'A', 'E2EE1')
        t2, u2 = login(c, '09120000012', 'B', 'E2EE1')
        h1 = {'Authorization': f'Bearer {t1}'}; h2 = {'Authorization': f'Bearer {t2}'}
        pub = base64.b64encode(b'\x30' + bytes(90)).decode()
        assert c.put('/me/public-key', json={'public_key': pub}, headers=h1).status_code == 200
        assert c.get(f"/users/{u1['id']}/public-key", headers=h2).json()['public_key'] == pub
        assert c.put('/me/public-key', json={'public_key': 'not-base64!!'}, headers=h1).status_code == 422
        chat = c.post('/chats/direct', json={'user_id': u2['id']}, headers=h1).json()
        ct = base64.b64encode(bytes(48)).decode()
        nonce = base64.b64encode(bytes(12)).decode()
        r = c.post(f"/chats/{chat['id']}/messages",
                   json={'body': ct, 'encrypted': True, 'nonce': nonce}, headers=h1)
        assert r.status_code == 200 and r.json()['encrypted'] and r.json()['body'] == ct
        # bad nonce / plaintext masquerading as ciphertext is rejected
        assert c.post(f"/chats/{chat['id']}/messages",
                      json={'body': 'hello world!', 'encrypted': True, 'nonce': nonce},
                      headers=h1).status_code == 422
        page = c.get('/health')
        assert page.headers.get('x-content-type-options') == 'nosniff'
        assert page.headers.get('x-frame-options') == 'DENY'
