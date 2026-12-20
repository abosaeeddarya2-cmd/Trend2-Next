# التدقيق المقارن الشامل — Trend2 القديم مقابل Trend2 Next

**تاريخ المراجعة:** 20 ديسمبر 2026 — Europe/Istanbul  
**الغرض:** جرد الميزات والسلوك والأزرار ولوحات Android وTelegram والربط بينها، وتحديد ما نُقل وما لم يُنقل، ثم وضع خطة استكمال قابلة للاختبار.

**المشروع القديم:** abosaeeddaryaa-tech/Trendyol-Hunter — الفرع trend2 — HEAD dc90e880941dc87a86c5d55381a74f14ac4b37bd.  
**المشروع الجديد:** abosaeeddarya2-cmd/Trend2-Next — الفرع main — HEAD 0aaf354a7fe034eb5cb7cead7f96592ff10fed04.

**حدود المراجعة:** فحصت أشجار الملفات وسجلات الالتزامات ووثائق التسليم والهندسة والاختبارات ومصادر Android وSuite وWorker/Telegram وطبقات التخزين والمكونات الأساسية في Next. هذا تدقيق مصدر وعقود؛ لا يمثل اختبارًا حيًا على الهاتف أو Cloudflare أو Telegram أو صفحات المتاجر.

---

## 1. الحكم التنفيذي

**Trend2 القديم أوسع وظيفيًا في الفحص الفعلي. Trend2 Next أنظف معماريًا وأقوى في إدارة المتاجر والأجهزة والواجهات المشتركة، لكنه لم ينقل محرك الفحص القديم إلى البنية الجديدة حتى هذا الالتزام.**

يحتوي Trend2 القديم على محرك Trendyol داخل Suite، وقارئ Amazon منفصلًا لكنه مقيد ببوابة الصلاحيات، وطبقة Reporter للتنبيه، وتخزين Room v4 محلي، وخدمة Android أمامية ذات WakeLock best-effort، وقائمة أوامر Telegram أوسع. أما Trend2 Next فيحتوي على غلاف Android أصلي بـCompose، ولوحة تحكم وMini App بسبعة أقسام، وملفات متاجر ذات مخططات إعدادات مستقلة، وWorker API وD1 ونموذج outbox ونسخ مشفر وربط أجهزة. لكنه يصرح بوضوح أن جميع المتاجر غير SCAN_READY، وأن Trendyol Adapter وScan Runner/Queue وImage Worker غير منفذة/غير منشورة.

**قرار المراجعة:** لا نعتمد Next حاليًا كبديل وظيفي للقديم، ولا نبدأ بإضافة كل المتاجر دفعة واحدة. نعتمد Next كبنية الهدف، وننقل إليه وظائف القديم على مراحل، بدءًا من محرك Trendyol وسلامة البيانات والتسليم، مع إبقاء القديم مرجعًا واختبارًا حتى اجتياز بوابات القبول.

### ما يميز كل مشروع

| محور | Trend2 القديم | Trend2 Next |
|---|---|---|
| الوظيفة الأساسية | محرك Trendyol موجود في المصدر ويعمل داخل WebView/Suite عند توفر البيئة | مركز تحكم وإدارة بيانات؛ لا يوجد قارئ متجر إنتاجي |
| تنظيم التطبيق | Android Java + WebView + Suite JavaScript كبيرة | Android Kotlin/Compose + WebView + Core modules + Worker API |
| لوحة التحكم | DOM داخل صفحة المتجر، مع تعويضات viewport وحركة/تغيير حجم | Native Compose مستقلة عن DOM وتبقى عند تنقل WebView |
| المتاجر | Trendyol Scanner، قارئ Amazon مستقل مقيد، والبقية browse-only | ملفات إعدادات ديناميكية للخمسة والمتاجر المخصصة؛ بلا adapters تنفيذية |
| البيانات | Room v4 محلية + Browser storage bridge + outbox | D1 مركزية + SharedPreferences محلية لتفضيلات الجهاز؛ لا يوجد Room محلي مكافئ |
| Telegram | Reporter command/ack flow متصل بـSuite/Android bridge | Mini App/API موحدة وإدارة أجهزة وإعدادات؛ أمر الفحص مغلق لعدم وجود Runner |
| الأمان/الإدارة | مفاتيح Worker وhealth وDurable Object/KV بحسب الربط | Telegram HMAC وdevice pairing token hashed/Keystore وإصدارات تفضيلات |
| الجاهزية | وظائف أكثر، لكن النشر والاختبار الحي غير مثبتين على HEAD الحالي | اختبارات وبناء حديثة ناجحة، لكن المنتج ليس إصدار مراقبة أسعار إنتاجيًا |

---

## 2. النسخ والمراجع التي يجب تثبيتها

### 2.1 Trend2 القديم

- المستودع: https://github.com/abosaeeddaryaa-tech/Trendyol-Hunter
- فرع العمل الصحيح: https://github.com/abosaeeddaryaa-tech/Trendyol-Hunter/tree/trend2
- HEAD عند المراجعة: dc90e880941dc87a86c5d55381a74f14ac4b37bd، بتاريخ 18 ديسمبر 2026.
- النسخ الداخلية الموثقة في README على هذا الفرع:
  - Suite: 3.2.20.
  - Worker: 2.4.22.
  - Android: 1.0.0.10، versionCode 13.
  - Room: schema v4.
- أسماء الملفات Trendyol_Hunter_Suite_3.2.11.user.js وTrendyol_Hunter_Worker_2.4.18.js تاريخية؛ الثوابت الداخلية أحدث من الأسماء.

### 2.2 Trend2 Next

- المستودع: https://github.com/abosaeeddarya2-cmd/Trend2-Next
- فرع العمل: https://github.com/abosaeeddarya2-cmd/Trend2-Next/tree/main
- HEAD عند المراجعة: 0aaf354a7fe034eb5cb7cead7f96592ff10fed04، بتاريخ 20 ديسمبر 2026.
- Android package: com.trend2.app، versionName 0.1.0، versionCode 1 في بناء Debug الحالي.
- Worker/Store catalog/API/backup/Android UI كلها جزء من البنية الجديدة، لكنها لا تتضمن executable retailer adapters.

