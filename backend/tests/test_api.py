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
    r = c.post('/auth/request-otp', json={'phone': phone})
    assert r.status_code == 200, r.text
    code = r.json()['dev_code']
    r = c.post('/auth/verify-otp', json={'phone': phone, 'code': code, 'name': name})
    assert r.status_code == 200, r.text
    if r.json().get('needs_invite'):
        assert invite, 'new user must get invite step after OTP'
        r = c.post('/auth/complete-signup', json={'pending_token': r.json()['pending_token'],
                   'invite_code': invite, 'first_name': name})
        assert r.status_code == 200, r.text
    return r.json()['token'], r.json()['user']
def test_invite_required_and_admin():
    with TestClient(app) as c:
        assert c.get('/health').json()['ok']
        # OTP first, invite after: request-otp never asks invite
        _r = c.post('/auth/request-otp', json={'phone': '09120000001'})
        assert _r.status_code == 200 and _r.json()['is_new_user']
        _v = c.post('/auth/verify-otp', json={'phone': '09120000001', 'code': _r.json()['dev_code']})
        assert _v.json()['needs_invite'] and _v.json()['pending_token']
        assert c.post('/auth/complete-signup', json={'pending_token': _v.json()['pending_token'],
                      'invite_code': 'NOPE', 'first_name': 'X'}).status_code == 403
        assert c.post('/auth/complete-signup', json={'pending_token': _v.json()['pending_token'],
                      'invite_code': 'NOPE', 'first_name': ''}).status_code == 403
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
        _r = c.post('/auth/request-otp', json={'phone': '09120000003'}); _v = c.post('/auth/verify-otp', json={'phone': '09120000003', 'code': _r.json()['dev_code']})
        assert c.post('/auth/complete-signup', json={'pending_token': _v.json()['pending_token'], 'invite_code': 'WELCOME1', 'first_name': 'Z'}).status_code == 403
        login(c, '09120000001', 'Reza')
        inv2 = make_invite(c, code='REVOKE1')
        assert c.post(f"/admin/api/invites/{inv2['id']}/revoke", headers=ADMIN).json()['revoked']
        _r = c.post('/auth/request-otp', json={'phone': '09120000004'}); _v = c.post('/auth/verify-otp', json={'phone': '09120000004', 'code': _r.json()['dev_code']})
        assert c.post('/auth/complete-signup', json={'pending_token': _v.json()['pending_token'], 'invite_code': 'REVOKE1', 'first_name': 'Z'}).status_code == 403
        inv3 = make_invite(c, code='OLD1', expires_days=-1)
        assert not inv3['active']
        _r = c.post('/auth/request-otp', json={'phone': '09120000005'}); _v = c.post('/auth/verify-otp', json={'phone': '09120000005', 'code': _r.json()['dev_code']})
        assert c.post('/auth/complete-signup', json={'pending_token': _v.json()['pending_token'], 'invite_code': 'OLD1', 'first_name': 'Z'}).status_code == 403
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


def test_profile_and_settings():
    import base64
    with TestClient(app) as c:
        inv = make_invite(c, code='PROF1')
        t, u = login(c, '09120000021', 'Sara', 'PROF1')
        h = {'Authorization': f'Bearer {t}'}
        assert c.post('/me/profile', json={'first_name': ''}, headers=h).status_code == 422
        png = base64.b64encode(b'\x89PNG\r\n\x1a\n' + bytes(20)).decode()
        r = c.post('/me/profile', json={'first_name': 'Sara', 'last_name': 'Ahmadi', 'photo_base64': png}, headers=h)
        assert r.status_code == 200 and r.json()['last_name'] == 'Ahmadi' and r.json()['profile_complete']
        assert c.post('/me/profile', json={'first_name': 'Sara', 'photo_base64': 'aGVsbG8='}, headers=h).status_code == 422
        assert c.put('/me/settings', json={'settings': {'snow': True, 'premium': True}}, headers=h).status_code == 200
        assert c.get('/me/settings', headers=h).json()['settings']['snow'] is True

