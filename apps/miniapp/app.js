const tg = window.Telegram?.WebApp;
tg?.ready?.();
tg?.expand?.();
const state = { stores: [], selected: null, dirty: false, pendingSettings: null, health: null };
const $ = (id) => document.getElementById(id);
const API = '/api/v1';
const readinessNames = {
  BROWSE_ONLY: 'تصفح فقط', ROUTE_REVIEW_REQUIRED: 'مراجعة المسارات', SOURCE_APPROVAL_REQUIRED: 'اعتماد مصدر البيانات',
  FIXTURES_REQUIRED: 'تحتاج عينات واختبارات', INTEGRATION_TEST_REQUIRED: 'تحتاج اختبار تكامل',
  DEVICE_OR_SERVER_E2E_REQUIRED: 'تحتاج اختبارًا حيًا', SCAN_READY: 'جاهز للفحص',
  PAUSED_BY_POLICY: 'متوقف حسب السياسة', RATE_LIMITED: 'محدود الطلبات', PARSER_DEGRADED: 'تدهور parser'
};
function authHeaders(extra = {}) { return { 'content-type': 'application/json', 'x-telegram-init-data': tg?.initData ?? '', ...extra }; }
function toast(message) { $('toast').textContent = message; $('toast').classList.remove('hidden'); setTimeout(() => $('toast').classList.add('hidden'), 3200); }
async function api(path, options = {}) {
  const response = await fetch(`${API}${path}`, { ...options, headers: authHeaders(options.headers ?? {}) });
  let payload; try { payload = await response.json(); } catch { payload = { error: 'INVALID_SERVER_RESPONSE' }; }
  if (!response.ok) { const error = new Error(payload.error ?? `HTTP_${response.status}`); error.status = response.status; error.payload = payload; throw error; }
  return payload;
}
function statusClass(value) { return value === 'SCAN_READY' ? 'ready' : 'warn'; }
function renderStores() {
  $('store-count').textContent = state.stores.filter((x) => !x.archived).length;
  $('ready-count').textContent = state.stores.filter((x) => !x.archived && x.readiness === 'SCAN_READY').length;
  $('store-grid').replaceChildren();
  populateStoreSelectors();
  for (const store of state.stores) {
    const card = document.createElement('article'); card.className = `store-card${store.archived ? ' archived' : ''}`;
    const top = document.createElement('div'); top.className = 'store-top';
    const title = document.createElement('div');
    const name = document.createElement('div'); name.className = 'store-name'; name.textContent = store.name;
    const id = document.createElement('div'); id.className = 'store-id'; id.textContent = store.storeId;
    title.append(name, id);
    const badge = document.createElement('span'); badge.className = `status ${statusClass(store.readiness)}`; badge.textContent = readinessNames[store.readiness] ?? store.readiness;
    top.append(title, badge);
    const desc = document.createElement('p'); desc.className = 'store-desc'; desc.textContent = store.description || 'إعدادات متجر مستقلة.';
    const meta = document.createElement('div'); meta.className = 'store-meta';
    for (const text of [`إصدار الإعدادات ${store.settingsVersion}`, `وضع: ${settingLabels[store.settings.monitorMode] ?? store.settings.monitorMode}`, `العملة: ${store.currency ?? 'TRY'}`]) { const tag = document.createElement('span'); tag.className = 'tag'; tag.textContent = text; meta.append(tag); }
    const actions = document.createElement('div'); actions.className = 'store-actions';
    const edit = document.createElement('button'); edit.className = 'secondary'; edit.textContent = 'الإعدادات'; edit.disabled = store.archived; edit.addEventListener('click', () => openSettings(store.storeId));
    actions.append(edit);
    if (store.archived) {
      const restore = document.createElement('button'); restore.className = 'primary'; restore.textContent = 'استعادة'; restore.addEventListener('click', () => restoreStore(store.storeId)); actions.append(restore);
    }
    card.append(top, desc, meta, actions); $('store-grid').append(card);
  }
}
function shouldShow(field, values) { return !field.visibleWhen || Object.entries(field.visibleWhen).every(([key, value]) => values[key] === value); }
const settingLabels = {
  advertised_discount: 'الخصم المعلن', price_history_drop: 'هبوط السعر التاريخي', once: 'مرة واحدة', continuous: 'مستمر',
  same_seller: 'نفس البائع', any_confirmed_seller: 'أي بائع مؤكد', official_only: 'البائع الرسمي فقط',
  new_only: 'جديد فقط', same_condition: 'نفس الحالة', all_separate: 'كل حالة منفصلة',
  highest_confirmed_in_window: 'أعلى سعر مؤكد ضمن المدة', previous_confirmed: 'آخر سعر مؤكد',
  keep_conditions_separate: 'فصل الحالات', price_pair_and_badge: 'زوج السعر مع شارة الخصم', price_pair_only: 'زوج السعر فقط'
};
function renderField(field, value, configurationModes) {
  if (!shouldShow(field, state.pendingSettings)) return null;
  const wrapper = document.createElement('div'); wrapper.className = `field${field.locked ? ' locked' : ''}`;
  const label = document.createElement('label'); label.textContent = field.label;
  let control;
  if (field.type === 'boolean' || field.type === 'readonly_boolean') {
    const row = document.createElement('div'); row.className = 'toggle-row';
    control = document.createElement('input'); control.type = 'checkbox'; control.checked = Boolean(value);
    control.disabled = field.locked;
    row.append(label, control); wrapper.append(row);
  } else if (field.type === 'select') {
    control = document.createElement('select');
    for (const option of field.options ?? []) {
      const optionNode = document.createElement('option'); optionNode.value = option; optionNode.textContent = settingLabels[option] ?? option;
      optionNode.disabled = field.key === 'monitorMode' && !configurationModes.includes(option); control.append(optionNode);
    }
    control.value = value; label.append(control); wrapper.append(label);
  } else {
    control = document.createElement('input'); control.type = field.type === 'time' ? 'time' : 'number'; control.value = value ?? '';
    if (field.min != null) control.min = field.min; if (field.max != null) control.max = field.max; if (field.step != null) control.step = field.step;
    label.append(control); wrapper.append(label);
  }
  control.dataset.key = field.key;
  control.addEventListener('change', () => {
    let next = control.type === 'checkbox' ? control.checked : control.type === 'number' ? Number(control.value) : control.value;
    state.pendingSettings[field.key] = next; state.dirty = true;
    $('save-state').textContent = 'توجد تغييرات غير محفوظة'; $('save-state').style.color = 'var(--warn)';
    renderForm();
  });
  if (field.key === 'enabled' && state.selected.readiness !== 'SCAN_READY') { const note = document.createElement('small'); note.textContent = 'يمكن حفظ التفعيل كإعداد؛ بدء الفحص يبقى محجوبًا حتى اعتماد المحرك والمصدر والمسارات.'; wrapper.append(note); }
  if (field.key === 'imageAfterMatch') {
    const note = document.createElement('small');
    note.textContent = 'هذا يحدد سياسة الصور: عند التشغيل تُنشأ مهمة الصورة بعد المطابقة والحفظ فقط.';
    wrapper.append(note);
    const workerNote = document.createElement('small');
    workerNote.textContent = 'عامل جلب الصور غير منشور في هذه النسخة؛ يُحفظ الإعداد لكن لا تُجلب صور حتى نشر العامل.';
    wrapper.append(workerNote);
  }
  return wrapper;
}
function renderForm() {
  const form = $('settings-form'); form.replaceChildren();
  for (const field of state.selected.settingsSchema.fields) {
    const el = renderField(field, state.pendingSettings[field.key], state.selected.configurationModes ?? ['advertised_discount', 'price_history_drop']);
    if (el) form.append(el);
  }
}
function openSettings(storeId) {
  const store = state.stores.find((x) => x.storeId === storeId); if (!store) return;
  switchTab('stores');
  state.selected = store; state.pendingSettings = structuredClone(store.settings); state.dirty = false;
  $('settings-panel').classList.remove('hidden'); $('settings-title').textContent = store.name;
  $('settings-description').textContent = store.description || 'إعدادات مستقلة لهذا المتجر.';
  $('readiness-banner').textContent = `${readinessNames[store.readiness] ?? store.readiness}. ${store.readiness === 'SCAN_READY' ? 'المحرك اجتاز بوابة الاعتماد.' : 'الإعدادات قابلة للحفظ، لكن الفحص الآلي يبقى مغلقًا حتى الاعتماد.'}`;
  $('enable-store').disabled = false;
  $('enable-store').textContent = store.settings.enabled ? 'إيقاف المتجر' : 'تفعيل المتجر';
  $('save-state').textContent = `الإصدار الحالي: ${store.settingsVersion}`; $('save-state').style.color = '';
  loadLinks(store.storeId);
  $('settings-panel').scrollIntoView({ behavior: 'smooth', block: 'start' }); renderForm();
}
async function reloadStores() {
  const result = await api('/stores?includeArchived=1');
  state.stores = result.stores; renderStores();
  if (state.selected) { const updated = state.stores.find((x) => x.storeId === state.selected.storeId); if (updated) openSettings(updated.storeId); else closeSettings(); }
}
function closeSettings() { state.selected = null; state.pendingSettings = null; $('settings-panel').classList.add('hidden'); }

