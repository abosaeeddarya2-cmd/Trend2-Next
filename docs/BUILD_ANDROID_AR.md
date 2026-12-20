# دليل بناء Trend2 Next APK (بالعربية)

## المسار الموصى به: GitHub Actions

هذا المسار مناسب حتى عند استخدام الهاتف فقط بعد إنشاء المستودع ورفع ملفات المشروع إليه.

1. نزّل حزمة `Trend2-Next-Delivery-2026-12-20.zip` وفك الضغط عنها. ارفع **محتويات** مجلد `Trend2-Next` إلى مستودع GitHub جديد خاص اسمه `Trend2-Next`. لا ترفع ملف ZIP وحده؛ يجب أن تكون مجلدات `apps/` و`packages/` و`tools/` و`.github/` و`docs/` في جذر المستودع.
2. افتح تبويب **Actions**. وافق على تفعيل GitHub Actions إن طُلب ذلك.
3. اختر **Trend2 Next Android release** ثم **Run workflow**.
4. لاختبار التثبيت الأول: اختر `debug`، وأدخل `version_name=0.1.0` و`version_code=1`. لا يحتاج هذا المسار إلى مفتاح توقيع الإنتاج.
5. انتظر انتهاء وظيفتي `verify` و`android`. افتح نتيجة التشغيل ثم قسم **Artifacts** ونزّل `trend2-next-debug-0.1.0-1`. فك الضغط لتحصل على `app-debug.apk`.
6. انقل APK إلى الهاتف وثبّته. قد يطلب Android السماح بالتثبيت من مصدر الملفات الذي استخدمته.

ملحوظة: APK من نوع debug مخصص للاختبار. لا تعتمد عليه كقناة تحديث إنتاجية؛ توقيعه يختلف عن توقيع release.

## إصدار إنتاجي قابل للتحديث فوق النسخة السابقة

يجب إنشاء مفتاح توقيع واحد والاحتفاظ به طوال عمر التطبيق. لا تنشئ مفتاحًا جديدًا لكل إصدار ولا تفقد النسخ الاحتياطية.

على كمبيوتر موثوق مثبت عليه JDK 17، أنشئ المفتاح مرة واحدة:

```bash
keytool -genkeypair -v -keystore trend2-release.jks -alias trend2 \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 trend2-release.jks > trend2-release.jks.base64
```

في GitHub افتح **Settings → Secrets and variables → Actions → New repository secret** وأضف القيم التالية:

- `ANDROID_KEYSTORE_BASE64` — محتوى ملف `trend2-release.jks.base64`.
- `ANDROID_KEYSTORE_PASSWORD` — كلمة مرور keystore.
- `ANDROID_KEY_ALIAS` — `trend2` (أو الاسم الذي اخترته).
- `ANDROID_KEY_PASSWORD` — كلمة مرور المفتاح.

لا ترسل هذه القيم في المحادثة ولا تضعها في ملفات المشروع. احتفظ بنسختين احتياطيتين مشفرتين من ملف keystore في مكانين آمنين.

بعد حفظ الأسرار شغّل **Trend2 Next Android release** مع `build_type=release`. لكل إصدار لاحق زد `version_code`، مثل 2 ثم 3 ثم 4، وغيّر `version_name` مثل `0.1.1` أو `0.2.0`. سيُنشئ الـ workflow إصدار GitHub Release موقعًا ويرفق APK وبصمته.

## البناء محليًا على كمبيوتر

المطلوب: JDK 17، Gradle 8.9، Android SDK Platform 35 وBuild Tools 35.0.0، وNode.js 22+. لا يحتوي المشروع حاليًا على Gradle Wrapper؛ لذلك يجب توفير أمر `gradle` بإصدار 8.9 على PATH.

من جذر المشروع:

```bash
npm test
npm run verify

# APK تجريبي
ANDROID_HOME="$HOME/Android/Sdk" ./tools/build_android.sh debug 0.1.0 1
```

في Windows PowerShell، افتح الطرفية في جذر المشروع، واضبط `ANDROID_HOME` لمسار Android SDK ثم نفّذ Gradle مباشرة:

```powershell
$env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"
gradle -p apps/android :app:assembleDebug --no-daemon -PAPP_VERSION_NAME=0.1.0 -PAPP_VERSION_CODE=1
```

مسار APK الناتج:
`apps/android/app/build/outputs/apk/debug/app-debug.apk`

ولإنشاء release محليًا استخدم متغيرات التوقيع التي يقرأها `tools/build_android.sh` مع keystore الدائم. لا تستخدم debug لتجربة الترقية إلى release لأن Android يرفض التحديث عندما تختلف شهادة التوقيع.

## ما بعد بناء APK

- APK لا ينشر Worker تلقائيًا؛ انشر الخادم وفق `DEPLOYMENT_STAGING.md`.
- البناء لا يعني أن ماسحات المتاجر جاهزة؛ هذه تتطلب Adapters ومصادر بيانات واختبارات منفصلة.
- لا تحذف التطبيق عند الترقية. ثبّت APK الجديد فوق القديم مع نفس `applicationId` وشهادة التوقيع.
- تحقق من SHA-256 ومن الإصدار في Settings/About بعد التثبيت.