### 2.3 اختلاف هوية تطبيق Android

المشروع القديم يستخدم com.trendyolhunter.app، والجديد يستخدم com.trend2.app. لذلك:

1. Android يعتبرهما تطبيقين منفصلين، ولا يُحدّث APK الجديد التطبيق القديم كتحديث مباشر.
2. قواعد Room القديمة لا تنتقل إلى التطبيق الجديد تلقائيًا.
3. Pairing tokens وبيانات D1 الجديدة لا تستورد إعدادات Android القديمة تلقائيًا.
4. يجب إبقاء التطبيق القديم وملفاته ونسخة احتياطية منه حتى إتمام الترحيل والتحقق من الأعداد والنتائج.

**لا تحذف التطبيق القديم أو بياناته عند تجربة Next.**

---

## 3. خريطة مكونات المشروعين

### 3.1 القديم: مسار التشغيل

1. صفحة Trendyol تُحمّل داخل Android WebView.
2. image-guard.bootstrap.js يراقب سياسة الصور مبكرًا.
3. Browser Suite تضم Module 0 للتخزين، وModule 1 لمحرك Hunter، وModule 2 للـReporter.
4. Hunter يكتشف البطاقات والروابط، ويقرأ السعر/الخصم، ويقرر التأهيل، ويشغل direct/scan/purge/image queues والتمرير.
5. النتيجة المطابقة تُحفظ محليًا، ثم يراجعها Reporter ويحولها إلى discount-cycle وdelivery outbox.
6. Reporter يرسل دفعات إلى Worker؛ Worker يتحقق ويطلب claim/idempotency عند توفر Durable Object ثم يرسل Telegram ويثبت receipt.
7. Reporter لا يعلّم العناصر بأنها أُرسلت إلا بعد acknowledgement مؤكد.
8. Android MainActivity يوفر WebView bridge للتخزين وإعدادات المتاجر والروابط والدورة والصور والعرض والنسخ.
9. HunterRepository وRoom v4 يديران المنتجات والملاحظات ودورات الخصم والروابط وطابور الإرسال.
10. Telegram Mini App يرسل أوامر إلى Worker؛ Worker يمررها إلى Reporter، ثم يعيد Reporter نتيجة مرتبطة بمعرف الأمر وتحديث health.

هذا يعني أن الفحص المحلي لا يتطلب أن يكون Worker هو قارئ صفحة المتجر؛ Worker دوره التحكم والصحة والتسليم.

### 3.2 الجديد: مسار التشغيل الحالي

1. Android Compose يعرض Native overlay مستقلة فوق WebView.
2. Android وTelegram Mini App يقرآن مخططات المتاجر والإعدادات والروابط من Worker API.
3. Worker يستخدم D1 لملفات المتاجر والروابط وبيانات listings/observations والأحداث والأجهزة والتفضيلات وسجلات outbox/commands.
4. Core يحتوي على حساب السعر والتحقق من evidence وoutbox/lease/coordinator contracts.
5. عند طلب بدء الفحص، Worker يتحقق من readiness ووجود queue. لا يوجد Scanner Runner منفذ؛ لذلك يرفض التشغيل ولا يدّعي النجاح.
6. Telegram Mini App يستخدم مصادقة initData وWorker API. Android يقترن برمز لمرة واحدة ويخزن device token مشفرًا بـAndroid Keystore.
7. النسخ الاحتياطي يشفّر في العميل ويستعمل Worker/D1 للتصدير والاستعادة.
8. Worker يحتوي مصدرًا لمعالجة Telegram outbox عبر Queue، لكن ذلك لا يصنع نتائج متجر: لا يوجد محرك يقرأ المنتجات وينشئ أحداثًا مؤهلة حاليًا، ولم يتم نشر/اختبار مسار التسليم حيًا.

**الفرق الجوهري:** في القديم يوجد scanner يسبق واجهة الإدارة. في الجديد توجد واجهة الإدارة وطبقة البيانات والعقود، لكن scanner/runner الذي يغذيها غير موجود.

---

## 4. جرد محركات المتاجر

| المتجر | Trend2 القديم على فرع trend2 | Trend2 Next على HEAD الحالي | القرار |
|---|---|---|---|
| Trendyol | Suite Scanner حقيقي في المصدر، مع قراءة البطاقات والأسعار والخصومات والتمرير والـqueues | Profile بحالة FIXTURES_REQUIRED؛ لا adapter تنفيذي | أول محرك يجب نقله |
| Amazon Türkiye | amazon-hunter.js قارئ منفصل، مع price-history/offer condition logic؛ يظل PERMISSION_REVIEW_REQUIRED ولا يسمح بتجاوز البوابة | Profile بحالة SOURCE_APPROVAL_REQUIRED؛ لا adapter | لا تفعيله قبل إثبات المصدر/الإذن |
| Hepsiburada | Store metadata/links وتنقل فقط؛ ليس Trendyol parser | Profile بحالة SOURCE_APPROVAL_REQUIRED؛ لا adapter | يبقى browse-only حتى adapter مستقل |
| Teknosa | Store metadata/links وتنقل فقط | Profile بحالة SOURCE_APPROVAL_REQUIRED؛ لا adapter | يبقى browse-only |
| MediaMarkt Türkiye | Store metadata/links وتنقل فقط | Profile بحالة SOURCE_APPROVAL_REQUIRED؛ لا adapter | يبقى browse-only |
| متجر مخصص | لا يوجد runtime adapter عام | يمكن إضافة Profile كـBROWSE_ONLY من Mini App | ميزة إدارية جديدة، لا تعني وجود ماسح |

في Next، configurationModes تعني أن حقولًا معينة يمكن حفظها، ولا تعني أن المتجر يملك scanner. supportedModes فارغة للمتاجر الحالية. لا يستطيع المستخدم تحويل متجر إلى SCAN_READY من واجهة الإعدادات.

---

