# Faragram — Handoff for the next agent

Written 2027-01-01 (Asia/Tehran) at Reza Karimi's request so any future agent
can understand what was built, why, and what remains. Read this first.

## What Faragram is

Invite-only chat app (tentative name فراگرام, Reza may rename it).
Chat features only: no stories, no channels. Users sign up with a phone
verification code plus an invite code, then chat with contacts in direct
chats and groups.

## Repositories and branches

- `rzatkv/Faragram` — the project. Branches `development` (work) and `main`
  (production). Made **public** on 2027-01-01 at Reza's word so GitHub
  Actions runs free. His GitHub account was on a failed-payment Pro plan
  that locked Actions; it was downgraded to the Free plan with no payment.
- `rzatkv/Muse-Data` — private backup of every Space, skill, CI copy and
  this handoff, so another agent can be fed the whole history. Faragram
  material lives under `faragram/` there, the skill under
  `skills/faragram_e2ee_security/`, the Space under
  `spaces/faragram-e2ee-security/`.

## Stack

- Backend: Python FastAPI + SQLAlchemy + PyJWT, `backend/app/main.py`.
- Database: MySQL 9 in Docker (`docker-compose.yml`, `db/init.sql`),
  utf8mb4, resource limits for a small server, installable as a Docker
  panel / Portainer stack. Existing databases: run `db/migrate_e2ee.sql`.
- Admin panel: `backend/app/admin.html` served at `/admin`. Persian and
  English, RTL/LTR, Vazirmatn, fully responsive. Reza creates invite codes
  there. Login via `ADMIN_PASSWORD`, API via `X-Admin-Token`.
- Android: Kotlin + Jetpack Compose + Material3 + OkHttp, `android/`.
  **English only** by Reza's explicit instruction. UI follows Telegram
  interaction patterns (blue top bar, circular initial avatars with online
  dot, search pill, chat list with time and green unread badge, green and
  white bubbles with asymmetric corners and blue read ticks, lock marker
  on encrypted chats, FAB for new message, bottom navigation) without
  copied assets or trademark.

## Auth and invites

- `POST /auth/request-otp` then `POST /auth/verify-otp`. 5-digit code,
  HMAC-SHA256 hashed with the server secret, 5-minute TTL, 5 attempts,
  rate limited per phone and per IP. `dev_code` is returned only when
  `DEV_MODE=true`. Real SMS provider is **not wired yet**; the hook point
  is in `request_otp`.
- New users without a valid invite get `403 invite_required`. Invites
  support max uses, expiry, revoke, note, custom code. Existing users log
  in without an invite.
- JWT HS256, 30 days, with issuer, issued-at and token id.

## End-to-end encryption (direct chats)

- Device generates an EC P-256 key pair (`android/.../Crypto.kt`, object
  `E2ee`). Private key is wrapped by an Android Keystore AES-GCM master
  key and never leaves the device. Public key is published via
  `PUT /me/public-key` and fetched via chat members or
  `GET /users/{id}/public-key`.
- Per chat: ECDH shared secret, HKDF-SHA256 with info
  `faragram-e2ee-v1:chat:<id>`, AES-256-GCM per message, random 96-bit
  nonce, chat id as additional authenticated data.
- Server stores base64 ciphertext in `messages.body` with
  `encrypted=true` and `nonce`. It cannot decrypt. Chat previews show a
  lock label, never ciphertext.
- Algorithm id: `ECDH-P256-HKDF-SHA256-AES256GCM` stored in
  `users.key_alg` for future negotiation.
- Honest limits: static ECDH means **no forward secrecy**, no
  post-compromise security, key authenticity trusts the server (safety
  numbers not yet shown), metadata is visible to the server, and
  **group chats are not E2EE yet** (sender keys are the planned path).
  Do not claim Signal-grade security.

## Backend hardening

Security headers (nosniff, frame denial, referrer and permissions policy,
HSTS on HTTPS), configurable CORS origins, OTP and admin-login rate
limits (in-process sliding window, move to Redis or proxy if multi-worker),
message length and ciphertext shape validation, composite indexes,
pagination, limited DB pool, GZip.

## CI

`.github/workflows/android.yml` (also copied to Muse-Data under
`faragram/ci/` because the GitHub push tool cannot write workflow files;
edit it through the browser or a real git push):

1. Backend tests: compile check plus pytest on Python 3.12.
2. Security: Bandit medium-and-above blocking, pip-audit report
   non-blocking, gitleaks secret scan.