async function loadLinks(storeId) {
  $('links-list').textContent = 'تحميل الروابط…';
  try {
    const result = await api(`/stores/${storeId}/links`);
    $('link-count').textContent = `${result.links.length} / ${state.selected?.settings.maxLinks ?? 100}`;
    const list = $('links-list'); list.replaceChildren();
    if (!result.links.length) { list.textContent = 'لا توجد روابط محفوظة لهذا المتجر.'; return; }
    for (const [index, link] of result.links.entries()) {
      const row = document.createElement('div'); row.className = 'link-row';
      const detail = document.createElement('div'); const label = document.createElement('b'); label.textContent = link.label;
      const url = document.createElement('small'); url.textContent = `${link.url} · ${link.state} · ${link.enabled ? 'مفعّل' : 'متوقف'}`; detail.append(label, url);
      const controls = document.createElement('div'); controls.className = 'link-controls';
      const up = document.createElement('button'); up.className = 'secondary'; up.textContent = '↑'; up.title = 'تحريك للأعلى'; up.disabled = index === 0;
      up.addEventListener('click', () => moveLink(storeId, result.links, index, -1));
      const down = document.createElement('button'); down.className = 'secondary'; down.textContent = '↓'; down.title = 'تحريك للأسفل'; down.disabled = index === result.links.length - 1;
      down.addEventListener('click', () => moveLink(storeId, result.links, index, 1));
      const toggle = document.createElement('button'); toggle.className = 'secondary'; toggle.textContent = link.enabled ? 'إيقاف' : 'تفعيل';
      toggle.addEventListener('click', async () => { try { await api(`/links/${link.linkId}`, { method: 'PATCH', body: JSON.stringify({ enabled: !link.enabled }) }); await loadLinks(storeId); toast('تم تحديث حالة الرابط.'); } catch (error) { toast(`تعذر تحديث الرابط: ${error.message}`); } });
      const remove = document.createElement('button'); remove.className = 'danger'; remove.textContent = 'حذف';
      remove.addEventListener('click', async () => { try { await api(`/links/${link.linkId}`, { method: 'DELETE' }); await loadLinks(storeId); toast('حُذف الرابط من هذا المتجر.'); } catch (error) { toast(`تعذر حذف الرابط: ${error.message}`); } });
      controls.append(up, down, toggle, remove); row.append(detail, controls); list.append(row);
    }
  } catch (error) { $('links-list').textContent = `تعذر تحميل الروابط: ${error.message}`; }
}
async function moveLink(storeId, links, index, delta) {
  const destination = index + delta;
  if (destination < 0 || destination >= links.length) return;
  const ordered = [...links]; [ordered[index], ordered[destination]] = [ordered[destination], ordered[index]];
  try { await api(`/stores/${storeId}/links/order`, { method: 'PUT', body: JSON.stringify({ linkIds: ordered.map((x) => x.linkId) }) }); await loadLinks(storeId); toast('تم حفظ ترتيب الروابط.'); }
  catch (error) { toast(`تعذر ترتيب الروابط: ${error.message}`); }
}

async function addLink(event) {
  event.preventDefault(); if (!state.selected) return;
  const url = $('link-url').value.trim(); const label = $('link-label').value.trim();
  try { await api(`/stores/${state.selected.storeId}/links`, { method: 'POST', body: JSON.stringify({ url, label }) });
    $('link-form').reset(); await loadLinks(state.selected.storeId); toast('أُضيف الرابط وحُفظ ضمن المتجر الصحيح.');
  } catch (error) { toast(`لم يُضف الرابط: ${error.message}`); }
}