## 5. مقارنة طريقة قراءة الخصومات والأسعار

### Trend2 القديم

يحتوي Suite على وظائف فعلية لقراءة البطاقة والسعر والخصم، منها:
- اكتشاف المنتج من DOM ومراقبة تغيّر الصفحات.
- استخراج السعر الحالي والسعر المرجعي وتحويل الأرقام التركية/العربية.
- حساب الخصم من السعرين، ومقارنته بإشارة badge عند وجودها.
- معالجة الإشارات المخفية والنسخ المتجاوبة والأسعار غير الخاصة بالمنتج.
- التمييز بين خصم المنتج وسعر الوحدة والكوبون والشحن والتقسيط وعروض الشراء المتعدد.
- التعامل مع الخصم غير المعروف بطريقة تحفظ البيانات بدل حذفها لمجرد عدم اكتمال القراءة.
- threshold inclusive؛ الاختبار والتحقق من اتساق النسبة مع زوج السعر.

وثائق التدقيق القديم سجلت إصلاحات حقيقية في هذه الطبقة: تجاهل badge مخفي داخل ancestor مخفي، والتوفيق بين badge والسعر المحسوب، وعدم قبول نسبة صغيرة أو نص تسويقي على أنها خصم المنتج. كما سجلت اختبارات لأنماط 73% و99.9% و100% وحالات الأسعار المخفية/الظاهرة.

### Trend2 Next

يحتوي Core على:
- price calculations وprice history.
- normalized listing identity.
- evidence validation: missing/conflicting evidence لا يؤهل التنبيه.
- شروط discount threshold وprice-drop threshold.
- listing identity تتضمن store + listing + seller + variant + condition + currency + price basis.

لكن لا يوجد parser خاص بصفحات Trendyol في المشروع الجديد. لذلك كل هذه القواعد **قواعد مشتركة قابلة للاستخدام**، وليست دليلًا أن السعر يُستخرج من Trendyol أو أن الخصم يُكتشف حيًا.

### ما يجب نقله

- Trendyol parser وfixtures الحقيقية.
- حالات badge المخفي/المكرر وسعر الوحدة والكوبون والشحن.
- reconciliation بين badge ونسبة السعر.
- التعامل مع UNKNOWN دون تنبيه أو حذف خاطئ.
- اختبار تطابق قيمة بطاقة المتصفح مع caption Telegram للمنتج نفسه.
- version لكل parser/evidence وسبب واضح لرفض كل نتيجة.

---

## 6. الجرد المقارن للوظائف الأساسية

| الوظيفة | القديم | الجديد | الحكم |
|---|---|---|---|
| start/pause/stop | ينفذ Hunter في Suite | يرسل scan_start/commands لكن لا Runner | فجوة P0 |
| DOM observers | موجودة في Suite | لا توجد | غير منقول |
| direct/scan/purge queues | موجودة | Core لا يقرأ DOM ولا ينفذ queues | غير منقول |
| scroll/auto-scroll/backpressure | موجود | لا يوجد | غير منقول |
| السرعات 1–10 | تطبق على المحرك | speedLevel حقل إعدادات فقط | إعداد غير موصول |
| حد الخصم | يطبق على Trendyol | يُحفظ في store profile، بلا parser | إعداد غير موصول |
| حذف البطاقات غير المؤهلة بأمان | موجود مع قواعد حماية | لا يوجد scanner أو DOM purge | غير منقول |
| تخزين النتيجة قبل الانتقال | Room/local outbox | D1/outbox contract موجود؛ لا scanner producer | جزئي/غير موصول |
| تاريخ أسعار | Room وAmazon engine/observations | D1 listing + price_observations schema | أساس أحدث؛ لا بيانات متجر حية |
| دورات الخصم | journal/cycle engine | core cycle/evidence/outbox model | نموذج موجود؛ لا دورة واقعية بعد |
| منع التكرار | Reporter queue + Worker idempotency | unique outbox key + claim/receipt contracts | تصميم جيد؛ E2E غير حي |
| batch limit 5 | Reporter يكمل الدفعات بعد receipt | Queue delivery consumer source | يلزم اختبار 5+5+2 |
| Telegram retry_after | إصلاح حفظ المهلة في queue القديم | Worker source يعالج 429/retry | يلزم live test |
| uncertain delivery | محفوظة ولا يعاد إرسالها عشوائيًا | سياسة uncertain/no blind resend في Core/Worker | مبدأ محفوظ |
| صور المنتجات | Early Image Guard وأربعة أوضاع | imageAfterMatch=true كسياسة، لا image worker | فقدان خيارات ومحرك الصور |
| روابط متعددة المتاجر | links في Room مع global sequence | per-store D1 links مع host validation | الجديد أفضل في إدارة السجلات |
| دورة الروابط | once/continuous، cursor وcold-start recovery | coordinator model بلا durable cursor/runner | غير منقول تشغيليًا |
| إعادة تشغيل Android | حفظ URL/cursor ومحاولة resume؛ FGS best-effort | لا scanner state للاستعادة | غير منقول |
| شاشة مطفأة | Foreground service + partial WakeLock عند شروطها | keep-screen-on أثناء ظهور Activity فقط | ميزة قديمة لم تُنقل |
| النسخ الاحتياطي | Room v4 وlegacy storage snapshot/import | PBKDF2/AES-GCM backup لـD1 | صيغة مختلفة وغير متوافقة تلقائيًا |
| diagnostics | scan queues/memory/errors/Reporter status | Worker health/D1/events + Android local logs | تغطية مختلفة |
| تحديث التطبيق | CI APK workflows | AppUpdater + stable update endpoint | تحسين جديد يحتاج release signing |

---

## 7. لوحة Android — مقارنة الأقسام والأزرار

### 7.1 Trend2 القديم

الأقسام الموثقة في Suite Android control center:

1. **Control**
   - بدء Hunter وإيقافه/إيقافه مؤقتًا.
   - حد الخصم.
   - مستويات السرعة العشرة.
   - حالة background/WakeLock.
   - عدادات الفحص والمنتجات المطابقة والمزالة والطوابير والملخص المباشر.