3. Android: lintDebug, then assembleDebug, APK and lint report artifacts.

Read-only workflow permissions, concurrency cancellation, timeouts.

## Verification state

- Backend pytest: 2 passed locally on SQLite (2027-01-01), covering
  invites, admin, contacts, chats, pagination, WebSocket, E2EE ciphertext
  storage and validation, public keys, security headers. MySQL 9 runtime
  and Docker startup were not run on Muse's machine (no Docker there).
- Android Kotlin was not compiler-verified locally (machine RAM); GitHub
  Actions is the compiler of record. Check the latest run before claiming
  the APK builds.

## What remains

1. Confirm green CI and download the APK artifact, test on Reza's phone.
2. Deploy the Docker stack on Reza's server panel, point the app server
   address at it, create an invite in `/admin`, test two accounts.
3. Wire a real SMS provider and set `DEV_MODE=false`, strong
   `JWT_SECRET`, `ADMIN_PASSWORD`, `ADMIN_TOKEN`, HTTPS in front.
4. Group E2EE via sender keys with rotation on membership change.
5. Safety numbers and key-change warnings, then double-ratchet upgrade.
6. Remove or scope Android cleartext before any public release.

## Standing rules from Reza

- Always speak Persian with Reza. Android app stays English only.
- Read actual code, write everything real and exact, never guess.
- Back up every skill, Space and CI change to Muse-Data after the task
  and verify the remote head before claiming backup.
- Do not change his FlowDS WHMCS module repo yet. No AutoDS anything.

## Update 2027-01-01 evening: onboarding, settings, premium, snow, secret chat

- No server URL in signup UI. Own VPS address baked at build time via
  FARAGRAM_SERVER_URL BuildConfig. One-command server installer: install.sh
  (Docker Compose, generated secrets, DEV_MODE=false, health check).
- Onboarding Telegram-style: phone -> verification code (SMS Retriever
  auto-read auto-fill plus manual; needs app hash in SMS text and a real
  SMS provider, not wired yet, dev_code in DEV_MODE) -> invite code only
  after OTP for new users (pending_token 15 min, POST /auth/complete-signup)
  -> profile: first name required, last name and photo optional, editable later.
- Settings: appearance theme, animations off for weak phones, chat settings
  (text size, enter to send), notifications, privacy, Christmas snow
  (seasonal Dec 20-Jan 7 / on / off, capped 70 flakes ~30fps Canvas),
  Premium features free locally: badge, animated avatar, emoji reactions,
  folders, themes, larger uploads, faster downloads, voice-to-text, no ads.
  Settings sync via GET/PUT /me/settings, cached in SharedPreferences.
- Secret Chat: kind=secret, server rejects plaintext (422), E2EE required,
  self-destruct timer chips (5s/1m/1h/1d) backend expires_at purge on read,
  scheduled messages schedule_seconds hidden until due. Formatting:
  **bold** __italic__ `mono` ||spoiler|| ~~strike~~ rendered in bubbles.
- Offline-friendly for internet outages: outgoing queue in SharedPreferences
  retried on chat open; invite friends share sheet. Android focus.
- Performance: LazyColumn keys, capped snow, no heavy blur, animations toggle.

## Telegram feature roadmap remaining (patterns only, no GPL code/assets copied)

Done: direct/group/secret chat, E2EE direct+secret, typing/online, read
receipts, folders, formatting, spoiler, self-destruct, scheduled, reactions
setting, themes, snow. Remaining: media/file/voice messages, stickers/GIF,
polls, location, calls/video, bots, channels/stories (Reza excluded),
multi-device sessions, passcode/biometric lock, proxy support, group E2EE
sender keys, forward secrecy ratchet, push notifications FCM, SMS provider,
Play integrity/app hash registration, iOS/web clients.

Logo v2: paper-plane/rocket arrow, NO literal F; stepped left wing subtly echoes F. Light magenta-violet, dark navy (drawable-night + mipmap-night-anydpi-v26), Android 13+ monochrome themed icon (mipmap-anydpi-v33). Assets faragram-logo-light.svg / faragram-logo-dark.svg; admin favicon switches via prefers-color-scheme.

Animations: Anim.kt spring physics, AnimatedScreen slide/fade/scale (login/home, tabs, chat open), pressScale ripple+scale (tabs/folders/rows), message fly-in, FAB pop, typing dots+bubble, animateItem list placement. Honors animations-off setting; transform/alpha only for weak phones.
