# Path TV

قنوات تلفزيونية مجانية من جميع دول العالم: موقع ويب (والتطبيق القادم: أندرويد).

## البنية

```
path tv/
├── sync/sync.mjs   ← يجلب بيانات iptv-org ويُنتج ملفات JSON صغيرة لكل دولة
└── web/            ← موقع Next.js + hls.js (عربي، RTL)
    └── public/data ← ناتج المزامنة (لا يُرفع إلى git)
```

## التشغيل

```powershell
cd web
npm install
npm run sync        # جلب القنوات (≈ 10,000 قناة من 182 دولة)
npm run dev         # http://localhost:3000
```

- `npm run sync:check`: مزامنة مع فحص كل رابط وحذف المعطّل (أبطأ، عدة دقائق).
- `npm run build`: نسخة إنتاجية ثابتة، يمكن رفعها على Vercel أو Cloudflare Pages أو أي استضافة.
- أعد تشغيل `sync` يومياً (Cron أو GitHub Action) لتحديث الروابط.

## تطبيق أندرويد (`android/`)

Kotlin + Jetpack Compose + Media3 ExoPlayer. يقرأ نفس ملفات `web/public/data`.

- افتح مجلد `android` في Android Studio واضغط Run، أو من الطرفية:

```powershell
cd android
.\gradlew assembleDebug
```

- الملف الناتج: `android/app/build/outputs/apk/debug/app-debug.apk`
- عنوان البيانات في `android/gradle.properties` (`pathtv.dataUrl`):
  - المحاكي مع `npm run dev`: `http://10.0.2.2:3000/data/` (الافتراضي)
  - هاتف حقيقي على نفس الشبكة: `http://<IP جهازك>:3000/data/`
  - بعد رفع الموقع: `https://your-domain.com/data/`
- التطبيق يحفظ آخر بيانات حمّلها، فيفتح حتى بدون اتصال بالخادم.
- يشغّل روابط http والروابط التي تتطلب User-Agent أو Referer، وهي لا تعمل في المتصفح.

## ملاحظات

- المصدر: [iptv-org](https://github.com/iptv-org/iptv)، وهي روابط بث مجانية متاحة للعموم. تُحذف القنوات المحظورة وقنوات +18 والمتوقفة تلقائياً.
- على موقع https يمنع المتصفح روابط http، فتظهر رسالة "تعمل في تطبيق أندرويد فقط".
- المفضلة وآخر ما شوهد محفوظة في المتصفح (localStorage).