2. **Stores**
   - اختيار المتجر.
   - حالة جاهزية الأداة.
   - إعدادات خاصة بالمتجر.
   - Amazon settings/price history reader منفصل عند السماح.
   - حالة عدم جاهزية المتاجر الأخرى تمنع تمريرها إلى Trendyol parser.

3. **Links**
   - إضافة/عرض/حذف/ترتيب روابط البحث.
   - حتى 100 رابط بحسب عقد Suite.
   - رابط البحث/الفئة منفصل عن رابط المنتج.
   - دورة links مع فاصل وتنظيم sequence.

4. **Display**
   - أوضاع الصور: none/all/smart/matched.
   - وضع الهاتف/الكمبيوتر.
   - تكبير صفحة الموقع.
   - حجم ومكان اللوحة وviewport compensation.

5. **Monitor**
   - حالة scanner.
   - pending queues/backpressure.
   - سرعة المعالجة والذاكرة والأخطاء.

6. **More**
   - اتصال Reporter/Worker.
   - إعدادات الإرسال والجدولة.
   - diagnostics وerror log ونسخ التقرير.

7. **Backup**
   - تصدير واستعادة Room database المشفرة.
   - legacy storage snapshot/import إلى Room.

كان panel القديم جزءًا من DOM داخل صفحة المتجر؛ لذلك احتاج إلى تعويض desktop viewport وCSS scale وإصلاح قوائم HTML/Android التي كانت تُقص بسبب scrolling/transform.

### 7.2 Trend2 Next الحالي

الأقسام الجديدة:

1. **التحكم**
   - حالة Hunter وطلب start عبر Worker.
   - توضيح أن Runner غير منشور.
   - إبقاء الشاشة مضاءة.
   - وضع سطح المكتب.
   - الوضع الليلي للموقع.
   - تكبير صفحة WebView.
   - حجم بطاقات المنتجات.
   - تحديث تفضيلات Telegram ومزامنتها.
   - فتح إعدادات Android.

2. **الروابط**
   - اختيار متجر مستهدف.
   - Bulk URL/label input.
   - تحليل وحفظ حتى 50 رابطًا في العملية.
   - عرض الروابط المحفوظة وتفعيل/إيقاف/حذف وإعادة ترتيب.
   - يحتفظ الإصلاح الأخير بالروابط الفاشلة بعد الحفظ الجزئي وأسمائها المطابقة.

3. **العروض**
   - قراءة listings المحفوظة من D1.
   - إظهار latest price/evidence ورابط المنتج والصورة الأصلية إن وُجدت.
   - إظهار حالة صريحة عند عدم وجود بيانات بدل تصنيع منتجات.

4. **المراقبة**
   - D1 counts.
   - عدد listing/observations/confirmed.
   - روابط مفعلة.
   - pending/uncertain outbox.
   - أحداث Worker.

5. **المزيد**
   - Pairing وUnpair.
   - تحديث APK/manifest.
   - سجلات Android المحلية والتشخيص.
   - حالة Worker والأجهزة.

6. **النسخ**
   - إنشاء وتنزيل نسخة مشفرة.
   - استعادة بعد فك التشفير والتحقق.
   - Merge-only؛ لا تمسح البيانات الموجودة ولا تعيد تفعيل scanners.

7. **المتاجر**
   - اختيار متجر.
   - Dynamic schema-driven settings.
   - إضافة ملف متجر مخصص بحالة BROWSE_ONLY.
   - تفعيل/تعطيل/أرشفة/استعادة الإعدادات.
   - links خاصة بكل متجر.

**تحسينات Next في اللوحة:** Native Compose مستقلة عن DOM، موجودة منذ أول composition، لا تُعاد بناؤها مع كل تنقل صفحة، وتستطيع البقاء عند WebView renderer recreation. في آخر تعديل تمت إزالة السحب لتحريك اللوحة، وأصبحت ثابتة مع مقابض تغيير الحجم من الزوايا الأربع، وحُفظ العرض والارتفاع، وخُفض الحد الأدنى للعرض إلى 190dp. هذا تحسين واجهة واضح، لكن اختبار لمس فعلي على الهاتف لا يزال مطلوبًا.

**ما لم ينتقل إلى لوحة Next:** واجهة تشغيل فعلية للماسح، ومؤشرات queues الحية التي كانت متصلة بالمحرك، وأوضاع الصور الأربعة، وحقول السرعة والخصم التي تؤثر فورًا على scanner. تظهر بعض هذه القيم في schema أو سجل البيانات، لكنها لا تنفذ فحصًا دون adapter.

---

## 8. Telegram Mini App والربط بين Android وWorker

### 8.1 القديم

المسار القديم:

Telegram Mini App → initData HMAC → Worker validation → command mailbox (Durable Object/KV fallback) → Reporter polling → Suite أو Android bridge → command result/ack → health snapshot → Mini App

الأوامر التي يوثقها Reporter تشمل:
- بدء/إيقاف Hunter.
- سرعة الفحص 1–10.
- حد الخصم.
- أوضاع الصور الأربعة.
- إضافة/حذف/ترتيب روابط Trendyol.
- دورة links والفاصل.
- إعداد وقت إرسال المنتجات: فوري/دوري/مع نبضة health.
- فتح/طي اللوحة واختيار الأقسام والتحكم بالحجم والموضع.
- وضع الليل والهاتف/الكمبيوتر وتكبير WebView.
- طلب نافذة النسخ/الاستعادة على Android.
- الصحة والسجلات وحالة دورة المتاجر.

الأمر لا يعتبر ناجحًا بمجرد دخوله الطابور؛ يجب أن يصل إلى Reporter ويُعتمد بنتيجة/ack. الإصلاحات القديمة عالجت مشاكل snapshot والـunified sequence والـcallback scope وبعض تعارضات miniapp.

### 8.2 الجديد

المسار الجديد:

Telegram WebApp initData → Worker HMAC/owner allowlist → API/D1 → Mini App state

وبالنسبة إلى الجهاز:

