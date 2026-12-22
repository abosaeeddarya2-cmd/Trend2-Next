import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import vm from 'node:vm';

const runnerSource = await readFile(
  new URL('../../../apps/android/app/src/main/assets/scanner/trendyol-runner.js', import.meta.url),
  'utf8'
);

test('Trendyol scanner waits for initial React product anchors and reports readiness failure explicitly', async () => {
  const events = [];
  const pageUrl = new URL('https://www.trendyol.com/sr?pi=12');
  const cryptoApi = { randomUUID: () => 'readiness-test-session' };
  const windowObject = {
    crypto: cryptoApi,
    innerHeight: 800,
    scrollY: 0,
    pageYOffset: 0,
    getComputedStyle: () => ({ display: 'block', visibility: 'visible', opacity: '1' }),
    scrollBy: () => {},
    setTimeout,
    clearTimeout,
    Trend2NativeScanner: {
      onEvent(payload) {
        events.push(JSON.parse(payload));
        return true;
      },
      onBatch: () => true
    }
  };
  const documentObject = {
    visibilityState: 'visible',
    readyState: 'complete',
    body: { innerText: '', scrollHeight: 800 },
    documentElement: { scrollHeight: 800 },
    querySelectorAll: () => [],
    querySelector: () => null,
    addEventListener: () => {},
    removeEventListener: () => {}
  };
  const context = {
    window: windowObject,
    document: documentObject,
    location: pageUrl,
    crypto: cryptoApi,
    setTimeout,
    clearTimeout,
    URL,
    console
  };

  vm.runInNewContext(runnerSource, context, { timeout: 1000 });
  assert.equal(windowObject.Trend2TrendyolScanner.version, '0.1.9');
  const started = windowObject.Trend2TrendyolScanner.start({ initialContentGraceMs: 5000 });
  assert.equal(started.ok, true);

  const finished = await new Promise((resolve, reject) => {
    const timeout = setTimeout(() => reject(new Error('scanner readiness test timed out')), 8000);
    const poll = setInterval(() => {
      const event = events.find((entry) => entry.type === 'finished');
      if (event) {
        clearTimeout(timeout);
        clearInterval(poll);
        resolve(event);
      }
    }, 25);
  });

  assert.ok(events.some((entry) => entry.type === 'waiting-for-products'));
  assert.ok(events.some((entry) => entry.type === 'page-content-not-ready'));
  assert.equal(finished.reason, 'PRODUCT_LIST_NOT_READY');
  assert.equal(finished.steps, 0);
});
