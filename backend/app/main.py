import base64, hashlib, hmac, os, re, secrets, time
from collections import defaultdict, deque
from datetime import datetime, timedelta, timezone
import jwt
from fastapi import Depends, FastAPI, File, Header, HTTPException, Query, Request, UploadFile, WebSocket, WebSocketDisconnect
from fastapi.responses import FileResponse
from fastapi.responses import HTMLResponse
from fastapi.middleware.gzip import GZipMiddleware
from pathlib import Path
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field
from sqlalchemy import (Boolean, Column, DateTime, ForeignKey, Integer, String, Text,
                        Index, UniqueConstraint, create_engine, func, select)
from sqlalchemy.orm import declarative_base, sessionmaker

DATABASE_URL = os.getenv("DATABASE_URL", "mysql+pymysql://faragram:faragram@db:3306/faragram?charset=utf8mb4")
SECRET = os.getenv("JWT_SECRET", "dev-change-me")
DEV_MODE = os.getenv("DEV_MODE", "true").lower() == "true"
OTP_TTL = int(os.getenv("OTP_TTL_SECONDS", "300"))
ADMIN_TOKEN = os.getenv("ADMIN_TOKEN", "dev-admin-token" if DEV_MODE else "")
ADMIN_PASSWORD = os.getenv("ADMIN_PASSWORD", "admin" if DEV_MODE else "")
_pool = {} if DATABASE_URL.startswith("sqlite") else {
    "pool_size": int(os.getenv("DB_POOL_SIZE", "5")),
    "max_overflow": int(os.getenv("DB_MAX_OVERFLOW", "5")),
    "pool_recycle": int(os.getenv("DB_POOL_RECYCLE", "1800")),
    "pool_timeout": int(os.getenv("DB_POOL_TIMEOUT", "10"))}
engine = create_engine(DATABASE_URL, pool_pre_ping=True, future=True, **_pool)
Session = sessionmaker(bind=engine, expire_on_commit=False, future=True)
Base = declarative_base()
now = lambda: datetime.now(timezone.utc).replace(tzinfo=None)

class User(Base):
    __tablename__ = "users"
    id = Column(Integer, primary_key=True)
    phone = Column(String(20), unique=True, nullable=False, index=True)
    name = Column(String(120), default="")  # first name, required at profile setup
    last_name = Column(String(120), default="")
    photo = Column(Text, nullable=True)  # small base64 jpeg/png avatar, optional
    settings = Column(Text, nullable=True)  # JSON client settings incl. local premium flags
    username = Column(String(64), unique=True, nullable=True)
    bio = Column(String(255), default="")
    public_key = Column(Text, nullable=True)  # base64 X.509 EC P-256 public key, published by device
    key_alg = Column(String(32), nullable=True)
    is_online = Column(Boolean, default=False)
    is_premium = Column(Boolean, default=False)
    last_seen = Column(DateTime, default=now)
    created_at = Column(DateTime, default=now)

class Otp(Base):
    __tablename__ = "otp_codes"
    __table_args__ = (Index("ix_otp_phone_used", "phone", "used"),)
    id = Column(Integer, primary_key=True)
    phone = Column(String(20), index=True, nullable=False)
    code_hash = Column(String(64), nullable=False)
    expires_at = Column(DateTime, nullable=False)
    attempts = Column(Integer, default=0)
    used = Column(Boolean, default=False)
    invite_code = Column(String(64), nullable=True)
    created_at = Column(DateTime, default=now)

class Invite(Base):
    __tablename__ = "invite_codes"
    id = Column(Integer, primary_key=True)
    code = Column(String(64), unique=True, nullable=False, index=True)
    note = Column(String(255), default="")
    max_uses = Column(Integer, default=1)
    used_count = Column(Integer, default=0)
    expires_at = Column(DateTime, nullable=True)
    revoked = Column(Boolean, default=False, index=True)
    created_at = Column(DateTime, default=now)

class InviteUse(Base):
    __tablename__ = "invite_uses"
    __table_args__ = (Index("ix_invite_use_invite", "invite_id"),)
    id = Column(Integer, primary_key=True)
    invite_id = Column(Integer, ForeignKey("invite_codes.id"), nullable=False)
    user_id = Column(Integer, ForeignKey("users.id"), nullable=True)
    phone = Column(String(20), nullable=False)
    used_at = Column(DateTime, default=now)

class Contact(Base):
    __tablename__ = "contacts"
    __table_args__ = (UniqueConstraint("owner_id", "phone"),)
    id = Column(Integer, primary_key=True)
    owner_id = Column(Integer, ForeignKey("users.id"), index=True)
    phone = Column(String(20), nullable=False)
    name = Column(String(120), default="")
    user_id = Column(Integer, ForeignKey("users.id"), nullable=True)

class Chat(Base):
    __tablename__ = "chats"
    id = Column(Integer, primary_key=True)
    kind = Column(String(16), default="direct")  # direct | group
    title = Column(String(160), default="")
    created_by = Column(Integer, ForeignKey("users.id"))
    created_at = Column(DateTime, default=now)

class Member(Base):
    __tablename__ = "chat_members"
    __table_args__ = (UniqueConstraint("chat_id", "user_id"),
                      Index("ix_member_user_chat", "user_id", "chat_id"))
    id = Column(Integer, primary_key=True)
    chat_id = Column(Integer, ForeignKey("chats.id"), index=True)
    user_id = Column(Integer, ForeignKey("users.id"), index=True)
    role = Column(String(16), default="member")
    muted = Column(Boolean, default=False)
    pinned = Column(Boolean, default=False)
    archived = Column(Boolean, default=False)
    last_read_message_id = Column(Integer, default=0)
    joined_at = Column(DateTime, default=now)

