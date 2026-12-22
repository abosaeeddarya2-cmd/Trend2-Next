import test from 'node:test';
import assert from 'node:assert/strict';
import { BUILTIN_STORES, StoreProfileRepository, validateStoreSettings, detectStoreUrl, calculateDiscountPercent, evaluateAdvertisedDiscount, evaluatePriceDrop, canonicalListingKey, validatePriceEvidence, createImageJobAfterPersist, DurableOutboxModel, ScanCoordinator, ScanLeaseRegistry } from '../src/index.js';
import { defaultSettingsFor } from '../src/catalog.js';

function profileRepo() { return new StoreProfileRepository(BUILTIN_STORES); }

test('built-in registry has independent profiles and unique IDs', () => {
  const repo = profileRepo();
  const stores = repo.list();
  assert.equal(stores.length, 5);
  assert.equal(new Set(stores.map((x) => x.storeId)).size, 5);
  assert.notEqual(repo.get('trendyol').settings, repo.get('amazon_tr').settings);
});

test('store settings validate numeric limits, activation preference and image policy', () => {
  const store = BUILTIN_STORES.find((x) => x.id === 'trendyol');
  const good = validateStoreSettings(store, { ...storeDefaults(store), minimumDiscountPercent: 80 });
  assert.equal(good.ok, true);
  const bad = validateStoreSettings(store, { ...storeDefaults(store), speedLevel: 11 });
  assert.equal(bad.ok, false);
  const image = validateStoreSettings(store, { ...storeDefaults(store), imageAfterMatch: false });
  assert.equal(image.ok, true);
  const enabled = validateStoreSettings(store, { ...storeDefaults(store), enabled: true });
  assert.equal(enabled.ok, true);
  const unknown = validateStoreSettings(store, { rogueFlag: true });
  assert.equal(unknown.ok, false);
});
function storeDefaults(store) {
  const repo = profileRepo();
  return repo.get(store.id).settings;
}

test('settings updates are versioned and isolated between stores', () => {
  const repo = profileRepo();
  const trend = repo.get('trendyol');
  const changed = repo.updateSettings('trendyol', { minimumDiscountPercent: 83 }, trend.settingsVersion);
  assert.equal(changed.ok, true);
  assert.equal(changed.profile.settings.minimumDiscountPercent, 83);
  assert.equal(repo.get('amazon_tr').settings.minimumDiscountPercent, 70);
  assert.equal(repo.updateSettings('trendyol', { speedLevel: 9 }, trend.settingsVersion).error, 'VERSION_CONFLICT');
});

test('new custom store can be added as browse-only without pretending it has an adapter', () => {
  const repo = profileRepo();
  const added = repo.addCustomProfile({ id: 'new_market', name: 'New Market', origins: ['https://shop.example'] });
  assert.equal(added.ok, true);
  assert.equal(added.profile.readiness, 'BROWSE_ONLY');
  assert.equal(added.profile.adapterId, null);
  assert.equal(added.profile.settings.enabled, false);
  assert.equal(repo.addCustomProfile({ id: 'unsafe_market', name: 'Unsafe', origins: ['http://shop.example'] }).ok, false);
});

test('archive and restore preserve the store profile while always returning disabled', () => {
  const repo = profileRepo();
  assert.equal(repo.archive('trendyol'), true);
  assert.equal(repo.get('trendyol'), null);
  assert.equal(repo.get('trendyol', true), null); // archived profiles are omitted from active get by contract
  assert.equal(repo.restore('trendyol'), true);
  const restored = repo.get('trendyol');
  assert.equal(restored.settings.enabled, false);
});

test('store router accepts exact HTTPS origins only and respects readiness/route gate', () => {
  const repo = profileRepo();
  const stores = repo.list();
  assert.equal(detectStoreUrl('https://www.trendyol.com/', stores).storeId, 'trendyol');
  assert.equal(detectStoreUrl('http://www.trendyol.com/', stores).reason, 'UNTRUSTED_URL');
  assert.equal(detectStoreUrl('https://evil-trendyol.com/', stores).reason, 'UNKNOWN_STORE');
  assert.notEqual(detectStoreUrl('https://www.amazon.com.tr/dp/B0XXX', stores).status, 'SCAN_READY');
});