async function toggleStoreEnabled() {
  if (!state.selected) return;
  state.pendingSettings.enabled = !state.pendingSettings.enabled;
  state.dirty = true;
  await saveSettings();
}

async function saveSettings() {
  if (!state.selected || !state.dirty) return;
  $('save-settings').disabled = true; $('save-state').textContent = 'جارٍ الحفظ والتحقق…';
  try {
    const result = await api(`/stores/${state.selected.storeId}/settings`, { method: 'PUT', headers: { 'if-match': String(state.selected.settingsVersion) }, body: JSON.stringify({ settings: state.pendingSettings, expectedVersion: state.selected.settingsVersion }) });
    toast(`تم الحفظ وتأكيد الإصدار ${result.profile.settingsVersion}`); await reloadStores();
  } catch (error) {
    $('save-state').textContent = error.payload?.error === 'VERSION_CONFLICT' ? 'تعارض إصدار؛ حدّث البيانات قبل الحفظ.' : `فشل الحفظ: ${error.message}`;
    toast(`لم تُحفظ الإعدادات: ${error.message}`);
  } finally { $('save-settings').disabled = false; }
}
async function archiveStore() {
  if (!state.selected || !confirm(`أرشفة ${state.selected.name}؟ لن تُحذف السجلات التاريخية.`)) return;
  try { await api(`/stores/${state.selected.storeId}`, { method: 'DELETE' }); toast('تمت أرشفة المتجر وإيقاف إعداداته.'); closeSettings(); await reloadStores(); }
  catch (error) { toast(`تعذرت الأرشفة: ${error.message}`); }
}
async function restoreStore(storeId) {
  try { await api(`/stores/${storeId}/restore`, { method: 'POST', body: '{}' }); toast('تمت استعادة ملف المتجر مع بقاء التفعيل متوقفًا.'); await reloadStores(); }
  catch (error) { toast(`تعذرت الاستعادة: ${error.message}`); }
}

async function createPairCode() {
  $('create-pair-code').disabled = true; $('pair-code').textContent = '…';
  try {
    const health = await refreshHealth();
    if (!health?.databaseConfigured) throw new Error('قاعدة D1 غير مهيأة على Worker. افحص ربط DB وشغّل migrations.');
    if (!health?.telegramConfigured) throw new Error('إعدادات Telegram غير مكتملة: تحقق من TELEGRAM_BOT_TOKEN وOWNER_TELEGRAM_IDS في Cloudflare.');
    const result = await api('/devices/pair-codes', { method: 'POST', body: '{}' });
    $('pair-code').textContent = result.code;
    $('pair-expiry').textContent = `ينتهي: ${new Date(result.expiresAt).toLocaleTimeString('tr-TR')}`;
    toast('تم إنشاء رمز اقتران لمرة واحدة.');
  } catch (error) { $('pair-code').textContent = '—'; toast(`تعذر إنشاء الرمز: ${error.message}`); }
  finally { $('create-pair-code').disabled = false; }
}
async function loadDevices() {
  try {
    const result = await api('/devices');
    const list = $('devices-list');
    list.replaceChildren();
    for (const device of result.devices) {
      const row = document.createElement('div'); row.className = 'device-row';
      const summary = document.createElement('div'); summary.className = 'device-summary';
      const label = document.createElement('span');
      label.textContent = (device.device_name ?? 'Android') + ' · ' + device.device_id + ' · ' + device.status +
        ' · آخر اتصال ' + (device.last_seen_at ?? 'لم يتصل') + ' · الفحص: ' + (device.scan_state ?? 'idle') +
        ' · فُحص ' + Number(device.scan_scanned ?? 0) + ' / حُفظ ' + Number(device.scan_stored ?? 0);
      const revoke = document.createElement('button'); revoke.className = 'danger'; revoke.textContent = 'إلغاء الجلسة';
      revoke.disabled = device.status !== 'active';
      revoke.addEventListener('click', async () => {
        if (!confirm('إلغاء جلسة هذا الجهاز؟')) return;
        try { await api('/devices/' + device.device_id, { method: 'DELETE' }); await loadDevices(); toast('تم إلغاء جلسة الجهاز.'); }
        catch (error) { toast(error.message); }
      });
      summary.append(label, revoke);
      row.append(summary);

      if (device.status === 'active') {
        const defaults = {
          panelExpanded: true, activePanelTab: 'control', panelWidthDp: 320, panelHeightDp: 560, keepScreenOn: false, desktopMode: false,
          websiteNightMode: false, pageZoomPercent: 100, cardScalePercent: 100, resetPanelPositionAt: 0
        };
        const prefs = { ...defaults, ...(device.preferences ?? {}) };
        const details = document.createElement('details'); details.className = 'device-pref';
        const heading = document.createElement('summary'); heading.textContent = 'إعدادات لوحة هذا الجهاز';
        const grid = document.createElement('div'); grid.className = 'device-pref-grid';
        const controls = {};
        const checkbox = (key, title, note) => {
          const labelNode = document.createElement('label'); labelNode.className = 'device-pref-check';
          const input = document.createElement('input'); input.type = 'checkbox'; input.checked = prefs[key] === true;
          const textNode = document.createElement('span'); textNode.textContent = title;
          const noteNode = document.createElement('small'); noteNode.textContent = note;
          labelNode.append(input, textNode, noteNode); grid.append(labelNode); controls[key] = input;
        };
        const range = (key, title, min, max, step, suffix) => {
          const labelNode = document.createElement('label'); labelNode.className = 'device-pref-range';
          const line = document.createElement('span'); line.textContent = title;
          const value = document.createElement('b'); value.textContent = prefs[key] + suffix;
          const input = document.createElement('input'); input.type = 'range'; input.min = String(min); input.max = String(max); input.step = String(step); input.value = String(prefs[key]);
          input.addEventListener('input', () => { value.textContent = input.value + suffix; });
          labelNode.append(line, value, input); grid.append(labelNode); controls[key] = input;
        };
        checkbox('panelExpanded', 'إظهار اللوحة مفتوحة', 'يمكن طيّها من الجهاز أيضًا.');
        const tabLabel = document.createElement('label'); tabLabel.className = 'device-pref-range';
        const tabTitle = document.createElement('span'); tabTitle.textContent = 'القسم الذي يفتح عليه التطبيق';
        const tabSelect = document.createElement('select');
        const tabOptions = [['control','التحكم'],['links','الروابط'],['offers','العروض'],['monitor','المراقبة'],['more','المزيد'],['backup','النسخ'],['stores','المتاجر']];
        for (const [value,label] of tabOptions) { const option = document.createElement('option'); option.value=value; option.textContent=label; tabSelect.append(option); }
        tabSelect.value = prefs.activePanelTab;
        tabLabel.append(tabTitle,tabSelect); grid.append(tabLabel); controls.activePanelTab = tabSelect;
        checkbox('keepScreenOn', 'إبقاء الشاشة مضاءة', 'مفعّل فقط أثناء ظهور تطبيق Android.');
        checkbox('desktopMode', 'وضع سطح المكتب', 'يُطبق عند تحديث التفضيلات على الجهاز.');
        checkbox('websiteNightMode', 'الوضع الليلي للموقع', 'حسب دعم نسخة WebView في الجهاز.');
        const panelSizeNote = document.createElement('p');
        panelSizeNote.className = 'muted';
        panelSizeNote.textContent = 'غيّر عرض وارتفاع لوحة Android بسحب إحدى زواياها الأربع؛ يُحفظ المقاس تلقائيًا على الجهاز.';
        grid.append(panelSizeNote);
        range('pageZoomPercent', 'تكبير صفحة المتجر', 50, 200, 5, '%');
        range('cardScalePercent', 'حجم بطاقات المنتجات', 80, 140, 5, '%');

        const buttons = document.createElement('div'); buttons.className = 'device-pref-actions';
        const save = document.createElement('button'); save.className = 'primary'; save.textContent = 'حفظ تفضيلات الجهاز';
        save.addEventListener('click', async () => {
          save.disabled = true; save.textContent = 'جارٍ الحفظ…';
          try {
            const next = {
              panelExpanded: controls.panelExpanded.checked,
              activePanelTab: controls.activePanelTab.value,
              keepScreenOn: controls.keepScreenOn.checked,
              desktopMode: controls.desktopMode.checked,
              websiteNightMode: controls.websiteNightMode.checked,
              panelWidthDp: Number(prefs.panelWidthDp ?? 320),
              panelHeightDp: Number(prefs.panelHeightDp ?? 560),
              pageZoomPercent: Number(controls.pageZoomPercent.value),
              cardScalePercent: Number(controls.cardScalePercent.value),
              resetPanelPositionAt: Number(prefs.resetPanelPositionAt ?? 0)
            };
            await api('/devices/' + device.device_id + '/preferences', {
              method: 'PUT',
              body: JSON.stringify({ expectedRevision: Number(device.preferences_revision ?? 0), preferences: next })
            });
            toast('حُفظت التفضيلات. سيطبقها Android عند المزامنة.');
            await loadDevices();
          } catch (error) {
            toast(error.payload?.error === 'DEVICE_PREFERENCES_CONFLICT' ? 'تغيرت الإعدادات من جهة أخرى؛ حدّث الأجهزة ثم أعد الحفظ.' : 'تعذر حفظ التفضيلات: ' + error.message);
            save.disabled = false; save.textContent = 'حفظ تفضيلات الجهاز';
          }
        });
        buttons.append(save);
        const hint = document.createElement('p'); hint.className = 'muted';
        hint.textContent = 'تُحفظ على هذا الجهاز فقط. افتح قسم التحكم في Android واضغط «تحديث إعدادات Telegram» لتطبيقها. لا يوجد تشغيل Hunter بالخلفية في هذا الإصدار.';
        details.append(heading, grid, buttons, hint);
        row.append(details);
      }
      list.append(row);
    }
    if (!result.devices.length) list.textContent = 'لا توجد أجهزة مقترنة. أنشئ رمز اقتران ثم اربط Android.';
  } catch { $('devices-list').textContent = 'لا يمكن قراءة الأجهزة المرتبطة الآن.'; }
}