class Message(Base):
    __tablename__ = "messages"
    __table_args__ = (Index("ix_msg_chat_id", "chat_id", "id"),)
    id = Column(Integer, primary_key=True)
    chat_id = Column(Integer, ForeignKey("chats.id"), index=True)
    sender_id = Column(Integer, ForeignKey("users.id"), index=True)
    body = Column(Text, nullable=False)  # plaintext, or base64 AES-GCM ciphertext when encrypted
    encrypted = Column(Boolean, default=False, index=True)
    nonce = Column(String(64), nullable=True)  # base64 GCM nonce, never a secret
    reply_to_id = Column(Integer, ForeignKey("messages.id"), nullable=True)
    edited_at = Column(DateTime, nullable=True)
    deleted = Column(Boolean, default=False)
    expires_at = Column(DateTime, nullable=True)  # self-destruct
    scheduled_at = Column(DateTime, nullable=True)
    created_at = Column(DateTime, default=now, index=True)
    pinned = Column(Boolean, default=False)
    forwarded_from = Column(String(120), nullable=True)
    kind = Column(String(16), default="text")  # text|poll
    poll_options = Column(Text, nullable=True)  # JSON list

class Reaction(Base):
    __tablename__="reactions"; __table_args__=(UniqueConstraint("message_id","user_id"),)
    id=Column(Integer,primary_key=True); message_id=Column(Integer,ForeignKey("messages.id"),index=True)
    user_id=Column(Integer,ForeignKey("users.id"),index=True); emoji=Column(String(16))
class PollVote(Base):
    __tablename__="poll_votes"; __table_args__=(UniqueConstraint("message_id","user_id"),)
    id=Column(Integer,primary_key=True); message_id=Column(Integer,ForeignKey("messages.id"),index=True)
    user_id=Column(Integer,ForeignKey("users.id")); option_index=Column(Integer)
class AppSetting(Base):
    __tablename__="app_settings"; key=Column(String(64),primary_key=True); value=Column(Text)
class StoredFile(Base):
    __tablename__="files"
    id=Column(Integer,primary_key=True); owner_id=Column(Integer,ForeignKey("users.id"),index=True)
    chat_id=Column(Integer,nullable=True); name=Column(String(255)); size=Column(Integer)
    content_type=Column(String(128),default=""); path=Column(String(512)); created_at=Column(DateTime,default=now)
class Block(Base):
    __tablename__="blocks"; __table_args__=(UniqueConstraint("blocker_id","blocked_id"),)
    id=Column(Integer,primary_key=True); blocker_id=Column(Integer,ForeignKey("users.id"),index=True)
    blocked_id=Column(Integer,ForeignKey("users.id"))

app = FastAPI(title="Faragram API", version="0.1.0")
app.add_middleware(GZipMiddleware, minimum_size=1024)
_origins = [o.strip() for o in os.getenv("CORS_ORIGINS", "*").split(",") if o.strip()]
app.add_middleware(CORSMiddleware, allow_origins=_origins, allow_methods=["GET", "POST", "PUT", "PATCH", "DELETE"],
                   allow_headers=["Authorization", "Content-Type", "X-Admin-Token"])

@app.middleware("http")
async def security_headers(request: Request, call_next):
    resp = await call_next(request)
    resp.headers.setdefault("X-Content-Type-Options", "nosniff")
    resp.headers.setdefault("X-Frame-Options", "DENY")
    resp.headers.setdefault("Referrer-Policy", "no-referrer")
    resp.headers.setdefault("Permissions-Policy", "camera=(), microphone=(), geolocation=()")
    if request.url.scheme == "https":
        resp.headers.setdefault("Strict-Transport-Security", "max-age=31536000; includeSubDomains")
    return resp

# In-process sliding-window rate limiter. Single-worker default deployment.
# For multi-worker production put the same limits in Redis or the reverse proxy.
_hits: dict[str, deque] = defaultdict(deque)
def rate_limit(key: str, limit: int, window: int = 3600):
    now_ts = time.monotonic(); q = _hits[key]
    while q and q[0] <= now_ts - window: q.popleft()
    if len(q) >= limit: raise HTTPException(429, "rate_limited")
    q.append(now_ts)

@app.on_event("startup")
def startup():
    Base.metadata.create_all(engine)
    from sqlalchemy import inspect, text
    insp=inspect(engine)
    adds={"chat_members":[("muted","BOOLEAN DEFAULT 0"),("pinned","BOOLEAN DEFAULT 0"),("archived","BOOLEAN DEFAULT 0")],
          "users":[("is_premium","BOOLEAN DEFAULT 0")],"messages":[("pinned","BOOLEAN DEFAULT 0"),("forwarded_from","VARCHAR(120)"),("kind","VARCHAR(16) DEFAULT 'text'"),("poll_options","TEXT")]}
    with engine.begin() as c:
        for t,cols in adds.items():
            have={x["name"] for x in insp.get_columns(t)} if insp.has_table(t) else set()
            for n,typ in cols:
                if n not in have: c.execute(text(f"ALTER TABLE {t} ADD COLUMN {n} {typ}"))

def db():
    s = Session()
    try: yield s
    finally: s.close()

def norm_phone(p: str) -> str:
    p = re.sub(r"[\s\-()]", "", p.strip())
    if p.startswith("00"): p = "+" + p[2:]
    if p.startswith("0"): p = "+98" + p[1:]
    if not re.fullmatch(r"\+\d{8,15}", p): raise HTTPException(422, "شماره موبایل معتبر نیست")
    return p

def make_token(u: User) -> str:
    now_utc = datetime.now(timezone.utc)
    return jwt.encode({"sub": str(u.id), "phone": u.phone, "iss": "faragram",
                       "iat": now_utc, "jti": secrets.token_hex(8),
                       "exp": now_utc + timedelta(days=30)}, SECRET, algorithm="HS256")

def current_user(authorization: str = Header(default=""), s=Depends(db)) -> User:
    if not authorization.startswith("Bearer "): raise HTTPException(401, "توکن لازم است")
    try: payload = jwt.decode(authorization[7:], SECRET, algorithms=["HS256"])
    except Exception: raise HTTPException(401, "توکن نامعتبر است")
    u = s.get(User, int(payload["sub"]))
    if not u: raise HTTPException(401, "کاربر پیدا نشد")
    return u

def user_json(u): return {"id": u.id, "phone": u.phone, "name": u.name, "first_name": u.name,
                          "last_name": getattr(u, "last_name", "") or "",
                          "photo": getattr(u, "photo", None),
                          "profile_complete": bool((u.name or "").strip()),
                          "username": u.username,
                          "bio": u.bio, "is_online": bool(u.is_online),
                          "last_seen": u.last_seen.isoformat() if u.last_seen else None,
                          "public_key": u.public_key, "key_alg": u.key_alg, "is_premium": bool(getattr(u,"is_premium",False))}