Telegram owner → one-time pair code → Android enroll → Keystore device token → device-scoped D1 preferences

المتوفر:
- /start, /help, /menu, /status, /pair.
- إنشاء رمز ربط جهاز لمرة واحدة، صلاحية قصيرة، واستدعاء إلغاء الجلسة.
- تفضيلات منفصلة لكل جهاز.
- اختيار القسم الذي يفتح عليه Android.
- فتح/طي اللوحة.
- keep-screen-on / desktop / website-night / page zoom / card scale.
- حفظ إعدادات المتجر وإصدار settingsVersion ورفض stale writes.
- روابط وعروض ومراقبة ونسخ مشفر عبر Worker APIs.

الحدود:
- Telegram لا يملك حاليًا محركًا يستطيع تنفيذ scan_start.
- تفضيلات الحجم محفوظة على مستوى الجهاز؛ Telegram يعرض تعليمات تغيير الحجم من زوايا Android بدل slider منفصل.
- لا يوجد live pairing round-trip بعد نشر Cloudflare؛ الكود واختباراته فقط.
- لم يتم نشر webhook أو Mini App حيًا في الحساب.

**الحكم:** Next أفضل في Pairing وإدارة الأجهزة والتفضيلات ذات revision والتعارضات. القديم أكثر اكتمالًا في أوامر Hunter الفعلية لأن لديه Reporter/Scanner قائمين. يجب نقل تحكم Telegram التشغيلي بعد تنفيذ Runner، لا قبل ذلك.

---

## 9. البيانات والنسخ الاحتياطي والترحيل

### 9.1 القديم: Room v4 محلية

الكيانات/الطبقات تشمل:
- products وproduct_sources.
- product_observations.
- discount_cycles وdiscount_cycle_events.
- product_alert_state.
- delivery_outbox وdelivery_attempts.
- search_links وstore_search_links.
- retailer_listings وstore_price_observations.
- scan_session/store_scan_session.
- store_tool_settings.
- event/migration state.

ويوجد:
- migrations 1→2→3→4.
- Repository async/batched operations.
- إدخال legacy browser storage snapshot والتحقق من manifest/checksum/counts قبل استيراده.
- تصدير/استعادة مشفرة portable.
- آلية تجعل pending/inflight ambiguity لا تتحول إلى إرسال مكرر.

### 9.2 الجديد: D1 مركزية

الكيانات الأساسية:
- store_profiles/settings schema/version.
- search_links مع unique store+normalized URL.
- listings.
- price_observations.
- delivery_outbox.
- devices/device preferences.
- command/Telegram update ledger.
- event log.
- temporary backup download chunks.

مميزات:
- settingsVersion وexpectedVersion لمنع الكتابة القديمة.
- owner-scoped APIs.
- device token hash في الخادم، وKeystore في Android.
- D1 migrations 0001–0003.
- backup envelope PBKDF2-SHA256 (310,000 iterations) + AES-256-GCM.
- restore merge-only والتحقق من origins/settings مع إجبار scanning على البقاء disabled.
- يستبعد device tokens/pair codes/Telegram credentials/outbox/command leases من النسخة.

مخاطر/فجوات:
1. لا يوجد Room local archive مكافئ في Android Next؛ فشل Worker/D1 يعني فقدان الوصول إلى الخدمات المركزية إلى أن يعود الاتصال.
2. النسخة الجديدة لا تحتوي على delivery outbox ولا credentials؛ وهذا جيد لمنع التكرار وتسريب الأسرار، لكنه يختلف عن نطاق النسخ القديم.
3. صيغة backup القديمة .thbackup وRoom v4 ليست هي صيغة .trend2backup الجديدة؛ لا يوجد importer مباشر مثبت بينهما.
4. سجلات المنتج/الخصم القديمة تحتاج تحويل هوية cycle/listing بعناية؛ لا يكفي نسخ السعر والخصم إلى listing جديد.
5. أي عنصر pending/uncertain قديم لا يجوز إعادة إرساله تلقائيًا بعد الترحيل.

### قرار الترحيل المطلوب

إنشاء **Legacy Importer مستقل** يقرأ ملف backup قديمًا على نسخة اختبار، ويحوّل:
- المتاجر والإعدادات والروابط وترتيبها.
- المنتجات وlisting identity ومصادر المنتج.
- السعر والملاحظات ودورات الخصم والتاريخ.
- delivery history كأرشيف فقط.
- pending/inflight إلى حالة تحتاج reconciliation، لا إلى outbox قابل للإرسال تلقائيًا.

يجب أن يعرض التقرير counts قبل/بعد، rejected rows وسببها، وأن يكون idempotent، وألا يحذف Room القديمة. لا يتم التفعيل قبل اختبار restore على قاعدة D1 staging ونسخة Android جانبية.

---

## 10. الإصلاحات المهمة في القديم التي يجب نقل منطقها أو اختبار بديلها في Next

