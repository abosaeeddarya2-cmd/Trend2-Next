import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const gateSource = readFileSync(
  new URL('../../../apps/android/app/src/main/assets/scanner/image-gate.js', import.meta.url),
  'utf8'
);
const PRODUCT_IMAGE = 'https://cdn.dsmcdn.com/mnresize/1200/1800/abc.webp';
const PLACEHOLDER = 'data:image/gif;base64,R0lGODlhAQABAAD/ACwAAAAAAQABAAACADs=';

class FakeElement {
  constructor(tagName) {
    this.nodeType = 1;
    this.tagName = String(tagName).toUpperCase();
    this.attributes = new Map();
    this.children = [];
    this.parentElement = null;
    this._innerHTML = '';
  }
  setAttribute(name, value) { this.attributes.set(String(name).toLowerCase(), String(value)); }
  removeAttribute(name) { this.attributes.delete(String(name).toLowerCase()); }
  getAttribute(name) {
    const key = String(name).toLowerCase();
    return this.attributes.has(key) ? this.attributes.get(key) : null;
  }
  hasAttribute(name) { return this.attributes.has(String(name).toLowerCase()); }
  appendChild(child) { child.parentElement = this; this.children.push(child); return child; }
  querySelectorAll(selector) {
    const accepted = String(selector).split(',').map((part) => {
      const match = /^\s*(img|source)\b/i.exec(part);
      return match ? match[1].toUpperCase() : '';
    }).filter(Boolean);
    const found = [];
    const visit = (node) => {
      for (const child of node.children || []) {
        if (accepted.includes(child.tagName)) found.push(child);
        visit(child);
      }
    };
    visit(this);
    return found;
  }
}
Object.defineProperty(FakeElement.prototype, 'innerHTML', {
  configurable: true,
  enumerable: true,
  get() { return this._innerHTML; },
  set(value) { this._innerHTML = String(value); }
});
Object.defineProperty(FakeElement.prototype, 'outerHTML', {
  configurable: true,
  enumerable: true,
  get() { return this._innerHTML; },
  set(value) { this._innerHTML = String(value); }
});

class FakeImage extends FakeElement {
  constructor() { super('img'); }
}
Object.defineProperty(FakeImage.prototype, 'src', {
  configurable: true,
  get() { return this.getAttribute('src') || ''; },
  set(value) { this.setAttribute('src', value); }
});
Object.defineProperty(FakeImage.prototype, 'srcset', {
  configurable: true,
  get() { return this.getAttribute('srcset') || ''; },
  set(value) { this.setAttribute('srcset', value); }
});

class FakeSource extends FakeElement {
  constructor() { super('source'); }
}
Object.defineProperty(FakeSource.prototype, 'srcset', {
  configurable: true,
  get() { return this.getAttribute('srcset') || ''; },
  set(value) { this.setAttribute('srcset', value); }
});

class FakeDocument {
  write() {}
  writeln() {}
}
class FakeRange {
  createContextualFragment(value) { return value; }
}
class FakeMutationObserver {
  constructor(callback) { this.callback = callback; }
  observe() {}
}
const patchedPrototypeMembers = [
  [FakeElement.prototype, 'setAttribute'],
  [FakeElement.prototype, 'innerHTML'],
  [FakeElement.prototype, 'outerHTML'],
  [FakeImage.prototype, 'src'],
  [FakeImage.prototype, 'srcset'],
  [FakeSource.prototype, 'srcset'],
  [FakeDocument.prototype, 'write'],
  [FakeDocument.prototype, 'writeln'],
  [FakeRange.prototype, 'createContextualFragment']
].map(([prototype, key]) => [prototype, key, Object.getOwnPropertyDescriptor(prototype, key)]);

function resetPatchedPrototypes() {
  for (const [prototype, key, descriptor] of patchedPrototypeMembers) {
    if (descriptor) Object.defineProperty(prototype, key, descriptor);
    else delete prototype[key];
  }
}

function loadGate() {
  resetPatchedPrototypes();
  const window = {};
  const context = {
    window,
    location: { href: 'https://www.trendyol.com/sr?q=test' },
    document: new FakeDocument(),
    Element: FakeElement,
    HTMLImageElement: FakeImage,
    HTMLSourceElement: FakeSource,
    Document: FakeDocument,
    Range: FakeRange,
    MutationObserver: FakeMutationObserver,
    URL
  };
  vm.runInNewContext(gateSource, context);
  return window.__TREND2_IMAGE_GATE_V1__;
}

test('defers Trendyol CDN product images until a matched card is released', () => {
  const gate = loadGate();
  const card = new FakeElement('article');
  const image = card.appendChild(new FakeImage());

  image.src = PRODUCT_IMAGE;
  assert.equal(image.getAttribute('src'), PLACEHOLDER);
  assert.equal(gate.getStats().releasedImages, 0);

  assert.equal(gate.releaseCard(card, 1), 1);
  assert.equal(image.getAttribute('src'), PRODUCT_IMAGE);
  assert.equal(gate.getStats().releasedImages, 1);
});

test('does not defer non-product image hosts or insecure URLs', () => {
  const gate = loadGate();
  const card = new FakeElement('article');
  const external = card.appendChild(new FakeImage());
  const insecure = card.appendChild(new FakeImage());

  external.src = 'https://images.example.net/photo.webp';
  insecure.src = 'http://cdn.dsmcdn.com/mnresize/photo.webp';

  assert.equal(external.getAttribute('src'), 'https://images.example.net/photo.webp');
  assert.equal(insecure.getAttribute('src'), 'http://cdn.dsmcdn.com/mnresize/photo.webp');
  assert.equal(gate.releaseCard(card, 2), 0);
});

test('restores the matching picture source and image source together', () => {
  const gate = loadGate();
  const card = new FakeElement('article');
  const picture = card.appendChild(new FakeElement('picture'));
  const source = picture.appendChild(new FakeSource());
  const image = picture.appendChild(new FakeImage());
  const sourceSet = PRODUCT_IMAGE + ' 1x, ' + PRODUCT_IMAGE + '?size=large 2x';

  source.srcset = sourceSet;
  image.src = PRODUCT_IMAGE;

  assert.equal(source.getAttribute('srcset'), null);
  assert.equal(gate.getStats().deferredSourceCount, 1);
  assert.equal(image.getAttribute('src'), PLACEHOLDER);
  assert.equal(gate.releaseCard(card, 1), 1);
  const stats = gate.getStats();
  assert.equal(stats.releasedImages, 1);
  assert.equal(stats.maxReleasedImages, 500);
  assert.equal(stats.deferredSourceCount, 1);
  assert.equal(stats.releasedSourceCount, 1);
  assert.equal(stats.cardSourceCount, 1);
  assert.equal(source.getAttribute('srcset'), sourceSet);
  assert.equal(image.getAttribute('src'), PRODUCT_IMAGE);
});

test('rewrites image markup before the browser can fetch its product URL', () => {
  loadGate();
  const host = new FakeElement('div');
  host.innerHTML = '<img src="' + PRODUCT_IMAGE + '" alt="product">';
  assert.match(host.innerHTML, /data-t2-gate-src=/);
  assert.match(host.innerHTML, /src="data:image\/gif;base64,/);
});
