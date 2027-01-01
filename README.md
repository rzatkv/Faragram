# فراگرام (Faragram)

اپ چت شبیه الگوی تلگرام (بدون استوری و کانال): عضویت فقط با کد دعوت + کد تأیید، مخاطبین، چت خصوصی و گروهی، پیام لحظه‌ای WebSocket.

## معماری
- بک‌اند: Python + FastAPI
- دیتابیس: MySQL 9
- اجرا: Docker / docker-compose (قابل نصب در پنل داکر)
- اندروید: Kotlin + Jetpack Compose، فقط انگلیسی و LTR

## نصب روی سرور / پنل داکر
1. فایل `.env.example` را به `.env` کپی و رمزها و `JWT_SECRET` را عوض کنید.
2. `ADMIN_PASSWORD` و `ADMIN_TOKEN` را در `.env` عوض کنید. پنل مدیریت: `http://SERVER:8000/admin` (فارسی/انگلیسی، RTL/LTR، وزیرمتن، ریسپانسیو) برای ساخت/لغو کد دعوت و دیدن کاربران و آمار.
3. در حالت تولید `DEV_MODE=false` بگذارید و ارسال پیامک را در `backend/app/main.py` بخش request-otp به پنل پیامکی خود وصل کنید (در حالت dev کد در پاسخ API برمی‌گردد).
4. اجرا:
```bash
docker compose up -d --build
```
5. API روی پورت 8000: `http://SERVER:8000/health` و مستندات: `/docs`

در پنل داکر (مثل Portainer) کافی است همین مخزن را به‌عنوان Stack با فایل `docker-compose.yml` اضافه کنید.

## اندروید
آدرس سرور داخل اپ از صفحه ورود قابل تنظیم است (پیش‌فرض `http://10.0.2.2:8000` برای امولاتور). برای گوشی واقعی آدرس عمومی سرور را وارد کنید.
ساخت APK:
```bash
cd android
./gradlew assembleDebug
# خروجی: app/build/outputs/apk/debug/app-debug.apk
```

## API اصلی
- `POST /auth/request-otp` و `POST /auth/verify-otp`
- `GET/PATCH /me` ، `GET /users/search?q=`
- `GET/POST/DELETE /contacts`
- `POST /chats/direct` ، `POST /chats/group` ، `GET /chats`
- `GET/POST /chats/{id}/messages` ، `POST /chats/{id}/read`
- WebSocket: `/ws?token=JWT` (رویداد message و typing)

## برنچ‌ها
- `development`: توسعه
- `main`: محیط production

## کد دعوت
کاربر جدید بدون کد دعوت معتبر نمی‌تواند عضو شود (`POST /auth/request-otp` با `invite_code`)؛ کاربر موجود بدون کد وارد می‌شود. کدها در پنل ادمین ساخته/لغو می‌شوند و سقف استفاده و انقضا دارند.

## منابع کم
محدودیت منابع در compose (API: نیم هسته/256MB، MySQL: یک هسته/512MB)، pool محدود دیتابیس، pagination پیام/گفتگو/مخاطب و ایندکس‌های مرکب فعال‌اند. `UVICORN_WORKERS` پیش‌فرض ۱ است (WebSocket درون‌حافظه‌ای).