def msg_json(m, s):
    import json as _j
    sender = s.get(User, m.sender_id)
    reacts={}
    for r in s.scalars(select(Reaction).where(Reaction.message_id==m.id)).all(): reacts[r.emoji]=reacts.get(r.emoji,0)+1
    votes={}
    for v in s.scalars(select(PollVote).where(PollVote.message_id==m.id)).all(): votes[str(v.option_index)]=votes.get(str(v.option_index),0)+1
    return {"id": m.id, "chat_id": m.chat_id, "sender_id": m.sender_id,
            "sender_name": sender.name if sender else "", "body": "" if m.deleted else m.body,
            "reply_to_id": m.reply_to_id, "deleted": bool(m.deleted),
            "encrypted": bool(m.encrypted), "nonce": m.nonce, "expires_at": m.expires_at.isoformat() if getattr(m,"expires_at",None) else None, "scheduled_at": m.scheduled_at.isoformat() if getattr(m,"scheduled_at",None) else None,
            "created_at": m.created_at.isoformat() if m.created_at else None,
            "edited": bool(m.edited_at), "pinned": bool(getattr(m,"pinned",False)),
            "forwarded_from": getattr(m,"forwarded_from",None), "kind": getattr(m,"kind","text") or "text",
            "poll_options": _j.loads(m.poll_options) if getattr(m,"poll_options",None) else None,
            "poll_votes": votes, "reactions": reacts}

class PhoneIn(BaseModel): phone: str; invite_code: str = ""  # invite ignored here, asked after OTP
class VerifyIn(BaseModel): phone: str; code: str; name: str = ""; invite_code: str = ""
class CompleteSignupIn(BaseModel):
    pending_token: str; invite_code: str; first_name: str = ""; last_name: str = ""
    photo_base64: str | None = None
class ProfileIn(BaseModel):
    name: str = ""; first_name: str = ""; last_name: str = ""
    username: str | None = None; bio: str = ""; photo_base64: str | None = None
class SettingsIn(BaseModel): settings: dict = Field(default_factory=dict)
class ContactIn(BaseModel): phone: str; name: str = ""
class DirectIn(BaseModel): user_id: int | None = None; phone: str | None = None; secret: bool = False
class GroupIn(BaseModel): title: str; member_ids: list[int] = Field(default_factory=list)
class MessageIn(BaseModel):
    body: str = Field(max_length=65536)
    reply_to_id: int | None = None
    encrypted: bool = False
    nonce: str | None = Field(default=None, max_length=64)
    destruct_seconds: int | None = Field(default=None, ge=1, le=604800)
    schedule_seconds: int | None = Field(default=None, ge=1, le=31536000)
class PublicKeyIn(BaseModel):
    public_key: str = Field(min_length=40, max_length=4096)
    key_alg: str = "ECDH-P256-HKDF-SHA256-AES256GCM"
class InviteIn(BaseModel):
    code: str = ""; note: str = ""; max_uses: int = 1; expires_days: int | None = None
class AdminLoginIn(BaseModel): password: str

def valid_invite(s, code: str):
    code = (code or "").strip()
    if not code: return None
    inv = s.scalar(select(Invite).where(Invite.code == code))
    if not inv or inv.revoked: return None
    if inv.expires_at and inv.expires_at < now(): return None
    if (inv.used_count or 0) >= (inv.max_uses or 1): return None
    return inv

def invite_json(inv):
    return {"id": inv.id, "code": inv.code, "note": inv.note, "max_uses": inv.max_uses,
            "used_count": inv.used_count, "revoked": bool(inv.revoked),
            "expires_at": inv.expires_at.isoformat() if inv.expires_at else None,
            "created_at": inv.created_at.isoformat() if inv.created_at else None,
            "active": bool(valid_invite_cache(inv))}

def valid_invite_cache(inv):
    return (not inv.revoked and (not inv.expires_at or inv.expires_at >= now())
            and (inv.used_count or 0) < (inv.max_uses or 1))

def require_admin(x_admin_token: str = Header(default=""), authorization: str = Header(default="")):
    token = x_admin_token or (authorization[7:] if authorization.startswith("Bearer ") else "")
    if not ADMIN_TOKEN: raise HTTPException(503, "Admin panel disabled: set ADMIN_TOKEN")
    if not hmac.compare_digest(token, ADMIN_TOKEN): raise HTTPException(401, "Admin token required")
    return True

@app.get("/health")
def health(): return {"ok": True, "service": "faragram", "dev_mode": DEV_MODE}

@app.post("/auth/request-otp")
def request_otp(data: PhoneIn, request: Request, s=Depends(db)):
    phone = norm_phone(data.phone)
    rate_limit(f"otp-phone:{phone}", int(os.getenv("OTP_PER_PHONE_HOUR", "10")))
    rate_limit(f"otp-ip:{request.client.host if request.client else '?'}", int(os.getenv("OTP_PER_IP_HOUR", "30")))
    existing = s.scalar(select(User.id).where(User.phone == phone))
    code = f"{secrets.randbelow(100000):05d}"
    s.add(Otp(phone=phone, code_hash=hmac.new(SECRET.encode(), (phone+code).encode(), hashlib.sha256).hexdigest(),
              expires_at=now()+timedelta(seconds=OTP_TTL),
              invite_code=None))
    s.commit()
    # Production: send `code` via SMS provider here. Never log/return it outside dev.
    out = {"ok": True, "expires_in": OTP_TTL, "is_new_user": not existing}
    if DEV_MODE: out["dev_code"] = code
    return out

def pending_token(phone):
    n=datetime.now(timezone.utc)
    return jwt.encode({"sub": phone, "type": "pending_signup", "iss": "faragram",
                       "iat": n, "exp": n+timedelta(minutes=15)}, SECRET, algorithm="HS256")

def clean_photo(photo):
    if not photo: return None
    if len(photo) > 2_800_000: raise HTTPException(422, "photo_too_large")
    try: raw = base64.b64decode(photo, validate=True)
    except Exception: raise HTTPException(422, "invalid_photo")
    if not (raw[:3] == b"\xff\xd8\xff" or raw[:8] == b"\x89PNG\r\n\x1a\n"):
        raise HTTPException(422, "invalid_photo")
    return photo

