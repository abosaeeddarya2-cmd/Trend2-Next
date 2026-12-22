(function (window) {
  'use strict';

  if (window.Trend2StoreEngineFactory) return;

  function textOf(node) {
    return String(node && (node.innerText || node.textContent || '') || '').replace(/\s+/g, ' ').trim();
  }

  function parsePriceMinor(value) {
    if (typeof value === 'number' && Number.isFinite(value)) {
      const minor = Math.round(value * 100);
      return minor > 0 ? minor : null;
    }
    let raw = String(value || '').replace(/[^0-9.,]/g, '');
    if (!raw) return null;
    const comma = raw.lastIndexOf(',');
    const dot = raw.lastIndexOf('.');
    if (comma >= 0 && dot >= 0) {
      const decimal = Math.max(comma, dot);
      const fraction = raw.length - decimal - 1;
      raw = fraction > 0 && fraction <= 2
        ? raw.slice(0, decimal).replace(/[.,]/g, '') + '.' + raw.slice(decimal + 1)
        : raw.replace(/[.,]/g, '');
    } else if (comma >= 0) {
      const fraction = raw.length - comma - 1;
      raw = fraction > 0 && fraction <= 2
        ? raw.slice(0, comma).replace(/,/g, '') + '.' + raw.slice(comma + 1)
        : raw.replace(/,/g, '');
    } else if (dot >= 0) {
      const fraction = raw.length - dot - 1;
      raw = fraction > 0 && fraction <= 2
        ? raw.slice(0, dot).replace(/\./g, '') + '.' + raw.slice(dot + 1)
        : raw.replace(/\./g, '');
    }
    const amount = Number(raw);
    if (!Number.isFinite(amount) || amount <= 0) return null;
    const minor = Math.round(amount * 100);
    return minor > 0 ? minor : null;
  }

  function jsonLdProducts() {
    const found = [];
    function visit(value, depth) {
      if (!value || typeof value !== 'object' || depth > 8) return;
      if (Array.isArray(value)) {
        value.forEach(function (item) { visit(item, depth + 1); });
        return;
      }
      const type = value['@type'];
      if (type === 'Product' || (Array.isArray(type) && type.indexOf('Product') >= 0)) found.push(value);
      Object.keys(value).forEach(function (key) {
        if (key !== 'image' && key !== 'offers') visit(value[key], depth + 1);
      });
    }
    Array.prototype.forEach.call(document.querySelectorAll('script[type="application/ld+json"]'), function (script) {
      try { visit(JSON.parse(script.textContent || ''), 0); } catch (_) {}
    });
    return found;
  }

  function firstText(root, selectors) {
    for (let i = 0; i < selectors.length; i += 1) {
      try {
        const node = root.querySelector(selectors[i]);
        const value = textOf(node);
        if (value) return value;
      } catch (_) {}
    }
    return '';
  }

  function firstPrice(root, selectors) {
    for (let i = 0; i < selectors.length; i += 1) {
      try {
        const nodes = root.querySelectorAll(selectors[i]);
        for (let j = 0; j < nodes.length; j += 1) {
          const node = nodes[j];
          const raw = node.getAttribute('content') || node.getAttribute('data-price') ||
            node.getAttribute('value') || textOf(node);
          const value = parsePriceMinor(raw);
          if (value) return value;
        }
      } catch (_) {}
    }
    return null;
  }

  function visible(node) {
    if (!node || !node.getClientRects || !node.getClientRects().length) return false;
    try {
      const style = window.getComputedStyle(node);
      return style.display !== 'none' && style.visibility !== 'hidden' && Number(style.opacity || 1) > 0;
    } catch (_) { return true; }
  }

  function productIdFromUrl(url) {
    const path = String(url || '').split('?')[0];
    const patterns = [
      /\/dp\/([A-Z0-9]{8,14})(?:\/|$)/i,
      /\/gp\/product\/([A-Z0-9]{8,14})(?:\/|$)/i,
      /(?:product|p|prd|sku)[-_/]([A-Z0-9]{5,24})(?:[-_/]|$)/i,
      /[-_]([A-Z0-9]{7,24})(?:\.html)?$/i
    ];
    for (let i = 0; i < patterns.length; i += 1) {
      const match = path.match(patterns[i]);
      if (match) return match[1].toUpperCase();
    }
    let hash = 2166136261;
    for (let j = 0; j < path.length; j += 1) {
      hash ^= path.charCodeAt(j);
      hash = Math.imul(hash, 16777619);
    }
    return 'URL' + (hash >>> 0).toString(36).toUpperCase();
  }

  function sameSiteProductUrl(raw, config) {
    try {
      const url = new URL(raw, window.location.href);
      if (url.protocol !== 'https:' || config.allowedHosts.indexOf(url.hostname.toLowerCase()) < 0) return null;
      const path = url.pathname.toLowerCase();
      if (!path || path === '/' || config.searchPathPattern.test(path)) return null;
      url.hash = '';
      return url.href;
    } catch (_) { return null; }
  }

  function create(config) {
    let busy = false;
    let stopRequested = false;
    let sessionId = '';
    let batchSequence = 0;
    const pendingAcks = new Map();
    let seen = new Set();
    let lastCount = 0;

    function emit(type, data) {
      const payload = Object.assign({ type: type, storeId: config.storeId, sessionId: sessionId, at: new Date().toISOString() }, data || {});
      try {
        if (window.Trend2NativeStoreScanner && typeof window.Trend2NativeStoreScanner.onEvent === 'function') {
          window.Trend2NativeStoreScanner.onEvent(JSON.stringify(payload));
        }
      } catch (_) {}
    }

    function readJsonLdProduct(products) {
      const structuredProducts = products || [];
      const candidate = structuredProducts.find(function (product) {
        const rawUrl = typeof product.url === 'string' ? product.url : product.url && product.url['@id'];
        const normalized = rawUrl ? sameSiteProductUrl(rawUrl, config) : null;
        return normalized && (normalized === window.location.href.split('#')[0] ||
          normalized === window.location.origin + window.location.pathname);
      });
      if (candidate) return candidate;
      return structuredProducts.length === 1 ? structuredProducts[0] : null;
    }

    function extractCard(card, isDetail, structuredProducts) {
      if (!card || !visible(card)) return null;
      const anchors = [];
      if (card.matches && card.matches(config.productLinkSelector)) anchors.push(card);
      try {
        Array.prototype.push.apply(anchors, card.querySelectorAll(config.productLinkSelector));
      } catch (_) {}
      let productUrl = null;
      for (let i = 0; i < anchors.length && !productUrl; i += 1) {
        productUrl = sameSiteProductUrl(anchors[i].href || anchors[i].getAttribute('href'), config);
      }
      if (!productUrl && isDetail) productUrl = sameSiteProductUrl(window.location.href, config);
      if (!productUrl) return null;

      const structured = readJsonLdProduct(structuredProducts);
      const structuredOffer = structured && (Array.isArray(structured.offers) ? structured.offers[0] : structured.offers);
      const title = firstText(card, config.titleSelectors) ||
        String(structured && structured.name || '').trim() ||
        (isDetail ? textOf(document.querySelector('h1')) : '');
      if (!title || title.length < 2) return null;

      const currentPrice = firstPrice(card, config.currentPriceSelectors) ||
        parsePriceMinor(structuredOffer && structuredOffer.price) ||
        parsePriceMinor(structuredOffer && structuredOffer.lowPrice);
      if (!currentPrice) return null;
      const oldPrice = firstPrice(card, config.oldPriceSelectors) ||
        parsePriceMinor(structuredOffer && structuredOffer.highPrice) ||
        parsePriceMinor(structured && structured.referencePrice);
      const referencePrice = oldPrice && oldPrice > currentPrice ? oldPrice : null;

      let imageUrl = '';
      try {
        const image = card.querySelector(config.imageSelector);
        imageUrl = image && (image.currentSrc || image.getAttribute('data-src') || image.getAttribute('src')) || '';
        if (!imageUrl && structured) {
          const imageValue = Array.isArray(structured.image) ? structured.image[0] : structured.image;
          imageUrl = typeof imageValue === 'string' ? imageValue : imageValue && imageValue.url || '';
        }
        if (imageUrl) {
          const parsedImage = new URL(imageUrl, window.location.href);
          imageUrl = parsedImage.protocol === 'https:' ? parsedImage.href : '';
        }
      } catch (_) { imageUrl = ''; }

      const productId = card.getAttribute('data-asin') ||
        card.getAttribute('data-product-id') ||
        card.getAttribute('data-sku') ||
        (structured && (structured.sku || structured.productID || structured.mpn)) ||
        productIdFromUrl(productUrl);
      const sellerKey = card.getAttribute('data-merchant-id') ||
        card.getAttribute('data-seller-id') || 'unknown';
      const calculatedDiscount = referencePrice
        ? Math.max(0, Math.min(100, (referencePrice - currentPrice) * 100 / referencePrice))
        : null;

      return {
        storeId: config.storeId,
        listingId: String(productId).slice(0, 100),
        title: title.slice(0, 240),
        productUrl: productUrl,
        url: productUrl,
        currentPriceMinor: currentPrice,
        referencePriceMinor: referencePrice,
        calculatedDiscountPercent: calculatedDiscount,
        currency: 'TRY',
        sellerKey: String(sellerKey).slice(0, 100),
        variantKey: String(card.getAttribute('data-variant-id') || 'default').slice(0, 100),
        condition: 'NEW',
        priceBasis: 'VISIBLE_BUY_NOW',
        imageUrl: imageUrl.slice(0, 2048),
        imageUrls: imageUrl ? [imageUrl.slice(0, 2048)] : [],
        observedAt: new Date().toISOString(),
        localOnly: true,
        sourceApprovalState: 'SOURCE_APPROVAL_REQUIRED',
        sourceEvidence: structured ? 'VISIBLE_DOM_AND_JSON_LD' : 'VISIBLE_DOM'
      };
    }

    function countCandidateCards() {
      let count = 0;
      config.cardSelectors.forEach(function (selector) {
        try { count += document.querySelectorAll(selector).length; } catch (_) {}
      });
      return count;
    }

    function collectProducts() {
      const rows = [];
      // Parse JSON-LD once per visible page pass, not once for every product card.
      const structuredProducts = jsonLdProducts();
      const scopes = [];
      config.cardSelectors.forEach(function (selector) {
        try {
          Array.prototype.push.apply(scopes, document.querySelectorAll(selector));
        } catch (_) {}
      });
      Array.from(new Set(scopes)).forEach(function (card) {
        if (!visible(card)) return;
        const item = extractCard(card, false, structuredProducts);
        if (item) rows.push(item);
      });

      if (!rows.length) {
        const detailPath = config.productDetailPattern.test(window.location.pathname);
        if (structuredProducts.length > 0 || detailPath) {
          const detailRoot = document.querySelector(config.detailContainerSelector) || document.body;
          const item = extractCard(detailRoot, true, structuredProducts);
          if (item) rows.push(item);
        }
      }
      return rows;
    }

    function waitForAck(batchId, timeoutMs) {
      return new Promise(function (resolve) {
        const timer = window.setTimeout(function () {
          pendingAcks.delete(batchId);
          resolve(false);
        }, timeoutMs);
        pendingAcks.set(batchId, function (ok) {
          window.clearTimeout(timer);
          pendingAcks.delete(batchId);
          resolve(ok === true);
        });
      });
    }

    async function sendBatch(rows) {
      if (!rows.length) return true;
      batchSequence += 1;
      const batchId = config.storeId + '-' + Date.now().toString(36) + '-' + batchSequence;
      const payload = {
        batchId: batchId,
        storeId: config.storeId,
        pageUrl: String(window.location.href).slice(0, 2048),
        sourceApprovalState: 'SOURCE_APPROVAL_REQUIRED',
        items: rows
      };
      let queued = false;
      try {
        queued = !!(window.Trend2NativeStoreScanner &&
          window.Trend2NativeStoreScanner.onBatch(JSON.stringify(payload)));
      } catch (_) {}
      if (!queued) return false;
      return waitForAck(batchId, 20000);
    }

    async function run(options) {
      const maxSteps = Math.max(1, Math.min(200, Number(options.maxScrollSteps) || 120));
      const durationMs = Math.max(15000, Math.min(600000, Number(options.maxDurationMs) || 600000));
      const initialContentGraceMs = Math.max(5000, Math.min(45000, Number(options.initialContentGraceMs) || 15000));
      const startedAt = Date.now();
      const deadline = startedAt + durationMs;
      let emptyBottomPasses = 0;
      let reason = 'TIME_BUDGET_REACHED';
      seen = new Set();
      lastCount = 0;
      emit('scan-start', { pageUrl: String(window.location.href).slice(0, 240) });

      for (let step = 0; step < maxSteps && Date.now() < deadline; step += 1) {
        if (stopRequested) { reason = 'USER_STOP'; break; }
        if (window.location.protocol !== 'https:' ||
            config.allowedHosts.indexOf(window.location.hostname.toLowerCase()) < 0) {
          reason = 'STORE_HOST_MISMATCH'; break;
        }
        if (document.visibilityState !== 'visible') { reason = 'PAGE_HIDDEN'; break; }
        if (/(captcha|robot check|verify you are human|access denied|unusual traffic|security check)/i.test(
          (document.title || '') + ' ' + (document.body && document.body.innerText || '').slice(0, 2000)
        )) { reason = 'CHALLENGE_DETECTED'; break; }

        const candidateCards = countCandidateCards();
        if (candidateCards === 0 && Date.now() - startedAt < initialContentGraceMs) {
          if (step === 0) emit('scan-waiting', { reason: 'WAITING_FOR_PRODUCT_CARDS', graceMs: initialContentGraceMs,
            documentReadyState: String(document.readyState || ''), pageUrl: String(window.location.href).slice(0, 240) });
          await new Promise(function (resolve) { window.setTimeout(resolve, 400); });
          continue;
        }
        if (candidateCards === 0) {
          reason = 'PRODUCT_CARDS_NOT_FOUND';
          emit('scan-diagnostic', { reason: reason, candidateCards: 0,
            productLinks: (function () { try { return document.querySelectorAll(config.productLinkSelector).length; } catch (_) { return 0; } })(),
            pageUrl: String(window.location.href).slice(0, 240) });
          break;
        }

        const found = collectProducts();
        const fresh = found.filter(function (item) {
          const key = [item.listingId, item.sellerKey, item.variantKey].join('|');
          if (seen.has(key)) return false;
          seen.add(key);
          return true;
        });
        for (let offset = 0; offset < fresh.length; offset += 10) {
          const accepted = await sendBatch(fresh.slice(offset, offset + 10));
          if (!accepted) { reason = 'LOCAL_SAVE_FAILED'; stopRequested = true; break; }
          lastCount += Math.min(10, fresh.length - offset);
        }
        emit('scan-progress', { step: step + 1, extracted: lastCount, newOnPage: fresh.length });
        if (stopRequested) break;

        const beforeY = window.scrollY || 0;
        const beforeHeight = Math.max(document.body.scrollHeight || 0, document.documentElement.scrollHeight || 0);
        window.scrollTo(0, beforeY + Math.max(600, Math.floor(window.innerHeight * 0.82)));
        await new Promise(function (resolve) { window.setTimeout(resolve, 800); });
        const afterY = window.scrollY || 0;
        const afterHeight = Math.max(document.body.scrollHeight || 0, document.documentElement.scrollHeight || 0);
        if (afterY <= beforeY && afterHeight <= beforeHeight) emptyBottomPasses += 1;
        else emptyBottomPasses = 0;
        if (emptyBottomPasses >= 2) { reason = 'PAGE_END_CONFIRMED'; break; }
        if (step === maxSteps - 1) reason = 'SCROLL_BUDGET_REACHED';
      }
      emit('scan-complete', { reason: reason, extracted: lastCount, discovered: seen.size, candidateCards: countCandidateCards(),
        productLinks: (function () { try { return document.querySelectorAll(config.productLinkSelector).length; } catch (_) { return 0; } })(),
        waitedForContentMs: Math.min(Date.now() - startedAt, initialContentGraceMs) });
    }

    function start(options) {
      if (busy) return { ok: false, error: 'SCANNER_ALREADY_RUNNING' };
      if (window.location.protocol !== 'https:' ||
          config.allowedHosts.indexOf(window.location.hostname.toLowerCase()) < 0) {
        return { ok: false, error: 'STORE_HOST_MISMATCH' };
      }
      if (document.visibilityState !== 'visible') return { ok: false, error: 'PAGE_HIDDEN' };
      busy = true;
      stopRequested = false;
      sessionId = config.storeId + '-' + Date.now().toString(36);
      run(options || {}).catch(function (error) {
        emit('scan-complete', { reason: 'RUNTIME_ERROR', error: String(error && error.message || error).slice(0, 160), extracted: lastCount });
      }).then(function () {
        busy = false;
        stopRequested = false;
      });
      return { ok: true, sessionId: sessionId, storeId: config.storeId, mode: 'LOCAL_ONLY' };
    }

    function stop() {
      if (!busy) return false;
      stopRequested = true;
      return true;
    }

    function ackBatch(batchId, result) {
      const resolve = pendingAcks.get(String(batchId));
      if (resolve) resolve(!!(result && result.ok));
      return !!resolve;
    }

    return Object.freeze({
      storeId: config.storeId,
      start: start,
      stop: stop,
      ackBatch: ackBatch,
      isBusy: function () { return busy; }
    });
  }

  window.Trend2StoreEngineFactory = Object.freeze({ create: create });
})(window);
