# نشر خادم Trend2 Next على Cloudflare (دليل عربي)

هذه الحزمة تنشر **خدمة التحكم والإعدادات وTelegram Mini App والاقتران** على Cloudflare Workers + D1. لا تنشر محرك فحص متاجر إنتاجيًا؛ تبقى المتاجر BROWSE_ONLY أو NEEDS_APPROVAL/FIXTURES_REQUIRED ولا تقبل أوامر الفحص قبل اعتماد Adapter حقيقي ومصدر بيانات مسموح.

## ما ستحتاج إليه

- حساب Cloudflare تملكه وتستطيع إنشاء Workers وD1 وQueues فيه.
- Node.js 22 أو أحدث، وWrangler.
- بوت Telegram من BotFather ورقم Telegram الرقمي للمالك.
- عنوان HTTPS Worker.

## 1) فك الحزمة أو افتح مستودع المشروع

من جذر المشروع:

```bash
npm run verify
npm install --global wrangler
wrangler login
```

## 2) إنشاء D1 وQueue مخصصين لهذا المشروع فقط

لا تستخدم قاعدة بيانات أو Queue من Deal Hunter أو Trendyol Hunter القديمين.

```bash
wrangler d1 create trend2-next-staging
wrangler queues create trend2-next-telegram-delivery
```

انسخ `database_id` الذي أعاده Cloudflare، وافتح `apps/worker/wrangler.toml` واستبدل:

```toml
database_id = "REPLACE_WITH_STAGING_D1_ID"
```

بالمعرّف الحقيقي من Cloudflare. لا تضع Token أو Secret في هذا الملف.

## 3) تشغيل النشر

من جذر المشروع:

```bash
bash tools/deploy_cloudflare.sh
```

سيقوم السكربت بالتحقق من Wrangler وتسجيل الدخول ومعرّف D1، ثم تطبيق جميع هجرات D1 المعلّقة من مجلد migrations (بما فيها device_preferences) وطلب أسرار Worker بشكل تفاعلي، وبعدها ينفّذ deploy. أدخل القيم عندما يطلبها Wrangler:

- `TELEGRAM_BOT_TOKEN`: توكن البوت من BotFather.
- `TELEGRAM_WEBHOOK_SECRET`: قيمة عشوائية طويلة (32 حرفًا أو أكثر، URL-safe). احتفظ بنسخة منها لأنك ستدخل القيمة نفسها في الخطوة التالية.
- `OWNER_TELEGRAM_IDS`: الرقم الرقمي لحساب Telegram المالك، وليس اسم المستخدم.
- `MINI_APP_URL`: عنوان Worker نفسه بعد أول نشر، مثل `https://trend2-next-api.<account>.workers.dev`.

إذا كان أول نشر يسبق معرفة عنوان Worker، أكمل النشر الأول، ثم حدّث `MINI_APP_URL` عبر:

```bash
cd apps/worker
wrangler secret put MINI_APP_URL
wrangler deploy
```

## 4) تسجيل Telegram Webhook

من جذر المشروع:

```bash
bash tools/set_telegram_webhook.sh
```

أدخل عنوان Worker، Bot Token، ونفس `TELEGRAM_WEBHOOK_SECRET` الذي خزنته في Worker. السكربت لا يطبع التوكن أو السر ولا يضعهما في معاملات shell ثابتة.

ثم في BotFather اضبط Menu Button / Web App على رابط Mini App نفسه. افتح البوت وأرسل `/start` ثم `/menu`.

## 5) اختبارات النشر

افتح:

```
https://YOUR-WORKER-URL/health
```

المتوقع `status=ok` و`databaseConfigured=true` و`scannerConfigured=false`. قيمة scannerConfigured=false صحيحة ومقصودة في هذه النسخة، وليست عطلًا.

من Telegram Mini App جرّب:
- ظهور المتاجر الخمسة.
- تعديل إعداد وحفظه مع زيادة settingsVersion.
- إضافة رابط من النطاق الصحيح ورفض نطاق متجر آخر.
- أرشفة متجر ثم استعادته وهو معطّل.
- إنشاء رمز اقتران وربط جهاز Android، تعديل تفضيلات الجهاز من Telegram ومزامنتها إلى Android، ثم إلغاء الجلسة من لوحة Telegram.


## 8) تفضيلات لوحة Android عن بُعد

تُحفظ إعدادات كل جهاز مقترن في جدول D1 مستقل عن إعدادات المتاجر. من قسم «المزيد» ثم الجهاز المقترن في Telegram يمكنك ضبط: القسم المفتوح، فتح/طي اللوحة، عرض اللوحة، إبقاء الشاشة مضاءة أثناء ظهور التطبيق، وضع سطح المكتب، الوضع الليلي، تكبير الصفحة، وحجم بطاقات المنتجات. احفظ التفضيلات، ثم افتح تطبيق Android واختر «تحديث إعدادات Telegram» من قسم التحكم.

تستخدم هذه العملية رقم إصدار؛ عند ظهور تعارض حدّث الإعدادات قبل إعادة الحفظ. هذه الخيارات لا تشغّل فحصًا خلفيًا ولا تتجاوز Doze. إبقاء الشاشة مضاءة يعمل أثناء عرض التطبيق فقط.

## 9) النسخ الاحتياطي والاستعادة

من قسم «النسخ» في Mini App أو Android أنشئ ملفًا مشفرًا بكلمة مرور لا تقل عن 12 حرفًا. يستخدم الملف PBKDF2-SHA256 مع 310,000 تكرار وAES-256-GCM. الملف لا يتضمن توكنات الأجهزة أو أسرار Telegram أو طابور التنبيهات. الاستعادة دمجية، تتحقق من المتاجر والنطاقات وإعداداتها، وتُبقي الفحص متوقفًا. جرّب الاستعادة على بيئة staging أولًا.

## 6) إعداد تسليم التنبيهات

أنشئ Queue قبل النشر باسم `trend2-next-telegram-delivery`. Worker لديه producer/consumer binding باسم `DELIVERY_QUEUE`، كما يحتوي على durable outbox consumer. لا توجد بعد عملية scanner تنتج تنبيهات تلقائيًا؛ لذلك لا تتوقع رسائل صفقات حقيقية قبل تنفيذ Adapter/runner معتمد.

## 7) ما ليس ضمن النشر الحالي

- لا يوجد فحص متاجر إنتاجي أو جدولة دورية للروابط.
- لا يوجد مصدر أسعار معتمد أو parser حي لـ Trendyol/Amazon/Hepsiburada/Teknosa/MediaMarkt.
- توجد واجهات نسخ احتياطي مشفر واستعادة دمجية في المصدر؛ يجب اختبارها بعد نشر D1 فعليًا.
- لا يوجد ضمان تشغيل Android 24/7؛ قيود Android/Doze والطاقة تحتاج اختبار جهاز فعلي.
- لا تنشر secrets داخل ZIP أو GitHub أو APK.
