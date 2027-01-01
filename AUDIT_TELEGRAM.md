# Faragram vs Telegram chat audit (2027-01-02)

Method: public Telegram Android structure and feature patterns only. No GPL code, assets or trademark copied.

## Done
OTP invite-only signup, profile, contacts, direct/group/secret chats, E2EE direct, WebSocket, typing, online/last seen, formatting incl spoiler/mono, self-destruct, scheduled, offline queue, demo mode, glass UI, animations, snow, settings, local premium, admin panel, Docker/MySQL9, CI/release.
New this pass: edit, delete, reactions, pin message + banner, forward to Saved Messages, Saved Messages, in-chat search, polls + vote, mute/pin/archive chat state API, block/unblock, long-press message menu, reply bar.

## Missing / partial
Media upload (photo/video/file/voice/video-note), stickers/GIF, voice/video calls, group E2EE + forward secrecy, real SMS provider, push notifications (FCM), link previews, mentions, group admin/permissions/invite links, topics, folders sync, multi-account, passcode lock, chat export, bots, channels/stories (explicitly excluded by Reza), iOS/web clients, message translation, premium server features.
UI is Telegram-pattern glass, not pixel-identical. Animations: spring transitions, message enter, typing, FAB, ripple/scale. Not Telegram Lottie/TDLib.
Backend is original FastAPI, not MTProto/TDLib.