$('create-pair-code').addEventListener('click', createPairCode);
$('save-settings').addEventListener('click', saveSettings);
$('link-form').addEventListener('submit', addLink);
$('archive-store').addEventListener('click', archiveStore);
$('close-settings').addEventListener('click', closeSettings);
$('reset-settings').addEventListener('click', () => { if (!state.selected) return; state.pendingSettings = structuredClone(state.selected.settingsSchema.fields.reduce((out, f) => { out[f.key] = f.default ?? state.selected.settings[f.key]; return out; }, {})); state.pendingSettings.enabled = false; state.dirty = true; renderForm(); $('save-state').textContent = 'سيتم حفظ الافتراضيات بعد الضغط على حفظ.'; });
$('enable-store').addEventListener('click', toggleStoreEnabled);
$('cancel-add').addEventListener('click', () => $('add-dialog').close());
$('add-store').addEventListener('click', () => { $('add-error').textContent = ''; $('add-dialog').showModal(); });
$('add-form').addEventListener('submit', async (event) => {
  event.preventDefault(); const form = new FormData(event.currentTarget);
  const payload = { id: form.get('id').trim(), name: form.get('name').trim(), origins: form.get('origins').split('\n').map((x) => x.trim()).filter(Boolean) };
  try { await api('/stores', { method: 'POST', body: JSON.stringify(payload) }); $('add-dialog').close(); event.currentTarget.reset(); toast('أُضيف المتجر بحالة تصفح فقط.'); await reloadStores(); }
  catch (error) { $('add-error').textContent = error.message; }
});