def test_secret_self_destruct_scheduled():
    import base64, time
    with TestClient(app) as c:
        inv = make_invite(c, code='SECRET1', max_uses=2)
        t1,u1 = login(c,'09120000031','A','SECRET1'); t2,u2 = login(c,'09120000032','B','SECRET1')
        h1={'Authorization':f'Bearer {t1}'}; h2={'Authorization':f'Bearer {t2}'}
        chat=c.post('/chats/direct',json={'user_id':u2['id'],'secret':True},headers=h1).json()
        assert chat['kind']=='secret'
        assert c.post(f"/chats/{chat['id']}/messages",json={'body':'plain'},headers=h1).status_code==422
        ct=base64.b64encode(bytes(48)).decode(); nonce=base64.b64encode(bytes(12)).decode()
        r=c.post(f"/chats/{chat['id']}/messages",json={'body':ct,'encrypted':True,'nonce':nonce,'destruct_seconds':1},headers=h1)
        assert r.status_code==200 and r.json()['expires_at']
        r=c.post(f"/chats/{chat['id']}/messages",json={'body':ct,'encrypted':True,'nonce':nonce,'schedule_seconds':3600},headers=h1)
        assert r.status_code==200
        assert len(c.get(f"/chats/{chat['id']}/messages",headers=h2).json())==1  # scheduled hidden
        time.sleep(1.2)
        assert c.get(f"/chats/{chat['id']}/messages",headers=h2).json()==[]  # destructed

def test_telegram_chat_features():
    with TestClient(app) as c:
        make_invite(c, code='FEAT1', max_uses=2)
        t1,u1=login(c,'09120000041','A','FEAT1'); t2,u2=login(c,'09120000042','B','FEAT1')
        h1={'Authorization':f'Bearer {t1}'}; h2={'Authorization':f'Bearer {t2}'}
        chat=c.post('/chats/direct',json={'user_id':u2['id']},headers=h1).json()
        m=c.post(f"/chats/{chat['id']}/messages",json={'body':'hello faragram'},headers=h1).json()
        assert c.patch(f"/chats/{chat['id']}/messages/{m['id']}",json={'body':'hello edited'},headers=h1).json()['edited']
        assert c.post(f"/chats/{chat['id']}/messages/{m['id']}/reactions",json={'emoji':'❤️'},headers=h2).json()['reactions']['❤️']==1
        assert c.post(f"/chats/{chat['id']}/messages/{m['id']}/pin",headers=h1).json()['pinned']
        assert len(c.get(f"/chats/{chat['id']}/search?q=edited",headers=h1).json())==1
        saved=c.post('/chats/saved',headers=h1).json(); assert saved['kind']=='saved'
        assert c.post(f"/chats/{chat['id']}/messages/{m['id']}/forward",json={'to_chat_id':saved['id']},headers=h1).json()['forwarded_from']=='A'
        poll=c.post(f"/chats/{chat['id']}/polls",json={'question':'Ok?','options':['Yes','No']},headers=h1).json()
        assert c.post(f"/chats/{chat['id']}/messages/{poll['id']}/vote",json={'option_index':0},headers=h2).json()['poll_votes']['0']==1
        assert c.patch(f"/chats/{chat['id']}/state",json={'muted':True,'pinned':True},headers=h1).json()['muted']
        assert c.post(f"/users/{u1['id']}/block",headers=h2).status_code==200
        assert c.post(f"/chats/{chat['id']}/messages",json={'body':'x'},headers=h1).status_code==403
        assert c.delete(f"/chats/{chat['id']}/messages/{m['id']}",headers=h1).status_code==200

def test_premium_flags_and_file_limit():
    with TestClient(app) as c:
        make_invite(c, code='PREM1', max_uses=2)
        t1,u1=login(c,'09120000051','A','PREM1'); t2,u2=login(c,'09120000052','B','PREM1')
        h1={'Authorization':f'Bearer {t1}'}; ah={'X-Admin-Token':'dev-admin-token'}
        assert c.get('/me/features',headers=h1).json()['file_limit_bytes']==2*1024**3
        assert c.put('/admin/api/settings',json={'file_limit_gb':5},headers=ah).status_code==422
        assert c.put('/admin/api/settings',json={'file_limit_gb':4,'features':{'polls':'premium'}},headers=ah).json()['file_limit_gb']==4
        chat=c.post('/chats/direct',json={'user_id':u2['id']},headers=h1).json()
        assert c.post(f"/chats/{chat['id']}/polls",json={'question':'Q','options':['a','b']},headers=h1).status_code==402
        assert c.post(f"/admin/api/users/{u1['id']}/premium",json={'is_premium':True},headers=ah).json()['is_premium']
        assert c.post(f"/chats/{chat['id']}/polls",json={'question':'Q','options':['a','b']},headers=h1).status_code==200
        r=c.post(f"/chats/{chat['id']}/files",files={'file':('a.txt',b'hello','text/plain')},headers=h1)
        assert r.status_code==200 and r.json()['size']==5
        assert c.get(f"/files/{r.json()['id']}",headers=h1).content==b'hello'
        c.put('/admin/api/settings',json={'file_limit_gb':2,'features':{'polls':'free'}},headers=ah)
