# ربط Trend2 Next بحساب GitHub وChatGPT

## 1) أنشئ المستودع أولاً
- افتح https://github.com/new وسجّل الدخول بالحساب الجديد.
- الاسم: `Trend2-Next`.
- اختر `Private`.
- اترك خيارات README و.gitignore وLicense غير مفعّلة لأن المشروع يحتوي عليها بالفعل.
- اضغط Create repository.

## 2) اربط GitHub داخل ChatGPT
- افتح ChatGPT ثم Settings.
- افتح Apps أو Plugins (يختلف الاسم حسب واجهة الحساب).
- اختر GitHub ثم Connect.
- سجّل الدخول إلى حساب GitHub الجديد في صفحة GitHub التي ستفتح.
- ثبّت واسمح لتطبيق ChatGPT/Codex Connector.
- عند اختيار المستودعات، اختر `Only select repositories` وحدد `Trend2-Next` فقط.
- راجع الصلاحيات المطلوبة قبل الموافقة.

## 3) ارفع ملفات المشروع
- نزّل حزمة `Trend2-Next-GitHub-Upload-2026-12-20.zip` وفك ضغطها.
- افتح مجلد `Trend2-Next`.
- ارفع **محتويات المجلد** إلى جذر المستودع، وليس ملف ZIP نفسه.
- يجب الحفاظ على المجلد المخفي `.github` وملف `.gitignore`.
- يشمل المشروع `apps/`, `packages/`, `tools/`, `tests/`, `docs/`, `.github/`, وملفات الجذر.
- استخدم Upload files في GitHub؛ يسمح الرفع من المتصفح بحد أقصى 100 ملف في العملية الواحدة، والملفات المرفوعة عبر المتصفح يجب ألا تتجاوز 25 MiB للملف.
- بعد الرفع استخدم رسالة commit: `chore: import Trend2 Next baseline`.

## 4) لا ترفع هذه الملفات
- أي ملف `.env` حقيقي أو مفاتيح Telegram/Cloudflare.
- ملفات Android signing: `.jks`, `.keystore`, `.pem`, `.p12`, `.pfx`.
- `local.properties`, `node_modules`, `.gradle`, `build`, APK/AAB.
- لا تضع كلمات المرور أو التوكنات في المحادثة أو داخل GitHub source.

## 5) بعد الرفع
- ارجع إلى ChatGPT واكتب رابط المستودع الكامل، مثل `https://github.com/OWNER/Trend2-Next`.
- إذا لم يظهر المستودع فوراً، افتح إعدادات تثبيت GitHub App في GitHub وتأكد من أن `Trend2-Next` محدد. قد يستغرق ظهوره عدة دقائق.
- سأتحقق من الفرع والملفات وGitHub Actions، ثم أبدأ التعديلات على فرع تطوير منفصل وأحفظها على GitHub.

## ملاحظات
- لا ترفع مشروع Trend2 Next داخل مستودع Trendyol-Hunter القديم.
- لا تمنح ChatGPT وصولاً إلى جميع المستودعات ما دام المستودع الجديد وحده يكفي.
- إذا احتجنا مرجع المشروع القديم، امنح الحساب الجديد صلاحية قراءة فقط على المستودع القديم، ولا نعدّل فرعه `trend2`.