| الإصلاح القديم | المشكلة التي عالجها | وضعه في Next | الإجراء |
|---|---|---|---|
| Reporter-local parsePriceAmount | توقف إرسال أول خمس منتجات وتكرارها بسبب ReferenceError بين IIFEs | Core/Worker منفصل؛ لم يُثبت مسار منتج حقيقي 5+5+2 | اختبار outbox end-to-end 12 منتجًا مع crash/retry |
| حفظ Telegram retry_after | إعادة المحاولة قبل المهلة | Worker الجديد يعالج 429 وnext_attempt_at في المصدر | اختبار live 429 وpersist/restart |
| discount-cycle scope bridge | فشل تسجيل دورة الخصم عبر module boundary | Core لديه outbox/history model | اختبار أن cycle transition يصل D1 ويمنع التكرار |
| توحيد badge مع price pair | نسب خصم خاطئة أو غير متسقة | evidence validation عامة، لكن لا Trendyol parser | نقل حالات الاختبار داخل Trendyol adapter |
| تجاهل node مخفي داخل ancestor مخفي | قراءة سعر/خصم من نسخة DOM مخفية | لا DOM reader في Next | نقل fixture والاختبار |
| استبعاد coupon/unit/shipping/installment | اعتماد قيمة ليست سعر المنتج | Core لديه price basis/evidence fields؛ parser غير موجود | fixture suite مفصل |
| حماية unknown discount | منع حذف منتج لأن البيانات ناقصة | لا purge engine في Next | نقل سياسة UNKNOWN وعدم الحذف الخاطئ |
| image guard/deferred image modes | منع جلب صور غير مطابقة واستهلاك الذاكرة | after-match setting فقط؛ no image worker | بناء image pipeline آمن بعد qualification |
| 503 Amazon retry/cooldown | retry/backoff ومنع الدوران السريع | لا Amazon adapter | عدم نقل المحرك قبل الموافقة؛ نقل retry policy بعد موافقة |
| دوران الروابط ومنع التنقل المكرر | منع cursor races وnavigation pending | Coordinator contract فقط؛ cursor الدائم غير مكتمل | بناء durable cursor + fencing |
| cold-start URL/cursor recovery | استئناف الدورة بعد موت عملية Android دون التخمين | لا runner/client scan state | نقل اختبارات page/cursor mismatch |
| Room v4 backup validator | رفض backup صالح بسبب version/metadata | صيغة backup جديدة مختلفة | importer وتحويل موثق |
| Panel visibility/menu fixes | collapsed state افتراضي أخفى اللوحة وقوائم clipped | native overlay يتجاوز DOM popup المشكلة | احتفظ باختبارات collapsed/scroll/touch |
| background Low Power Standby diagnostics | منع الادعاء بأن WakeLock يتجاوز قيود Android | لا foreground service في Next | لا ننقل ادعاء 24/7؛ نعتمد server runner |
| Mini App command ack/sequence fixes | أوامر Telegram بدت ناجحة أو sequence order غير صحيح | API revisioned؛ لا runner ack | اعتماد command state: pending→claimed→ack/fail مع معرف |

مصادر الإصلاحات القديمة:
- docs/TREND2_ENGINEERING_AUDIT_2026-12-18.md
- docs/REPORTER_DELIVERY_INCIDENT_2026-12-18.md
- docs/DISCOUNT_PARSING_AUDIT_2026-12-17.md
- docs/TREND2_BACKGROUND_DISCOUNT_REVIEW_2026-12-18.md
- docs/TREND2_GLOBAL_ROTATION_MODES_2026-12-18.md
- docs/STORE_ISOLATED_RUNNERS_3.2.18_2026-12-18.md

---

## 11. الفجوات والتناقضات المكتشفة في وثائق Next

هذه ليست بالضرورة أخطاء تنفيذية، لكنها تمنع جردًا موحدًا وتؤدي إلى وصف خاطئ لحالة النسخة:

1. README.md وdocs/TEST_RESULTS.md يعرضان أرقام baseline أقدم (45/45 و28/28)، وIMPLEMENTATION_STATUS.md يشير إلى تشغيل أقدم (48/48، 58/58، 64/64).
2. التشغيل الأخير على HEAD 0aaf354 هو GitHub Actions run **50593385155** ويثبت:
   - Node + Worker tests: 50/50 PASS.
   - SQLite migration: PASS.
   - Android static contracts: 76/76 PASS.
   - Control-center contracts: 77/77 PASS.
   - Operations config: PASS.
   - Android Debug APK build + package identity + signature + SHA-256 + artifact upload: PASS.
3. docs/RUNBOOK.md يصف backup/restore screen كغير متاح، بينما apps/miniapp/index.html وapp.js وWorker route فيها واجهة ومصدر backup/restore. الصحيح: implemented in source / CI contracts; live D1 test pending.
4. بعض الوثائق تصف Telegram delivery consumer بأنه غير موجود، بينما Worker source الحالي يحتوي processDeliveryMessage وqueue(batch, env). الصحيح: source/mock tested، وليس live deployed/verified، كما أن scanner لا ينتج alerts.
5. STORE_BEHAVIOR_MATRIX.md يقول إن durable per-store cursor pending؛ لذلك لا ينبغي وصف مجرد وجود coordinator بأنه دورة روابط قابلة للاستئناف.
6. إعداد quiet hours موجود في schema، لكن SETTINGS_CATALOG يصرح أن quiet-hours delivery behavior غير موصول.
7. قيم speedLevel وscanIntervalMinutes موجودة في الإعدادات، لكنها لا تتحكم في محرك فعلي حتى كتابة adapters/runner.

**الإجراء:** تحديث README وTEST_RESULTS وIMPLEMENTATION_STATUS وRUNBOOK وCONTROL_CENTER_PARITY لتتفق مع HEAD، وتستخدم حالة واحدة موحدة: SOURCE / UNIT TESTED / CI BUILD / DEPLOYED / DEVICE TESTED / LIVE VERIFIED.

---

## 12. التوصيات بحسب الأولوية

### P0 — قبل اعتبار Next بديلًا وظيفيًا

**P0.1 — تثبيت عقد Trendyol Adapter**
- بناء Adapter مستقل لـTrendyol لا يعتمد على المتاجر الأخرى.
- تحويل قارئ Trendyol القديم إلى adapter boundary، لا نقل Suite كاملة كما هي.
- اعتماد route allowlist وDOM fixtures وparser version.
- لا حقن JS بعيد غير مراجع؛ لا CAPTCHA/challenge bypass.

**P0.2 — إعادة بناء سلسلة الفحص**
- Product discovery → parse price/discount → validate evidence → qualify → persist listing/observation/cycle → create outbox.
- حفظ محلي/دفعي قبل التنقل أو محاولة الإرسال.
- unknown/conflicting evidence لا ينشئ alert ولا يؤدي إلى purge خاطئ.
- إضافة reason codes لكل رفض.

**P0.3 — Scan Runner / Queue / Lease**
- إضافة consumer مستقل للفحص، منفصل عن Telegram delivery queue.
- fencing token يمنع runner قديمًا من الكتابة بعد انتهاء lease.
- حالة durable للصفحة والرابط والمؤشر والمرحلة.
- استئناف بعد crash/network timeout دون تخطي أو تكرار link.
- تحديد resource budgets، timeouts، max pages، safe stop.
- تبقى scan_start مغلقة حتى اجتياز tests.

