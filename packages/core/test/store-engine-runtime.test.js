import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const runtimeSource = readFileSync(
  new URL('../../../apps/android/app/src/main/assets/scanner/store-engine-runtime.js', import.meta.url),
  'utf8'
);
const adapterPaths = {
  amazon_tr: '../../../apps/android/app/src/main/assets/scanner/engines/amazon-tr.js',
  hepsiburada: '../../../apps/android/app/src/main/assets/scanner/engines/hepsiburada.js',
  teknosa: '../../../apps/android/app/src/main/assets/scanner/engines/teknosa.js',
  mediamarkt_tr: '../../../apps/android/app/src/main/assets/scanner/engines/mediamarkt-tr.js'
};

class FakeNode {
  constructor(tagName, attributes = {}, text = '') {
    this.tagName = tagName.toLowerCase();
    this.attributes = { ...attributes };
    this.className = attributes.class || '';
    this.ownText = text;
    this.children = [];
    this.parentElement = null;
    this.currentSrc = attributes.src || '';
    this.src = attributes.src || '';
    this.href = attributes.href || '';
  }

  append(child) {
    child.parentElement = this;
    this.children.push(child);
    return child;
  }

  get innerText() {
    return [this.ownText, ...this.children.map((node) => node.innerText)].filter(Boolean).join(' ');
  }

  get textContent() { return this.innerText; }
  getAttribute(name) { return this.attributes[name] ?? null; }
  getClientRects() { return [1]; }

  querySelectorAll(selector) {
    const selectors = selector.split(',').map((item) => item.trim());
    const found = [];
    const visit = (node) => {
      for (const child of node.children) {
        if (selectors.some((candidate) => candidate === child.selector ||
            (candidate.startsWith('.') && child.className.split(/\s+/).includes(candidate.slice(1))) ||
            (candidate.startsWith('a[') && child.tagName === 'a' && candidate.includes(child.href.includes('/dp/') ? '/dp/' : '__no_match__')))) {
          found.push(child);
        }
        visit(child);
      }
    };
    visit(this);
    return found;
  }

  querySelector(selector) {
    if (selector === '.product-title') return this.querySelectorAll(selector)[0] || null;
    if (selector === '.current-price') return this.querySelectorAll(selector)[0] || null;
    if (selector === '.old-price') return this.querySelectorAll(selector)[0] || null;
    if (selector === 'img.product-image') return this.querySelectorAll(selector)[0] || null;
    if (selector === '.product-card') return this.className.split(/\s+/).includes('product-card') ? this : null;
    return this.querySelectorAll(selector)[0] || null;
  }

  matches(selector) {
    return selector.split(',').some((candidate) => candidate.trim() === this.selector);
  }
}

function buildAmazonFixture() {
  const card = new FakeNode('article', { class: 'product-card', 'data-asin': 'B0TEST12345' });
  const anchor = card.append(new FakeNode('a', { href: 'https://www.amazon.com.tr/dp/B0TEST12345' }));
  anchor.selector = 'a[href*="/dp/"]';
  anchor.append(new FakeNode('span', { class: 'product-title' }, 'Test phone'));
  card.append(new FakeNode('span', { class: 'product-title' }, 'Test phone'));
  card.append(new FakeNode('span', { class: 'current-price' }, '1.299,90 TL'));
  card.append(new FakeNode('span', { class: 'old-price' }, '1.999,90 TL'));
  card.append(new FakeNode('img', { class: 'product-image', src: 'https://images.example.test/phone.jpg' }));
  return card;
}

function createEnvironment({ host = 'www.amazon.com.tr', nativeAck = true } = {}) {
  const url = new URL('https://' + host + '/s?k=telefon');
  const root = new FakeNode('body');
  root.scrollHeight = 900;
  const card = buildAmazonFixture();
  root.append(card);
  const events = [];
  const batches = [];
  let scanner = null;

  const document = {
    title: 'Search results',
    body: root,
    documentElement: { scrollHeight: 900 },
    visibilityState: 'visible',
    querySelectorAll(selector) {
      if (selector === 'script[type="application/ld+json"]') return [];
      if (selector === '.product-card') return [card];
      return [];
    },
    querySelector() { return null; }
  };

  const window = {
    location: url,
    innerHeight: 900,
    scrollY: 0,
    pageYOffset: 0,
    getComputedStyle() { return { display: 'block', visibility: 'visible', opacity: '1' }; },
    scrollTo() { this.scrollY = 0; this.pageYOffset = 0; },
    setTimeout(callback, delayMs) { return setTimeout(callback, Math.min(delayMs, 30)); },
    clearTimeout,
    Trend2NativeStoreScanner: {
      onEvent(raw) { events.push(JSON.parse(raw)); },
      onBatch(raw) {
        const batch = JSON.parse(raw);
        batches.push(batch);
        if (nativeAck) setTimeout(() => scanner?.ackBatch(batch.batchId, { ok: true }), 0);
        return true;
      }
    }
  };

  vm.runInNewContext(runtimeSource, {
    window, document, URL, Map, Set, Math, Date, Number, String, RegExp,
    Promise, Array, Object, JSON, Error, setTimeout, clearTimeout
  });
  scanner = window.Trend2StoreEngineFactory.create({
    storeId: 'amazon_tr',
    allowedHosts: ['amazon.com.tr', 'www.amazon.com.tr'],
    cardSelectors: ['.product-card'],
    productLinkSelector: 'a[href*="/dp/"]',
    titleSelectors: ['.product-title'],
    currentPriceSelectors: ['.current-price'],
    oldPriceSelectors: ['.old-price'],
    imageSelector: 'img.product-image',
    detailContainerSelector: 'main',
    searchPathPattern: /^\/(?:s|gp\/search)\//i,
    productDetailPattern: /\/dp\//i
  });
  return { window, document, events, batches, scanner };
}