test('discount uses exact price pair, inclusive threshold, and rejects conflicting badge', () => {
  assert.equal(calculateDiscountPercent(3000, 10000), 70);
  assert.equal(calculateDiscountPercent(0, 10000), null);
  const settings = { minimumDiscountPercent: 70, discountEvidence: 'price_pair_and_badge', badgeTolerancePercent: 1 };
  const exact = evaluateAdvertisedDiscount({ currentPriceMinor: 3000, referencePriceMinor: 10000, advertisedDiscountPercent: 70, currency: 'TRY' }, settings);
  assert.equal(exact.qualified, true);
  const mismatch = evaluateAdvertisedDiscount({ currentPriceMinor: 3000, referencePriceMinor: 10000, advertisedDiscountPercent: 99, currency: 'TRY' }, settings);
  assert.equal(mismatch.status, 'UNKNOWN');
});

test('verified 100 percent badge qualifies inclusively when minor-unit rounding yields 99.99 percent', () => {
  const result = evaluateAdvertisedDiscount({
    currentPriceMinor: 1,
    referencePriceMinor: 10000,
    advertisedDiscountPercent: 100,
    currency: 'TRY',
  }, { minimumDiscountPercent: 100, discountEvidence: 'price_pair_and_badge', badgeTolerancePercent: 1 });
  assert.equal(result.qualified, true);
  assert.equal(result.thresholdPercent, 100);
  assert.equal(result.calculatedDiscountPercent, 99.99);
});
test('price-drop compares only the exact same offer identity and needs confirmed history', () => {
  const current = { storeId: 'amazon_tr', listingId: 'asin1', sellerKey: 'sellerA', variantKey: 'black-128', condition: 'new', currency: 'TRY', priceBasis: 'item', priceMinor: 80000, observedAt: 1_700_000_000_000 };
  const history = [
    { ...current, priceMinor: 100000, observedAt: current.observedAt - 86400_000, confirmed: true },
    { ...current, sellerKey: 'sellerB', priceMinor: 180000, observedAt: current.observedAt - 1000, confirmed: true },
    { ...current, priceMinor: 200000, condition: 'used', observedAt: current.observedAt - 1000, confirmed: true },
  ];
  const result = evaluatePriceDrop(current, history, { historyDays: 90, minimumDropPercent: 10, minimumDropAmountMinor: 10000, baselinePolicy: 'highest_confirmed_in_window' });
  assert.equal(result.qualified, true);
  assert.equal(result.baselinePriceMinor, 100000);
  assert.equal(evaluatePriceDrop(current, [], { historyDays: 90, minimumDropPercent: 5, minimumDropAmountMinor: 1 }).status, 'UNKNOWN');
});

test('listing identity includes store, seller, variant, condition, currency, and price basis', () => {
  const key = canonicalListingKey({ storeId: 's', listingId: 'p', sellerKey: 'seller', variantKey: 'blue', condition: 'new', currency: 'TRY', priceBasis: 'item' });
  assert.match(key, /sellerKey=seller/);
  assert.throws(() => canonicalListingKey({ storeId: 's' }), /Missing identity/);
});

test('evidence validation rejects invalid price context and image URL schemes', () => {
  const base = { listingId: 'p1', title: 'Product', currentPriceMinor: 1000, currency: 'TRY', sellerKey: 's1', variantKey: 'v1', condition: 'new', priceBasis: 'item', imageUrl: 'https://cdn.example/img.jpg' };
  assert.equal(validatePriceEvidence(base).ok, true);
  assert.equal(validatePriceEvidence({ ...base, priceContextText: 'price per unit' }).ok, false);
  assert.equal(validatePriceEvidence({ ...base, priceContextText: 'kupon ile 99 TL' }).ok, false);
  assert.equal(validatePriceEvidence({ ...base, priceContextText: 'kargo dahil 99 TL' }).ok, false);
  assert.equal(validatePriceEvidence({ ...base, priceContextText: '12 x 99 TL taksit' }).ok, false);
  assert.equal(validatePriceEvidence({ ...base, priceContextText: '39,87 TL / adet' }).ok, false);
  assert.equal(validatePriceEvidence({ ...base, priceContextText: '39,87 TL / kg' }).ok, false);
  const cartPrice = {
    ...base, currentPriceMinor: 49980, priceBasis: 'CART_CONDITIONAL',
    priceContextText: '499,80 TL · 2.499 TL',
    priceLabelContextText: 'Sepette %80 İndirim · 499,80 TL · 2.499 TL',
  };
  assert.equal(validatePriceEvidence(cartPrice).ok, true);
  assert.equal(validatePriceEvidence({ ...cartPrice, currentPriceMinor: 8000 }).ok, false);
  assert.equal(validatePriceEvidence({ ...cartPrice, priceLabelContextText: 'Sepette %80 İndirim' }).ok, false);
  assert.equal(validatePriceEvidence({ ...base, imageUrl: 'http://127.0.0.1/secret' }).ok, false);
});