@app.post("/auth/verify-otp")
def verify_otp(data: VerifyIn, s=Depends(db)):
    phone = norm_phone(data.phone)
    otp = s.scalar(select(Otp).where(Otp.phone == phone, Otp.used == False).order_by(Otp.id.desc()))
    if not otp or otp.expires_at < now(): raise HTTPException(400, "کد منقضی شده است")
    if otp.attempts >= 5: raise HTTPException(429, "تلاش بیش از حد")
    otp.attempts += 1
    digest = hmac.new(SECRET.encode(), (phone+data.code.strip()).encode(), hashlib.sha256).hexdigest()
    if not hmac.compare_digest(digest, otp.code_hash):
        s.commit(); raise HTTPException(400, "کد اشتباه است")
    otp.used = True
    u = s.scalar(select(User).where(User.phone == phone))
    if not u:
        # Invite is asked only AFTER the verification code, Telegram-style.
        inv = valid_invite(s, data.invite_code or "")
        if not inv:
            s.commit()
            return {"needs_invite": True, "is_new_user": True,
                    "pending_token": pending_token(phone)}
        inv.used_count = (inv.used_count or 0) + 1
        u = User(phone=phone, name=data.name.strip()); s.add(u); s.flush()
        s.add(InviteUse(invite_id=inv.id, user_id=u.id, phone=phone))
    elif data.name.strip() and not u.name: u.name = data.name.strip()
    u.is_online = True; u.last_seen = now(); s.commit()
    return {"token": make_token(u), "user": user_json(u), "is_new_user": False,
            "needs_profile": not bool((u.name or "").strip())}

@app.post("/auth/complete-signup")
def complete_signup(data: CompleteSignupIn, s=Depends(db)):
    try:
        payload = jwt.decode(data.pending_token, SECRET, algorithms=["HS256"])
        if payload.get("type") != "pending_signup": raise ValueError()
        phone = norm_phone(payload["sub"])
    except Exception: raise HTTPException(401, "pending_signup_expired")
    if s.scalar(select(User.id).where(User.phone == phone)):
        raise HTTPException(409, "already_registered")
    inv = valid_invite(s, data.invite_code or "")
    if not inv: raise HTTPException(403, "invite_required")
    if not data.first_name.strip(): raise HTTPException(422, "first_name_required")
    inv.used_count = (inv.used_count or 0) + 1
    u = User(phone=phone, name=data.first_name.strip()[:120],
             last_name=data.last_name.strip()[:120], photo=clean_photo(data.photo_base64))
    s.add(u); s.flush()
    s.add(InviteUse(invite_id=inv.id, user_id=u.id, phone=phone))
    u.is_online = True; u.last_seen = now(); s.commit()
    return {"token": make_token(u), "user": user_json(u), "is_new_user": True}

@app.get("/me")
def me(u: User = Depends(current_user)): return user_json(u)

@app.patch("/me")
def update_me(data: ProfileIn, u: User = Depends(current_user), s=Depends(db)):
    u.name, u.bio = data.name.strip(), data.bio.strip()
    if data.username:
        un = data.username.strip().lstrip("@").lower()
        if not re.fullmatch(r"[a-z0-9_]{3,32}", un): raise HTTPException(422, "نام کاربری نامعتبر")
        other = s.scalar(select(User).where(User.username == un, User.id != u.id))
        if other: raise HTTPException(409, "نام کاربری گرفته شده است")
        u.username = un
    if data.first_name.strip(): u.name = data.first_name.strip()[:120]
    u.last_name = data.last_name.strip()[:120]
    if data.photo_base64 is not None: u.photo = clean_photo(data.photo_base64)
    s.commit(); return user_json(u)

@app.post("/me/profile")
def setup_profile(data: ProfileIn, u: User = Depends(current_user), s=Depends(db)):
    first = (data.first_name or data.name).strip()
    if not first: raise HTTPException(422, "first_name_required")
    u.name = first[:120]; u.last_name = data.last_name.strip()[:120]
    u.bio = data.bio.strip()
    if data.photo_base64 is not None: u.photo = clean_photo(data.photo_base64)
    s.commit(); return user_json(u)

@app.get("/me/settings")
def get_settings(u: User = Depends(current_user)):
    import json as _json
    try: return {"settings": _json.loads(u.settings) if u.settings else {}}
    except Exception: return {"settings": {}}

@app.put("/me/settings")
def put_settings(data: SettingsIn, u: User = Depends(current_user), s=Depends(db)):
    import json as _json
    blob = _json.dumps(data.settings)[:16384]
    u.settings = blob; s.commit(); return {"ok": True, "settings": data.settings}

@app.put("/me/public-key")
def publish_public_key(data: PublicKeyIn, u: User = Depends(current_user), s=Depends(db)):
    # Server stores only the public half. It can never derive the shared secret.
    try: raw = base64.b64decode(data.public_key, validate=True)
    except Exception: raise HTTPException(422, "invalid_public_key")
    if not (40 <= len(raw) <= 1024): raise HTTPException(422, "invalid_public_key")
    if data.key_alg != "ECDH-P256-HKDF-SHA256-AES256GCM":
        raise HTTPException(422, "unsupported_key_alg")
    u.public_key, u.key_alg = data.public_key, data.key_alg
    s.commit(); return {"ok": True, "key_alg": u.key_alg}

@app.get("/users/{user_id}/public-key")
def get_public_key(user_id: int, u: User = Depends(current_user), s=Depends(db)):
    target = s.get(User, user_id)
    if not target: raise HTTPException(404, "user_not_found")
    return {"user_id": target.id, "public_key": target.public_key, "key_alg": target.key_alg}

@app.get("/users/search")
def search_users(q: str, limit: int = Query(30, ge=1, le=100), u: User = Depends(current_user), s=Depends(db)):
    q = q.strip().lstrip("@")
    rows = s.scalars(select(User).where(User.id != u.id,
        (User.username.ilike(f"%{q}%")) | (User.name.ilike(f"%{q}%")) | (User.phone.contains(q))).limit(limit)).all()
    return [user_json(x) for x in rows]