function switchTab(name) {
  const allowed = new Set(['control','links','offers','monitor','more','backup','stores']);
  const target = allowed.has(name) ? name : 'control';
  document.querySelectorAll('[data-tab]').forEach((button) => {
    const selected = button.dataset.tab === target;
    button.classList.toggle('active', selected);
    button.setAttribute('aria-selected', selected ? 'true' : 'false');
  });
  document.querySelectorAll('[data-panel]').forEach((panel) => panel.classList.toggle('active', panel.dataset.panel === target));
  state.activeTab = target;
  try { sessionStorage.setItem('trend2_active_tab', target); } catch {}
  if (target === 'links') loadBulkLinks();
  if (target === 'offers') loadListings();
  if (target === 'monitor') loadDashboard();
  if (target === 'more') { refreshHealth(); loadEvents('all-events'); }
}
function populateStoreSelectors() {
  for (const id of ['bulk-links-store','listings-store','scan-store']) {
    const select = $(id);
    if (!select) continue;
    const old = select.value;
    select.replaceChildren();
    for (const store of state.stores.filter((item) => !item.archived)) {
      const option = document.createElement('option');
      option.value = store.storeId;
      option.textContent = store.name;
      select.append(option);
    }
    if (state.stores.some((item) => item.storeId === old && !item.archived)) select.value = old;
    else if (state.selected && !state.selected.archived) select.value = state.selected.storeId;
  }
}
async function loadDashboard() {
  try {
    const results = await Promise.all([api('/dashboard/summary'), api('/events?limit=30')]);
    const summary = results[0].summary;
    const n = (id, value) => { if ($(id)) $(id).textContent = Number(value ?? 0).toLocaleString('en-US'); };
    n('control-products', summary.listings);
    n('control-links', summary.links);
    n('control-outbox', (summary.outbox?.pending ?? 0) + (summary.outbox?.retry ?? 0) + (summary.outbox?.claimed ?? 0));
    n('metric-listings', summary.listings);
    n('metric-observations', summary.observations);
    n('metric-confirmed', summary.confirmedObservations);
    n('metric-links', summary.enabledLinks);
    n('metric-pending', (summary.outbox?.pending ?? 0) + (summary.outbox?.retry ?? 0) + (summary.outbox?.claimed ?? 0));
    n('metric-uncertain', summary.outbox?.uncertain ?? 0);
    const androidScannerReady = summary.androidVisiblePageScanner === true;
    $('scanner-state').textContent = androidScannerReady ? 'فحص Android المرئي متاح' :
      (summary.scannerConfigured ? 'محرك الخادم مهيأ' : 'فحص Android غير متاح');
    $('scanner-state').className = 'status ' + ((androidScannerReady || summary.scannerConfigured) ? 'ready' : 'warn');
    renderEvents('monitor-events', results[1].events ?? []);
  } catch (error) {
    $('monitor-events').textContent = 'تعذر قراءة المراقبة: ' + error.message;
    $('worker-health-details').textContent = 'تعذر قراءة مؤشرات الخادم: ' + error.message;
  }
}
async function requestDeviceCommand(action) {
  const selectedStoreId=$('scan-store').value;
  const storeId=action==='link_next'?selectedStoreId:'trendyol';
  const labels={scan_start:'بدء فحص Trendyol',scan_pause:'إيقاف الفحص مؤقتًا',scan_resume:'استئناف الفحص',scan_stop:'إيقاف الفحص',link_next:'فتح الرابط المحفوظ التالي'};
  const buttons=['start-scan','scan-pause','scan-resume','scan-stop','scan-next'].map($);
  buttons.forEach(button=>{if(button)button.disabled=true;});
  $('scan-status').textContent='جارٍ إرسال الأمر إلى هاتف Android المقترن…';
  try {
    const result=await api('/device-scan/commands',{method:'POST',body:JSON.stringify({action,storeId})});
    $('scan-status').textContent='تم إرسال «'+labels[action]+'» إلى '+(result.command?.deviceId||'الهاتف المقترن')+
      '. يجب إبقاء التطبيق مفتوحًا. تنتهي صلاحية الأمر بعد 90 ثانية.';
    await loadDevices();
  } catch(error) {
    const reason=error.payload?.error??error.message;
    const messages={
      DEVICE_NOT_ONLINE:'لا يوجد هاتف مقترن نشط الآن. افتح تطبيق Android واتركه ظاهرًا ثم أعد المحاولة.',
      STORE_MONITOR_DISABLED:'فعّل مراقبة Trendyol في إعدادات المتجر أولًا.',
      DEVICE_COMMAND_PENDING:'هناك أمر سابق لم يُنفّذ بعد؛ انتظر أو حدّث الحالة.',
      NO_ENABLED_LINKS:'لا توجد روابط مفعّلة للمتجر المحدد.',
      ANDROID_SCANNER_TRENDYOL_ONLY:'الفحص اليدوي متاح حاليًا لمتجر Trendyol فقط.'
    };
    $('scan-status').textContent=messages[reason]??('لم يتم تنفيذ الأمر: '+reason);
  } finally { buttons.forEach(button=>{if(button)button.disabled=false;}); }
}
async function requestScanStart() { return requestDeviceCommand('scan_start'); }
async function refreshScanStatus() {
  const button=$('scan-refresh'); button.disabled=true;
  try {
    const result=await api('/scan/status');
    const statuses=result.statuses??[];
    $('scan-status').textContent=statuses.length?statuses.map(item=>{
      const d=item.diagnostics??{};
      return (item.device_name||'Android')+' · '+item.state+' · روابط '+Number(item.scanned||0)+
        ' · استخرج '+Number(d.extracted||0)+' · محلي '+Number(item.stored||0)+' · خادم '+Number(d.serverStored||0)+' · خصم مؤكد '+Number(item.qualified||0)+
        ' · بطاقة مفقودة '+Number(d.cardNotFound||0)+' · سعر مفقود '+Number(d.priceNotFound||0)+
        ' · غير محفوظ '+Number(d.uploadFailed||0)+(item.last_error?' · '+item.last_error:'');
    }).join('\n'):'لا توجد حالة فحص حديثة محفوظة للأجهزة المقترنة.';
  } catch(error) { $('scan-status').textContent='تعذر قراءة حالة الفحص: '+error.message; }
  finally { button.disabled=false; }
}
function renderEvents(targetId, events) {
  const target = $(targetId);
  if (!target) return;
  target.replaceChildren();
  if (!events.length) { target.textContent = 'لا توجد أحداث مسجلة في الخادم حتى الآن.'; return; }
  for (const event of events) {
    const row = document.createElement('div'); row.className = 'event-row';
    const title = document.createElement('b'); title.textContent = event.eventType + ' · ' + event.component;
    const detail = document.createElement('small');
    const safeDetails = event.details && typeof event.details === 'object' ? JSON.stringify(event.details) : '';
    detail.textContent = event.createdAt + ' · ' + event.severity + ' · ' + safeDetails;
    row.append(title, detail); target.append(row);
  }
}
async function loadEvents(targetId) {
  try { const result = await api('/events?limit=100'); renderEvents(targetId, result.events ?? []); }
  catch (error) { $(targetId).textContent = 'تعذر قراءة السجل: ' + error.message; }
}
async function loadListings() {
  const target = $('listings-list');
  target.textContent = 'جارٍ قراءة المنتجات المحفوظة…';
  try {
    const storeId = $('listings-store').value;
    const query = storeId ? '?storeId=' + encodeURIComponent(storeId) + '&limit=100' : '?limit=100';
    const result = await api('/listings' + query);
    target.replaceChildren();
    if (!result.listings.length) {
      target.textContent = 'لا توجد منتجات محفوظة حتى الآن. افتح صفحة بحث Trendyol داخل تطبيق Android Next وابدأ الفحص المرئي؛ ستظهر المنتجات المستخرجة هنا بعد مزامنتها.';
      return;
    }
    for (const item of result.listings) {
      const row = document.createElement('article'); row.className = 'listing-row';
      const title = document.createElement('b'); title.textContent = item.title || item.listingId;
      const detail = document.createElement('small');
      const price = item.latestPriceMinor == null ? 'السعر غير متاح' : (item.latestPriceMinor / 100).toLocaleString('tr-TR',{minimumFractionDigits:2}) + ' ' + item.currency;
      const evidence = item.latestConfirmed === true ? 'سعر مؤكد' : item.latestConfirmed === false ? 'غير مؤكد' : 'لا توجد ملاحظة سعر';
      detail.textContent = item.storeId + ' · ' + price + ' · ' + evidence + ' · ' + (item.latestObservedAt ?? '—');
      const link = document.createElement('a'); link.href = item.url; link.target = '_blank'; link.rel = 'noopener noreferrer'; link.textContent = 'فتح صفحة المنتج';
      row.append(title, detail, link);
      if (item.imageUrl) {
        const imageLink = document.createElement('a'); imageLink.href = item.imageUrl; imageLink.target = '_blank'; imageLink.rel = 'noopener noreferrer'; imageLink.textContent = 'فتح الصورة الأصلية'; row.append(imageLink);
      }
      target.append(row);
    }
  } catch (error) { target.textContent = 'تعذر تحميل المنتجات: ' + error.message; }
}
async function refreshHealth() {
  try {
    const response = await fetch('/health', { headers: { accept: 'application/json' }, cache: 'no-store' });
    const data = await response.json();
    state.health = data;
    const ok = response.ok && data.databaseConfigured === true;
    $('worker-health').textContent = ok ? 'الخادم وقاعدة البيانات متصلان' : 'الخادم يحتاج إعدادًا';
    $('worker-health').className = 'status ' + (ok ? 'ready' : 'warn');
    const capabilities = [
      'D1: ' + (data.databaseConfigured ? 'جاهزة' : 'غير مرتبطة'),
      'Telegram Bot/Owner: ' + (data.telegramConfigured ? 'مهيأ' : 'غير مهيأ'),
      'Mini App URL: ' + (data.miniAppConfigured ? 'مهيأ' : 'غير مهيأ'),
      'ماسح Android المرئي: ' + (data.capabilities?.androidVisiblePageScanner ? 'متاح عند فتح صفحة Trendyol' : 'غير متاح'),
      'فحص الخادم المجدول: ' + (data.capabilities?.scannerRunner ? 'مهيأ' : 'غير منشور'),
      'Image Worker: ' + (data.capabilities?.imageWorker ? 'مهيأ' : 'غير منشور')
    ];
    $('worker-health-details').textContent = capabilities.join(' · ') + ' · ' + (data.timestamp ?? '');
    return data;
  } catch (error) {
    state.health = null;
    $('worker-health').textContent = 'غير متصل';
    $('worker-health').className = 'status warn';
    $('worker-health-details').textContent = 'تعذر الاتصال بالخادم: ' + error.message;
    return null;
  }
}
async function loadBulkLinks() {
  const storeId = $('bulk-links-store').value;
  if (!storeId) { $('bulk-links-list').textContent = 'أضف متجرًا أو اختر متجرًا أولًا.'; return; }
  const target = $('bulk-links-list'); target.textContent = 'تحميل الروابط…';
  try {
    const result = await api('/stores/' + storeId + '/links');
    $('bulk-link-count').textContent = result.links.length + ' / ' + (state.stores.find((x) => x.storeId === storeId)?.settings.maxLinks ?? 100);
    target.replaceChildren();
    if (!result.links.length) { target.textContent = 'لا توجد روابط لهذا المتجر.'; return; }
    for (const [index, link] of result.links.entries()) {
      const row = document.createElement('div'); row.className = 'link-row';
      const detail = document.createElement('div');
      const name = document.createElement('b'); name.textContent = link.label;
      const url = document.createElement('small'); url.textContent = link.url + ' · ' + (link.enabled ? 'مفعّل' : 'متوقف') + ' · ' + link.state;
      detail.append(name, url);
      const actions = document.createElement('div'); actions.className = 'link-controls';
      const toggle = document.createElement('button'); toggle.className = 'secondary'; toggle.textContent = link.enabled ? 'إيقاف' : 'تفعيل';
      toggle.addEventListener('click', async () => {
        try { await api('/links/' + link.linkId, { method: 'PATCH', body: JSON.stringify({ enabled: !link.enabled }) }); await loadBulkLinks(); toast('تم تحديث حالة الرابط.'); }
        catch (error) { toast('تعذر تحديث الرابط: ' + error.message); }
      });
      const remove = document.createElement('button'); remove.className = 'danger'; remove.textContent = 'حذف';
      remove.addEventListener('click', async () => {
        if (!confirm('حذف الرابط «' + link.label + '»؟')) return;
        try { await api('/links/' + link.linkId, { method: 'DELETE' }); await loadBulkLinks(); toast('تم حذف الرابط.'); }
        catch (error) { toast('تعذر حذف الرابط: ' + error.message); }
      });
      const up = document.createElement('button'); up.className = 'secondary'; up.textContent = '↑'; up.disabled = index === 0;
      up.addEventListener('click', () => moveLink(storeId, result.links, index, -1).then(loadBulkLinks));
      const down = document.createElement('button'); down.className = 'secondary'; down.textContent = '↓'; down.disabled = index === result.links.length - 1;
      down.addEventListener('click', () => moveLink(storeId, result.links, index, 1).then(loadBulkLinks));
      actions.append(up, down, toggle, remove); row.append(detail, actions); target.append(row);
    }
  } catch (error) { target.textContent = 'تعذر تحميل روابط المتجر: ' + error.message; }
}
async function addBulkLinks() {
  const storeId = $('bulk-links-store').value;
  const labelLines = $('bulk-link-labels').value.split(/\r?\n/);
  const entries = $('bulk-links').value.split(/\r?\n/)
    .map((raw, index) => ({ index, raw: raw.trim() }))
    .filter((item) => item.raw);
  if (!storeId || !entries.length) { $('bulk-link-status').textContent = 'اختر متجرًا وأدخل رابطًا واحدًا على الأقل.'; return; }
  if (entries.length > 50) { $('bulk-link-status').textContent = 'الحد الأقصى 50 رابطًا في العملية الواحدة.'; return; }
  const store = state.stores.find((item) => item.storeId === storeId && !item.archived);
  if (!store) { $('bulk-link-status').textContent = 'ملف المتجر غير موجود أو مؤرشف.'; return; }
  const validUrls = []; const failures = [];
  for (const entry of entries) {
    try {
      const url = new URL(entry.raw);
      if (url.protocol !== 'https:' || url.username || url.password || (url.port && url.port !== '443')) throw new Error('رابط HTTPS غير آمن');
      const allowed = (store.origins ?? []).some((origin) => new URL(origin).hostname.toLowerCase() === url.hostname.toLowerCase());
      if (!allowed) throw new Error('النطاق لا يطابق المتجر المحدد');
      url.hash = ''; validUrls.push({ index: entry.index, raw: entry.raw, url: url.toString() });
    } catch (error) {
      failures.push({ index: entry.index, raw: entry.raw, error: error.message || 'رابط غير صالح' });
    }
  }
  if (!validUrls.length) {
    $('bulk-link-status').textContent = 'لم يُحفظ أي رابط. ' + failures.slice(0, 5).map((item) => 'السطر ' + (item.index + 1) + ': ' + item.error).join(' | ');
    return;
  }
  $('bulk-link-submit').disabled = true; $('bulk-link-status').textContent = 'تم فحص النطاقات محليًا؛ جارٍ التحقق النهائي والحفظ في الخادم…';
  let saved = 0;
  try {
    for (const item of validUrls) {
      try {
        await api('/stores/' + storeId + '/links', { method: 'POST', body: JSON.stringify({ url: item.url, label: labelLines[item.index] ?? '' }) });
        saved += 1;
      } catch (error) {
        failures.push({ index: item.index, raw: item.raw, error: error.message || 'فشل الحفظ في الخادم' });
      }
    }
    failures.sort((a, b) => a.index - b.index);
    $('bulk-link-status').textContent = 'تم حفظ ' + saved + ' من ' + entries.length + ' رابطًا.' +
      (failures.length ? ' بقيت الروابط الفاشلة في الحقول لإعادة المحاولة: ' + failures.slice(0, 5).map((item) => 'السطر ' + (item.index + 1) + ': ' + item.error).join(' | ') : '');
    if (saved) {
      $('bulk-links').value = failures.map((item) => item.raw).join('\n');
      $('bulk-link-labels').value = failures.map((item) => labelLines[item.index] ?? '').join('\n');
    }
    await loadBulkLinks(); // Refresh the saved list without discarding failed input rows.
  } finally { $('bulk-link-submit').disabled = false; }
}
function bytesToBase64(bytes) {
  let binary = ''; for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary);
}
function base64ToBytes(value) {
  const binary = atob(value); return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}