**P0.4 — Telegram delivery end-to-end**
- outbox persistence قبل الإرسال.
- claim → send → receipt → sent.
- 429 يحفظ retry_after.
- network/5xx result ambiguity → uncertain.
- لا إعادة إرسال blind لعنصر uncertain.
- اختبار 12 منتجًا: 5 + 5 + 2، ثم manual retry، ثم restart/crash.
- تقرير ما إذا كنا سنحافظ على sendPhoto للصور المؤهلة أو نكتفي بروابط المنتج في المرحلة الأولى.

**P0.5 — Legacy import وbackup**
- importer لصيغة Room v4/legacy snapshot إلى Next.
- لا حذف للقديم.
- لا إعادة إرسال outbox القديم.
- تحقق counts/history/cycles/links.
- استعادة تجريبية على D1 staging ثم Android.

### P1 — بعد أول Trendyol adapter

**P1.1 — دورة الروابط**
- once/continuous.
- ترتيب مجموعة روابط لكل متجر.
- durable cursor لكل متجر.
- إيقاف يمنع التنقل الجديد ولا يحذف النتائج.
- لا الانتقال قبل حفظ المنتجات/الأحداث الحالية.
- استئناف cold-start من آخر URL/cursor صحيح.
- منع روابط متجر غير جاهز من تشغيل parser آخر.

**P1.2 — إعادة بناء التحكم في Telegram**
- start/pause/stop بعد وجود Runner.
- threshold/speed/interval/rotation mode.
- queue pending/sent/uncertain/dead-letter.
- current store/link/cursor/status.
- image policy الآمنة.
- جميع الأوامر تعرض pending ثم ack أو رفض؛ لا نجاح متفائل.
- متجر إعداداته مستقلة، ولا يغير أمر Trendyol إعدادات Amazon.

**P1.3 — الصور**
- لا صورة قبل تأهيل المنتج وحفظه.
- image worker مع SSRF/redirect/DNS/private IP/MIME/size/timeouts.
- سياسة matched-only كافتراضي آمن.
- إن أعيدت أوضاع القديم، تكون أوضاع تعطيل/استعادة صور المطابقات فقط؛ لا نعيد وضعًا يجلب كل صور البطاقات قبل qualification.

**P1.4 — مراقبة quiet hours والجدولة**
- ربط quietHoursEnabled/Start/End فعليًا بمسار التسليم.
- ربط scanIntervalMinutes بالجدولة، مع احترام rate policy.
- إظهار الوقت المحلي Europe/Istanbul وإيقاف/استئناف واضح.

### P2 — المتاجر الأخرى

- Amazon: adapter مستقل بعد source/policy approval، seller/condition/offer identity، historical baseline، 503 retry/cooldown، no challenge bypass.
- Hepsiburada: source/routes معتمدة، fixtures، seller/variant/price semantics.
- Teknosa: مصدر ومسارات وfixtures واختبارات.
- MediaMarkt: seller/marketplace semantics وحالات الأسعار.
- لا يجعل إدخال profile جديد المتجر SCAN_READY تلقائيًا.

### P3 — تقوية الإصدار

- تحديث الوثائق والأرقام.
- اختبار Android حقيقي: touch على الزوايا الأربع، portrait/landscape، collapsed، scroll، WebView reload/crash، browser navigation، phone/desktop.
- Pairing حي على Worker staging وTelegram.
- D1 migrations remote وqueue deployment.
- اختبارات 24 ساعة للموارد والميزانية إذا تم اعتماد server runner.
- توقيع APK بمفتاح release دائم، لا Debug key.

---

## 13. مصفوفة قبول قبل نقل المستخدم إلى Next

| البوابة | شرط النجاح | الحالة الآن |
|---|---|---|
| Trendyol Adapter | Fixtures + live low-rate + parity مع أمثلة المستخدم | NOT IMPLEMENTED |
| Price/Discount | السعر والخصم في Android وTelegram متطابقان | NOT RUN |
| Durable scan | cursor/lease/restart/fencing | NOT IMPLEMENTED |
| Link rotation | once/continuous، no-wrap، stop safety | MODEL ONLY |
| Outbox | 5+5+2 + retry_after + uncertain reconciliation | SOURCE/UNIT TEST FOUNDATION |
| Images | after-match network proof + SSRF-safe worker | NOT IMPLEMENTED |
| Amazon | source approval + dedicated adapter | GATED |
| Other retailers | adapters independently tested | NOT IMPLEMENTED |
| Telegram | actual initData/webhook/device command round-trip | NOT RUN |
| Android UI | physical touch/lifecycle/resizing | NOT RUN |
| Migration | Room v4 import counts + restore + no duplicate sends | NOT IMPLEMENTED |
| Deployment | D1 migrations + Queue + secrets + health | NOT DEPLOYED |
| Release | persistent signing key + signed APK | NOT PUBLISHED |

---

## 14. ما أوصي بتنفيذه أولًا

أوصي بأن يكون ترتيب المشروع في المرحلة المقبلة كما يلي:

1. **تجميد القديم كمرجع لا كقاعدة دمج.** نحتفظ بالمستودع والفرع trend2 وAPK والنسخ الاحتياطية للاختبارات المقارنة.
2. **بناء Legacy Importer قبل أي ترحيل بيانات.** لا نريد أن يخسر المستخدم روابطه أو تاريخه أو حالة التنبيهات عند الانتقال.
3. **نقل Trendyol Scanner أولًا** إلى Adapter Contract الجديد، مع الحفاظ على price parser وsafe qualification وbackpressure وlink rotation tests.
4. **ربط adapter بقاعدة D1 وoutbox** من خلال batch writes وlease fencing؛ لا نكتب إلى D1 لكل بطاقة بشكل غير محدود.
5. **تفعيل Runner في staging فقط** حتى ينجح scan lifecycle وdelivery 5+5+2 وmanual retry وcrash recovery.
6. **إكمال Telegram parity** بحيث يتحكم في Runner الحقيقي ويستقبل acknowledgement وhealth من نفس مصدر الحالة.
7. **إجراء اختبار Android على الهاتف** للوحة native الجديدة والأزرار وتغيير الحجم والتمرير والتنقل.
8. بعد نجاح Trendyol فقط، نفتح قرار Amazon ثم بقية المتاجر واحدًا واحدًا.