@app.post("/contacts")
def add_contact(data: ContactIn, u: User = Depends(current_user), s=Depends(db)):
    phone = norm_phone(data.phone)
    target = s.scalar(select(User).where(User.phone == phone))
    c = s.scalar(select(Contact).where(Contact.owner_id == u.id, Contact.phone == phone))
    if not c: c = Contact(owner_id=u.id, phone=phone); s.add(c)
    c.name, c.user_id = data.name.strip(), target.id if target else None
    s.commit()
    return {"id": c.id, "phone": c.phone, "name": c.name, "user": user_json(target) if target else None}

@app.get("/contacts")
def list_contacts(limit: int = Query(100, ge=1, le=500), offset: int = Query(0, ge=0), u: User = Depends(current_user), s=Depends(db)):
    out = []
    for c in s.scalars(select(Contact).where(Contact.owner_id == u.id).order_by(Contact.name).limit(limit).offset(offset)).all():
        target = s.get(User, c.user_id) if c.user_id else s.scalar(select(User).where(User.phone == c.phone))
        out.append({"id": c.id, "phone": c.phone, "name": c.name,
                    "user": user_json(target) if target else None})
    return out

@app.delete("/contacts/{contact_id}")
def delete_contact(contact_id: int, u: User = Depends(current_user), s=Depends(db)):
    c = s.get(Contact, contact_id)
    if not c or c.owner_id != u.id: raise HTTPException(404, "مخاطب پیدا نشد")
    s.delete(c); s.commit(); return {"ok": True}

def require_member(s, chat_id, user_id) -> Member:
    m = s.scalar(select(Member).where(Member.chat_id == chat_id, Member.user_id == user_id))
    if not m: raise HTTPException(403, "عضو این گفتگو نیستید")
    return m

def chat_json(s, chat, me_id):
    members = s.scalars(select(Member).where(Member.chat_id == chat.id)).all()
    others = [s.get(User, m.user_id) for m in members if m.user_id != me_id]
    last = s.scalar(select(Message).where(Message.chat_id == chat.id).order_by(Message.id.desc()))
    mine = next((m for m in members if m.user_id == me_id), None)
    unread = 0
    if mine:
        unread = s.scalar(select(func.count(Message.id)).where(Message.chat_id == chat.id,
                          Message.id > (mine.last_read_message_id or 0), Message.sender_id != me_id)) or 0
    title = chat.title or (others[0].name or others[0].phone if others else "گفتگو")
    return {"id": chat.id, "kind": chat.kind, "title": title,
            "members": [user_json(x) for x in others if x],
            "last_message": msg_json(last, s) if last else None, "unread": unread,
            "muted": bool(getattr(mine,"muted",False)) if mine else False,
            "pinned_chat": bool(getattr(mine,"pinned",False)) if mine else False,
            "archived": bool(getattr(mine,"archived",False)) if mine else False}

@app.post("/chats/direct")
def direct(data: DirectIn, u: User = Depends(current_user), s=Depends(db)):
    target = s.get(User, data.user_id) if data.user_id else \
        s.scalar(select(User).where(User.phone == norm_phone(data.phone or "")))
    if not target: raise HTTPException(404, "کاربر در فراگرام نیست")
    if target.id == u.id: raise HTTPException(422, "گفتگو با خودتان ممکن نیست")
    my_ids = select(Member.chat_id).where(Member.user_id == u.id)
    shared = s.scalars(select(Member.chat_id).where(Member.user_id == target.id,
                       Member.chat_id.in_(my_ids))).all()
    for cid in shared:
        chat = s.get(Chat, cid)
        if chat and chat.kind == ("secret" if data.secret else "direct"):
            ids = {m.user_id for m in s.scalars(select(Member).where(Member.chat_id == cid)).all()}
            if ids == {u.id, target.id}: return chat_json(s, chat, u.id)
    chat = Chat(kind="secret" if data.secret else "direct", created_by=u.id); s.add(chat); s.flush()
    s.add_all([Member(chat_id=chat.id, user_id=u.id), Member(chat_id=chat.id, user_id=target.id)])
    s.commit(); return chat_json(s, chat, u.id)

@app.post("/chats/group")
def group(data: GroupIn, u: User = Depends(current_user), s=Depends(db)):
    if not data.title.strip(): raise HTTPException(422, "نام گروه لازم است")
    chat = Chat(kind="group", title=data.title.strip(), created_by=u.id); s.add(chat); s.flush()
    s.add(Member(chat_id=chat.id, user_id=u.id, role="admin"))
    for mid in set(data.member_ids) - {u.id}:
        if s.get(User, mid): s.add(Member(chat_id=chat.id, user_id=mid))
    s.commit(); return chat_json(s, chat, u.id)

@app.get("/chats")
def chats(limit: int = Query(50, ge=1, le=100), offset: int = Query(0, ge=0),
          u: User = Depends(current_user), s=Depends(db)):
    ids = [m.chat_id for m in s.scalars(select(Member).where(Member.user_id == u.id)).all()]
    out = [chat_json(s, s.get(Chat, cid), u.id) for cid in ids]
    out.sort(key=lambda c: (c.get("pinned_chat",False),(c["last_message"] or {}).get("id", 0)), reverse=True)
    return out[offset:offset + limit]

@app.get("/chats/{chat_id}/messages")
def messages(chat_id: int, before_id: int | None = None, limit: int = 50,
             u: User = Depends(current_user), s=Depends(db)):
    require_member(s, chat_id, u.id)
    # self-destruct purge + scheduled hidden until due (sender sees own scheduled)
    for m in s.scalars(select(Message).where(Message.chat_id == chat_id,
                       Message.expires_at.is_not(None), Message.expires_at < now())).all():
        m.body = ""; m.deleted = True
    s.commit()
    q = select(Message).where(Message.chat_id == chat_id, Message.deleted == False,
        (Message.scheduled_at.is_(None)) | (Message.scheduled_at <= now()) | (Message.sender_id == u.id))
    if before_id: q = q.where(Message.id < before_id)
    rows = s.scalars(q.order_by(Message.id.desc()).limit(min(limit, 200))).all()
    return [msg_json(m, s) for m in reversed(rows)]

class Hub:
    def __init__(self): self.conns: dict[int, set[WebSocket]] = {}
    async def send(self, user_ids, payload):
        for uid in user_ids:
            for ws in list(self.conns.get(uid, [])):
                try: await ws.send_json(payload)
                except Exception: self.conns[uid].discard(ws)
hub = Hub()