test('image job only exists after qualification and durable persistence', () => {
  const evidence = { imageUrl: 'https://cdn.example/item.jpg' };
  assert.equal(createImageJobAfterPersist({ evidence, qualification: { qualified: true }, persistedListingId: null, eventId: 'e1' }), null);
  assert.equal(createImageJobAfterPersist({ evidence, qualification: { qualified: false }, persistedListingId: 'l1', eventId: 'e1' }), null);
  assert.equal(createImageJobAfterPersist({ evidence, qualification: { qualified: true }, persistedListingId: 'l1', eventId: 'e1' }).createdAfterQualification, true);
  assert.equal(createImageJobAfterPersist({ evidence, qualification: { qualified: true }, persistedListingId: 'l1', eventId: 'e1', imageAfterMatch: false }), null);
});

test('outbox is idempotent and rejects duplicate sends after receipt', () => {
  const outbox = new DurableOutboxModel();
  const first = outbox.enqueue({ idempotencyKey: 'listing1-cycle1', payload: { title: 'A' } });
  assert.equal(first.created, true);
  assert.equal(outbox.enqueue({ idempotencyKey: 'listing1-cycle1', payload: { title: 'A' } }).created, false);
  const [claim] = outbox.claimBatch(1, 'worker-1');
  assert.equal(outbox.transition(claim.id, 'sent', { leaseId: 'worker-1' }).error, 'RECEIPT_REQUIRED');
  assert.equal(outbox.transition(claim.id, 'sent', { leaseId: 'worker-1', receipt: { messageId: 123 } }).ok, true);
  assert.equal(outbox.manualRetry(claim.id).error, 'MANUAL_RETRY_NOT_ALLOWED');
});

test('uncertain delivery is never automatically claimed or manually resent', () => {
  const outbox = new DurableOutboxModel();
  const record = outbox.enqueue({ idempotencyKey: 'uncertain-1', payload: {} }).record;
  outbox.claimBatch(1, 'w1');
  assert.equal(outbox.transition(record.id, 'uncertain', { leaseId: 'w1', error: 'network lost after send' }).ok, true);
  assert.equal(outbox.claimBatch(10, 'w2').length, 0);
  assert.equal(outbox.manualRetry(record.id).error, 'MANUAL_RETRY_NOT_ALLOWED');
});

test('12 notifications send in acknowledged 5+5+2 batches without repeats', () => {
  const outbox = new DurableOutboxModel();
  for (let i = 0; i < 12; i += 1) outbox.enqueue({ idempotencyKey: `k${i}`, payload: { n: i } });
  const sent = [];
  for (const limit of [5, 5, 5]) {
    const batch = outbox.claimBatch(limit, `lease-${sent.length}`);
    for (const item of batch) {
      outbox.transition(item.id, 'sent', { leaseId: item.lease.id, receipt: { messageId: sent.length + 1 } });
      sent.push(item.id);
    }
  }
  assert.equal(sent.length, 12);
  assert.equal(new Set(sent).size, 12);
  assert.equal(outbox.claimBatch(10, 'retry').length, 0);
});

test('coordinator persists sequential semantics and does not advance before durable completion', () => {
  const links = [{ id: '1', storeId: 'trendyol', enabled: true }, { id: '2', storeId: 'amazon_tr', enabled: true }];
  const c = new ScanCoordinator({ links, mode: 'once', allowedStoreIds: ['trendyol', 'amazon_tr'] });
  assert.equal(c.next().link.id, '1');
  assert.equal(c.next().reason, 'CURRENT_LINK_NOT_FINISHED');
  assert.equal(c.finish({ success: true, durable: false }).reason, 'CURRENT_LINK_NOT_DURABLE');
  assert.equal(c.finish({ success: true, durable: true }).cursor, 1);
  assert.equal(c.next().link.id, '2');
  c.finish({ success: true, durable: true });
  assert.equal(c.next().reason, 'ONCE_CYCLE_COMPLETE');
});

test('continuous coordinator wraps only after the final durable link completion', () => {
  const c = new ScanCoordinator({ links: [{ id: 'a', storeId: 'x', enabled: true }], mode: 'continuous', allowedStoreIds: ['x'] });
  assert.equal(c.next().link.id, 'a'); c.finish({ success: true, durable: true });
  assert.equal(c.next().link.id, 'a');
});


