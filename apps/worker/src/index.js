import { D1StoreRepository } from './repository.js';
import { verifyTelegramInitData } from './auth.js';
import { validatePriceEvidence } from '../../../packages/core/src/evidence.js';
import { canonicalListingKey, evaluateAdvertisedDiscount, evaluatePriceDrop } from '../../../packages/core/src/pricing.js';

const seededDatabases = new WeakSet();

const JSON_HEADERS = { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store', 'x-content-type-options': 'nosniff', 'referrer-policy': 'no-referrer', 'permissions-policy': 'camera=(), microphone=(), geolocation=()' };
function secureAssetResponse(asset) {
  const headers = new Headers(asset.headers);
  headers.set('x-content-type-options', 'nosniff');
  headers.set('referrer-policy', 'no-referrer');
  headers.set('permissions-policy', 'camera=(), microphone=(), geolocation=()');
  headers.set('content-security-policy', "default-src 'self'; script-src 'self' https://telegram.org; style-src 'self' 'unsafe-inline'; connect-src 'self'; img-src 'self' data:; base-uri 'none'; form-action 'self'; frame-ancestors 'self' https://web.telegram.org https://telegram.org https://*.telegram.org");
  return new Response(asset.body, { status: asset.status, statusText: asset.statusText, headers });
}
function safeTrendyolImageUrl(value) {
  if (typeof value !== 'string' || value.length > 2048) return null;
  try {
    const url = new URL(value);
    const host = url.hostname.toLowerCase();
    const trustedHost = host === 'cdn.dsmcdn.com' || host.endsWith('.dsmcdn.com') ||
      host === 'cdn.trendyol.com' || host.endsWith('.trendyol.com');
    if (url.protocol !== 'https:' || !trustedHost || url.username || url.password || url.port) return null;
    return url.toString();
  } catch { return null; }
}
function response(data, status = 200) { return new Response(JSON.stringify(data), { status, headers: JSON_HEADERS }); }
async function readJson(request, maxBytes = 32_768) {
  const announcedLength = Number(request.headers.get('content-length') ?? 0);
  if (announcedLength > maxBytes) throw new Error('BODY_TOO_LARGE');
  const text = await request.text();
  if (new TextEncoder().encode(text).byteLength > maxBytes) throw new Error('BODY_TOO_LARGE');
  try { return JSON.parse(text); } catch { throw new Error('INVALID_JSON'); }
}

function normalizeMinimumDiscountPercent(raw) {
  let value = Number(raw);
  if (!Number.isFinite(value)) return 70;
  if (value > 100 && value <= 1000) value /= 10;
  return value >= 0 && value <= 100 ? value : 70;
}

function sanitizeTrendyolProductTitle(raw, productUrl) {
  const removeBadges = (value) => String(value ?? '')
    .replace(/(?:bugün\s+kargoda|bugun\s+kargoda|yarın\s+kargoda|yarin\s+kargoda|hızlı\s+teslimat|hizli\s+teslimat|aynı\s+gün\s+kargo|ayni\s+gun\s+kargo|ücretsiz\s+kargo|ucretsiz\s+kargo|kargo\s+bedava|sepette\s+indirim|çok\s+satan|cok\s+satan|yeni\s+ürün|yeni\s+urun)/ig, ' ')
    .replace(/(?:₺\s*\d[\d.,]*|\d[\d.,]*\s*(?:TL|₺))/ig, ' ')
    .replace(/[|·•]+/g, ' ').replace(/\s+/g, ' ').trim()
    .replace(/^[\s\-–—]+|[\s\-–—]+$/g, '').trim();
  const supplied = removeBadges(raw);
  if (supplied.length >= 3 && supplied.length <= 240 &&
      !/^(?:-%?\s*\d{1,3}|\d{1,3}\s*%|\d+[.,]?\d*\s*(?:TL|₺))$/i.test(supplied)) return supplied;
  let slug = '';
  try {
    slug = decodeURIComponent(String(productUrl?.pathname ?? '').split('/').filter(Boolean).pop() ?? '')
      .replace(/-p-\d+.*$/i, '').replace(/[-_]+/g, ' ');
    slug = removeBadges(slug);
  } catch { slug = ''; }
  return slug.length >= 3 && slug.length <= 240 ? slug : 'Trendyol product';
}

function validEncryptedBackupEnvelope(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return false;
  if (value.format !== 'trend2-next-encrypted-backup' || value.version !== 1 || value.kdf !== 'PBKDF2-SHA256' || value.iterations !== 310000 || value.cipher !== 'AES-256-GCM') return false;
  try {
    const salt = atob(value.salt); const iv = atob(value.iv); const ciphertext = atob(value.ciphertext);
    return salt.length === 16 && iv.length === 12 && ciphertext.length >= 16 && ciphertext.length <= 5_500_000;
  } catch { return false; }
}

function constantTimeEqual(left, right) {
  if (typeof left !== 'string' || typeof right !== 'string' || left.length !== right.length) return false;
  let diff = 0;
  for (let i = 0; i < left.length; i += 1) diff |= left.charCodeAt(i) ^ right.charCodeAt(i);
  return diff === 0;
}

async function sendTelegramMessage(env, chatId, text, replyMarkup = undefined) {
  if (!env.TELEGRAM_BOT_TOKEN) throw new Error('TELEGRAM_BOT_TOKEN_MISSING');
  const payload = { chat_id: chatId, text, disable_web_page_preview: true };
  if (replyMarkup) payload.reply_markup = replyMarkup;
  const responseFromTelegram = await fetch(`https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/sendMessage`, {
    method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(payload),
  });
  const result = await responseFromTelegram.json().catch(() => null);
  if (!responseFromTelegram.ok || !result?.ok) {
    const error = new Error(`TELEGRAM_SEND_REJECTED_${responseFromTelegram.status}`);
    error.definitive = responseFromTelegram.ok || responseFromTelegram.status < 500;
    throw error;
  }
  return result.result;
}

async function handleTelegramWebhook(request, env, repository) {
  const supplied = request.headers.get('x-telegram-bot-api-secret-token') ?? '';
  if (!env.TELEGRAM_WEBHOOK_SECRET || !constantTimeEqual(supplied, env.TELEGRAM_WEBHOOK_SECRET)) {
    return response({ ok: false, error: 'WEBHOOK_SECRET_INVALID' }, 401);
  }
  let update;
  try { update = await readJson(request, 64_000); } catch (error) { return response({ ok: false, error: error.message }, error.message === 'BODY_TOO_LARGE' ? 413 : 400); }
  const updateId = Number(update?.update_id);
  const message = update?.message ?? update?.edited_message;
  const chatId = message?.chat?.id;
  const userId = message?.from?.id == null ? '' : String(message.from.id);
  const allowed = new Set(String(env.OWNER_TELEGRAM_IDS ?? '').split(',').map((x) => x.trim()).filter(Boolean));
  if (!Number.isSafeInteger(updateId) || updateId < 0 || chatId == null || !allowed.has(userId)) return response({ ok: true, ignored: true });
  const claimed = await repository.claimTelegramUpdate(updateId, chatId);
  if (!claimed) return response({ ok: true, duplicate: true });
  const text = String(message.text ?? '').trim();
  const command = text.split(/\s+/, 1)[0].split('@', 1)[0].toLowerCase();
  const miniAppUrl = typeof env.MINI_APP_URL === 'string' && env.MINI_APP_URL.startsWith('https://') ? env.MINI_APP_URL : null;
  let reply = 'لم أفهم الأمر. استخدم /help لعرض الأوامر المتاحة.';
  let markup;
  try {
    if (command === '/start' || command === '/help') {
      reply = 'مرحبًا بك في Trend2 Next. يمكنك إدارة المتاجر والإعدادات وربط جهاز Android من لوحة Mini App.\n\nالأوامر:\n/menu — فتح لوحة التحكم\n/pair — إنشاء رمز ربط للهاتف\n/status — حالة ملفات المتاجر والخدمات\n/scan_start — بدء الفحص المرئي على الهاتف المفتوح\n/scan_pause — إيقاف مؤقت\n/scan_resume — استئناف\n/scan_stop — إيقاف\n/scan_status — حالة الفحص المرئي\n/bg_on — طلب تفعيل البحث الخلفي على الهاتف\n/bg_off — إيقاف البحث الخلفي\n/bg_now — طلب فحص خلفي فوري\n/bg_interval 15|30|60 — تغيير الفاصل\n/bg_status — حالة البحث الخلفي\n/link_next [store] — فتح رابط البحث التالي';
      if (miniAppUrl) markup = { inline_keyboard: [[{ text: 'فتح لوحة Trend2', web_app: { url: miniAppUrl } }]] };
    } else if (command === '/menu') {
      if (miniAppUrl) {
        reply = 'افتح لوحة Trend2 لإدارة المتاجر والإعدادات والأجهزة.';
        markup = { inline_keyboard: [[{ text: 'فتح لوحة Trend2', web_app: { url: miniAppUrl } }]] };
      } else reply = 'رابط Mini App غير مضبوط بعد. أضف MINI_APP_URL بعد نشر الواجهة على HTTPS.';
    } else if (command === '/pair') {
      const pair = await repository.createPairCode(userId);
      reply = `رمز ربط Android لمرة واحدة:\n${pair.code}\n\nصالح حتى ${pair.expiresAt}. أدخله داخل تطبيق Trend2 Next. لا تشاركه مع أي شخص.`;
    } else if (command === '/status') {
      const stores = await repository.list(false);
      const ready = stores.filter((item) => item.readiness === 'SCAN_READY').length;
      const devices = await repository.listDevices(userId);
      reply = `حالة Trend2 Next\nملفات المتاجر: ${stores.length}\nمحركات SCAN_READY: ${ready}\nأجهزة Android المقترنة: ${devices.length}\nماسح الخادم: غير مهيأ؛ الفحص اليدوي يعمل على الهاتف الظاهر فقط.`;
    } else if (['/scan_start','/scan_pause','/scan_resume','/scan_stop','/link_next'].includes(command)) {
      const action = command.slice(1);
      const requestedStore = String(text.split(/\s+/)[1] ?? 'trendyol').toLowerCase();
      const storeId = action === 'link_next' ? requestedStore : 'trendyol';
      const queued = await repository.enqueueDeviceScanCommand(userId, action, storeId);
      if (!queued.ok) {
        const errors = {
          DEVICE_NOT_ONLINE:'لا يوجد هاتف مقترن متصل الآن. افتح تطبيق Trend2 Next واتركه ظاهرًا ثم أعد الأمر.',
          STORE_MONITOR_DISABLED:'مراقبة Trendyol غير مفعّلة في إعدادات المتجر؛ فعّلها أولًا.',
          NO_ENABLED_LINKS:'لا توجد روابط بحث مفعّلة لهذا المتجر.',
          DEVICE_COMMAND_PENDING:'يوجد أمر سابق لم يُنفّذ بعد. حدّث حالة الهاتف ثم أعد المحاولة.',
          ANDROID_SCANNER_TRENDYOL_ONLY:'الفحص اليدوي متاح حاليًا لمتجر Trendyol فقط.'
        };
        reply = errors[queued.error] ?? ('تعذر إرسال الأمر: ' + queued.error);
      } else {
        const labels = {scan_start:'بدء الفحص اليدوي',scan_pause:'إيقاف مؤقت',scan_resume:'استئناف الفحص',scan_stop:'إيقاف الفحص',link_next:'فتح رابط البحث التالي'};
        reply = 'تم إرسال أمر «' + labels[action] + '» إلى هاتف مقترن. يجب أن يبقى تطبيق Android مفتوحًا وفي الواجهة؛ الأمر صالح 90 ثانية فقط. لا يوجد فحص خلفي أو 24/7.';
      }
    } else if (['/bg_on','/bg_off','/bg_now','/bg_interval'].includes(command)) {
      const parts = text.split(/\s+/);
      const actions = { '/bg_on': 'enable', '/bg_off': 'disable', '/bg_now': 'run_now', '/bg_interval': 'set_interval' };
      const action = actions[command];
      const intervalMinutes = command === '/bg_interval' ? Number(parts[1]) : null;
      if (command === '/bg_interval' && ![15,30,60].includes(intervalMinutes)) {
        reply = 'الفاصل المسموح به هو 15 أو 30 أو 60 دقيقة. مثال: /bg_interval 30';
      } else {
        const queued = await repository.enqueueDeviceBackgroundCommand(userId, action, intervalMinutes);
        if (!queued.ok) {
          const errors = {
            DEVICE_NOT_PAIRED: 'لا يوجد هاتف Android مقترن ونشط. اربط الهاتف أولًا باستخدام /pair.',
            BACKGROUND_COMMAND_BACKLOG_FULL: 'طابور أوامر الهاتف ممتلئ مؤقتًا؛ دع الهاتف يتصل ويستلم الأوامر ثم أعد المحاولة.',
            BACKGROUND_INTERVAL_INVALID: 'الفاصل المسموح به هو 15 أو 30 أو 60 دقيقة.'
          };
          reply = errors[queued.error] ?? ('تعذر حفظ أمر الخلفية: ' + queued.error);
        } else {
          const labels = { enable: 'طلب تفعيل البحث الخلفي', disable: 'إيقاف البحث الخلفي', run_now: 'طلب فحص فوري', set_interval: 'تغيير فاصل البحث إلى ' + intervalMinutes + ' دقيقة' };
          reply = 'تم حفظ أمر «' + labels[action] + '» للهاتف ' + queued.deviceName + '.\n' +
            'سيستلمه التطبيق في دورة WorkManager التالية أو أثناء فتحه.\n' +
            (action === 'enable' || action === 'run_now'
              ? 'لن يبدأ جمع المنتجات حتى يتوفر مصدر خلفي مسموح به ومهيأ على الهاتف؛ الفحص المرئي اليدوي لم يتغير.'
              : 'لن يتأثر الفحص المرئي اليدوي الحالي.');
        }
      }
    } else if (command === '/bg_status') {
      const statuses = await repository.listDeviceBackgroundStatuses(userId);
      reply = statuses.length ? 'حالة البحث الخلفي على الهاتف:\n' + statuses.map((item) =>
        (item.device_name || 'Android') + ': ' +
        (item.background_state || 'disabled') + ' · ' +
        (Number(item.background_interval_minutes || 30)) + ' دقيقة · ' +
        (Number(item.background_enabled) === 1 ? 'مفعّل' : 'متوقف') +
        (item.background_last_run_at ? '\nآخر تشغيل: ' + item.background_last_run_at : '') +
        (item.background_last_error ? '\nالملاحظة: ' + item.background_last_error : '') +
        (item.last_seen_at ? '\nآخر اتصال: ' + item.last_seen_at : '')
      ).join('\n') : 'لا توجد حالة خلفية محفوظة. اربط هاتف Android وافتح التطبيق مرة واحدة لتفعيل استقبال أوامر الخلفية.';
    } else if (command === '/scan_status') {
      const statuses = await repository.listDeviceScanStatuses(userId);
      reply = statuses.length ? 'حالة فحص Android:\n' + statuses.map((item) =>
        (item.device_name || 'Android') + ': ' + item.state + ' · فُحص ' + Number(item.scanned || 0) +
        ' · حُفظ ' + Number(item.stored || 0) + ' · مؤكد ' + Number(item.qualified || 0) +
        (item.last_error ? '\nالخطأ: ' + item.last_error : '')
      ).join('\n') : 'لا توجد حالة فحص محفوظة. افتح التطبيق المقترن لبدء إرسال الحالة.';
    }
    const sent = await sendTelegramMessage(env, chatId, reply, markup);
    await repository.finishTelegramUpdate(updateId, { status: 'sent', messageId: sent?.message_id ?? null });
    return response({ ok: true, status: 'SENT' });
  } catch (error) {
    await repository.finishTelegramUpdate(updateId, { status: error.definitive ? 'rejected' : 'uncertain', error: String(error.message ?? 'TELEGRAM_SEND_FAILED').slice(0, 180) });
    return response({ ok: false, error: error.definitive ? 'TELEGRAM_REJECTED' : 'TELEGRAM_RESULT_UNCERTAIN' }, 503);
  }
}

async function sha256Hex(value) {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(String(value)));
  return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, '0')).join('');
}