@app.post("/chats/{chat_id}/messages")
async def send_message(chat_id: int, data: MessageIn, u: User = Depends(current_user), s=Depends(db)):
    require_member(s, chat_id, u.id)
    if not data.body.strip(): raise HTTPException(422, "پیام خالی است")
    if data.encrypted:
        # E2EE: body must be base64 ciphertext and a base64 nonce must be present.
        # The server stores and relays both verbatim and holds no decryption key.
        try:
            ct = base64.b64decode(data.body, validate=True)
            nonce_raw = base64.b64decode(data.nonce or "", validate=True)
        except Exception: raise HTTPException(422, "invalid_ciphertext")
        if len(ct) < 17 or len(nonce_raw) != 12: raise HTTPException(422, "invalid_ciphertext")
    chat = s.get(Chat, chat_id)
    if chat and chat.kind in ("direct","secret"):
        others=[x.user_id for x in s.scalars(select(Member).where(Member.chat_id==chat_id,Member.user_id!=u.id)).all()]
        if others and s.scalar(select(Block.id).where(Block.blocker_id==others[0],Block.blocked_id==u.id)):
            raise HTTPException(403,"blocked")
    if chat and chat.kind == "secret" and not data.encrypted:
        raise HTTPException(422, "secret_chat_requires_e2ee")
    m = Message(chat_id=chat_id, sender_id=u.id, body=data.body.strip(),
                reply_to_id=data.reply_to_id, encrypted=data.encrypted,
                nonce=data.nonce if data.encrypted else None,
                expires_at=now()+timedelta(seconds=data.destruct_seconds) if data.destruct_seconds else None,
                scheduled_at=now()+timedelta(seconds=data.schedule_seconds) if data.schedule_seconds else None)
    s.add(m); s.commit()
    payload = {"type": "message", "message": msg_json(m, s)}
    member_ids = [x.user_id for x in s.scalars(select(Member).where(Member.chat_id == chat_id)).all()]
    await hub.send(member_ids, payload)
    return payload["message"]

@app.post("/chats/{chat_id}/read")
def mark_read(chat_id: int, u: User = Depends(current_user), s=Depends(db)):
    m = require_member(s, chat_id, u.id)
    last = s.scalar(select(func.max(Message.id)).where(Message.chat_id == chat_id)) or 0
    m.last_read_message_id = last; s.commit(); return {"ok": True, "last_read_message_id": last}

@app.websocket("/ws")
async def ws(websocket: WebSocket, token: str = ""):
    try: uid = int(jwt.decode(token, SECRET, algorithms=["HS256"])["sub"])
    except Exception: await websocket.close(code=4401); return
    await websocket.accept()
    hub.conns.setdefault(uid, set()).add(websocket)
    s = Session(); u = s.get(User, uid)
    if u: u.is_online = True; s.commit()
    s.close()
    try:
        while True:
            data = await websocket.receive_json()
            if data.get("type") in ("typing", "ping"):
                s = Session()
                chat_id = data.get("chat_id")
                ids = [x.user_id for x in s.scalars(select(Member).where(Member.chat_id == chat_id)).all()] if chat_id else [uid]
                s.close()
                await hub.send([i for i in ids if i != uid],
                               {"type": data["type"], "chat_id": chat_id, "user_id": uid})
    except WebSocketDisconnect:
        pass
    finally:
        hub.conns.get(uid, set()).discard(websocket)
        s = Session(); u = s.get(User, uid)
        if u: u.is_online = False; u.last_seen = now(); s.commit()
        s.close()



class EditIn(BaseModel): body: str = Field(max_length=65536)
class ReactIn(BaseModel): emoji: str = Field(max_length=16)
class ForwardIn(BaseModel): to_chat_id: int
class PollIn(BaseModel): question: str; options: list[str]
class VoteIn(BaseModel): option_index: int
class ChatStateIn(BaseModel): muted: bool|None=None; pinned: bool|None=None; archived: bool|None=None

def _msg(s,chat_id,mid,uid):
    require_member(s,chat_id,uid); m=s.get(Message,mid)
    if not m or m.chat_id!=chat_id: raise HTTPException(404,"message_not_found")
    return m
@app.patch("/chats/{chat_id}/messages/{mid}")
async def edit_msg(chat_id:int,mid:int,data:EditIn,u:User=Depends(current_user),s=Depends(db)):
    m=_msg(s,chat_id,mid,u.id)
    if m.sender_id!=u.id: raise HTTPException(403,"not_own_message")
    if m.encrypted: raise HTTPException(422,"encrypted_edit_unsupported")
    m.body=data.body.strip(); m.edited_at=now(); s.commit()
    await hub.send([x.user_id for x in s.scalars(select(Member).where(Member.chat_id==chat_id)).all()],{"type":"message_edited","message":msg_json(m,s)})
    return msg_json(m,s)
@app.delete("/chats/{chat_id}/messages/{mid}")
async def delete_msg(chat_id:int,mid:int,u:User=Depends(current_user),s=Depends(db)):
    m=_msg(s,chat_id,mid,u.id)
    if m.sender_id!=u.id: raise HTTPException(403,"not_own_message")
    m.body=""; m.deleted=True; s.commit()
    await hub.send([x.user_id for x in s.scalars(select(Member).where(Member.chat_id==chat_id)).all()],{"type":"message_deleted","chat_id":chat_id,"message_id":mid})
    return {"ok":True}
@app.post("/chats/{chat_id}/messages/{mid}/reactions")
def react(chat_id:int,mid:int,data:ReactIn,u:User=Depends(current_user),s=Depends(db)):
    m=_msg(s,chat_id,mid,u.id)
    r=s.scalar(select(Reaction).where(Reaction.message_id==mid,Reaction.user_id==u.id))
    if r and r.emoji==data.emoji: s.delete(r)
    elif r: r.emoji=data.emoji
    else: s.add(Reaction(message_id=mid,user_id=u.id,emoji=data.emoji))
    s.commit(); return msg_json(m,s)
@app.post("/chats/{chat_id}/messages/{mid}/pin")
def pin_msg(chat_id:int,mid:int,u:User=Depends(current_user),s=Depends(db)):
    m=_msg(s,chat_id,mid,u.id); m.pinned=not bool(m.pinned); s.commit(); return msg_json(m,s)