function waitForComplete(events, timeoutMs = 5000) {
  return new Promise((resolve, reject) => {
    const started = Date.now();
    const poll = () => {
      const event = events.find((row) => row.type === 'scan-complete');
      if (event) return resolve(event);
      if (Date.now() - started > timeoutMs) return reject(new Error('scan completion timeout'));
      setTimeout(poll, 10);
    };
    poll();
  });
}

test('each additional retailer has a separate store-specific adapter configuration', () => {
  for (const [storeId, relativePath] of Object.entries(adapterPaths)) {
    const adapterSource = readFileSync(new URL(relativePath, import.meta.url), 'utf8');
    let config = null;
    const window = {
      Trend2StoreEngineFactory: {
        create(value) {
          config = value;
          return { storeId: value.storeId };
        }
      }
    };
    vm.runInNewContext(adapterSource, { window, Object, Array, String, RegExp });
    assert.ok(config, storeId + ' adapter did not register');
    assert.equal(config.storeId, storeId);
    assert.ok(config.allowedHosts.length >= 1);
    assert.ok(config.cardSelectors.length >= 1);
    assert.ok(config.productLinkSelector.length > 0);
    assert.ok(config.titleSelectors.length >= 1);
    assert.ok(config.currentPriceSelectors.length >= 1);
    assert.equal(config.allowedHosts.every((host) => !host.includes('/')), true);
  }
});

test('each store engine distinguishes supported search URLs from product detail URLs', () => {
  const expectations = {
    amazon_tr: { search: '/s', product: '/dp/B0TEST12345' },
    hepsiburada: { search: '/ara', product: '/telefon-p-HBCV000123' },
    teknosa: { search: '/arama', product: '/p/telefon-123456' },
    mediamarkt_tr: { search: '/search', product: '/product/telefon-123456' }
  };
  for (const [storeId, relativePath] of Object.entries(adapterPaths)) {
    const adapterSource = readFileSync(new URL(relativePath, import.meta.url), 'utf8');
    let config = null;
    const window = {
      Trend2StoreEngineFactory: {
        create(value) { config = value; return { storeId: value.storeId }; }
      }
    };
    vm.runInNewContext(adapterSource, { window, Object, Array, String, RegExp });
    const sample = expectations[storeId];
    assert.equal(config.searchPathPattern.test(sample.search), true, storeId + ' search path not recognized');
    assert.equal(config.productDetailPattern.test(sample.product), true, storeId + ' product detail path not recognized');
    assert.equal(config.searchPathPattern.test(sample.product), false, storeId + ' product path mistaken as search');
  }
});

test('runtime extracts visible DOM product facts and marks every batch local-only', async () => {
  const env = createEnvironment();
  const started = env.scanner.start({ maxScrollSteps: 4, maxDurationMs: 15000 });
  assert.equal(started.ok, true);
  const finished = await waitForComplete(env.events);
  assert.equal(finished.reason, 'PAGE_END_CONFIRMED');
  assert.equal(finished.extracted, 1);
  assert.equal(env.batches.length, 1);
  const payload = env.batches[0];
  assert.equal(payload.storeId, 'amazon_tr');
  assert.equal(payload.sourceApprovalState, 'SOURCE_APPROVAL_REQUIRED');
  assert.equal(payload.items.length, 1);
  const item = payload.items[0];
  assert.equal(item.listingId, 'B0TEST12345');
  assert.equal(item.title, 'Test phone');
  assert.equal(item.currentPriceMinor, 129990);
  assert.equal(item.referencePriceMinor, 199990);
  assert.equal(item.currency, 'TRY');
  assert.equal(item.localOnly, true);
  assert.equal(item.sourceApprovalState, 'SOURCE_APPROVAL_REQUIRED');
  assert.equal(item.serverSyncEligible, undefined);
});

test('runtime refuses a lookalike or unauthorized host before scanning', () => {
  const env = createEnvironment({ host: 'www.amazon.com.tr.attacker.example' });
  const result = env.scanner.start({ maxScrollSteps: 2 });
  assert.equal(result.ok, false);
  assert.equal(result.error, 'STORE_HOST_MISMATCH');
  assert.equal(env.batches.length, 0);
});

test('runtime never claims a product is saved if native local acknowledgement fails', async () => {
  const env = createEnvironment({ nativeAck: false });
  const result = env.scanner.start({ maxScrollSteps: 2 });
  assert.equal(result.ok, true);
  const finished = await waitForComplete(env.events);
  assert.equal(finished.reason, 'LOCAL_SAVE_FAILED');
  assert.equal(env.batches.length, 1);
});

test('runtime stops at a retailer challenge instead of trying to bypass it', async () => {
  const env = createEnvironment();
  env.document.title = 'Robot Check';
  const result = env.scanner.start({ maxScrollSteps: 2 });
  assert.equal(result.ok, true);
  const finished = await waitForComplete(env.events);
  assert.equal(finished.reason, 'CHALLENGE_DETECTED');
  assert.equal(env.batches.length, 0);
});