function formatTryMinor(value) {
  return new Intl.NumberFormat('tr-TR', { style: 'currency', currency: 'TRY', maximumFractionDigits: 2 }).format(Number(value) / 100);
}

function isQuietHours(settings, now = new Date()) {
  if (settings?.quietHoursEnabled !== true) return false;
  const parts = new Intl.DateTimeFormat('en-GB', { timeZone: 'Europe/Istanbul', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).formatToParts(now);
  const hour = Number(parts.find((part) => part.type === 'hour')?.value ?? 0);
  const minute = Number(parts.find((part) => part.type === 'minute')?.value ?? 0);
  const current = hour * 60 + minute;
  const parse = (value) => {
    if (typeof value !== 'string' || !/^(?:[01]\d|2[0-3]):[0-5]\d$/.test(value)) return null;
    const [h, m] = value.split(':').map(Number); return h * 60 + m;
  };
  const start = parse(settings.quietHoursStart); const end = parse(settings.quietHoursEnd);
  if (start == null || end == null || start === end) return false;
  return start < end ? current >= start && current < end : current >= start || current < end;
}

function productIdFromPath(pathname) {
  return String(pathname || '').match(/-p-(\d+)(?:$|\/)/i)?.[1] ?? '';
}

function isTrendyolHost(value) {
  try {
    const url = new URL(value);
    const host = url.hostname.toLowerCase();
    return url.protocol === 'https:' && !url.username && !url.password && (url.port === '' || url.port === '443') &&
      (host === 'www.trendyol.com' || host === 'trendyol.com');
  } catch { return false; }
}

async function handleVisibleTrendyolBatch(request, env, actor, repository) {
  if (actor.actorType !== 'device' || !actor.deviceId) return response({ ok: false, error: 'DEVICE_AUTH_REQUIRED' }, 403);
  const body = await readJson(request, 32 * 1024);
  const visibleManual = body.mode === 'visible_page_manual' && body.pageVisible === true;
  const scheduledBackground = body.mode === 'background_periodic' && body.pageVisible === false &&
    [15, 30, 60].includes(Number(body.backgroundIntervalMinutes));
  if (!visibleManual && !scheduledBackground) {
    return response({ ok: false, error: 'SUPPORTED_DEVICE_SCAN_MODE_REQUIRED' }, 400);
  }
  if (typeof body.sessionId !== 'string' || !/^[A-Za-z0-9-]{8,80}$/.test(body.sessionId)) return response({ ok: false, error: 'SCAN_SESSION_ID_INVALID' }, 400);
  if (typeof body.batchId !== 'string' || !/^[A-Za-z0-9-]{8,100}$/.test(body.batchId)) return response({ ok: false, error: 'SCAN_BATCH_ID_INVALID' }, 400);
  if (!isTrendyolHost(body.pageUrl)) return response({ ok: false, error: 'TRENDYOL_PAGE_REQUIRED' }, 400);
  if (!Array.isArray(body.items) || body.items.length < 1 || body.items.length > 10) return response({ ok: false, error: 'SCAN_BATCH_SIZE_INVALID' }, 400);
  const parsedPageUrl = new URL(body.pageUrl);
  const detailMatch = parsedPageUrl.pathname.match(/-p-(\d+)(?:$|\/)/i);
  if (detailMatch) {
    const detailId = detailMatch[1];
    const suppliedId = body.items.length === 1 ? String(body.items[0]?.listingId ?? '').trim() : '';
    if (body.items.length !== 1 || suppliedId !== detailId) {
      return response({ ok: false, error: 'PRODUCT_DETAIL_PAGE_REQUIRES_EXACTLY_ITS_OWN_PRODUCT' }, 400);
    }
    let itemProductId = '';
    try {
      const rawItemUrl = typeof body.items[0]?.productUrl === 'string' ? body.items[0].productUrl : '';
      if (rawItemUrl && isTrendyolHost(rawItemUrl)) itemProductId = productIdFromPath(new URL(rawItemUrl).pathname);
    } catch { itemProductId = ''; }
    if (itemProductId !== detailId) {
      return response({ ok: false, error: 'PRODUCT_DETAIL_PAGE_ID_MISMATCH' }, 400);
    }
  }
  const store = await repository.get('trendyol');
  if (!store) return response({ ok: false, error: 'STORE_NOT_FOUND' }, 404);
  // Explicit authenticated visible-page requests are manual actions, not scheduled scans.
  // Scheduled readiness and the store's scheduled-monitor toggle must not block manual ingestion.
  // Background batches are still sourced only by the paired Android device; Cloudflare
  // never opens a retailer page itself.
  const payloadHash = await sha256Hex(JSON.stringify(body.items));
  const budget = await repository.reserveVisibleScanBatch({
    sessionId: body.sessionId, batchId: body.batchId, deviceId: actor.deviceId, storeId: 'trendyol',
    pageUrl: parsedPageUrl.origin + parsedPageUrl.pathname, productCount: body.items.length, payloadHash,
    createdAt: new Date().toISOString()
  });
  if (!budget.ok) return response({ ok: false, error: budget.error || 'SCAN_SESSION_BUDGET_EXCEEDED_OR_CONFLICT' }, 429);
  if (budget.duplicate) return response({ ok: true, sessionId: body.sessionId, duplicateBatch: true, stored: 0, qualified: 0, enqueued: 0 });
  const now = Date.now(); const rows = []; const deals = []; const rejected = []; const seenInBatch = new Set();
  for (let index = 0; index < body.items.length; index++) {
    const item = body.items[index]; const productUrl = typeof item?.productUrl === 'string' ? item.productUrl : '';
    if (!isTrendyolHost(productUrl) || !/-p-\d+/i.test(new URL(productUrl).pathname)) { rejected.push({ index, reason: 'PRODUCT_URL_INVALID' }); continue; }
    const parsedProductUrl = new URL(productUrl);
    const listingId = String(item.listingId ?? '').trim();
    if (!/^\d{1,24}$/.test(listingId) || !parsedProductUrl.pathname.match(new RegExp('-p-' + listingId + '(?:$|/)', 'i'))) { rejected.push({ index, reason: 'PRODUCT_ID_URL_MISMATCH' }); continue; }
    const observedAt = typeof item.observedAt === 'string' ? item.observedAt : ''; const observedMs = Date.parse(observedAt);
    if (!Number.isFinite(observedMs) || observedMs < now - 120000 || observedMs > now + 60000) { rejected.push({ index, reason: 'OBSERVATION_TIME_OUT_OF_RANGE' }); continue; }
    const referencePriceMinor = item.referencePriceMinor == null ? null : Number(item.referencePriceMinor);
    const advertisedDiscountPercent = item.advertisedDiscountPercent == null ? null : Number(item.advertisedDiscountPercent);
    if (referencePriceMinor != null && (!Number.isSafeInteger(referencePriceMinor) || referencePriceMinor <= Number(item.currentPriceMinor))) { rejected.push({ index, reason: 'REFERENCE_PRICE_INVALID' }); continue; }
    if (advertisedDiscountPercent != null && (!Number.isFinite(advertisedDiscountPercent) || advertisedDiscountPercent < 1 || advertisedDiscountPercent > 100)) { rejected.push({ index, reason: 'DISCOUNT_BADGE_INVALID' }); continue; }
    const identity = {
      listingId, title: sanitizeTrendyolProductTitle(item.title, parsedProductUrl),
      currentPriceMinor: Number(item.currentPriceMinor), currency: item.currency,
      sellerKey: String(item.sellerKey ?? '').slice(0, 100), variantKey: String(item.variantKey ?? '').slice(0, 100),
      condition: String(item.condition ?? '').slice(0, 32), priceBasis: String(item.priceBasis ?? '').slice(0, 48),
      priceContextText: String(item.priceContextText ?? '').slice(0, 240),
      priceLabelContextText: String(item.priceLabelContextText ?? '').slice(0, 180),
      imageUrl: item.imageUrl == null ? null : String(item.imageUrl).slice(0, 2048),
    };
    const validation = validatePriceEvidence(identity);
    if (!validation.ok) { rejected.push({ index, reason: validation.errors.join(',') }); continue; }
    const dedupe = listingId + '|' + identity.sellerKey + '|' + identity.variantKey + '|' + identity.condition;
    if (seenInBatch.has(dedupe)) { rejected.push({ index, reason: 'DUPLICATE_LISTING_IN_BATCH' }); continue; }
    seenInBatch.add(dedupe);
    const evidence = { ...identity, storeId: 'trendyol', referencePriceMinor, advertisedDiscountPercent,
      pageUrl: parsedPageUrl.origin + parsedPageUrl.pathname, productUrl: parsedProductUrl.href.split('#')[0], observedAt: new Date(observedMs).toISOString() };
    let qualification = { qualified: false, status: 'UNKNOWN', reason: 'PRICE_PAIR_MISSING' };
    if (store.settings.monitorMode !== 'price_history_drop' && referencePriceMinor != null) qualification = evaluateAdvertisedDiscount({
      currentPriceMinor: identity.currentPriceMinor, referencePriceMinor, advertisedDiscountPercent, currency: identity.currency,
    }, { minimumDiscountPercent: normalizeMinimumDiscountPercent(store.settings.minimumDiscountPercent ?? 70),
      discountEvidence: store.settings.discountEvidence ?? 'price_pair_and_badge',
      badgeTolerancePercent: Number(store.settings.badgeTolerancePercent ?? 1) });
    const listingKey = canonicalListingKey({ storeId: 'trendyol', listingId, sellerKey: identity.sellerKey,
      variantKey: identity.variantKey, condition: identity.condition, currency: identity.currency, priceBasis: identity.priceBasis });
    const parserVersion = 'trend2-visible-dom-0.1.0';
    // Persist the validated image URL for the Android personal library, history and notifications.
    // The app loads the image lazily; this does not download it during scanning.
    const imageUrl = safeTrendyolImageUrl(identity.imageUrl);
    // Store only the validated URL in observation evidence as well as listings.image_url.
    // This allows older personal-history rows to recover their thumbnail after a later scan.
    evidence.imageUrl = imageUrl;
    const evidenceHash = await sha256Hex(JSON.stringify(evidence));
    const observationId = await sha256Hex(body.sessionId + '|' + listingKey + '|' + evidence.observedAt + '|' + identity.currentPriceMinor);
    rows.push({ listingKey, storeId: 'trendyol', listingId, sellerKey: identity.sellerKey, variantKey: identity.variantKey,
      condition: identity.condition, currency: identity.currency, priceBasis: identity.priceBasis, title: identity.title,
      productUrl: evidence.productUrl, imageUrl, observedAt: evidence.observedAt, parserVersion, evidenceHash, observationId,
      currentPriceMinor: identity.currentPriceMinor, confirmed: true, evidence });
    if (qualification.qualified) deals.push({ listingKey, observationId, evidence, qualification, alertType: 'ADVERTISED_DISCOUNT' });
  }
  if (rows.length && store.settings.monitorMode === 'price_history_drop') {
    const historyDays = Math.max(1, Math.min(3650, Number(store.settings.historyDays ?? 90)));
    const history = await repository.getPriceHistoryForListings(
      rows.map((row) => row.listingKey), new Date(now - historyDays * 86400000).toISOString()
    );
    for (const row of rows) {
      const current = {
        storeId: row.storeId, listingId: row.listingId, sellerKey: row.sellerKey, variantKey: row.variantKey,
        condition: row.condition, currency: row.currency, priceBasis: row.priceBasis,
        priceMinor: row.currentPriceMinor, observedAt: Date.parse(row.observedAt), confirmed: true,
      };
      const qualification = evaluatePriceDrop(current, history, {
        historyDays, baselinePolicy: store.settings.baselinePolicy ?? 'highest_confirmed_in_window',
        minimumDropPercent: Number(store.settings.minimumDropPercent ?? 5),
        minimumDropAmountMinor: Number(store.settings.minimumDropAmountMinor ?? 1000),
      });
      if (qualification.qualified) deals.push({ listingKey: row.listingKey, observationId: row.observationId, evidence: row.evidence, qualification, alertType: 'PRICE_DROP' });
    }
  }
  const parseDiagnostics = body.parseDiagnostics && typeof body.parseDiagnostics === 'object' ? {
    cardNotFound: Math.max(0, Math.min(1000, Number(body.parseDiagnostics.cardNotFound) || 0)),
    priceNotFound: Math.max(0, Math.min(1000, Number(body.parseDiagnostics.priceNotFound) || 0)),
    otherRejected: Math.max(0, Math.min(1000, Number(body.parseDiagnostics.otherRejected) || 0)),
    discountUnknown: Math.max(0, Math.min(1000, Number(body.parseDiagnostics.discountUnknown) || 0)),
  } : null;
  if (!rows.length) {
    const completed = await repository.markVisibleScanBatchCompleted({ sessionId: body.sessionId, batchId: body.batchId, deviceId: actor.deviceId, payloadHash });
    if (!completed.ok) return response({ ok: false, error: completed.error }, 500);
    await repository.recordEvent({ actorId: actor.userId, component: 'scanner', eventType: 'trendyol.visible_batch.no_products_saved',
      details: { sessionId: body.sessionId, received: body.items.length, extractedCount: Number(body.extractedCount) || 0,
        stored: 0, qualified: 0, rejected: rejected.slice(0, 25), parseDiagnostics } });
    return response({ ok: true, received: body.items.length, stored: 0, qualified: 0, enqueued: 0, rejected, parseDiagnostics });
  }
  const persisted = await repository.persistScannedObservations(rows, actor.userId);
  if (!persisted.ok) return response({ ok: false, error: persisted.error || 'SCAN_PERSIST_FAILED' }, 500);
  const quiet = isQuietHours(store.settings); let enqueued = 0; let queuePending = 0; let suppressed = 0; let cycleSuppressed = 0;
  const dealByListingKey = new Map(deals.map((deal) => [deal.listingKey, deal]));
  const cycleDecisions = new Map();
  const supportsAlertCycles = typeof repository.observeAlertCycle === 'function';
  for (const row of rows) {
    const candidate = dealByListingKey.get(row.listingKey);
    const notificationsEnabled = store.settings.notificationsEnabled !== false && !quiet;
    const decision = supportsAlertCycles
      ? await repository.observeAlertCycle({
          ownerTelegramId: actor.userId,
          listingKey: row.listingKey,
          priceMinor: row.currentPriceMinor,
          observedAt: row.observedAt,
          qualifying: Boolean(candidate && notificationsEnabled),
          rearmRisePercent: Number(store.settings.alertRearmRisePercent ?? 2),
          repeatDropPercent: Number(store.settings.alertRepeatDropPercent ?? 2),
        })
      : { action: candidate && notificationsEnabled ? 'send' : 'ignore', cycleNumber: 1 };
    cycleDecisions.set(row.listingKey, decision);
  }
  if (store.settings.notificationsEnabled !== false) {
    for (const deal of deals) {
      const decision = cycleDecisions.get(deal.listingKey);
      if (quiet) { suppressed++; continue; }
      if (decision?.action !== 'send') { cycleSuppressed++; continue; }
      const evidence = deal.evidence;
      const isPriceDrop = deal.alertType === 'PRICE_DROP';
      const percent = Math.floor(isPriceDrop ? deal.qualification.percentDrop : (deal.qualification.thresholdPercent ?? deal.qualification.calculatedDiscountPercent));
      const referencePriceMinor = isPriceDrop ? deal.qualification.baselinePriceMinor : evidence.referencePriceMinor;
      const cycleNumber = decision.cycleNumber ?? 1;
      const fingerprint = await sha256Hex(['trend2-alert-cycle', actor.userId, deal.listingKey, cycleNumber].join('|'));
      const chatId = String(env.TELEGRAM_CHAT_ID || actor.userId || '');
      const payload = { chatId, title: evidence.title, storeName: 'Trendyol',
        alertType: deal.alertType, alertCycleNumber: cycleNumber,
        currentPrice: formatTryMinor(evidence.currentPriceMinor), previousPrice: formatTryMinor(referencePriceMinor),
        discountPercent: isPriceDrop ? null : percent,
        dropPercent: isPriceDrop ? percent : null,
        productUrl: evidence.productUrl,
        text: (cycleNumber > 1 ? '🔁 Trendyol — عودة انخفاض السعر ' : (isPriceDrop ? '📉 Trendyol — هبوط سعر مؤكد ' : '🔥 Trendyol — خصم مؤكد ')) + percent + '%\n' + evidence.title +
          '\nالسعر الحالي: ' + formatTryMinor(evidence.currentPriceMinor) +
          '\nالسعر المرجعي: ' + formatTryMinor(referencePriceMinor) + '\nتاريخ الاكتشاف: ' + evidence.observedAt + '\n' + evidence.productUrl };
      const queued = await enqueueQualifiedAlert(repository, env.DELIVERY_QUEUE, { eventId: 'trendyol_' + fingerprint,
        idempotencyKey: 'trendyol_' + fingerprint, listingKey: deal.listingKey, payload });
      if (queued.persisted && supportsAlertCycles && typeof repository.commitAlertCycle === 'function') {
        const committed = await repository.commitAlertCycle({ ownerTelegramId: actor.userId, listingKey: deal.listingKey,
          priceMinor: evidence.currentPriceMinor, cycleNumber, observedAt: evidence.observedAt,
          alertType: deal.alertType, referencePriceMinor });
        if (!committed.ok && typeof repository.recordEvent === 'function') await repository.recordEvent({ actorId: actor.userId, component: 'alerts', severity: 'error',
          eventType: 'alert.cycle.commit_failed', details: { listingKey: deal.listingKey, cycleNumber, error: committed.error } });
      }
      if (queued.queued) enqueued++; else if (queued.persisted) queuePending++;
    }
  } else suppressed = deals.length;
  await repository.recordEvent({ actorId: actor.userId, component: 'scanner', eventType: 'trendyol.visible_batch.persisted',
    details: { sessionId: body.sessionId, received: body.items.length, extractedCount: Number(body.extractedCount) || 0,
      stored: rows.length, observationsInserted: persisted.observationsInserted, qualified: deals.length, enqueued, queuePending,
      quietHoursSuppressed: suppressed, alertCycleSuppressed: cycleSuppressed, rejectedCount: rejected.length, parseDiagnostics,
      products: rows.slice(0, 2).map((row) => ({ listingKey: row.listingKey, title: String(row.title || '').slice(0, 72),
        imageUrl: row.imageUrl ? String(row.imageUrl).slice(0, 384) : null,
        currentPriceMinor: row.currentPriceMinor, referencePriceMinor: row.evidence?.referencePriceMinor ?? null,
        advertisedDiscountPercent: row.evidence?.advertisedDiscountPercent ?? null, currency: row.currency })) } });
  const completed = await repository.markVisibleScanBatchCompleted({ sessionId: body.sessionId, batchId: body.batchId, deviceId: actor.deviceId, payloadHash });
  if (!completed.ok) return response({ ok: false, error: completed.error }, 500);
  return response({ ok: true, sessionId: body.sessionId, received: body.items.length, stored: rows.length,
    observationsInserted: persisted.observationsInserted, confirmed: rows.length, qualified: deals.length,
    enqueued, queuePending, quietHoursSuppressed: suppressed, rejected });
}

export function createHandler({ repository, authorize }) {
  return async function handle(request, env = {}) {
    const url = new URL(request.url);
    if (url.pathname === '/telegram/webhook' && request.method === 'POST') return handleTelegramWebhook(request, env, repository);
    if (url.pathname === '/health' && request.method === 'GET') {
      const miniAppUrl = String(env.MINI_APP_URL ?? '').trim();
      let miniAppConfigured = false;
      try { const parsed = new URL(miniAppUrl); miniAppConfigured = parsed.protocol === 'https:' && !parsed.username && !parsed.password; } catch {}
      const databaseConfigured = Boolean(env.DB && repository);
      const telegramConfigured = Boolean(String(env.TELEGRAM_BOT_TOKEN ?? '').trim() && String(env.OWNER_TELEGRAM_IDS ?? '').split(',').some((id) => id.trim()));
      return response({
        status: databaseConfigured ? 'ok' : 'degraded',
        service: 'trend2-next-api',
        version: '0.1.0',
        databaseConfigured,
        telegramConfigured,
        miniAppConfigured,
        scannerConfigured: false,
        scannerStatus: 'ANDROID_VISIBLE_PAGE_ONLY',
        androidVisiblePageScanner: true,
        capabilities: {
          storeSettings: databaseConfigured,
          searchLinks: databaseConfigured,
          devicePairing: databaseConfigured && telegramConfigured,
          encryptedBackup: databaseConfigured,
          androidVisiblePageScanner: true,
          scannerRunner: false,
          imageWorker: false
        },
        timestamp: new Date().toISOString()
      });
    }
    if (url.pathname === '/app-updates/android/stable' && request.method === 'GET') {
      const versionCode = Number(env.ANDROID_UPDATE_VERSION_CODE);
      const versionName = String(env.ANDROID_UPDATE_VERSION_NAME ?? '').trim();
      const apkUrl = String(env.ANDROID_UPDATE_APK_URL ?? '').trim();
      const sha256 = String(env.ANDROID_UPDATE_SHA256 ?? '').trim().toLowerCase();
      const packageName = String(env.ANDROID_UPDATE_PACKAGE_NAME ?? 'com.trend2.app').trim();
      const minSupportedVersionCode = Number(env.ANDROID_UPDATE_MIN_SUPPORTED_VERSION_CODE ?? 1);
      if (!Number.isSafeInteger(versionCode) || versionCode < 2 || !versionName || !apkUrl || !/^[a-f0-9]{64}$/.test(sha256)) {
        return response({ ok: false, error: 'UPDATE_NOT_PUBLISHED' }, 404);
      }
      let parsedApkUrl;
      try { parsedApkUrl = new URL(apkUrl); } catch { return response({ ok: false, error: 'UPDATE_MANIFEST_INVALID' }, 503); }
      if (parsedApkUrl.protocol !== 'https:' || parsedApkUrl.username || parsedApkUrl.password ||
          packageName !== 'com.trend2.app' || !Number.isSafeInteger(minSupportedVersionCode) ||
          minSupportedVersionCode < 1 || minSupportedVersionCode > versionCode || versionName.length > 40) {
        return response({ ok: false, error: 'UPDATE_MANIFEST_INVALID' }, 503);
      }
      return response({
        packageName, versionCode, versionName, apkUrl, sha256,
        minSupportedVersionCode,
        mandatory: String(env.ANDROID_UPDATE_MANDATORY ?? 'false').toLowerCase() === 'true',
        releaseNotes: String(env.ANDROID_UPDATE_RELEASE_NOTES ?? '').slice(0, 2000)
      });
    }
    if (!url.pathname.startsWith('/api/v1/')) {
      if (env.ASSETS) return secureAssetResponse(await env.ASSETS.fetch(request));
      return new Response('Trend2 Next API. Mini App assets are not bound.', { status: 404 });
    }
    const backupDownloadRoute = url.pathname.match(/^\/api\/v1\/backup\/downloads\/([0-9a-f-]{36})\/([0-9a-f]{64})$/i);
    if (backupDownloadRoute && request.method === 'GET') {
      try {
        const file = await repository.getTemporaryBackupDownload(backupDownloadRoute[1], backupDownloadRoute[2].toLowerCase());
        if (!file) return new Response('Not found', { status: 404, headers: { 'cache-control': 'no-store' } });
        return new Response(file.content, { status: 200, headers: {
          'content-type': 'application/vnd.trend2.backup',
          'content-disposition': 'attachment; filename="' + file.fileName + '"',
          'content-length': String(new TextEncoder().encode(file.content).byteLength),
          'cache-control': 'private, no-store, max-age=0',
          'access-control-allow-origin': 'https://web.telegram.org',
          'access-control-expose-headers': 'Content-Disposition, Content-Length',
          'x-content-type-options': 'nosniff',
          'cross-origin-resource-policy': 'cross-origin',
        } });
      } catch { return new Response('Not found', { status: 404, headers: { 'cache-control': 'no-store' } }); }
    }
    if (url.pathname === '/api/v1/devices/enroll' && request.method === 'POST') {
      try { const body = await readJson(request); const result = await repository.redeemPairCode(body.code, body.deviceName); return result.ok ? response(result, 201) : response(result, 400); }
      catch (error) { return response({ ok: false, error: error.message }, 400); }
    }
    const actor = await authorize(request, env);
    if (!actor?.ok) return response({ ok: false, error: 'UNAUTHORIZED', reason: actor?.reason ?? 'AUTH_REQUIRED' }, 401);
    try {
      if (url.pathname === '/api/v1/devices/pair-codes' && request.method === 'POST') {
        const pair = await repository.createPairCode(actor.userId);
        return response({ ok: true, ...pair }, 201);
      }
      if (url.pathname === '/api/v1/devices' && request.method === 'GET') {
        return response({ ok: true, devices: await repository.listDevices(actor.userId) });
      }
      const devicePreferencesOwnerRoute = url.pathname.match(/^\/api\/v1\/devices\/([0-9a-f-]{36})\/preferences$/i);
      if (devicePreferencesOwnerRoute) {
        const deviceId = devicePreferencesOwnerRoute[1];
        if (request.method === 'GET') {
          const preferences = await repository.getDevicePreferencesForOwner(actor.userId, deviceId);
          return preferences ? response({ ok: true, devicePreferences: preferences }) : response({ ok: false, error: 'DEVICE_NOT_FOUND' }, 404);
        }
        if (request.method === 'PUT') {
          const body = await readJson(request);
          const result = await repository.updateDevicePreferencesForOwner(actor.userId, deviceId, body.preferences, Number(body.expectedRevision));
          if (result.ok) await repository.recordEvent({ actorId: actor.userId, component: 'device', eventType: 'device.preferences.updated', details: { deviceId, revision: result.devicePreferences.revision } });
          return result.ok ? response(result) : response(result, result.status ?? 400);
        }
      }
      if (url.pathname === '/api/v1/device/preferences') {
        if (actor.actorType !== 'device' || !actor.deviceId) return response({ ok: false, error: 'DEVICE_AUTH_REQUIRED' }, 403);
        if (request.method === 'GET') {
          const devicePreferences = await repository.getDevicePreferences(actor.deviceId);
          return devicePreferences ? response({ ok: true, devicePreferences }) : response({ ok: false, error: 'DEVICE_NOT_FOUND' }, 404);
        }
        if (request.method === 'PUT') {
          const body = await readJson(request);
          const result = await repository.updateDevicePreferences(actor.deviceId, body.preferences, Number(body.expectedRevision));
          if (result.ok) await repository.recordEvent({ actorId: actor.userId, component: 'device', eventType: 'device.preferences.updated', details: { deviceId: actor.deviceId, revision: result.devicePreferences.revision } });
          return result.ok ? response(result) : response(result, result.status ?? 400);
        }
      }
      if (url.pathname === '/api/v1/device/link-cursor' || url.pathname === '/api/v1/device/link-cursor/advance') {
        if (actor.actorType !== 'device' || !actor.deviceId) return response({ ok: false, error: 'DEVICE_AUTH_REQUIRED' }, 403);
        const advance = url.pathname.endsWith('/advance');
        const body = advance ? await readJson(request) : null;
        const storeId = advance ? body.storeId : url.searchParams.get('storeId');
        const currentUrl = typeof body?.currentUrl === 'string' ? body.currentUrl.slice(0,2048) : null;
        const cursor = advance
          ? await repository.advanceDeviceLinkCursor(actor.deviceId, storeId, currentUrl)
          : await repository.getDeviceLinkCursor(actor.deviceId, storeId);
        return cursor.ok ? response({ ok: true, cursor }) : response(cursor, cursor.error === 'STORE_NOT_FOUND' ? 404 : 400);
      }
      if (url.pathname === '/api/v1/device/scan/commands' && request.method === 'GET') {
        if (actor.actorType !== 'device' || !actor.deviceId) return response({ ok: false, error: 'DEVICE_AUTH_REQUIRED' }, 403);
        const command = await repository.claimDeviceScanCommand(actor.deviceId);
        return response({ ok: true, command: command ?? null });
      }
      const deviceCommandAck = url.pathname.match(/^\/api\/v1\/device\/scan\/commands\/([0-9a-f-]{36})\/ack$/i);
      if (deviceCommandAck && request.method === 'POST') {
        if (actor.actorType !== 'device' || !actor.deviceId) return response({ ok: false, error: 'DEVICE_AUTH_REQUIRED' }, 403);
        const body = await readJson(request, 4096);
        const result = await repository.acknowledgeDeviceScanCommand(actor.deviceId, deviceCommandAck[1], body.status, body.details ?? {});
        if (result.ok) await repository.recordEvent({ actorId: actor.userId, component: 'device_scan', eventType: 'device.scan.command.ack', details: { commandId: deviceCommandAck[1], status: body.status } });
        return result.ok ? response(result) : response(result, 409);
      }
      if (url.pathname === '/api/v1/device/scan/status' && request.method === 'POST') {
        if (actor.actorType !== 'device' || !actor.deviceId) return response({ ok: false, error: 'DEVICE_AUTH_REQUIRED' }, 403);
        const body = await readJson(request, 4096);
        const result = await repository.updateDeviceScanStatus(actor.deviceId, actor.userId, body);
        if (result.ok) await repository.recordEvent({ actorId: actor.userId, component: 'device_scan', eventType: 'device.scan.status.updated',
          details: { storeId: 'trendyol', state: body.state, scanned: Number(body.scanned ?? 0),
            extracted: Number(body.diagnostics?.extracted ?? 0), stored: Number(body.stored ?? 0),
            qualified: Number(body.qualified ?? 0), diagnostics: body.diagnostics ?? {} } });
        return result.ok ? response(result) : response(result, 400);
      }
      if (url.pathname === '/api/v1/device/background/commands' && request.method === 'GET') {
        if (actor.actorType !== 'device' || !actor.deviceId) return response({ ok: false, error: 'DEVICE_AUTH_REQUIRED' }, 403);
        const command = await repository.claimDeviceBackgroundCommand(actor.deviceId);
        return response({ ok: true, command: command ?? null });
      }
      const backgroundCommandAck = url.pathname.match(/^\/api\/v1\/device\/background\/commands\/([0-9a-f-]{36})\/ack$/i);
      if (backgroundCommandAck && request.method === 'POST') {
        if (actor.actorType !== 'device' || !actor.deviceId) return response({ ok: false, error: 'DEVICE_AUTH_REQUIRED' }, 403);
        const body = await readJson(request, 4096);
        const result = await repository.acknowledgeDeviceBackgroundCommand(actor.deviceId, backgroundCommandAck[1], body.status, body.details ?? {});
        if (result.ok) await repository.recordEvent({ actorId: actor.userId, component: 'background_search', eventType: 'device.background.command.ack',
          details: { commandId: backgroundCommandAck[1], status: body.status, action: result.command.action } });
        return result.ok ? response(result) : response(result, 409);
      }
      if (url.pathname === '/api/v1/device/background/status' && request.method === 'POST') {
        if (actor.actorType !== 'device' || !actor.deviceId) return response({ ok: false, error: 'DEVICE_AUTH_REQUIRED' }, 403);
        const body = await readJson(request, 4096);
        const result = await repository.updateDeviceBackgroundStatus(actor.deviceId, actor.userId, body);
        if (result.ok) await repository.recordEvent({ actorId: actor.userId, component: 'background_search', eventType: 'device.background.status.updated',
          details: { state: body.state, enabled: body.enabled === true, intervalMinutes: Number(body.intervalMinutes ?? 30), lastError: body.lastError ?? null } });
        return result.ok ? response(result) : response(result, 400);
      }
      if (url.pathname === '/api/v1/device-scan/commands' && request.method === 'POST') {
        if (actor.actorType !== 'owner') return response({ ok: false, error: 'OWNER_AUTH_REQUIRED' }, 403);
        const body = await readJson(request, 4_096);
        const action = String(body.action ?? '');
        const storeId = String(body.storeId ?? 'trendyol');
        if (!['scan_start','scan_pause','scan_resume','scan_stop','link_next'].includes(action)) {
          return response({ ok: false, error: 'DEVICE_COMMAND_ACTION_INVALID' }, 400);
        }
        if (action !== 'link_next' && storeId !== 'trendyol') {
          return response({ ok: false, error: 'ANDROID_SCANNER_TRENDYOL_ONLY' }, 400);
        }
        const queued = await repository.enqueueDeviceScanCommand(actor.userId, action, storeId);
        if (!queued.ok) {
          const status = queued.error === 'DEVICE_COMMAND_PENDING' ? 409 :
            queued.error === 'DEVICE_NOT_ONLINE' ? 409 :
            queued.error === 'STORE_NOT_FOUND' ? 404 : 400;
          return response(queued, status);
        }
        await repository.recordEvent({ actorId: actor.userId, component: 'device_scan', eventType: 'device.scan.command.queued',
          details: { action, storeId, deviceId: queued.commands?.[0]?.deviceId ?? null } });
        return response({ ok: true, status: 'QUEUED_TO_DEVICE', action, storeId, command: queued.commands?.[0] ?? null }, 202);
      }
      if (url.pathname === '/api/v1/scan/status' && request.method === 'GET') {
        if (actor.actorType !== 'owner') return response({ ok: false, error: 'OWNER_AUTH_REQUIRED' }, 403);
        return response({ ok: true, statuses: await repository.listDeviceScanStatuses(actor.userId) });
      }
      if (url.pathname === '/api/v1/background/status' && request.method === 'GET') {
        if (actor.actorType !== 'owner') return response({ ok: false, error: 'OWNER_AUTH_REQUIRED' }, 403);
        return response({ ok: true, statuses: await repository.listDeviceBackgroundStatuses(actor.userId) });
      }
      const revokeDeviceRoute = url.pathname.match(/^\/api\/v1\/devices\/([0-9a-f-]{36})$/i);
      if (revokeDeviceRoute && request.method === 'DELETE') {
        const revoked = await repository.revokeDevice(actor.userId, revokeDeviceRoute[1]);
        return revoked ? response({ ok: true, status: 'REVOKED' }) : response({ ok: false, error: 'DEVICE_NOT_FOUND' }, 404);
      }
      if (url.pathname === '/api/v1/stores' && request.method === 'GET') {
        return response({ ok: true, stores: await repository.list(url.searchParams.get('includeArchived') === '1') });
      }
      if (url.pathname === '/api/v1/stores' && request.method === 'POST') {
        const body = await readJson(request);
        const result = await repository.addCustomProfile(body);
        return result.ok ? response(result, 201) : response(result, 400);
      }
      const storeRoute = url.pathname.match(/^\/api\/v1\/stores\/([a-z][a-z0-9_]{2,39})(?:\/(settings|restore))?$/);
      if (storeRoute) {
        const [, storeId, subroute] = storeRoute;
        if (request.method === 'GET' && !subroute) {
          const profile = await repository.get(storeId);
          return profile ? response({ ok: true, profile }) : response({ ok: false, error: 'STORE_NOT_FOUND' }, 404);
        }
        if (request.method === 'PUT' && subroute === 'settings') {
          const body = await readJson(request);
          const headerVersion = request.headers.get('if-match');
          const expectedVersion = Number(body.expectedVersion ?? (headerVersion ? headerVersion.replaceAll('"', '') : NaN));
          if (!Number.isInteger(expectedVersion) || expectedVersion < 1) return response({ ok: false, error: 'EXPECTED_VERSION_REQUIRED' }, 428);
          if (!body.settings || typeof body.settings !== 'object' || Array.isArray(body.settings)) return response({ ok: false, error: 'SETTINGS_OBJECT_REQUIRED' }, 400);
          const result = await repository.updateSettings(storeId, body.settings, expectedVersion);
          if (result.ok) await repository.recordEvent({ actorId: actor.userId, component: 'settings', eventType: 'store.settings.updated', details: { storeId, version: result.profile.settingsVersion } });
          return result.ok ? response(result) : response(result, result.status ?? 400);
        }
        if (request.method === 'DELETE' && !subroute) {
          const ok = await repository.archive(storeId);
          if (ok) await repository.recordEvent({ actorId: actor.userId, component: 'stores', eventType: 'store.archived', details: { storeId } });
          return ok ? response({ ok: true, status: 'ARCHIVED' }) : response({ ok: false, error: 'STORE_NOT_FOUND' }, 404);
        }
        if (request.method === 'POST' && subroute === 'restore') {
          const ok = await repository.restore(storeId);
          if (ok) await repository.recordEvent({ actorId: actor.userId, component: 'stores', eventType: 'store.restored', details: { storeId } });
          return ok ? response({ ok: true, status: 'RESTORED_DISABLED' }) : response({ ok: false, error: 'STORE_NOT_FOUND' }, 404);
        }
      }
      const linkListRoute = url.pathname.match(/^\/api\/v1\/stores\/([a-z][a-z0-9_]{2,39})\/links$/);
      if (linkListRoute) {
        const [, storeId] = linkListRoute;
        if (request.method === 'GET') return response({ ok: true, links: await repository.getLinks(storeId) });
        if (request.method === 'POST') {
          const body = await readJson(request);
          const result = await repository.addLink({ storeId, url: body.url, label: body.label });
          if (result.ok) await repository.recordEvent({ actorId: actor.userId, component: 'links', eventType: 'link.added', details: { storeId, linkId: result.link.linkId } });
          return result.ok ? response(result, 201) : response(result, 400);
        }
      }
      if (url.pathname === '/api/v1/scans/trendyol/batches' && request.method === 'POST') {
        return handleVisibleTrendyolBatch(request, env, actor, repository);
      }
      if (url.pathname === '/api/v1/dashboard/summary' && request.method === 'GET') {
        return response({ ok: true, summary: await repository.dashboardSummary() });
      }
      if (url.pathname === '/api/v1/my-products' && request.method === 'GET') {
        const storeId = url.searchParams.get('storeId');
        if (storeId && !/^[a-z][a-z0-9_]{2,39}$/.test(storeId)) return response({ ok: false, error: 'INVALID_STORE_ID' }, 400);
        const status = url.searchParams.get('status') || 'active';
        if (!['active','archived','all'].includes(status)) return response({ ok: false, error: 'PERSONAL_LISTING_STATUS_INVALID' }, 400);
        const favoriteRaw = url.searchParams.get('favorite');
        if (favoriteRaw != null && !['true','false'].includes(favoriteRaw)) return response({ ok: false, error: 'PERSONAL_LISTING_FAVORITE_INVALID' }, 400);
        const favorite = favoriteRaw == null ? null : favoriteRaw === 'true';
        const discoveredAfterRaw = url.searchParams.get('discoveredAfter');
        let discoveredAfter = null;
        if (discoveredAfterRaw != null) {
          const discoveredAfterMs = Date.parse(discoveredAfterRaw);
          if (!Number.isFinite(discoveredAfterMs)) {
            return response({ ok: false, error: 'PERSONAL_LISTING_DISCOVERY_DATE_INVALID' }, 400);
          }
          discoveredAfter = new Date(discoveredAfterMs).toISOString();
        }
        // Preserve the original options contract for every non-new-products request.
        // The optional discovery cutoff is attached only when the caller explicitly uses it.
        const options = { storeId, status, favorite, limit: url.searchParams.get('limit') };
        if (discoveredAfter != null) options.discoveredAfter = discoveredAfter;
        if (url.searchParams.has('cursor')) options.cursor = url.searchParams.get('cursor');
        let listings;
        try { listings = await repository.listPersonalListings(actor.userId, options); }
        catch (error) {
          const message = String(error?.message ?? error);
          if (message.includes('PERSONAL_LISTING_CURSOR_INVALID')) {
            return response({ ok: false, error: 'PERSONAL_LISTING_CURSOR_INVALID' }, 400);
          }
          if (message.includes('PERSONAL_LISTING_DISCOVERY_DATE_INVALID')) {
            return response({ ok: false, error: 'PERSONAL_LISTING_DISCOVERY_DATE_INVALID' }, 400);
          }
          throw error;
        }
        return response({ ok: true, listings, nextCursor: listings.nextCursor ?? null, generatedAt: new Date().toISOString() });
      }
      const personalHistoryRoute = url.pathname.match(/^\/api\/v1\/my-products\/([^/]+)\/history$/);
      if (personalHistoryRoute && request.method === 'GET') {
        let listingKey;
        try { listingKey = decodeURIComponent(personalHistoryRoute[1]); } catch { return response({ ok: false, error: 'LISTING_KEY_INVALID' }, 400); }
        if (listingKey.length > 1024) return response({ ok: false, error: 'LISTING_KEY_INVALID' }, 400);
        const historyOptions = { days: url.searchParams.get('days'), limit: url.searchParams.get('limit') };
        if (url.searchParams.has('cursor')) historyOptions.cursor = url.searchParams.get('cursor');
        let history;
        try { history = await repository.getPersonalPriceHistory(actor.userId, listingKey, historyOptions); }
        catch (error) {
          if (String(error?.message ?? error).includes('PERSONAL_HISTORY_CURSOR_INVALID')) {
            return response({ ok: false, error: 'PERSONAL_HISTORY_CURSOR_INVALID' }, 400);
          }
          throw error;
        }
        return history == null ? response({ ok: false, error: 'PERSONAL_LISTING_NOT_FOUND' }, 404)
          : response({ ok: true, history, nextCursor: history.nextCursor ?? null });
      }
      const personalProductRoute = url.pathname.match(/^\/api\/v1\/my-products\/([^/]+)$/);
      if (personalProductRoute && request.method === 'PATCH') {
        let listingKey;
        try { listingKey = decodeURIComponent(personalProductRoute[1]); } catch { return response({ ok: false, error: 'LISTING_KEY_INVALID' }, 400); }
        if (listingKey.length > 1024) return response({ ok: false, error: 'LISTING_KEY_INVALID' }, 400);
        const body = await readJson(request, 4096);
        const result = await repository.updatePersonalListing(actor.userId, listingKey, body);
        if (!result.ok) return response(result, result.error === 'PERSONAL_LISTING_NOT_FOUND' ? 404 : 400);
        await repository.recordEvent({ actorId: actor.userId, component: 'personal-products', eventType: 'personal_listing.updated',
          details: { listingKey, patch: Object.keys(body) } });
        return response(result);
      }
      if (url.pathname === '/api/v1/listings' && request.method === 'GET') {
        const storeId = url.searchParams.get('storeId');
        if (storeId && !/^[a-z][a-z0-9_]{2,39}$/.test(storeId)) return response({ ok: false, error: 'INVALID_STORE_ID' }, 400);
        return response({ ok: true, listings: await repository.listListings({ storeId, limit: url.searchParams.get('limit') }) });
      }
      if (url.pathname === '/api/v1/events' && request.method === 'GET') {
        return response({ ok: true, events: await repository.listEvents({ actorId: actor.userId, limit: url.searchParams.get('limit') }) });
      }
      if (url.pathname === '/api/v1/backup/downloads' && request.method === 'POST') {
        const body = await readJson(request, 7_500_000);
        if (!validEncryptedBackupEnvelope(body.envelope)) return response({ ok: false, error: 'BACKUP_ENVELOPE_INVALID' }, 400);
        const fileName = 'Trend2-Next-' + new Date().toISOString().slice(0, 10) + '.trend2backup';
        const created = await repository.createTemporaryBackupDownload(actor.userId, fileName, JSON.stringify(body.envelope));
        if (!created.ok) return response(created, 429);
        await repository.recordEvent({ actorId: actor.userId, component: 'backup', eventType: 'backup.download.prepared', details: { downloadId: created.downloadId, expiresAt: created.expiresAt } });
        return response({ ok: true, fileName: created.fileName, expiresAt: created.expiresAt,
          url: url.origin + '/api/v1/backup/downloads/' + created.downloadId + '/' + created.token }, 201);
      }
      if (url.pathname === '/api/v1/backup/export' && request.method === 'GET') {
        const backup = await repository.createBackupSnapshot(actor.userId);
        return response({ ok: true, backup });
      }
      if (url.pathname === '/api/v1/backup/restore' && request.method === 'POST') {
        const body = await readJson(request, 4 * 1024 * 1024);
        const result = await repository.restoreBackupSnapshot(body.backup);
        if (!result.ok) return response(result, 400);
        await repository.recordEvent({ actorId: actor.userId, component: 'backup', eventType: 'backup.restored', details: result.restored });
        return response(result);
      }
      const deleteLinkRoute = url.pathname.match(/^\/api\/v1\/links\/([A-Za-z0-9_-]{6,80})$/);
      if (deleteLinkRoute && request.method === 'DELETE') {
        const deleted = await repository.deleteLink(deleteLinkRoute[1]);
        if (deleted) await repository.recordEvent({ actorId: actor.userId, component: 'links', eventType: 'link.deleted', details: { linkId: deleteLinkRoute[1] } });
        return deleted ? response({ ok: true, status: 'DELETED' }) : response({ ok: false, error: 'LINK_NOT_FOUND' }, 404);
      }
      if (deleteLinkRoute && request.method === 'PATCH') {
        const body = await readJson(request);
        const updated = await repository.setLinkEnabled(deleteLinkRoute[1], body.enabled);
        if (updated.ok) await repository.recordEvent({ actorId: actor.userId, component: 'links', eventType: body.enabled ? 'link.enabled' : 'link.disabled', details: { linkId: deleteLinkRoute[1] } });
        return updated.ok ? response({ ok: true, status: body.enabled ? 'ENABLED' : 'DISABLED' }) : response(updated, 404);
      }
      const reorderRoute = url.pathname.match(/^\/api\/v1\/stores\/([a-z][a-z0-9_]{2,39})\/links\/order$/);
      if (reorderRoute && request.method === 'PUT') {
        const body = await readJson(request);
        const result = await repository.reorderLinks(reorderRoute[1], body.linkIds);
        if (result.ok) await repository.recordEvent({ actorId: actor.userId, component: 'links', eventType: 'links.reordered', details: { storeId: reorderRoute[1], count: result.links.length } });
        return result.ok ? response(result) : response(result, 400);
      }
      if (url.pathname === '/api/v1/commands' && request.method === 'POST') {
        const body = await readJson(request);
        if (!body || !['scan_start', 'scan_pause', 'scan_stop'].includes(body.action)) return response({ ok: false, error: 'ACTION_NOT_SUPPORTED' }, 400);
        const store = body.storeId ? await repository.get(body.storeId) : null;
        if (!store) return response({ ok: false, error: 'STORE_NOT_FOUND' }, 404);
        if (body.action === 'scan_start' && (store.readiness !== 'SCAN_READY' || !store.settings.enabled)) {
          return response({ ok: false, error: 'STORE_NOT_SCAN_READY', readiness: store.readiness }, 409);
        }
        // The existing queue consumer handles Telegram outbox events only. Never send a scan
        // command there until a separate, tested Scanner Runner consumer is deployed.
        return response({ ok: false, error: 'SCAN_RUNNER_NOT_IMPLEMENTED' }, 503);
      }
      return response({ ok: false, error: 'NOT_FOUND' }, 404);
    } catch (error) {
      const status = error.message === 'BODY_TOO_LARGE' ? 413 : error.message === 'INVALID_JSON' ? 400 : 500;
      return response({ ok: false, error: status === 500 ? 'INTERNAL_ERROR' : error.message }, status);
    }
  };
}

async function telegramAuthorizer(request, env, repository) {
  const initData = request.headers.get('x-telegram-init-data');
  if (initData) return verifyTelegramInitData(initData, env.TELEGRAM_BOT_TOKEN, env.OWNER_TELEGRAM_IDS);
  const authorization = request.headers.get('authorization') ?? '';
  const token = authorization.startsWith('Bearer ') ? authorization.slice(7) : '';
  return repository.authenticateDevice(token);
}

/** Persist first, then enqueue the event ID. A queue message never becomes the source of truth. */
export async function enqueueQualifiedAlert(repository, deliveryQueue, alert) {
  const result = await repository.enqueueOutbox(alert);
  if (!result.ok) return { ok: false, persisted: false, error: 'OUTBOX_INSERT_FAILED' };
  if (!result.duplicate && deliveryQueue) {
    try {
      await deliveryQueue.send({ eventId: alert.eventId });
      return { ok: true, persisted: true, queued: true, duplicate: false };
    } catch (error) {
      // Durable outbox row remains pending for an operator/reconciler; never report it sent.
      return { ok: false, persisted: true, queued: false, duplicate: false, error: `QUEUE_PUBLISH_FAILED:${String(error.message ?? 'unknown').slice(0, 100)}` };
    }
  }
  return { ok: true, persisted: true, queued: false, duplicate: result.duplicate };
}

function buildDeliveryContent(payload, fallbackChatId) {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) throw new Error('OUTBOX_PAYLOAD_INVALID');
  const chatId = String(payload.chatId ?? fallbackChatId ?? '').trim();
  if (!/^-?\d{1,30}$/.test(chatId)) throw new Error('TELEGRAM_CHAT_ID_INVALID');
  let text = typeof payload.text === 'string' ? payload.text.trim() : '';
  if (!text) {
    const lines = [];
    if (payload.title) lines.push(String(payload.title));
    if (payload.storeName) lines.push(`المتجر: ${payload.storeName}`);
    if (payload.currentPrice != null) lines.push(`السعر الحالي: ${payload.currentPrice}`);
    if (payload.previousPrice != null) lines.push(`السعر السابق: ${payload.previousPrice}`);
    if (payload.discountPercent != null) lines.push(`الخصم: ${payload.discountPercent}%`);
    if (payload.dropPercent != null) lines.push(`هبوط السعر: ${payload.dropPercent}%`);
    text = lines.join('\n');
  }
  if (!text || text.length > 3800) throw new Error('TELEGRAM_TEXT_INVALID');
  const result = { chat_id: chatId, text, disable_web_page_preview: true };
  let productUrl;
  try { productUrl = new URL(payload.productUrl); } catch { productUrl = null; }
  if (productUrl?.protocol === 'https:' && !productUrl.username && !productUrl.password) {
    result.reply_markup = { inline_keyboard: [[{ text: 'عرض المنتج', url: productUrl.toString() }]] };
  }
  return result;
}