@app.post("/chats/{chat_id}/messages/{mid}/forward")
async def forward(chat_id:int,mid:int,data:ForwardIn,u:User=Depends(current_user),s=Depends(db)):
    m=_msg(s,chat_id,mid,u.id); require_member(s,data.to_chat_id,u.id)
    if m.encrypted: raise HTTPException(422,"encrypted_forward_unsupported")
    src=s.get(User,m.sender_id)
    n=Message(chat_id=data.to_chat_id,sender_id=u.id,body=m.body,forwarded_from=(src.name if src else ""))
    s.add(n); s.commit()
    await hub.send([x.user_id for x in s.scalars(select(Member).where(Member.chat_id==data.to_chat_id)).all()],{"type":"message","message":msg_json(n,s)})
    return msg_json(n,s)
@app.get("/chats/{chat_id}/search")
def search_msgs(chat_id:int,q:str,u:User=Depends(current_user),s=Depends(db)):
    require_member(s,chat_id,u.id)
    rows=s.scalars(select(Message).where(Message.chat_id==chat_id,Message.deleted==False,Message.encrypted==False,Message.body.ilike(f"%{q}%")).order_by(Message.id.desc()).limit(50)).all()
    return [msg_json(m,s) for m in rows]
@app.post("/chats/{chat_id}/polls")
async def poll(chat_id:int,data:PollIn,u:User=Depends(current_user),s=Depends(db)):
    import json as _j; require_member(s,chat_id,u.id); require_feature(s,u,"polls")
    opts=[o.strip()[:100] for o in data.options if o.strip()][:10]
    if len(opts)<2: raise HTTPException(422,"poll_needs_2_options")
    m=Message(chat_id=chat_id,sender_id=u.id,body=data.question.strip()[:500],kind="poll",poll_options=_j.dumps(opts))
    s.add(m); s.commit()
    await hub.send([x.user_id for x in s.scalars(select(Member).where(Member.chat_id==chat_id)).all()],{"type":"message","message":msg_json(m,s)})
    return msg_json(m,s)
@app.post("/chats/{chat_id}/messages/{mid}/vote")
def vote(chat_id:int,mid:int,data:VoteIn,u:User=Depends(current_user),s=Depends(db)):
    m=_msg(s,chat_id,mid,u.id)
    v=s.scalar(select(PollVote).where(PollVote.message_id==mid,PollVote.user_id==u.id))
    if v: v.option_index=data.option_index
    else: s.add(PollVote(message_id=mid,user_id=u.id,option_index=data.option_index))
    s.commit(); return msg_json(m,s)
@app.patch("/chats/{chat_id}/state")
def chat_state(chat_id:int,data:ChatStateIn,u:User=Depends(current_user),s=Depends(db)):
    m=require_member(s,chat_id,u.id)
    for k in ("muted","pinned","archived"):
        v=getattr(data,k)
        if v is not None: setattr(m,k,v)
    s.commit(); return {"ok":True,"muted":bool(m.muted),"pinned":bool(m.pinned),"archived":bool(m.archived)}
@app.post("/users/{user_id}/block")
def block(user_id:int,u:User=Depends(current_user),s=Depends(db)):
    if not s.scalar(select(Block.id).where(Block.blocker_id==u.id,Block.blocked_id==user_id)):
        s.add(Block(blocker_id=u.id,blocked_id=user_id)); s.commit()
    return {"ok":True}
@app.delete("/users/{user_id}/block")
def unblock(user_id:int,u:User=Depends(current_user),s=Depends(db)):
    b=s.scalar(select(Block).where(Block.blocker_id==u.id,Block.blocked_id==user_id))
    if b: s.delete(b); s.commit()
    return {"ok":True}
@app.post("/chats/saved")
def saved(u:User=Depends(current_user),s=Depends(db)):
    for m in s.scalars(select(Member).where(Member.user_id==u.id)).all():
        c=s.get(Chat,m.chat_id)
        if c and c.kind=="saved": return chat_json(s,c,u.id)
    c=Chat(kind="saved",title="Saved Messages",created_by=u.id); s.add(c); s.flush()
    s.add(Member(chat_id=c.id,user_id=u.id,role="admin")); s.commit(); return chat_json(s,c,u.id)


# ---------- Feature flags, premium, files (low-resource, few users) ----------
import json as _json, uuid
DEFAULT_FEATURES={"polls":"free","reactions":"free","forward":"free","large_upload":"premium","animated_avatar":"premium","premium_themes":"premium","voice_to_text":"premium","folders":"free","secret_chat":"free"}
def get_setting(s,key,default):
    r=s.get(AppSetting,key); return _json.loads(r.value) if r else default
def set_setting(s,key,val):
    r=s.get(AppSetting,key)
    if r: r.value=_json.dumps(val)
    else: s.add(AppSetting(key=key,value=_json.dumps(val)))
    s.commit()
def features(s): 
    f=dict(DEFAULT_FEATURES); f.update(get_setting(s,"features",{})); return f
def require_feature(s,u,name):
    if features(s).get(name)=="premium" and not getattr(u,"is_premium",False):
        raise HTTPException(402,"premium_required:"+name)
def file_limit(s):
    gb=float(get_setting(s,"file_limit_gb",2)); return int(max(0.01,min(gb,4))*1024**3)
@app.get("/me/features")
def my_features(u:User=Depends(current_user),s=Depends(db)):
    return {"is_premium":bool(getattr(u,"is_premium",False)),"features":features(s),"file_limit_bytes":file_limit(s)}
@app.post("/chats/{chat_id}/files")
async def upload(chat_id:int,file:UploadFile=File(...),u:User=Depends(current_user),s=Depends(db)):
    require_member(s,chat_id,u.id)
    limit=file_limit(s)
    # free users capped 100MB when large_upload is premium-gated
    if features(s).get("large_upload")=="premium" and not getattr(u,"is_premium",False):
        limit=min(limit,100*1024*1024)
    root=Path(os.getenv("UPLOAD_DIR","/data/uploads")); root.mkdir(parents=True,exist_ok=True)
    name=Path(file.filename or "file").name[:200]; dest=root/f"{uuid.uuid4().hex}_{name}"
    size=0
    with dest.open("wb") as out:
        while chunk:=await file.read(1024*1024):  # 1MB chunks, low RAM
            size+=len(chunk)
            if size>limit:
                out.close(); dest.unlink(missing_ok=True); raise HTTPException(413,"file_too_large")
            out.write(chunk)
    f=StoredFile(owner_id=u.id,chat_id=chat_id,name=name,size=size,content_type=file.content_type or "",path=str(dest))
    s.add(f); s.commit()
    m=Message(chat_id=chat_id,sender_id=u.id,body=f"📎 {name} ({size} bytes) file:{f.id}",kind="file")
    s.add(m); s.commit()
    await hub.send([x.user_id for x in s.scalars(select(Member).where(Member.chat_id==chat_id)).all()],{"type":"message","message":msg_json(m,s)})
    return {"id":f.id,"name":name,"size":size,"message":msg_json(m,s)}