async function deriveBackupKey(password, salt) {
  const material = await crypto.subtle.importKey('raw', new TextEncoder().encode(password), 'PBKDF2', false, ['deriveKey']);
  return crypto.subtle.deriveKey({ name: 'PBKDF2', salt, iterations: 310000, hash: 'SHA-256' }, material, { name: 'AES-GCM', length: 256 }, false, ['encrypt','decrypt']);
}
async function exportEncryptedBackup() {
  const password = $('backup-password').value;
  if (password.length < 12) { $('backup-status').textContent = 'استخدم كلمة مرور لا تقل عن 12 حرفًا.'; return; }
  $('backup-export').disabled = true; $('backup-status').textContent = 'جارٍ استخراج نسخة الخادم وتشفيرها على هذا الجهاز…';
  try {
    const result = await api('/backup/export');
    const salt = crypto.getRandomValues(new Uint8Array(16));
    const iv = crypto.getRandomValues(new Uint8Array(12));
    const key = await deriveBackupKey(password, salt);
    const plain = new TextEncoder().encode(JSON.stringify(result.backup));
    const cipher = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, key, plain);
    const envelope = { format: 'trend2-next-encrypted-backup', version: 1, kdf: 'PBKDF2-SHA256',
      iterations: 310000, cipher: 'AES-256-GCM', salt: bytesToBase64(salt), iv: bytesToBase64(iv),
      ciphertext: bytesToBase64(new Uint8Array(cipher)) };
    const blob = new Blob([JSON.stringify(envelope)], { type: 'application/vnd.trend2.backup' });
    const filename = 'Trend2-Next-' + new Date().toISOString().slice(0,10) + '.trend2backup';
    if (typeof tg?.downloadFile === 'function' && (!tg.isVersionAtLeast || tg.isVersionAtLeast('8.0'))) {
      $('backup-status').textContent = 'جارٍ تجهيز رابط تنزيل Telegram الآمن…';
      const prepared = await api('/backup/downloads', { method: 'POST', body: JSON.stringify({ envelope }) });
      const onDownload = (event) => {
        tg.offEvent?.('fileDownloadRequested', onDownload);
        $('backup-status').textContent = event?.status === 'downloading'
          ? 'بدأ Telegram تنزيل النسخة المشفرة. احتفظ بكلمة المرور لاستعادتها.'
          : 'ألغيت عملية التنزيل؛ أنشئ نسخة جديدة عند الحاجة.';
      };
      tg.onEvent?.('fileDownloadRequested', onDownload);
      tg.downloadFile({ url: prepared.url, file_name: prepared.fileName }, (accepted) => {
        if (!accepted) {
          tg.offEvent?.('fileDownloadRequested', onDownload);
          $('backup-status').textContent = 'لم توافق على تنزيل النسخة. لم يتم حذف بيانات الخادم.';
        } else {
          $('backup-status').textContent = 'وافق Telegram على طلب التنزيل؛ جارٍ تنزيل النسخة المشفرة…';
        }
      });
    } else {
      const file = new File([blob], filename, { type: 'application/vnd.trend2.backup' });
      if (navigator.share && navigator.canShare?.({ files: [file] })) {
        await navigator.share({ files: [file], title: 'Trend2 Next encrypted backup' });
      } else {
        const url = URL.createObjectURL(blob); const anchor = document.createElement('a');
        anchor.href = url; anchor.download = filename; anchor.rel = 'noopener';
        document.body.append(anchor); anchor.click(); anchor.remove();
        setTimeout(() => URL.revokeObjectURL(url), 60_000);
      }
      $('backup-status').textContent = 'تم تجهيز النسخة المشفرة للتنزيل أو المشاركة. احتفظ بكلمة المرور في مكان آمن.';
    }
  } catch (error) { $('backup-status').textContent = 'فشل إنشاء النسخة: ' + error.message; }
  finally { $('backup-export').disabled = false; }
}
async function importEncryptedBackup() {
  const file = $('backup-file').files?.[0]; const password = $('backup-password').value;
  if (!file) { $('backup-status').textContent = 'اختر ملف Trend2 المشفر أولًا.'; return; }
  if (password.length < 12) { $('backup-status').textContent = 'أدخل كلمة مرور النسخة (12 حرفًا على الأقل).'; return; }
  if (file.size > 4 * 1024 * 1024) { $('backup-status').textContent = 'حجم الملف يتجاوز 4 ميغابايت في هذه النسخة.'; return; }
  $('backup-import').disabled = true; $('backup-status').textContent = 'جارٍ فك التشفير والتحقق من بنية الملف…';
  try {
    const envelope = JSON.parse(await file.text());
    if (envelope.format !== 'trend2-next-encrypted-backup' || envelope.version !== 1 ||
        envelope.kdf !== 'PBKDF2-SHA256' || envelope.cipher !== 'AES-256-GCM' || envelope.iterations !== 310000) throw new Error('BACKUP_ENVELOPE_INVALID');
    const salt = base64ToBytes(envelope.salt), iv = base64ToBytes(envelope.iv), ciphertext = base64ToBytes(envelope.ciphertext);
    if (salt.length !== 16 || iv.length !== 12 || ciphertext.length < 16) throw new Error('BACKUP_CRYPTO_FIELDS_INVALID');
    const key = await deriveBackupKey(password, salt);
    let plain;
    try { plain = await crypto.subtle.decrypt({ name: 'AES-GCM', iv }, key, ciphertext); }
    catch { throw new Error('كلمة المرور غير صحيحة أو الملف تالف'); }
    const backup = JSON.parse(new TextDecoder().decode(plain));
    if (backup.format !== 'trend2-next-backup' || backup.schemaVersion !== 1) throw new Error('BACKUP_DATA_INVALID');
    if (!confirm('سيتم دمج الإعدادات والروابط والسجلات والمنتجات المحفوظة. لن تُحذف البيانات الحالية، ولن يتم تشغيل أي ماسح. هل تريد المتابعة؟')) return;
    const result = await api('/backup/restore', { method: 'POST', body: JSON.stringify({ backup }) });
    $('backup-status').textContent = 'نجحت الاستعادة: ' + result.restored.stores + ' متجرًا، ' + result.restored.links + ' رابطًا، ' + result.restored.listings + ' بطاقة، ' + result.restored.observations + ' ملاحظة سعر. الفحص يبقى متوقفًا.';
    await reloadStores(); await loadDashboard(); await loadListings();
  } catch (error) { $('backup-status').textContent = 'تعذرت الاستعادة: ' + error.message; }
  finally { $('backup-import').disabled = false; }
}