### ما يجب ألا نفعله

- لا ننسخ Suite القديمة كاملة داخل MainActivity الجديدة.
- لا نستخدم Trendyol parser لقراءة Amazon أو المتاجر الأخرى.
- لا نُفعّل متجرًا لمجرد أنه ظاهر في القائمة أو أن إعداد enabled محفوظ.
- لا نعلن 24/7 اعتمادًا على WakeLock أو إبقاء الشاشة مضاءة.
- لا نجعل Telegram يعلن نجاح الأمر قبل ack.
- لا نستعيد outbox قديمًا إلى قائمة إرسال فعالة دون reconciliation.
- لا نزيل Room القديمة ولا التطبيق القديم قبل نجاح backup/import/restore.
- لا نعيد وضع تحميل جميع الصور قبل التأهل إذا كان ذلك يناقض سياسة Next الآمنة.

---

## 15. روابط الأدلة والمراجع

### المشروع القديم
- [README / version map](https://github.com/abosaeeddaryaa-tech/Trendyol-Hunter/blob/trend2/README.md)
- [Start Here / handoff](https://github.com/abosaeeddaryaa-tech/Trendyol-Hunter/blob/trend2/docs/TREND2_START_HERE.md)
- [Engineering audit 18 Dec](https://github.com/abosaeeddaryaa-tech/Trendyol-Hunter/blob/trend2/docs/TREND2_ENGINEERING_AUDIT_2026-12-18.md)
- [Telegram Mini App parity](https://github.com/abosaeeddaryaa-tech/Trendyol-Hunter/blob/trend2/docs/TREND2_TELEGRAM_MINIAPP_CONTROL_PARITY_2026-12-18.md)
- [Background and discount review](https://github.com/abosaeeddaryaa-tech/Trendyol-Hunter/blob/trend2/docs/TREND2_BACKGROUND_DISCOUNT_REVIEW_2026-12-18.md)
- [Store isolated runners](https://github.com/abosaeeddaryaa-tech/Trendyol-Hunter/blob/trend2/docs/STORE_ISOLATED_RUNNERS_3.2.18_2026-12-18.md)
- [Global rotation modes](https://github.com/abosaeeddaryaa-tech/Trendyol-Hunter/blob/trend2/docs/TREND2_GLOBAL_ROTATION_MODES_2026-12-18.md)
- [Reporter delivery incident](https://github.com/abosaeeddaryaa-tech/Trendyol-Hunter/blob/trend2/docs/REPORTER_DELIVERY_INCIDENT_2026-12-18.md)

### المشروع الجديد
- [Product requirements](https://github.com/abosaeeddarya2-cmd/Trend2-Next/blob/main/docs/PRODUCT_REQUIREMENTS.md)
- [Implementation status](https://github.com/abosaeeddarya2-cmd/Trend2-Next/blob/main/docs/IMPLEMENTATION_STATUS.md)
- [Architecture](https://github.com/abosaeeddarya2-cmd/Trend2-Next/blob/main/docs/ARCHITECTURE.md)
- [Data model](https://github.com/abosaeeddarya2-cmd/Trend2-Next/blob/main/docs/DATA_MODEL.md)
- [Store behavior matrix](https://github.com/abosaeeddarya2-cmd/Trend2-Next/blob/main/docs/STORE_BEHAVIOR_MATRIX.md)
- [Control center parity](https://github.com/abosaeeddarya2-cmd/Trend2-Next/blob/main/docs/CONTROL_CENTER_PARITY.md)
- [Adapter contract](https://github.com/abosaeeddarya2-cmd/Trend2-Next/blob/main/docs/ADAPTER_CONTRACT.md)
- [Security threat model](https://github.com/abosaeeddarya2-cmd/Trend2-Next/blob/main/docs/SECURITY_THREAT_MODEL.md)
- [Test results baseline](https://github.com/abosaeeddarya2-cmd/Trend2-Next/blob/main/docs/TEST_RESULTS.md)
- [Staging deployment](https://github.com/abosaeeddarya2-cmd/Trend2-Next/blob/main/docs/DEPLOYMENT_STAGING.md)
- [Latest CI run 50593385155](https://github.com/abosaeeddarya2-cmd/Trend2-Next/actions/runs/50593385155)

---

## 16. الخلاصة النهائية

Trend2 Next ليس نسخة قديمة محسّنة فحسب؛ إنه إعادة بناء مختلفة في طريقة التشغيل والتخزين والربط. لقد نقلنا إليه عددًا جيدًا من قدرات الإدارة والأمان والتحكم، لكن لم ننقل إليه بعد أهم أصل وظيفي في Trend2: **محرك قراءة المنتجات والخصومات ثم حفظها وإرسالها واستكمال الدورة دون تكرار أو فقدان**.

أولوية المشروع ليست إضافة تبويبات أو أزرار جديدة. الأولوية هي جعل هذه السلسلة تعمل فعلًا:

Trendyol Page → Adapter → Price/Discount Evidence → Qualification → Durable Listing/Observation/Cycle → Outbox → Telegram Receipt → Health/Monitoring

ثم ربط جميع الأزرار في Android وTelegram بهذه السلسلة نفسها.

**المرحلة التالية المعتمدة في هذا التقرير: ترحيل Trendyol Engine + Legacy Data Importer + Durable Scan/Delivery lifecycle إلى Trend2 Next، مع اختبارات مقارنة مع السلوك القديم.** لا نعتبر النسخة الجديدة بديلًا تشغيليًا قبل اجتياز بوابات القبول في القسم 13.