@app.get("/files/{file_id}")
def download(file_id:int,u:User=Depends(current_user),s=Depends(db)):
    f=s.get(StoredFile,file_id)
    if not f or not Path(f.path).exists(): raise HTTPException(404,"file_not_found")
    if f.chat_id: require_member(s,f.chat_id,u.id)
    return FileResponse(f.path,filename=f.name,media_type=f.content_type or "application/octet-stream")
class AdminSettingsIn(BaseModel):
    file_limit_gb: float|None=None; features: dict|None=None
@app.get("/admin/api/settings")
def admin_settings(_=Depends(require_admin),s=Depends(db)):
    return {"file_limit_gb":float(get_setting(s,"file_limit_gb",2)),"features":features(s)}
@app.put("/admin/api/settings")
def admin_put_settings(data:AdminSettingsIn,_=Depends(require_admin),s=Depends(db)):
    if data.file_limit_gb is not None:
        if not (0 < data.file_limit_gb <= 4): raise HTTPException(422,"file_limit_max_4gb")
        set_setting(s,"file_limit_gb",data.file_limit_gb)
    if data.features is not None:
        clean={k:("premium" if v=="premium" else "free") for k,v in data.features.items() if k in DEFAULT_FEATURES}
        set_setting(s,"features",clean)
    return admin_settings(_,s)
@app.post("/admin/api/users/{user_id}/premium")
def admin_premium(user_id:int,data:dict,_=Depends(require_admin),s=Depends(db)):
    u=s.get(User,user_id)
    if not u: raise HTTPException(404,"user_not_found")
    u.is_premium=bool(data.get("is_premium")); s.commit(); return user_json(u)

# ---------- Admin panel ----------
@app.get("/admin", response_class=HTMLResponse)
def admin_panel():
    html = (Path(__file__).parent / "admin.html").read_text(encoding="utf-8")
    return HTMLResponse(html, headers={"Cache-Control": "public, max-age=3600"})

@app.post("/admin/api/login")
def admin_login(data: AdminLoginIn, request: Request):
    rate_limit(f"admin:{request.client.host if request.client else '?'}", 20, 900)
    if not ADMIN_TOKEN or not ADMIN_PASSWORD:
        raise HTTPException(503, "Admin panel disabled: set ADMIN_TOKEN and ADMIN_PASSWORD")
    if not hmac.compare_digest(data.password, ADMIN_PASSWORD):
        raise HTTPException(401, "Invalid admin password")
    return {"token": ADMIN_TOKEN}

@app.get("/admin/api/stats")
def admin_stats(_=Depends(require_admin), s=Depends(db)):
    return {"users": s.scalar(select(func.count(User.id))) or 0,
            "chats": s.scalar(select(func.count(Chat.id))) or 0,
            "groups": s.scalar(select(func.count(Chat.id)).where(Chat.kind == "group")) or 0,
            "messages": s.scalar(select(func.count(Message.id))) or 0,
            "invites": s.scalar(select(func.count(Invite.id))) or 0,
            "invites_active": sum(1 for i in s.scalars(select(Invite)).all() if valid_invite_cache(i)),
            "online": s.scalar(select(func.count(User.id)).where(User.is_online == True)) or 0}

@app.get("/admin/api/invites")
def admin_invites(limit: int = Query(100, ge=1, le=500), offset: int = Query(0, ge=0),
                  _=Depends(require_admin), s=Depends(db)):
    rows = s.scalars(select(Invite).order_by(Invite.id.desc()).limit(limit).offset(offset)).all()
    return [invite_json(i) for i in rows]

@app.post("/admin/api/invites")
def admin_create_invite(data: InviteIn, _=Depends(require_admin), s=Depends(db)):
    code = data.code.strip() or ("FRG-" + secrets.token_hex(4).upper())
    if not re.fullmatch(r"[A-Za-z0-9_-]{4,64}", code): raise HTTPException(422, "Invalid invite code")
    if s.scalar(select(Invite.id).where(Invite.code == code)): raise HTTPException(409, "Invite code exists")
    inv = Invite(code=code, note=data.note.strip()[:255],
                 max_uses=max(1, min(data.max_uses, 100000)),
                 expires_at=now() + timedelta(days=data.expires_days) if data.expires_days else None)
    s.add(inv); s.commit(); return invite_json(inv)

@app.post("/admin/api/invites/{invite_id}/revoke")
def admin_revoke_invite(invite_id: int, _=Depends(require_admin), s=Depends(db)):
    inv = s.get(Invite, invite_id)
    if not inv: raise HTTPException(404, "Invite not found")
    inv.revoked = True; s.commit(); return invite_json(inv)

@app.delete("/admin/api/invites/{invite_id}")
def admin_delete_invite(invite_id: int, _=Depends(require_admin), s=Depends(db)):
    inv = s.get(Invite, invite_id)
    if not inv: raise HTTPException(404, "Invite not found")
    inv.revoked = True; s.commit(); return {"ok": True}

@app.get("/admin/api/users")
def admin_users(q: str = "", limit: int = Query(50, ge=1, le=200), offset: int = Query(0, ge=0),
                _=Depends(require_admin), s=Depends(db)):
    query = select(User)
    if q.strip():
        like = f"%{q.strip()}%"
        query = query.where((User.name.ilike(like)) | (User.phone.contains(q.strip()))
                            | (User.username.ilike(like)))
    rows = s.scalars(query.order_by(User.id.desc()).limit(limit).offset(offset)).all()
    return [dict(user_json(x), created_at=x.created_at.isoformat() if x.created_at else None) for x in rows]