export async function processDeliveryMessage(message, env, repository, fetcher = fetch) {
  const queueEvent = message?.body ?? message;
  const eventId = queueEvent?.eventId;
  if (typeof eventId !== 'string' || !eventId) {
    message?.ack?.();
    return { ok: false, state: 'rejected', error: 'EVENT_ID_REQUIRED' };
  }
  const workerId = crypto.randomUUID();
  const claimed = await repository.claimOutboxEvent(eventId, workerId, 45);
  if (!claimed.ok) {
    if (['OUTBOX_LEASE_ACTIVE', 'OUTBOX_RETRY_NOT_DUE'].includes(claimed.error)) {
      message?.retry?.({ delaySeconds: Math.max(1, Math.min(86_400, claimed.retryAfter ?? 30)) });
      return { ok: false, state: 'deferred', error: claimed.error };
    }
    // Duplicate queue delivery for a sent/uncertain event is acknowledged, never force-resent.
    message?.ack?.();
    return { ok: false, state: 'not_claimable', error: claimed.error };
  }
  const fallbackChatId = env.TELEGRAM_CHAT_ID ?? String(env.OWNER_TELEGRAM_IDS ?? '').split(',')[0]?.trim();
  let body;
  try { body = buildDeliveryContent(claimed.record.payload, fallbackChatId); }
  catch (error) {
    await repository.transitionOutbox({ eventId, workerId, nextState: 'dead_letter', error: error.message });
    message?.ack?.();
    return { ok: false, state: 'dead_letter', error: error.message };
  }
  if (!env.TELEGRAM_BOT_TOKEN) {
    await repository.transitionOutbox({ eventId, workerId, nextState: 'dead_letter', error: 'TELEGRAM_BOT_TOKEN_MISSING' });
    message?.ack?.();
    return { ok: false, state: 'dead_letter', error: 'TELEGRAM_BOT_TOKEN_MISSING' };
  }
  let telegramResponse;
  try {
    telegramResponse = await fetcher(`https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/sendMessage`, {
      method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body),
    });
  } catch (error) {
    await repository.transitionOutbox({ eventId, workerId, nextState: 'uncertain', error: `NETWORK_RESULT_UNKNOWN:${String(error.message ?? 'fetch failed').slice(0, 120)}` });
    message?.ack?.();
    return { ok: false, state: 'uncertain' };
  }
  const apiResult = await telegramResponse.json().catch(() => null);
  if (telegramResponse.status === 429) {
    const retryAfter = Math.max(1, Math.min(86_400, Number(apiResult?.parameters?.retry_after) || 30));
    const nextAttemptAt = new Date(Date.now() + retryAfter * 1000).toISOString();
    const transitioned = await repository.transitionOutbox({ eventId, workerId, nextState: 'retry', error: 'TELEGRAM_RATE_LIMITED', nextAttemptAt });
    if (transitioned.ok) message?.retry?.({ delaySeconds: retryAfter });
    else message?.retry?.({ delaySeconds: retryAfter });
    return { ok: false, state: 'retry', retryAfter };
  }
  if (telegramResponse.ok && apiResult?.ok === true && apiResult?.result?.message_id != null) {
    const transitioned = await repository.transitionOutbox({ eventId, workerId, nextState: 'sent', receipt: { messageId: apiResult.result.message_id } });
    if (transitioned.ok) {
      message?.ack?.();
      return { ok: true, state: 'sent', messageId: apiResult.result.message_id };
    }
    // Telegram may have accepted the message. If durable receipt recording fails, do not resend.
    message?.ack?.();
    return { ok: false, state: 'uncertain', error: 'RECEIPT_PERSISTENCE_FAILED' };
  }
  if (telegramResponse.status >= 500) {
    await repository.transitionOutbox({ eventId, workerId, nextState: 'uncertain', error: `TELEGRAM_HTTP_${telegramResponse.status}_RESULT_UNKNOWN` });
    message?.ack?.();
    return { ok: false, state: 'uncertain' };
  }
  await repository.transitionOutbox({ eventId, workerId, nextState: 'dead_letter', error: `TELEGRAM_REJECTED_${telegramResponse.status}:${String(apiResult?.description ?? 'unknown').slice(0, 120)}` });
  message?.ack?.();
  return { ok: false, state: 'dead_letter' };
}

export default {
  async fetch(request, env) {
    if (!env.DB) {
      const url = new URL(request.url);
      if (url.pathname === '/health' && request.method === 'GET') {
        return createHandler({ repository: null, authorize: async () => ({ ok: false, reason: 'DATABASE_BINDING_MISSING' }) })(request, env);
      }
      return response({ ok: false, error: 'DATABASE_BINDING_MISSING' }, 503);
    }
    const repository = new D1StoreRepository(env.DB);
    if (!seededDatabases.has(env.DB)) {
      await repository.seedBuiltins();
      seededDatabases.add(env.DB);
    }
    return createHandler({ repository, authorize: (req, e) => telegramAuthorizer(req, e, repository) })(request, env);
  },
  async queue(batch, env) {
    if (!env.DB) { for (const message of batch.messages ?? []) message.retry?.({ delaySeconds: 60 }); return; }
    const repository = new D1StoreRepository(env.DB);
    for (const message of batch.messages ?? []) {
      try { await processDeliveryMessage(message, env, repository); }
      catch (error) { message.retry?.({ delaySeconds: 30 }); }
    }
  },
};