test('scan leases prevent concurrent owners and fencing token rejects stale workers', () => {
  const registry = new ScanLeaseRegistry();
  const first = registry.acquire({ storeId: 'trendyol', linkId: 'link1', ownerId: 'worker-a', now: 1000, ttlMs: 5000 });
  assert.equal(first.ok, true);
  const blocked = registry.acquire({ storeId: 'trendyol', linkId: 'link1', ownerId: 'worker-b', now: 2000, ttlMs: 5000 });
  assert.equal(blocked.error, 'LEASE_HELD');
  const expiredTakeover = registry.acquire({ storeId: 'trendyol', linkId: 'link1', ownerId: 'worker-b', now: 7000, ttlMs: 5000 });
  assert.equal(expiredTakeover.lease.fencingToken, first.lease.fencingToken + 1);
  assert.equal(registry.isCurrent({ storeId: 'trendyol', linkId: 'link1', ownerId: 'worker-a', fencingToken: first.lease.fencingToken, now: 7001 }), false);
  assert.equal(registry.isCurrent({ storeId: 'trendyol', linkId: 'link1', ownerId: 'worker-b', fencingToken: expiredTakeover.lease.fencingToken, now: 7001 }), true);
});


test('unapproved stores can save activation preference without changing scan readiness', () => {
  const repo = profileRepo();
  const store = repo.get('amazon_tr');
  const result = repo.updateSettings('amazon_tr', { enabled: true }, store.settingsVersion);
  assert.equal(result.ok, true);
  assert.equal(result.profile.settings.enabled, true);
  assert.equal(result.profile.readiness, 'SOURCE_APPROVAL_REQUIRED');
});

test('new store cannot claim an origin already assigned to another active store', () => {
  const repo = profileRepo();
  const result = repo.addCustomProfile({ id: 'fake_trendyol', name: 'Fake', origins: ['https://www.trendyol.com'] });
  assert.equal(result.ok, false);
  assert.equal(result.error, 'ORIGIN_ALREADY_REGISTERED');
});

test('all store profiles have independently configurable cycle mode', () => {
  const repo = profileRepo();
  const store = repo.get('amazon_tr');
  assert.equal(store.settings.cycleMode, 'continuous');
  const updated = repo.updateSettings('amazon_tr', { cycleMode: 'once' }, store.settingsVersion);
  assert.equal(updated.ok, true);
  assert.equal(updated.profile.settings.cycleMode, 'once');
  assert.equal(repo.get('trendyol').settings.cycleMode, 'continuous');
});


test('all built-in stores expose the same core price reference, seller, condition, and monitoring controls', () => {
  const keys = ['monitorMode', 'minimumDiscountPercent', 'minimumDropPercent', 'minimumDropAmountMinor', 'historyDays', 'baselinePolicy', 'sellerPolicy', 'conditionPolicy', 'speedLevel', 'scanIntervalMinutes', 'cycleMode'];
  for (const store of BUILTIN_STORES) {
    const defaults = defaultSettingsFor(store);
    for (const key of keys) assert.ok(Object.hasOwn(defaults, key), `${store.id} missing ${key}`);
    assert.deepEqual(store.configurationModes, ['advertised_discount', 'price_history_drop']);
    assert.equal(defaults.imageAfterMatch, true);
  }
});

test('every built-in store accepts independent updates for all shared monitoring controls', () => {
  const repo = profileRepo();
  for (const store of BUILTIN_STORES) {
    const current = repo.get(store.id);
    const result = repo.updateSettings(store.id, {
      monitorMode: 'price_history_drop', baselinePolicy: 'previous_confirmed',
      minimumDropPercent: 8, minimumDropAmountMinor: 1500, historyDays: 120,
      sellerPolicy: 'same_seller', conditionPolicy: 'same_condition',
      speedLevel: 8, scanIntervalMinutes: 30, cycleMode: 'once',
    }, current.settingsVersion);
    assert.equal(result.ok, true, `${store.id}: ${JSON.stringify(result)}`);
    assert.equal(result.profile.settings.monitorMode, 'price_history_drop');
    assert.equal(result.profile.settings.baselinePolicy, 'previous_confirmed');
    assert.equal(repo.get(store.id).settings.cycleMode, 'once');
  }
});


test('archived custom stores keep origin ownership and cannot be shadowed by a new profile', () => {
  const repo = profileRepo();
  const added = repo.addCustomProfile({ id: 'custom_market', name: 'Custom Market', origins: ['https://shop.custom.example'] });
  assert.equal(added.ok, true);
  assert.equal(repo.archive('custom_market'), true);
  const shadow = repo.addCustomProfile({ id: 'replacement_market', name: 'Replacement Market', origins: ['https://shop.custom.example'] });
  assert.equal(shadow.ok, false);
  assert.equal(shadow.error, 'ORIGIN_ALREADY_REGISTERED');
  assert.equal(repo.restore('custom_market'), true);
  assert.equal(repo.get('custom_market').settings.enabled, false);
});