document.querySelectorAll('[data-tab]').forEach((button) => button.addEventListener('click', () => switchTab(button.dataset.tab)));
$('bulk-links-store').addEventListener('change', loadBulkLinks);
$('start-scan').addEventListener('click', requestScanStart);
$('scan-pause').addEventListener('click', () => requestDeviceCommand('scan_pause'));
$('scan-resume').addEventListener('click', () => requestDeviceCommand('scan_resume'));
$('scan-stop').addEventListener('click', () => requestDeviceCommand('scan_stop'));
$('scan-next').addEventListener('click', () => requestDeviceCommand('link_next'));
$('scan-refresh').addEventListener('click', refreshScanStatus);
$('bulk-link-submit').addEventListener('click', addBulkLinks);
$('listings-store').addEventListener('change', loadListings);
$('refresh-listings').addEventListener('click', loadListings);
$('refresh-monitor').addEventListener('click', loadDashboard);
$('refresh-health').addEventListener('click', refreshHealth);
$('refresh-events').addEventListener('click', () => loadEvents('all-events'));
$('backup-export').addEventListener('click', exportEncryptedBackup);
$('backup-import').addEventListener('click', importEncryptedBackup);
$('copy-report').addEventListener('click', async () => {
  try {
    const result = await api('/dashboard/summary');
    await navigator.clipboard.writeText(JSON.stringify({ generatedAt: new Date().toISOString(), summary: result.summary }, null, 2));
    toast('تم نسخ تقرير الحالة.');
  } catch (error) { toast('تعذر نسخ التقرير: ' + error.message); }
});

(async function init() {
  try {
    // Health is public and should remain visible even when the Mini App is opened outside Telegram.
    await refreshHealth();
    if (!tg?.initData) throw new Error('افتح اللوحة من Telegram Mini App لتسجيل الدخول بأمان.');
    await reloadStores();
    populateStoreSelectors();
    await Promise.all([loadDevices(), loadDashboard()]);
    let previous = 'control';
    try { previous = sessionStorage.getItem('trend2_active_tab') || 'control'; } catch {}
    switchTab(previous);
    $('connection').innerHTML = '<i></i> متصل'; $('connection').style.color = 'var(--ok)';
  } catch (error) {
    $('connection').textContent = 'غير متصل'; $('connection').style.color = 'var(--bad)';
    $('store-grid').textContent = error.message;
    $('worker-health-details').textContent = error.message;
  }
})();
