(function () {
  'use strict';
  if (window.Trend2TrendyolScanner && window.Trend2TrendyolScanner.version === '0.2.5') return;

  var PRODUCT_LINK_SELECTOR = 'a[href*="-p-"]';
  var CARD_SELECTOR = '.p-card,.product-card,.product-card-wrapper,.productCard,.productCardWrapper,.p-card-chldrn-cntnr,.prdct-cntnr-wrppr,.p-card-wrppr,[data-testid="product-card"],[data-testid*="product-card"],article';
  // Prefer explicit current/sale-price selectors. Broad "*price*" data-testid selectors
  // can point at installment, recommendation, or auxiliary labels and are intentionally excluded.
  var CURRENT_PRICE_SELECTORS = [
    '.prc-box-dscntd','[class*="prc-box-dscntd"]','.prc-dsc','.prc-dscntd',
    '.product-price-container .prc-dsc','.price-promotion-container .prc-box-dscntd',
    '.discountedPriceBox .prc-box-dscntd','.prc-box-sllng','[class*="prc-box-sllng"]',
    '[class*="sellingPrice"]','[class*="price-current"]','[class*="priceCurrent"]',
    '[data-sale-price]','[data-current-price]','[data-discounted-price]',
    '[class*="price-box-current"]','[class*="price__current"]','[itemprop="price"]'
  ];
  var ORIGINAL_PRICE_SELECTORS = [
    '.prc-box-orgnl','[class*="prc-box-orgnl"]','.prc-orgnl','.prc-org','[class*="originalPrice"]','[class*="oldPrice"]',
    '[class*="price-original"]','[data-testid*="original-price"]','[data-testid*="originalPrice"]',
    '[data-testid*="list-price"]','[data-testid*="previous-price"]','[data-original-price]',
    '[data-list-price]','[data-old-price]','[data-previous-price]','[class*="old-price"]','[class*="strikethrough"]','del','s'
  ];
  var DISCOUNT_SELECTOR = '[class*="discount"],[class*="Discount"],[class*="indirim"],[class*="Indirim"],[class*="badge"],[class*="Badge"],[class*="campaign"],[class*="flash"],[data-testid*="discount"],[data-testid*="badge"],[data-discount],[data-discount-rate],[data-discount-percentage],[aria-label*="%"],[aria-label*="٪"],[title*="%"],[title*="٪"]';
  var NON_PRODUCT_CONTEXT = /coupon|voucher|shipping|delivery|installment|monthly|per\s*month|cash.?back|puan|point|per\s*(unit|kg|piece|adet)|multi.?buy|2\s*for|3\s*for|kupon|kargo|taksit|aylik|aylık|ayda|bedava/i;
  var NON_DISCOUNT_CONTEXT = /\b(?:cotton|polyester|elastane|elastan|viscose|lycra|spandex|wool|linen|fabric|material|composition|pamuk|polyamid|poliamid|yün|yun|keten|kumaş|kumas|likra)\b/i;
  var run = null;
  var pending = new Map();
  // The Android JavascriptInterface rejects strings above 32 Ki UTF-16 code units,
  // while Room has a separate 64 KiB UTF-8 ceiling. Stay below both with a 28 KiB
  // full-envelope UTF-8 budget; UTF-8 bytes are never fewer than JS UTF-16 code units.
  var MAX_BATCH_WIRE_BYTES = 28 * 1024;
  function utf8ByteLength(value) {
    var text = String(value == null ? '' : value);
    var bytes = 0;
    for (var i = 0; i < text.length; i++) {
      var code = text.charCodeAt(i);
      if (code < 0x80) bytes += 1;
      else if (code < 0x800) bytes += 2;
      else if (code >= 0xd800 && code <= 0xdbff && i + 1 < text.length &&
          text.charCodeAt(i + 1) >= 0xdc00 && text.charCodeAt(i + 1) <= 0xdfff) {
        bytes += 4;
        i++;
      } else bytes += 3;
    }
    return bytes;
  }
  function buildBatchPayload(batchId, items, state) {
    return {
      batchId:batchId,
      mode:state.backgroundMode ? 'background_periodic' : 'visible_page_manual',
      pageVisible:state.backgroundMode ? false : document.visibilityState === 'visible',
      backgroundIntervalMinutes:state.backgroundMode ? state.backgroundIntervalMinutes : null,
      sessionId:state.sessionId,pageUrl:location.href.split('#')[0],
      cardsScanned:state.scanned,productsInBatch:items.length,items:items
    };
  }
  function batchWireBytes(items, state) {
    // A UUID is 36 characters; measuring with this fixed ID is conservative
    // for the timestamp/random fallback too.
    return utf8ByteLength(JSON.stringify(buildBatchPayload(
      '00000000-0000-4000-8000-000000000000', items, state
    )));
  }
  function compactOversizedItem(item) {
    var compact = Object.assign({}, item || {});
    if (Array.isArray(compact.imageUrls)) compact.imageUrls = compact.imageUrls.slice(0, 2);
    ['priceContextText','priceLabelContextText','priceEvidenceText'].forEach(function (key) {
      if (typeof compact[key] === 'string' && compact[key].length > 160) compact[key] = compact[key].slice(0,160);
    });
    return compact;
  }

  function normalizeDigits(value) {
    return String(value == null ? '' : value).replace(/[٠-٩۰-۹]/g, function (digit) {
      var code = digit.charCodeAt(0);
      return String(code >= 0x0660 && code <= 0x0669 ? code - 0x0660 : code - 0x06f0);
    }).replace(/\u00a0/g, ' ');
  }
  function normalizeDiscountPercent(raw) {
    var value = Number(raw);
    if (!Number.isFinite(value)) return 70;
    if (value > 100 && value <= 1000) value = value / 10;
    return value >= 0 && value <= 100 ? value : 70;
  }
  function titleFromProductUrl(productUrl) {
    var slug = '';
    try {
      slug = String(productUrl && productUrl.pathname || '').split('/').filter(Boolean).pop() || '';
      slug = decodeURIComponent(slug).replace(/-p-\d+.*$/i,'').replace(/[-_]+/g,' ').replace(/\s+/g,' ').trim();
      slug = slug.replace(/(?:bugün\s+kargoda|bugun\s+kargoda|yarın\s+kargoda|yarin\s+kargoda|hızlı\s+teslimat|hizli\s+teslimat|aynı\s+gün\s+kargo|ayni\s+gun\s+kargo|ücretsiz\s+kargo|ucretsiz\s+kargo|kargo\s+bedava|sepette\s+indirim|çok\s+satan|cok\s+satan|yeni\s+ürün|yeni\s+urun)/ig,' ')
        .replace(/\s+/g,' ').trim();
    } catch (_) { slug = ''; }
    return slug.length >= 3 && slug.length <= 240 ? slug : '';
  }
  function isHidden(node) {
    var current = node;
    var depth = 0;
    while (current && depth < 10) {
      try {
        if (current.hidden || current.hasAttribute('hidden') ||
            String(current.getAttribute('aria-hidden') || '').toLowerCase() === 'true') return true;
        var style = window.getComputedStyle(current);
        if (style && (style.display === 'none' || style.visibility === 'hidden' ||
            style.visibility === 'collapse' || style.contentVisibility === 'hidden' || Number(style.opacity) === 0)) return true;
      } catch (_) {}
      current = current.parentElement;
      depth++;
    }
    return false;
  }
  function currencyToken(value) {
    var source = normalizeDigits(value).replace(/\s+/g, ' ').trim();
    if (!source || source.length > 180 || NON_PRODUCT_CONTEXT.test(source)) return '';
    // Visible page text is a price only when it carries an explicit currency marker.
    // Do not treat a naked number such as the 80 in "%80 İndirim" as 80 TL.
    var numberPattern = '(?:\\d{1,3}(?:[.,\\s]\\d{3})+|\\d+)(?:[.,]\\d{1,2})?';
    var pattern = new RegExp('(?:₺\\s*(' + numberPattern + ')|(' + numberPattern + ')\\s*(?:TL|₺|TRY)(?![A-Za-z]))','gi');
    var matches = [];
    var match;
    while ((match = pattern.exec(source)) !== null) matches.push({start:match.index,end:pattern.lastIndex,text:match[1] || match[2]});
    var excluded = new Set();
    var unit = /(?:\/\s*|per\s*)(?:adet|ad|parça|piece|unit|item|kg|gr|g|lt|l|ml|metre|m2)\b/ig;
    var unitMatch;
    while ((unitMatch = unit.exec(source)) !== null) {
      var prior = matches.filter(function (item) { return item.end <= unitMatch.index; }).pop();
      if (prior) excluded.add(prior);
    }
    var valid = matches.filter(function (item) { return !excluded.has(item); });
    return valid.length === 1 ? valid[0].text : '';
  }
  function amountMinor(value, allowSemanticNumber) {
    var source = normalizeDigits(value).trim();
    if (!source || NON_PRODUCT_CONTEXT.test(source)) return null;
    var numeric = currencyToken(source);
    if (!numeric && allowSemanticNumber && /^(?:\d{1,3}(?:[.,\s]\d{3})+|\d+)(?:[.,]\d{1,2})?$/.test(source)) numeric = source;
    if (!numeric) return null;
    var clean = numeric.replace(/[^0-9.,]/g, '');
    var comma = clean.lastIndexOf(',');
    var dot = clean.lastIndexOf('.');
    var decimal = -1;
    if (comma >= 0 && dot >= 0) decimal = Math.max(comma, dot);
    else if (comma >= 0 && clean.length - comma - 1 <= 2) decimal = comma;
    else if (dot >= 0 && clean.length - dot - 1 <= 2) decimal = dot;
    var normalized = '';
    for (var i = 0; i < clean.length; i++) {
      var ch = clean[i];
      if (ch >= '0' && ch <= '9') normalized += ch;
      else if (i === decimal) normalized += '.';
    }
    var amount = Number(normalized);
    if (!Number.isFinite(amount) || amount <= 0 || amount > 100000000) return null;
    var minor = Math.round(amount * 100);
    return Number.isSafeInteger(minor) && minor > 0 ? minor : null;
  }
  function readPrice(node) {
    if (!node || isHidden(node)) return null;
    var text = String(node.innerText || node.textContent || '').replace(/\s+/g, ' ').trim().slice(0,180);
    var className = '';
    try { className = String(node.className && node.className.baseVal || node.className || '').toLowerCase(); } catch (_) {}
    var semantic = String(node.getAttribute('itemprop') || '').toLowerCase() === 'price' ||
      /(?:price|prc|fiyat)/i.test(className) || node.hasAttribute('data-price') ||
      node.hasAttribute('data-sale-price') || node.hasAttribute('data-current-price') ||
      node.hasAttribute('data-discounted-price');
    var visibleCurrencyToken = text ? currencyToken(text) : '';
    // A percentage-only node must never fall through to numeric metadata such as
    // itemprop=price=80. A real cart price may coexist with a discount label only
    // when exactly one currency-bearing amount is present in the node text.
    var percentageOnlyText = /[%٪％]/.test(text) && !visibleCurrencyToken;
    if (text && !NON_PRODUCT_CONTEXT.test(text) && !percentageOnlyText) {
      var parsed = amountMinor(text, false);
      if (parsed != null) return {minor:parsed,text:text,node:node};
    }
    if (percentageOnlyText) return null;
    // Prefer explicitly named price attributes. Generic itemprop=price/content values
    // are less trustworthy because some retailer templates expose a discount percentage
    // as the numeric content value while rendering the percent sign in a sibling/pseudo node.
    var attrs = ['data-sale-price','data-current-price','data-discounted-price',
      'data-original-price','data-list-price','data-old-price','data-previous-price','content'];
    for (var i = 0; i < attrs.length; i++) {
      var value = String(node.getAttribute(attrs[i]) || '').trim();
      if (!value || NON_PRODUCT_CONTEXT.test(value)) continue;
      var amount = amountMinor(value, attrs[i] !== 'content' || semantic);
      if (amount == null) continue;
      if (attrs[i] === 'content' && !currencyToken(value)) {
        var contextNode = node;
        var ambiguousDiscountContext = false;
        // The percentage label and numeric itemprop can be separated by an inner
        // wrapper; inspect only a bounded ancestor chain, never the whole document.
        for (var contextDepth = 0; contextDepth < 4 && contextNode; contextDepth++) {
          contextNode = contextNode.parentElement;
          if (!contextNode) break;
          var contextText = '';
          try { contextText = String(contextNode.innerText || contextNode.textContent || '')
            .replace(/\s+/g, ' ').trim().slice(0,180); } catch (_) {}
          var discountContext = /[%٪％]/.test(contextText) &&
            /discount|indirim|sepette|sepet/i.test(contextText);
          var hasCurrencyMarker = /(?:₺|\bTL\b|\bTRY\b)/i.test(contextText);
          if (discountContext && hasCurrencyMarker) {
            ambiguousDiscountContext = true;
            break;
          }
        }
        // A numeric content value inside a discount block is not proof of a
        // currency price; the currency-bearing visible amount is authoritative.
        if (ambiguousDiscountContext) continue;
      }
      return {minor:amount,text:value,node:node};
    }
    return null;
  }
  function firstPrice(card, selectors) {
    for (var i = 0; i < selectors.length; i++) {
      var nodes = [];
      try { nodes = Array.from(card.querySelectorAll(selectors[i])); } catch (_) {}
      for (var j = 0; j < nodes.length && j < 8; j++) {
        var value = readPrice(nodes[j]);
        if (value) return value;
      }
    }
    return null;
  }
  function parseBadge(value) {
    var source = normalizeDigits(value).replace(/[٪％]/g,'%').replace(/[−–—]/g,'-').replace(/\s+/g,' ').trim();
    if (!source || NON_PRODUCT_CONTEXT.test(source)) return null;
    var patterns = [
      /(?:^|[^\d.,])-\s*%\s*(\d{1,3})(?![\d.,])/g,
      /(?:^|[^\d.,])-\s*(\d{1,3})(?![\d.,])\s*%/g,
      /%\s*(\d{1,3})(?![\d.,])/g,
      /(?:^|[^\d.,])(\d{1,3})(?![\d.,])\s*%/g
    ];
    var values = new Set();
    patterns.forEach(function (pattern) {
      var match;
      while ((match = pattern.exec(source)) !== null) {
        var n = Number(match[1]);
        if (n >= 1 && n <= 100) values.add(n);
      }
    });
    if (values.size !== 1) return null;
    return values.values().next().value;
  }
  function pseudoElementText(node, pseudo) {
    try {
      if (!window.getComputedStyle) return '';
      var style = window.getComputedStyle(node, pseudo);
      var content = String(style && style.content || '').trim();
      if (!content || content === 'none' || content === 'normal' || content === '""' || content === "''") return '';
      if ((content.charAt(0) === '"' && content.charAt(content.length - 1) === '"') ||
          (content.charAt(0) === "'" && content.charAt(content.length - 1) === "'")) {
        content = content.slice(1, -1);
      }
      return content.replace(/\\s+/g, ' ').trim().slice(0, 80);
    } catch (_) {
      return '';
    }
  }
  function badgeNodeText(node) {
    var parts = [
      String(node.textContent || node.innerText || ''),
      String(node.getAttribute('aria-label') || ''),
      String(node.getAttribute('title') || ''),
      String(node.getAttribute('aria-description') || ''),
      pseudoElementText(node, '::before'),
      pseudoElementText(node, '::after')
    ];
    var attrs = ['data-discount','data-discount-rate','data-discount-percentage','data-discount-percent'];
    for (var i = 0; i < attrs.length; i++) {
      var raw = node.getAttribute(attrs[i]);
      if (raw != null && String(raw).trim()) parts.push(String(raw).trim());
    }
    return parts.filter(Boolean).join(' ').replace(/\\s+/g,' ').trim().slice(0,240);
  }
  function readBadge(card) {
    var explicit = [];
    var fallback = [];
    var dataKeys = ['data-discount','data-discount-rate','data-discount-percentage','data-discount-percent'];
    try {
      if (card.matches && card.matches(DISCOUNT_SELECTOR)) explicit.push(card);
      if (dataKeys.some(function (key) { return card.hasAttribute && card.hasAttribute(key); }) && explicit.indexOf(card) < 0) explicit.push(card);
    } catch (_) {}
    try { explicit = explicit.concat(Array.from(card.querySelectorAll(DISCOUNT_SELECTOR))); } catch (_) {}
    try { fallback = Array.from(card.querySelectorAll('span,small,strong,b,em,i')); } catch (_) {}
    var nodes = [];
    var seenNodes = new Set();
    explicit.concat(fallback).forEach(function (node) {
      if (node && !seenNodes.has(node)) { seenNodes.add(node); nodes.push(node); }
    });
    var best = null;
    var bestScore = -1;
    var bestAmbiguous = false;
    function consider(rawText, semantic) {
      var text = normalizeDigits(rawText).replace(/[٪％]/g,'%').replace(/[−–—]/g,'-').replace(/\s+/g,' ').trim();
      if (!text || text.length > 180 || NON_PRODUCT_CONTEXT.test(text) || NON_DISCOUNT_CONTEXT.test(text)) return;
      var found = parseBadge(text);
      if (found == null && semantic && /^\s*\d{1,2}(?:[.,]\d{1,2})?\s*$/.test(text)) {
        var numeric = Number(text.replace(',','.'));
        if (numeric >= 1 && numeric <= 99) found = numeric;
      }
      if (found == null) return;
      var score = semantic ? 100 : (/%/.test(text) ? 24 : 0);
      score += text.length <= 14 ? 12 : (text.length <= 48 ? 6 : 0);
      if (score > bestScore) {
        best = found;
        bestScore = score;
        bestAmbiguous = false;
      } else if (score === bestScore && found !== best) {
        bestAmbiguous = true;
      }
    }
    for (var i = 0; i < nodes.length && i < 100; i++) {
      var node = nodes[i];
      if (isHidden(node)) continue;
      var className = '';
      try { className = String(node.className && node.className.baseVal || node.className || '').toLowerCase(); } catch (_) {}
      var testId = '';
      try { testId = String(node.getAttribute('data-testid') || '').toLowerCase(); } catch (_) {}
      var semantic = /discount|indirim|badge|campaign|flash|promotion/.test(className) ||
        /discount|indirim|badge|campaign|flash/.test(testId) ||
        dataKeys.some(function (key) { return node.hasAttribute && node.hasAttribute(key); });
      var visibleText = String(node.innerText || node.textContent || '');
      visibleText.split(/[\r\n|•·]+/).forEach(function (line) { consider(line,semantic); });
      if (visibleText.length <= 120) consider(visibleText,semantic);
      // Includes title, ARIA description and generated ::before/::after labels.
      consider(badgeNodeText(node),semantic);
      dataKeys.forEach(function (key) {
        var value = node.getAttribute && node.getAttribute(key);
        if (value != null) consider(String(value),true);
      });
    }
    // Some Trendyol templates put the percentage directly beside the product name,
    // not in a dedicated badge node or a separate line.
    var cardText = String(card.innerText || card.textContent || '');
    cardText.split(/[\r\n|•·]+/).slice(0,140).forEach(function (line) {
      if (line.length <= 180 && /[%٪％]/.test(line)) consider(line,false);
    });
    var completeText = cardText.replace(/\s+/g,' ').trim();
    if (completeText.length <= 420 && /[%٪％]/.test(completeText)) consider(completeText,false);
    return bestAmbiguous ? null : best;
  }
  function productIdFromUrl(url) {
    var match = String(url || '').match(/-p-(\d+)/i);
    return match ? match[1] : '';
  }
  // Match Room's seller-aware offer identity without changing the public listing ID.
  function offerScanKey(productUrl) {
    if (!productUrl) return '';
    var productId = productIdFromUrl(productUrl.pathname);
    if (!productId) return '';
    var sellerId = '';
    try { sellerId = String(productUrl.searchParams.get('merchantId') || '').trim(); } catch (_) {}
    return productId + '|seller=' + (sellerId || 'unknown');
  }
  function offerScanKeyFromItem(item) {
    var parsed = allowedProductUrl(item && (item.productUrl || item.url));
    if (parsed) return offerScanKey(parsed);
    var productId = String(item && item.listingId || '').trim();
    var sellerId = String(item && item.sellerKey || 'unknown').trim() || 'unknown';
    return productId ? productId + '|seller=' + sellerId : '';
  }
  function allowedProductUrl(raw) {
    try {
      var url = new URL(raw, location.href);
      var host = url.hostname.toLowerCase();
      return url.protocol === 'https:' && (host === 'www.trendyol.com' || host === 'trendyol.com') &&
        /-p-\d+/i.test(url.pathname) ? url : null;
    } catch (_) { return null; }
  }
  function uniqueProductIds(root) {
    var links = [];
    try {
      if (root && root.matches && root.matches(PRODUCT_LINK_SELECTOR)) links.push(root);
      if (root && root.querySelectorAll) links = links.concat(Array.from(root.querySelectorAll(PRODUCT_LINK_SELECTOR)));
    } catch (_) {}
    return Array.from(new Set(links.filter(function (link) {
      // Ignore hidden carousel/recommendation clones when identifying the card boundary.
      return link && !isHidden(link);
    }).map(function (link) {
      var parsed = allowedProductUrl(link.href || link.getAttribute('href'));
      return parsed ? productIdFromUrl(parsed.pathname) : '';
    }).filter(Boolean)));
  }
  function findProductCard(anchor, expectedId) {
    var node = anchor;
    var fallback = null;
    var depth = 0;
    // Run subtree product-ID checks only at known card/container boundaries instead of
    // re-querying every ancestor. This avoids repeated large DOM scans per product.
    while (node && node !== document.body && depth < 16) {
      var matchesCardBoundary = false;
      try { matchesCardBoundary = !!(node.matches && node.matches(CARD_SELECTOR)); } catch (_) {}
      if (matchesCardBoundary) {
        var ids = uniqueProductIds(node);
        if (ids.length === 1 && ids[0] === expectedId) fallback = node;
        else if (ids.length > 1) break;
      }
      node = node.parentElement;
      depth++;
    }
    if (fallback) {
      // Continue a short distance outside the first known card boundary: discount
      // badges and seller labels are sometimes siblings on the outer campaign wrapper.
      node = fallback.parentElement;
      for (depth = 0; node && node !== document.body && depth < 4; depth++, node = node.parentElement) {
        var outerIds = uniqueProductIds(node);
        if (outerIds.length === 1 && outerIds[0] === expectedId) fallback = node;
        else if (outerIds.length > 1) break;
      }
      return fallback;
    }

    // Unknown templates get a smaller bounded fallback walk.
    node = anchor;
    for (depth = 0; node && node !== document.body && depth < 8; depth++, node = node.parentElement) {
      var fallbackIds = uniqueProductIds(node);
      if (fallbackIds.length === 1 && fallbackIds[0] === expectedId) fallback = node;
      else if (fallbackIds.length > 1) break;
    }
    return fallback;
  }
  function findProductDetailScope(expectedId) {
    var candidates = [];
    var seen = new Set();
    function consider(node, source) {
      if (!node || node === document.body || seen.has(node) || isHidden(node)) return;
      seen.add(node);
      var ids = [];
      try { ids = uniqueProductIds(node); } catch (_) {}
      if (ids.some(function (id) { return id !== expectedId; })) return;
      var current = firstPrice(node, CURRENT_PRICE_SELECTORS);
      var originals = firstPrice(node, ORIGINAL_PRICE_SELECTORS);
      var fallbackPrices = current ? [] : fallbackPriceCandidates(node);
      if (!current && fallbackPrices.length === 0) return;
      var titleNodes = [];
      try { titleNodes = Array.from(node.querySelectorAll('h1,[data-testid*="product-title"],[class*="product-title"],[class*="productName"]')); } catch (_) {}
      var titleNode = titleNodes.find(function (entry) {
        return !isHidden(entry) && String(entry.innerText || entry.textContent || '').trim().length >= 3;
      });
      if (!titleNode) return;
      var textLength = String(node.innerText || node.textContent || '').trim().length;
      if (textLength > 12000) return;
      var className = '';
      var testId = '';
      try { className = String(node.getAttribute('class') || '').toLowerCase(); } catch (_) {}
      try { testId = String(node.getAttribute('data-testid') || '').toLowerCase(); } catch (_) {}
      var explicit = /product|detail|pdp|price|product-info/.test(className + ' ' + testId);
      var score = (current ? 60 : 35) + (originals ? 18 : 0) +
        (ids.indexOf(expectedId) >= 0 ? 30 : 0) + (explicit ? 25 : 0) +
        (node.querySelector('img') ? 5 : 0);
      score -= Math.floor(textLength / 500);
      candidates.push({node:node,score:score,textLength:textLength,source:source || 'dom'});
    }
    var explicitSelectors = [
      '[data-product-id="' + expectedId + '"]',
      '[data-testid*="product-detail"]','[data-testid*="product-info"]','[data-testid*="pdp"]',
      '[class*="product-detail"]','[class*="productDetail"]','[class*="product-info"]',
      '[class*="productInfo"]','[class*="pdp"]','[id*="product-detail"]','[id*="productDetail"]'
    ];
    explicitSelectors.forEach(function (selector) {
      var nodes = [];
      try { nodes = Array.from(document.querySelectorAll(selector)); } catch (_) {}
      nodes.slice(0,20).forEach(function (node) { consider(node,'explicit'); });
    });
    var headings = [];
    try { headings = Array.from(document.querySelectorAll('h1')); } catch (_) {}
    headings.slice(0,8).forEach(function (heading) {
      var node = heading;
      for (var depth = 0; node && node !== document.body && depth < 12; depth++, node = node.parentElement) {
        consider(node,'heading-ancestor');
      }
    });
    if (!candidates.length) return null;
    candidates.sort(function (a,b) {
      if (a.score !== b.score) return b.score - a.score;
      return a.textLength - b.textLength;
    });
    return candidates[0].node;
  }
  function describeCardAncestors(anchor, expectedId) {
    var rows = [];
    var node = anchor;
    for (var depth = 0; node && node !== document.body && depth < 7; depth++, node = node.parentElement) {
      var nodeHidden = isHidden(node);
      var cls = '';
      var testId = '';
      var text = '';
      var images = 0;
      var links = 0;
      try { cls = String(node.getAttribute('class') || '').slice(0,100); } catch (_) {}
      try { testId = String(node.getAttribute('data-testid') || '').slice(0,60); } catch (_) {}
      try { text = String(node.innerText || node.textContent || '').replace(/\s+/g,' ').trim().slice(0,100); } catch (_) {}
      try { images = node.querySelectorAll ? node.querySelectorAll('img').length : 0; } catch (_) {}
      var visibleIds = [];
      try { visibleIds = uniqueProductIds(node); links = visibleIds.length; } catch (_) {}
      rows.push({depth:depth,tag:String(node.tagName || '').toLowerCase(),className:cls,testId:testId,
        hidden:nodeHidden,parentTag:String(node.parentElement && node.parentElement.tagName || '').toLowerCase(),
        visibleProductIds:links,hasTargetProduct:visibleIds.indexOf(expectedId) >= 0,
        images:images,textSample:text});
    }
    return rows;
  }
    function fallbackPriceCandidates(card) {
    var nodes = [];
    try {
      nodes = Array.from(card.querySelectorAll('span,small,strong,b,em,div,p,[itemprop="price"],[data-sale-price],[data-current-price],[data-discounted-price]'));
    } catch (_) {}
    var found = [];
    var seen = new Map();
    for (var i = 0; i < nodes.length && i < 100; i++) {
      var node = nodes[i];
      if (isHidden(node)) continue;
      var text = String(node.innerText || node.textContent || '').replace(/\\s+/g, ' ').trim();
      if (!text || text.length > 90 || NON_PRODUCT_CONTEXT.test(text)) continue;
      var className = '';
      try { className = String(node.className && node.className.baseVal || node.className || '').toLowerCase(); } catch (_) {}
      var semantic = String(node.getAttribute('itemprop') || '').toLowerCase() === 'price' ||
        node.hasAttribute('data-sale-price') || node.hasAttribute('data-current-price') ||
        node.hasAttribute('data-discounted-price') || /(?:price|prc|fiyat)/i.test(className);
      if (!semantic && !/(?:TL|₺)/i.test(text)) continue;
      var value = readPrice(node);
      if (!value) continue;
      var currentSignal = /(?:sale|selling|discount|current|dscntd|prc-box-sllng|fiyat)/i.test(className) ||
        node.hasAttribute('data-sale-price') || node.hasAttribute('data-current-price') ||
        node.hasAttribute('data-discounted-price');
      var candidate = {minor:value.minor,text:value.text,node:node,semantic:semantic,currentSignal:currentSignal};
      var previous = seen.get(value.minor);
      if (!previous || (candidate.currentSignal && !previous.currentSignal)) seen.set(value.minor,candidate);
    }
    seen.forEach(function (candidate) { found.push(candidate); });
    return found.sort(function (a,b) { return a.minor - b.minor; });
  }
  function fallbackDiscount(card) { return readBadge(card); }
  function readBadgeInProductScope(card, productId) {
    var value = readBadge(card);
    if (value != null) return value;
    // Some campaign wrappers render the discount badge as a sibling of the inner
    // product card. Expand only while the ancestor still contains this product alone.
    var parent = card && card.parentElement;
    for (var depth = 0; parent && parent !== document.body && depth < 3; depth++, parent = parent.parentElement) {
      var ids = uniqueProductIds(parent);
      if (ids.length > 1) break;
      if (ids.length === 1 && ids[0] === productId) {
        value = readBadge(parent);
        if (value != null) return value;
      }
    }
    return null;
  }
  function extractCard(anchor, expectedId, detailScope, detailUrl) {
    var productUrl = allowedProductUrl(detailUrl || (anchor && (anchor.href || anchor.getAttribute('href'))));
    if (!productUrl) return {item:null,reason:'PRODUCT_URL_INVALID'};
    var productId = productIdFromUrl(productUrl.pathname);
    if (!productId || (expectedId && productId !== expectedId)) return {item:null,reason:'PRODUCT_ID_INVALID'};
    var card = detailScope || findProductCard(anchor, productId);
    if (!card) return {item:null,reason:detailUrl ? 'PRODUCT_DETAIL_SCOPE_NOT_FOUND' : 'CARD_NOT_FOUND',diagnostic:detailUrl ? {productId:productId,detailPage:true} : describeCardAncestors(anchor,productId)};
    var current = firstPrice(card, CURRENT_PRICE_SELECTORS);
    var original = firstPrice(card, ORIGINAL_PRICE_SELECTORS);
    var candidates = fallbackPriceCandidates(card);
    if (!current && candidates.length) {
      // When selectors change, avoid choosing the absolute minimum blindly: it can be
      // an installment fragment. For 3+ distinct currency values choose the lower median;
      // with the usual current+old pair, the lower value remains the current price.
      var sorted = candidates.slice().sort(function (a,b) { return a.minor - b.minor; });
      var currentSignal = sorted.filter(function (item) { return item.currentSignal; });
      var chosen = currentSignal.length
        ? currentSignal[0]
        : sorted[sorted.length >= 3 ? Math.floor((sorted.length - 1) / 2) : 0];
      current = {minor:chosen.minor,text:chosen.text,node:chosen.node};
      if (!original && sorted.length > 1) {
        var highest = sorted[sorted.length - 1];
        if (highest.minor > current.minor) original = {minor:highest.minor,text:highest.text,node:highest.node};
      }
    } else if (current && !original && candidates.length > 1) {
      var higher = candidates.filter(function (item) { return item.minor > current.minor; })
        .sort(function (a,b) { return b.minor - a.minor; })[0];
      if (higher) original = {minor:higher.minor,text:higher.text,node:higher.node};
    }
    if (!current) return {item:null,reason:'PRICE_NOT_FOUND',diagnostic:{
      cardClass:String(card.getAttribute('class') || '').slice(0,100),
      cardTestId:String(card.getAttribute('data-testid') || '').slice(0,60),
      textSample:String(card.innerText || card.textContent || '').replace(/\s+/g,' ').trim().slice(0,180),
      currencyCandidates:candidates.slice(0,5).map(function (item) { return item.text; })
    }};
    if (original && original.minor <= current.minor) original = null;
    var discount = readBadgeInProductScope(card, productId);
    if (discount == null) discount = fallbackDiscount(card);
    function validProductTitle(raw) {
      var value = String(raw || '').replace(/\s+/g,' ').trim();
      if (!value || value.length > 320) return '';
      value = value.replace(/(?:bugün\s+kargoda|bugun\s+kargoda|yarın\s+kargoda|yarin\s+kargoda|hızlı\s+teslimat|hizli\s+teslimat|aynı\s+gün\s+kargo|ayni\s+gun\s+kargo|ücretsiz\s+kargo|ucretsiz\s+kargo|kargo\s+bedava|sepette\s+indirim|çok\s+satan|cok\s+satan|yeni\s+ürün|yeni\s+urun)/ig,' ')
        .replace(/(?:₺\s*\d[\d.,]*|\d[\d.,]*\s*(?:TL|₺))/ig,' ')
        .replace(/[|·•]+/g,' ').replace(/\s+/g,' ').trim();
      value = value.replace(/^[\s\-–—]+|[\s\-–—]+$/g,'').trim();
      if (!value || value.length < 3 || value.length > 240) return '';
      if (/^(?:-%?\s*\d{1,3}|\d{1,3}\s*%|\d+[.,]?\d*\s*(?:TL|₺))$/i.test(value)) return '';
      return value;
    }
    var titleCandidates = [];
    try {
      ['h1','h3','.prdct-desc-cntnr-name','[class*="prdct-desc-cntnr-name"]','[data-testid*="product-title"]',
       '[class*="product-name"]','[class*="productName"]'].forEach(function (selector) {
        var nodes = Array.from(card.querySelectorAll(selector));
        nodes.slice(0,8).forEach(function (node) {
          var cls = String(node.className && node.className.baseVal || node.className || '').toLowerCase();
          if (/shipping|delivery|cargo|kargo|badge|campaign|flash|discount/.test(cls)) return;
          var candidate = validProductTitle(node.innerText || node.textContent);
          if (candidate) titleCandidates.push(candidate);
        });
      });
    } catch (_) {}
    var imageAlt = '';
    try { var titleImage = card.querySelector('img'); imageAlt = titleImage && titleImage.getAttribute('alt') || ''; } catch (_) {}
    var title = validProductTitle(anchor && anchor.getAttribute('aria-label')) ||
      validProductTitle(anchor && anchor.getAttribute('title')) ||
      titleCandidates.sort(function(a,b){ return b.length-a.length; })[0] ||
      validProductTitle(imageAlt) ||
      validProductTitle(anchor && (anchor.innerText || anchor.textContent)) ||
      validProductTitle(titleFromProductUrl(productUrl)) ||
      'Trendyol product';
    var image = null;
    var imageUrls = [];
    try {
      function addImageCandidate(raw) {
        var value = String(raw || '').trim();
        if (!value) return;
        var parsedImage;
        try { parsedImage = new URL(value, location.href); } catch (_) { return; }
        var imageHost = parsedImage.hostname.toLowerCase();
        var trustedImageHost = imageHost === 'cdn.dsmcdn.com' || imageHost.endsWith('.dsmcdn.com') ||
          imageHost === 'cdn.trendyol.com' || imageHost.endsWith('.trendyol.com');
        var imagePath = parsedImage.pathname.toLowerCase();
        var promotionalUrl = /(?:^|[\\/_.-])(?:product[-_]?badge|campaign[-_]?badge|promo[-_]?badge|promotion[-_]?badge|advantage[-_]?badge|avantajl[ıi][- _]?[uü]r[uü]n(?:[-_]?badge)?|campaign[-_]?banner|promo[-_]?banner)(?:[\\/_.?&=-]|$)/i.test(imagePath);
        var productImagePath = imagePath.indexOf('/mnresize/') >= 0 || imagePath.indexOf('/pim/') >= 0 ||
          imagePath.indexOf('/product/') >= 0 || imagePath.indexOf('/prod/') >= 0 ||
          /\.(?:jpe?g|png|webp|avif|gif)$/.test(imagePath);
        if (parsedImage.protocol !== 'https:' || !trustedImageHost || !productImagePath || promotionalUrl ||
            parsedImage.username || parsedImage.password || /^\/(?:sfweb|sfx|checkout)(?:\/|$)/.test(imagePath)) return;
        var normalized = parsedImage.href.slice(0,2048);
        if (imageUrls.indexOf(normalized) < 0 && imageUrls.length < 24) imageUrls.push(normalized);
      }
      function addSrcset(value) {
        String(value || '').split(',').forEach(function (entry) {
          var candidate = entry.trim().split(/\s+/)[0];
          if (candidate) addImageCandidate(candidate);
        });
      }
      // Only reject an image when that image itself is explicitly marked as a
      // campaign badge. Do not inspect ancestor card classes: legitimate product
      // cards commonly contain "discount", "star", "shipping" or "logo" classes.
      var promotionalImageMetadata = /(?:product[-_ ]?badge|campaign[-_ ]?badge|promo(?:tion)?[-_ ]?badge|advantage[-_ ]?badge|avantajl[ıi][ _-]*[uü]r[uü]n(?:[\\s_-]*badge)?)/i;
      function imageNodeMetadata(node) {
        var parts = [];
        ['alt','title','aria-label','class','id','data-testid','data-role'].forEach(function (key) {
          try {
            var value = node && node.getAttribute && node.getAttribute(key);
            if (value) parts.push(String(value));
          } catch (_) {}
        });
        return parts.join(' ').slice(0,500);
      }
      function isPromotionalImageNode(node) {
        return !node || promotionalImageMetadata.test(imageNodeMetadata(node));
      }
      function imageNodeScore(node) {
        try {
          var rect = node.getBoundingClientRect();
          var width = Math.max(rect.width || 0, node.naturalWidth || 0);
          var height = Math.max(rect.height || 0, node.naturalHeight || 0);
          var area = Math.min(width * height, 1600000);
          var ratio = height > 0 ? width / height : 1;
          var score = -area / 100;
          if (ratio < 0.38 || ratio > 1.65) score += 450;
          if (anchor && anchor.contains(node)) score -= 180;
          return score;
        } catch (_) { return 100000; }
      }
      var imageNodes = [];
      try {
        // Restore the broad card-level collection used before 0.2.24.
        // Some super-deal cards place the actual photo outside the product anchor.
        imageNodes = Array.from(card.querySelectorAll('img')).slice(0,16)
          .filter(function (node) { return !isPromotionalImageNode(node); })
          .sort(function (a,b) { return imageNodeScore(a) - imageNodeScore(b); });
      } catch (_) { imageNodes = []; }
      var imageGate = window.__TREND2_IMAGE_GATE_V1__;
      imageNodes.forEach(function (img) {
        try { if (imageGate && typeof imageGate.getImageSources === 'function') imageGate.getImageSources(img).forEach(addImageCandidate); } catch (_) {}
        ['data-zoom-image','data-original','data-src','data-lazy-src','data-image',
          'data-original-src','data-product-image','data-t2-gate-src'].forEach(function (key) {
          try { addImageCandidate(img.getAttribute(key)); } catch (_) {}
        });
        ['data-srcset','srcset','data-t2-gate-srcset'].forEach(function (key) {
          try { addSrcset(img.getAttribute(key)); } catch (_) {}
        });
        ['currentSrc','src'].forEach(function (key) {
          try { addImageCandidate(img[key]); } catch (_) {}
        });
      });
      // Some Trendyol card templates expose the photo as a CSS background instead of an IMG.
      var backgroundNodes = [];
      try { backgroundNodes = Array.from(card.querySelectorAll('[style*="background"]')).slice(0,8); } catch (_) {}
      backgroundNodes.forEach(function (node) {
        try {
          if (promotionalImageMetadata.test(imageNodeMetadata(node))) return;
          var styleText = String(node.getAttribute('style') || '');
          var matches = styleText.match(/url\((?:["']?)(https?:\/\/[^)"']+)(?:["']?)\)/gi) || [];
          matches.forEach(function (match) {
            var urlMatch = /https?:\/\/[^)"']+/i.exec(match);
            if (urlMatch) addImageCandidate(urlMatch[0]);
          });
        } catch (_) {}
      });
      if (!imageUrls.length && detailUrl) {
        var ogImage = document.querySelector('meta[property="og:image"]');
        addImageCandidate(ogImage && ogImage.getAttribute('content'));
      }
      function imageScore(raw) {
        var path = '';
        try { path = new URL(raw).pathname; } catch (_) {}
        var resized = /\/mnresize\/(\d+)\/(?:\d+|-)\//i.exec(path);
        if (!resized) return 900;
        var width = Number(resized[1]) || 0;
        return Math.abs(width - 640);
      }
      imageUrls = imageUrls.sort(function (a,b) { return imageScore(a) - imageScore(b); }).slice(0,8);
      image = imageUrls[0] || null;
    } catch (_) {}
    var currentPriceContext = String(current.text || '');
    var currentPriceLabelContext = currentPriceContext;
    try {
      // Basket-discount text is not always a direct sibling of the price node.
      // Walk a small, bounded number of ancestors and prefer the nearest compact
      // block that explicitly marks the amount as a basket-conditional price.
      var priceParent = current.node;
      for (var priceDepth = 0; priceDepth < 4 && priceParent; priceDepth++) {
        priceParent = priceParent.parentElement;
        if (!priceParent) break;
        var parentPriceContext = String(priceParent.innerText || priceParent.textContent || '')
          .replace(/\\s+/g,' ').trim();
        if (parentPriceContext && parentPriceContext.length <= 180) {
          if (/sepette|sepet/i.test(parentPriceContext)) {
            currentPriceLabelContext = parentPriceContext;
            break;
          }
          if (priceDepth === 0) currentPriceLabelContext = parentPriceContext;
        }
      }
    } catch (_) {}
    var priceContext = currentPriceContext + ' ' + (original ? original.text : '');
    if (NON_PRODUCT_CONTEXT.test(priceContext)) return {item:null,reason:'NON_PRODUCT_PRICE_CONTEXT'};
    var diagnostic = {
      cardClass:String(card.getAttribute('class') || '').slice(0,100),
      currentPriceText:String(current.text || '').slice(0,100),
      referencePriceText:String(original && original.text || '').slice(0,100),
      priceCandidates:candidates.slice(0,8).map(function (item) { return item.text; }),
      badgeText:discount,
      imageFound:!!image,
      imageSourceCount:imageUrls.length,
      imageSourceHost:image ? (new URL(image).hostname.toLowerCase()) : '',
      imageSourceKind:image ? (image.indexOf('/mnresize/') >= 0 ? 'resized_cdn' : 'original_cdn') : 'missing'
    };
    // Keep verbose DOM evidence only for products whose badge is missing. Healthy
    // products should not inflate native bridge traffic or the diagnostic history.
    if (discount == null) {
      var badgeEvidence = [];
      try {
        card.querySelectorAll(DISCOUNT_SELECTOR + ',span,small,strong,b,em,i,div,p,label,a').forEach(function (node) {
          if (badgeEvidence.length >= 8 || isHidden(node)) return;
          var raw = badgeNodeText(node);
          if (/%/.test(raw) || /discount|indirim|badge|campaign|flash|promotion/i.test(String(node.className || ''))) {
            badgeEvidence.push({className:String(node.className || '').slice(0,80),text:raw.slice(0,120),parsed:parseBadge(raw)});
          }
        });
      } catch (_) {}
      var percentageLines = String(card.innerText || card.textContent || '').split(/[\\r\\n|•·]+/)
        .filter(function (line) { return /[%٪％]/.test(line); }).slice(0,6).map(function (line) { return line.slice(0,120); });
      diagnostic.percentageLines = percentageLines;
      diagnostic.badgeEvidence = badgeEvidence;
      diagnostic.cardAncestors = describeCardAncestors(anchor,productId);
    }
    var calculatedDiscount = original && original.minor > current.minor
      ? ((original.minor - current.minor) / original.minor) * 100
      : null;
    var extracted = {item:{
      listingId: productId, title: title, productUrl: productUrl.href.split('#')[0],
      currentPriceMinor: current.minor, referencePriceMinor: original ? original.minor : null,
      advertisedDiscountPercent: discount, calculatedDiscountPercent: calculatedDiscount,
      currency: 'TRY', sellerKey: productUrl.searchParams.get('merchantId') || 'unknown',
      variantKey: 'default', condition: 'NEW',
      priceBasis: /sepette|sepet/i.test(currentPriceLabelContext) ? 'CART_CONDITIONAL' : 'STANDARD_BUY_NOW',
      priceContextText: priceContext.slice(0,240),
      priceLabelContextText: currentPriceLabelContext.slice(0,180),
      priceEvidenceText: priceContext.slice(0,240),
      imageUrl: image, imageUrls: imageUrls, observedAt: new Date().toISOString()
    },diagnostic:diagnostic,reason:null};
    return extracted;
  }
  function delay(ms) { return new Promise(function (resolve) { setTimeout(resolve,ms); }); }
  function event(type, extra) {
    try {
      if (window.Trend2NativeScanner && typeof window.Trend2NativeScanner.onEvent === 'function') {
        window.Trend2NativeScanner.onEvent(JSON.stringify(Object.assign({type:type,version:'0.2.5'},extra || {})));
      }
    } catch (_) {}
  }
  // Durable checkpoint keyed by the saved-link ID, not by a volatile WebView instance.
  function checkpointStorageKey(raw) {
    var key = String(raw || (location.pathname + location.search)).slice(0,320);
    return 'trend2.scan.session.v4:' + encodeURIComponent(key);
  }
  function legacyCheckpointStorageKey(raw) {
    var key = String(raw || (location.pathname + location.search)).slice(0,320);
    return 'trend2.scan.session.v3:' + encodeURIComponent(key);
  }
  function loadScanCheckpoint(raw) {
    try {
      var data = JSON.parse(localStorage.getItem(checkpointStorageKey(raw)) || 'null');
      if (data && data.version === 4) return data;
      var legacyKey = legacyCheckpointStorageKey(raw);
      var legacy = JSON.parse(localStorage.getItem(legacyKey) || 'null');
      if (!legacy || legacy.version !== 3) return null;
      // v3 only stored product IDs. Preserve progress and migrate them to the
      // unknown-seller namespace; known merchant offers can then refresh individually.
      var migrateIds = function (values) {
        return Array.isArray(values) ? values.map(function (id) { return String(id) + '|seller=unknown'; }) : [];
      };
      var migrated = Object.assign({},legacy,{
        version:4, completed:migrateIds(legacy.completed), ignored:migrateIds(legacy.ignored)
      });
      localStorage.setItem(checkpointStorageKey(raw),JSON.stringify(migrated));
      localStorage.removeItem(legacyKey);
      return migrated;
    } catch (_) { return null; }
  }
  function persistScanCheckpoint(state, force) {
    if (!state || !state.backgroundMode || !state.checkpointStorageKey) return;
    var now = Date.now();
    if (!force && state.checkpointDirty < 10 && now - state.checkpointSavedAt < 5000 &&
        state.sessionSteps % 4 !== 0) return;
    try {
      localStorage.setItem(state.checkpointStorageKey, JSON.stringify({
        version:4, sessionId:state.sessionId, startedAt:state.sessionStartedAt,
        scrollY:Math.max(0,Math.floor(window.scrollY || window.pageYOffset || 0)),
        completed:Array.from(state.durableCompleted || state.completed).slice(-5000),
        ignored:Array.from(state.ignored).slice(-2000),
        scanned:state.scanned, attempted:state.attempted, extracted:state.extracted,
        thresholdMatched:state.thresholdMatched, belowThreshold:state.belowThreshold,
        discountUnknownFiltered:state.discountUnknownFiltered, discountUnknown:state.discountUnknown,
        cardNotFound:state.cardNotFound, priceNotFound:state.priceNotFound,
        otherRejected:state.otherRejected, duplicateAnchors:state.duplicateAnchors,
        stored:state.stored, serverStored:state.serverStored, qualified:state.qualified,
        enqueued:state.enqueued, newlyDiscovered:state.newlyDiscovered, steps:state.steps,
        savedAt:now
      }));
      state.checkpointDirty = 0;
      state.checkpointSavedAt = now;
    } catch (_) {
      // Storage quota/private browsing must not crash an otherwise valid scan.
    }
  }
  function clearScanCheckpoint(state) {
    if (!state || !state.checkpointStorageKey) return;
    try { localStorage.removeItem(state.checkpointStorageKey); } catch (_) {}
  }
  function hasActiveLoadIndicator() {
    try {
      var nodes = document.querySelectorAll('[aria-busy="true"], [data-testid*="loading"], [class*="infinite-scroll-spinner"]');
      for (var i = 0; i < nodes.length; i++) {
        if (!isHidden(nodes[i])) return true;
      }
    } catch (_) {}
    return false;
  }
  function challengeDetected() {
    var path = String(location.pathname || '').toLowerCase();
    if (/captcha|challenge|robot|verify/.test(path)) return true;
    var body = String((document.body && document.body.innerText) || '').slice(0,2500).toLowerCase();
    if (/verify you are human|robot olmadığınızı|robot olmadigimizi|captcha|güvenlik doğrulaması|guvenlik dogrulamasi/.test(body)) return true;
    // Trendyol and third-party analytics may mount invisible CAPTCHA helpers during
    // ordinary browsing. Only a visible challenge element should stop the scan.
    try {
      var nodes = document.querySelectorAll('iframe[src*="captcha"],[id*="captcha"],[class*="captcha"],[data-testid*="captcha"]');
      for (var i = 0; i < nodes.length; i++) {
        if (nodes[i] && !isHidden(nodes[i])) return true;
      }
    } catch (_) {}
    return false;
  }
  function visibleProductAnchorCount() {
    var anchors = [];
    try { anchors = Array.from(document.querySelectorAll(PRODUCT_LINK_SELECTOR)); } catch (_) {}
    // Readiness only needs evidence that a Trendyol product link has mounted. Visibility
    // checks require repeated computed-style traversal and are deferred to the actual scan.
    for (var i = 0; i < anchors.length && i < 3000; i++) {
      if (allowedProductUrl(anchors[i].href || anchors[i].getAttribute('href'))) return 1;
    }
    return 0;
  }
  function sendBatch(items, state) {
    if (!items.length) return Promise.resolve({ok:true,stored:0,qualified:0,enqueued:0});
    var bridge = window.Trend2NativeScanner;
    if (!bridge || typeof bridge.onBatch !== 'function') return Promise.reject(new Error('NATIVE_BRIDGE_UNAVAILABLE'));
    var batchId = (window.crypto && crypto.randomUUID) ? crypto.randomUUID() : String(Date.now()) + '-' + String(Math.random()).slice(2);
    var serialized;
    try {
      serialized = JSON.stringify(buildBatchPayload(batchId, items, state));
      if (utf8ByteLength(serialized) > MAX_BATCH_WIRE_BYTES) {
        return Promise.reject(new Error('NATIVE_BATCH_TOO_LARGE'));
      }
    } catch (error) {
      return Promise.reject(error);
    }
    return new Promise(function (resolve,reject) {
      var timeout = setTimeout(function () {
        pending.delete(batchId);
        reject(new Error('NATIVE_BATCH_ACK_TIMEOUT'));
      },30000);
      pending.set(batchId,{resolve:resolve,reject:reject,timeout:timeout});
      var accepted = false;
      try { accepted = bridge.onBatch(serialized) === true; } catch (_) {}
      if (!accepted) {
        clearTimeout(timeout);
        pending.delete(batchId);
        reject(new Error('NATIVE_BATCH_BACKPRESSURE'));
      }
    });
  }
  function ackBatch(batchId, result) {
    var record = pending.get(String(batchId));
    if (!record) return false;
    clearTimeout(record.timeout);
    pending.delete(String(batchId));
    if (!result || result.ok !== true) record.reject(new Error((result && result.error) || 'BATCH_PERSIST_FAILED'));
    else record.resolve(result);
    return true;
  }
  async function flushBuffer(buffer, state) {
    if (!buffer.length) return true;
    var batch = buffer.slice(0,20);
    try {
      // Measure the complete JSON envelope as UTF-8 bytes, not only the item
      // array's JavaScript character count. This is the same payload Android
      // validates against Room's 64 KiB hard limit.
      while (batch.length > 1 && batchWireBytes(batch,state) > MAX_BATCH_WIRE_BYTES) {
        batch = batch.slice(0, Math.max(1, Math.floor(batch.length / 2)));
      }
      if (batch.length === 1 && batchWireBytes(batch,state) > MAX_BATCH_WIRE_BYTES) {
        batch = [compactOversizedItem(batch[0])];
      }
      if (batchWireBytes(batch,state) > MAX_BATCH_WIRE_BYTES) {
        throw new Error('NATIVE_BATCH_ITEM_TOO_LARGE');
      }
      var outcome = await sendBatch(batch,state);
      buffer.splice(0,batch.length);
      if (!state.durableCompleted) state.durableCompleted = new Set();
      batch.forEach(function (item) {
        var durableId = offerScanKeyFromItem(item);
        if (durableId) state.durableCompleted.add(durableId);
      });
      state.checkpointDirty += batch.length;
      persistScanCheckpoint(state,true);
      state.stored += Number(outcome.stored || 0);
      state.serverStored += Number(outcome.serverStored || 0);
      state.qualified += Number(outcome.qualified || 0);
      state.enqueued += Number(outcome.enqueued || 0);
      state.newlyDiscovered += Number(outcome.newlyDiscovered || 0);
      event('batch-saved',Object.assign({
        batchSize:batch.length,localStored:Number(outcome.stored || 0),
        serverStored:Number(outcome.serverStored || 0),qualified:Number(outcome.qualified || 0),
        enqueued:Number(outcome.enqueued || 0),rejected:Number(outcome.rejected || 0),
        rejectionSummary:String(outcome.rejectionSummary || '').slice(0,200),
        queuedLocal:outcome.queuedLocal === true
      },progressPayload(state)));
      event('progress',progressPayload(state));
      return true;
    } catch (error) {
      state.reason = 'BATCH_UPLOAD_FAILED';
      state.uploadFailed = buffer.length;
      state.uploadError = String(error && error.message || 'BATCH_UPLOAD_FAILED').slice(0,160);
      event('upload-error',Object.assign({uploadError:state.uploadError},progressPayload(state)));
      return false;
    }
  }
    function cleanup() {
    try { document.removeEventListener('visibilitychange',onVisibilityChange); } catch (_) {}
  }
  function enterPause(state, reason) {
    if (!state || !state.running || state.paused) return;
    state.paused = true;
    state.pauseStartedAt = Date.now();
    state.pauseReason = reason || 'USER_PAUSE';
    event('paused',Object.assign({pauseReason:state.pauseReason},progressPayload(state)));
  }
  function tryResume(state) {
    if (!state || !state.running || !state.paused || state.manualPaused || state.visibilityPaused) return false;
    var pausedFor = Math.max(0,Date.now() - (state.pauseStartedAt || Date.now()));
    // A hidden WebView is never scanned. Exclude that interval from session and lazy-card retry clocks.
    state.startedAt += pausedFor;
    state.lastNewProductAt += pausedFor;
    state.discoveredAt.forEach(function (seenAt,id) { state.discoveredAt.set(id,seenAt + pausedFor); });
    state.nextAttemptAt.forEach(function (retryAt,id) { state.nextAttemptAt.set(id,retryAt + pausedFor); });
    state.paused = false;
    state.pauseStartedAt = 0;
    state.pauseReason = '';
    var waiter = state.resumeWaiter;
    state.resumeWaiter = null;
    if (typeof waiter === 'function') waiter();
    event('resumed',progressPayload(state));
    return true;
  }
  function pause() {
    if (!run || !run.running || run.manualPaused) return false;
    run.manualPaused = true;
    enterPause(run,'USER_PAUSE');
    return true;
  }
  function resume() {
    if (!run || !run.running || !run.manualPaused) return false;
    run.manualPaused = false;
    tryResume(run);
    return true;
  }
  function stop(reason) {
    if (!run || !run.running) return false;
    run.running = false;
    run.reason = reason || 'USER_STOP';
    if (typeof run.resumeWaiter === 'function') run.resumeWaiter();
    return true;
  }
  function onVisibilityChange() {
    if (!run || !run.running || run.backgroundMode) return;
    if (document.visibilityState !== 'visible') {
      run.visibilityPaused = true;
      enterPause(run,'PAGE_HIDDEN');
    } else {
      run.visibilityPaused = false;
      tryResume(run);
    }
  }
  function pendingRetryCount(state) {
    var pendingCount = 0;
    state.discovered.forEach(function (id) {
      if (!state.completed.has(id) && !state.ignored.has(id)) pendingCount++;
    });
    return pendingCount;
  }
  function progressPayload(state) {
    return {
      scanned:state.scanned,attempted:state.attempted,pendingRetry:pendingRetryCount(state),
      minimumDiscountPercent:state.minimumDiscountPercent,thresholdMatched:state.thresholdMatched,
      belowThreshold:state.belowThreshold,discountUnknownFiltered:state.discountUnknownFiltered,
      lastFailureReason:state.lastFailureReason || '',extracted:state.extracted,stored:state.stored,
      serverStored:state.serverStored,qualified:state.qualified,enqueued:state.enqueued,newlyDiscovered:state.newlyDiscovered,steps:state.steps,
      cardNotFound:state.cardNotFound,priceNotFound:state.priceNotFound,otherRejected:state.otherRejected,
      discountUnknown:state.discountUnknown,duplicateAnchors:state.duplicateAnchors,uploadFailed:state.uploadFailed
    };
  }
  // Detached background WebViews need a longer quiet window for Trendyol's
  // infinite-scroll requests and DOM hydration than the attached manual WebView.
  function pageEndQuietWindowMs(state) { return state.backgroundMode ? 45000 : 9000; }
  function loadedProductIdCount() {
    var anchors = [];
    try { anchors = Array.from(document.querySelectorAll(PRODUCT_LINK_SELECTOR)); } catch (_) {}
    var ids = new Set();
    for (var i = 0; i < anchors.length && i < 3000; i++) {
      var anchor = anchors[i];
      if (!anchor || isHidden(anchor)) continue;
      var parsed = allowedProductUrl(anchor.href || anchor.getAttribute('href'));
      if (parsed) ids.add(productIdFromUrl(parsed.pathname));
    }
    return ids.size;
  }
  async function runLoop(state) {
    var delays = [1500,1250,1100,950,850,750,650,550,475,425];
    var stepHeight = Math.max(360,Math.min(900,Math.floor((window.innerHeight || 700) * 0.72)));
    var buffer = [];
    var bottomStable = 0;
    while (state.running) {
      // Foreground scans remain bound to page visibility; the app-owned background WebView opts out.
      if (!state.backgroundMode && document.visibilityState !== 'visible') {
        state.visibilityPaused = true;
        enterPause(state,'PAGE_HIDDEN');
      }
      if (state.paused) {
        await new Promise(function (resolve) { state.resumeWaiter = resolve; });
        state.resumeWaiter = null;
        if (!state.running) break;
      }
      if (!state.backgroundMode && document.visibilityState !== 'visible') continue;
      if (Date.now() - state.startedAt >= state.maxDurationMs) { state.reason='TIME_BUDGET_REACHED'; break; }
      if (challengeDetected()) { state.reason='CHALLENGE_DETECTED'; break; }
      var host = String(location.hostname || '').toLowerCase();
      if (host !== 'www.trendyol.com' && host !== 'trendyol.com') { state.reason='STORE_HOST_CHANGED'; break; }

      // WebView onPageFinished may fire before Trendyol's React search cards finish mounting.
      // Never interpret an initially empty DOM as the end of the page; give the visible list
      // a bounded hydration window before scanning or reporting a precise readiness failure.
      if (!state.productDetailMode && state.discovered.size === 0 && state.extracted === 0) {
        var initialAnchorCount = visibleProductAnchorCount();
        if (initialAnchorCount > 0) {
          state.initialProductAnchorCount = Math.max(state.initialProductAnchorCount, initialAnchorCount);
          state.firstProductAnchorAt = state.firstProductAnchorAt || Date.now();
        } else if (Date.now() - state.startedAt < state.initialContentGraceMs) {
          if (!state.initialContentWaitLogged) {
            state.initialContentWaitLogged = true;
            event('waiting-for-products',{waitedMs:Date.now()-state.startedAt,graceMs:state.initialContentGraceMs,
              documentReadyState:String(document.readyState || ''),pageUrl:String(location.href || '').slice(0,240)});
          }
          await delay(350);
          continue;
        } else {
          state.reason = 'PRODUCT_LIST_NOT_READY';
          event('page-content-not-ready',{waitedMs:Date.now()-state.startedAt,productAnchorCount:0,
            documentReadyState:String(document.readyState || ''),pageUrl:String(location.href || '').slice(0,240)});
          break;
        }
      }

      if (state.resumePending) {
        state.resumePending = false;
        var resumeY = Math.max(0, Number(state.resumeScrollY || 0));
        if (resumeY > 0) {
          try { window.scrollTo(0, resumeY); } catch (_) {}
          await delay(450);
          event('checkpoint-resumed',{sessionId:state.sessionId,scrollY:resumeY,completed:state.completed.size,scanned:state.scanned});
        }
      }
      var uniqueAnchors = new Map();
      if (state.productDetailMode) {
        var detailUrl = allowedProductUrl(location.href);
        var detailProductId = detailUrl ? productIdFromUrl(detailUrl.pathname) : '';
        var detailId = offerScanKey(detailUrl);
        if (detailId && !state.completed.has(detailId) && !state.ignored.has(detailId)) {
          if (!state.discovered.has(detailId)) {
            state.discovered.add(detailId);
            state.discoveredAt.set(detailId,Date.now());
            state.lastNewProductAt = Date.now();
            state.scanned++;
          }
          state.anchorById.set(detailId,{productId:detailProductId,detailScope:findProductDetailScope(detailProductId),productUrl:detailUrl.href});
        }
      } else {
        var anchors = [];
        try { anchors = Array.from(document.querySelectorAll(PRODUCT_LINK_SELECTOR)); } catch (_) {}
        for (var ai = 0; ai < anchors.length && ai < 1200; ai++) {
          var candidateAnchor = anchors[ai];
          if (!candidateAnchor || state.knownAnchors.has(candidateAnchor)) continue;
          if (isHidden(candidateAnchor)) continue;
          var candidateUrl = allowedProductUrl(candidateAnchor.href || candidateAnchor.getAttribute('href'));
          var candidateProductId = candidateUrl ? productIdFromUrl(candidateUrl.pathname) : '';
          var candidateId = offerScanKey(candidateUrl);
          if (!candidateProductId || !candidateId) {
            state.knownAnchors.add(candidateAnchor);
            continue;
          }
          state.knownAnchors.add(candidateAnchor);
          if (state.completed.has(candidateId) || state.ignored.has(candidateId)) continue;
          if (!state.discovered.has(candidateId)) {
            state.discovered.add(candidateId);
            state.discoveredAt.set(candidateId,Date.now());
            state.lastNewProductAt = Date.now();
            state.scanned++;
          }
          if (state.anchorById.has(candidateId)) {
            state.duplicateAnchors++;
          } else {
            state.anchorById.set(candidateId,candidateAnchor);
          }
        }
      }
      state.anchorById.forEach(function (anchor,id) {
        if (!state.completed.has(id) && !state.ignored.has(id)) uniqueAnchors.set(id,anchor);
      });
      var processedThisStep = 0;
      var entries = Array.from(uniqueAnchors.entries());
      for (var i = 0; i < entries.length && state.running && !state.paused; i++) {
        var id = entries[i][0];
        var anchor = entries[i][1];
        if (state.completed.has(id) || state.ignored.has(id)) continue;
        var now = Date.now();
        var retryAt = state.nextAttemptAt.get(id) || 0;
        if (now < retryAt) continue;
        var attemptNo = (state.attempts.get(id) || 0) + 1;
        state.attempts.set(id,attemptNo);
        state.lastAttemptAt.set(id,now);
        state.attempted++;
        processedThisStep++;
        var extractProductId = anchor && anchor.productId
          ? anchor.productId
          : (state.productDetailMode ? productIdFromUrl(location.pathname) : productIdFromUrl(anchor && (anchor.href || anchor.getAttribute('href'))));
        var result = anchor && anchor.detailScope
          ? extractCard(null,extractProductId,anchor.detailScope,anchor.productUrl)
          : (state.productDetailMode ? extractCard(null,extractProductId,null,location.href) : extractCard(anchor,extractProductId));
        if (result && result.item) {
          state.completed.add(id);
          state.checkpointDirty++;
          persistScanCheckpoint(state,false);
          state.anchorById.delete(id);
          state.extracted++;
          if (result.item.advertisedDiscountPercent == null || result.item.referencePriceMinor == null) state.discountUnknown++;
          var badgePercent = result.item.advertisedDiscountPercent;
          var pairPercent = (Number.isSafeInteger(result.item.currentPriceMinor) &&
            Number.isSafeInteger(result.item.referencePriceMinor) &&
            result.item.referencePriceMinor > result.item.currentPriceMinor)
            ? ((result.item.referencePriceMinor - result.item.currentPriceMinor) / result.item.referencePriceMinor) * 100
            : null;
          // A promotional percentage that conflicts with the extracted price pair is not
          // trusted. Fall back to the arithmetic value instead of saving a false 98% deal.
          var badgePriceMismatch = badgePercent != null && pairPercent != null &&
            Math.abs(badgePercent - pairPercent) > 1;
          if (badgePriceMismatch) {
            result.item.advertisedDiscountPercent = null;
            badgePercent = null;
          }
          var filterPercent = badgePercent != null ? badgePercent : pairPercent;
          var thresholdPassed = !state.applyDiscountThreshold || state.minimumDiscountPercent <= 0 ||
            (filterPercent != null && filterPercent >= state.minimumDiscountPercent);
          event('product-extracted',{
            listingId:result.item.listingId,currentPriceMinor:result.item.currentPriceMinor,
            referencePriceMinor:result.item.referencePriceMinor,
            advertisedDiscountPercent:badgePercent,calculatedDiscountPercent:pairPercent,
            badgePriceMismatch:badgePriceMismatch,thresholdMetric:filterPercent,thresholdPassed:thresholdPassed,
            referencePricePresent:Number.isSafeInteger(result.item.referencePriceMinor),
            badgePresent:badgePercent != null,
            imageFound:!!result.item.imageUrl,imageSourceCount:(result.item.imageUrls || []).length,
            imageSourceHost:result.item.imageUrl ? (new URL(result.item.imageUrl).hostname.toLowerCase()) : '',
            diagnostic:result.diagnostic || null
          });
          if (state.applyDiscountThreshold && state.minimumDiscountPercent > 0 && filterPercent == null) {
            state.discountUnknownFiltered++;
          } else if (state.applyDiscountThreshold && state.minimumDiscountPercent > 0 && filterPercent < state.minimumDiscountPercent) {
            state.belowThreshold++;
          } else {
            state.thresholdMatched++;
            buffer.push(result.item);
          }
          state.nextAttemptAt.delete(id);
        } else {
          var reason = result && result.reason || 'CARD_PARSE_FAILED';
          state.lastFailureReason = reason;
          var firstSeen = state.discoveredAt.get(id) || state.startedAt;
          if (attemptNo < 5 && now - firstSeen < 30000) {
            var retryDelays = [700,1300,2100,3200];
            var retryDelay = retryDelays[Math.min(attemptNo - 1,retryDelays.length - 1)];
            state.nextAttemptAt.set(id,now + retryDelay);
            if (attemptNo === 1 || attemptNo === 4) event('retry-scheduled',{listingId:extractProductId,reason:reason,attempt:attemptNo,nextRetryMs:retryDelay});
          } else {
            if (reason === 'CARD_NOT_FOUND') state.cardNotFound++;
            else if (reason === 'PRICE_NOT_FOUND') state.priceNotFound++;
            else state.otherRejected++;
            state.ignored.add(id);
            state.checkpointDirty++;
            persistScanCheckpoint(state,false);
            state.anchorById.delete(id);
            state.unresolved.set(id,reason);
            var sample = {listingId:extractProductId,reason:reason,attempts:attemptNo,
              url:String((anchor && anchor.productUrl) || (anchor && anchor.href) ||
                (anchor && typeof anchor.getAttribute === 'function' ? anchor.getAttribute('href') : '') ||
                (state.productDetailMode ? location.href : '')).slice(0,180),
              diagnostic:result && result.diagnostic ? result.diagnostic : null};
            if (state.unresolvedSamples.length < 8) {
              state.unresolvedSamples.push({listingId:extractProductId,reason:reason,attempts:attemptNo,url:sample.url});
            }
            // The detailed DOM snapshot is emitted per rejected product. The compact
            // finished summary stays below the native bridge payload bound.
            event('card-rejected',sample);
          }
        }
        // Yield regularly so WebView can draw and respond while large cards batches are parsed.
        if (processedThisStep > 0 && processedThisStep % 8 === 0) await delay(24);

        if (buffer.length >= 20 && !(await flushBuffer(buffer,state))) break;
      }
      if (state.paused) continue;
            if (state.paused) continue;
      if (state.reason === 'BATCH_UPLOAD_FAILED') break;
      // Keep the efficient 20-item batch path, but persist every partial remainder before
      // scrolling again. If Android interrupts this WebView between scrolls, no extracted
      // product can be lost while waiting for a larger batch to fill.
      if (buffer.length && !(await flushBuffer(buffer,state))) break;
      if (state.productDetailMode) {
        var detailProductId = offerScanKey(allowedProductUrl(location.href));
        if (state.completed.has(detailProductId) || state.ignored.has(detailProductId) || state.reason === 'BATCH_UPLOAD_FAILED') {
          if (!state.reason) state.reason = 'PRODUCT_DETAIL_COMPLETED';
          break;
        }
        event('progress',progressPayload(state));
        await delay(250);
        continue;
      }
      if (state.sessionSteps >= state.maxScrollSteps) {
        var pendingRetry = pendingRetryCount(state);
        if (pendingRetry > 0 && Date.now() - state.startedAt < state.maxDurationMs) {
          // Do not end a page while discovered cards still have scheduled extraction retries.
          event('progress',progressPayload(state));
          await delay(180);
          continue;
        }
        state.reason = 'SCROLL_BUDGET_REACHED';
        break;
      }
      var beforeY = window.scrollY || window.pageYOffset || 0;
      var beforeHeight = document.documentElement ? document.documentElement.scrollHeight : 0;
      window.scrollBy({top:stepHeight,left:0,behavior:'auto'});
      state.steps++;
      state.sessionSteps++;
      await delay(delays[state.speedLevel - 1]);
      persistScanCheckpoint(state,false);
      if (!state.running) break;
      var afterY = window.scrollY || window.pageYOffset || 0;
      var afterHeight = document.documentElement ? document.documentElement.scrollHeight : beforeHeight;
      var atBottom = (window.innerHeight + afterY) >= afterHeight - 140;
      if (atBottom && Math.abs(afterY - beforeY) < 2 && afterHeight === beforeHeight && processedThisStep === 0 &&
          pendingRetryCount(state) === 0 && !hasActiveLoadIndicator() &&
          Date.now() - state.lastNewProductAt >= pageEndQuietWindowMs(state)) bottomStable++;
      else bottomStable = 0;
      if (bottomStable >= 5) {
        state.pageEndEvidence = {
          backgroundMode:state.backgroundMode,
          quietWindowMs:pageEndQuietWindowMs(state),
          quietSinceLastProductMs:Date.now()-state.lastNewProductAt,
          loadedProductIds:loadedProductIdCount(),
          discovered:state.discovered.size,
          extracted:state.extracted,
          steps:state.sessionSteps,
          scrollY:Math.max(0,Math.floor(afterY)),
          scrollHeight:Math.max(0,Math.floor(afterHeight)),
          elapsedMs:Date.now()-state.startedAt,
          loadIndicatorVisible:hasActiveLoadIndicator()
        };
        event('page-end-confirmed',state.pageEndEvidence);
        state.reason='PAGE_END_CONFIRMED';
        break;
      }
      event('progress',progressPayload(state));
    }
    if (buffer.length && state.reason !== 'BATCH_UPLOAD_FAILED') await flushBuffer(buffer,state);
    state.uploadFailed = buffer.length;
    state.running = false;
    if (state.reason === 'PAGE_END_CONFIRMED' || state.reason === 'PRODUCT_DETAIL_COMPLETED') clearScanCheckpoint(state);
    else persistScanCheckpoint(state,true);
    event('finished',Object.assign({reason:state.reason || 'COMPLETED',uploadError:state.uploadError || '',unresolvedSamples:state.unresolvedSamples,pageEndEvidence:state.pageEndEvidence || null},progressPayload(state)));
    cleanup();
  }
  function start(options) {
    if (run && run.running) return {ok:false,error:'SCANNER_ALREADY_RUNNING'};
    var host = String(location.hostname || '').toLowerCase();
    if (host !== 'www.trendyol.com' && host !== 'trendyol.com') return {ok:false,error:'TRENDYOL_HOST_REQUIRED'};
    var config = options || {};
    var backgroundMode = config.backgroundMode === true;
    if (!backgroundMode && document.visibilityState !== 'visible') return {ok:false,error:'PAGE_NOT_VISIBLE'};
    if (challengeDetected()) return {ok:false,error:'CHALLENGE_DETECTED'};
    var speed = Math.floor(Number(config.speedLevel) || 5);
    speed = Math.max(1,Math.min(10,speed));
    var maxSteps = Math.floor(Number(config.maxScrollSteps) || 1200);
    maxSteps = Math.max(1,Math.min(3000,maxSteps));
    var initialContentGrace = Math.floor(Number(config.initialContentGraceMs) || 18000);
    initialContentGrace = Math.max(5000,Math.min(45000,initialContentGrace));
    var duration = Math.floor(Number(config.maxDurationMs) || 720000);
    duration = Math.max(10000,Math.min(1200000,duration));
    var checkpointRaw = backgroundMode ? loadScanCheckpoint(config.checkpointKey || '') : null;
    var sessionId = String(config.sessionId || (checkpointRaw && checkpointRaw.sessionId) ||
      ((window.crypto && crypto.randomUUID) ? crypto.randomUUID() : 'session-' + Date.now()));
    var checkpointNumber = function (key) { return Math.max(0, Number(checkpointRaw && checkpointRaw[key]) || 0); };
    run = {
      running:true,sessionId:sessionId,
      speedLevel:speed,maxScrollSteps:maxSteps,maxDurationMs:duration,initialContentGraceMs:initialContentGrace,
      initialContentWaitLogged:false,initialProductAnchorCount:0,firstProductAnchorAt:0,productDetailMode:/-p-\d+/i.test(location.pathname),
      startedAt:Date.now(),sessionStartedAt:checkpointRaw ? checkpointNumber('startedAt') : Date.now(),
      lastNewProductAt:Date.now(),pauseStartedAt:0,pauseReason:'',manualPaused:false,visibilityPaused:false,
      backgroundMode:backgroundMode,backgroundIntervalMinutes:Number(config.backgroundIntervalMinutes || 30),
      checkpointStorageKey:backgroundMode ? checkpointStorageKey(config.checkpointKey || '') : '',
      checkpointDirty:0,checkpointSavedAt:Date.now(),resumePending:!!checkpointRaw,
      resumeScrollY:checkpointRaw ? checkpointNumber('scrollY') : 0,
      sessionSteps:0,
      minimumDiscountPercent:normalizeDiscountPercent(config.minimumDiscountPercent),
      applyDiscountThreshold:config.applyDiscountThreshold !== false,
      thresholdMatched:checkpointNumber('thresholdMatched'),belowThreshold:checkpointNumber('belowThreshold'),
      discountUnknownFiltered:checkpointNumber('discountUnknownFiltered'),
      discovered:new Set(),discoveredAt:new Map(),
      durableCompleted:new Set(checkpointRaw && Array.isArray(checkpointRaw.completed) ? checkpointRaw.completed : []),
      completed:new Set(checkpointRaw && Array.isArray(checkpointRaw.completed) ? checkpointRaw.completed : []),
      ignored:new Set(checkpointRaw && Array.isArray(checkpointRaw.ignored) ? checkpointRaw.ignored : []),
      anchorById:new Map(),knownAnchors:new Set(),attempts:new Map(),lastAttemptAt:new Map(),nextAttemptAt:new Map(),
      unresolved:new Map(),unresolvedSamples:[],scanned:checkpointNumber('scanned'),attempted:checkpointNumber('attempted'),
      lastFailureReason:'',extracted:checkpointNumber('extracted'),stored:checkpointNumber('stored'),
      serverStored:checkpointNumber('serverStored'),qualified:checkpointNumber('qualified'),
      enqueued:checkpointNumber('enqueued'),newlyDiscovered:checkpointNumber('newlyDiscovered'),
      steps:checkpointNumber('steps'),cardNotFound:checkpointNumber('cardNotFound'),
      priceNotFound:checkpointNumber('priceNotFound'),otherRejected:checkpointNumber('otherRejected'),
      discountUnknown:checkpointNumber('discountUnknown'),duplicateAnchors:checkpointNumber('duplicateAnchors'),
      uploadFailed:0,reason:'',pageEndEvidence:null,paused:false,resumeWaiter:null
    };
    if (!backgroundMode) document.addEventListener('visibilitychange',onVisibilityChange);
    event('started',Object.assign({sessionId:run.sessionId,backgroundMode:backgroundMode,speedLevel:speed,maxScrollSteps:maxSteps,maxDurationMs:duration,initialContentGraceMs:initialContentGrace,
      minimumDiscountPercent:run.minimumDiscountPercent,applyDiscountThreshold:run.applyDiscountThreshold,
      scanMode:run.productDetailMode ? 'single_product_detail' : 'search_or_category',pageUrl:String(location.href || '').slice(0,240)},progressPayload(run)));
    runLoop(run).catch(function (error) {
      if (run) { run.running=false; run.reason=String(error && error.message || 'SCANNER_ERROR'); }
      cleanup();
      event('fatal-error',{message:run && run.reason || 'SCANNER_ERROR'});
      event('finished',{reason:run.reason,scanned:run.scanned,stored:run.stored,qualified:run.qualified,enqueued:run.enqueued,pages:run.steps});
    });
    return {ok:true,sessionId:run.sessionId};
  }

  window.Trend2TrendyolScanner = {
    offerScanKeyForTest:function (url) { var parsed = allowedProductUrl(url); return parsed ? offerScanKey(parsed) : ''; },
    parsePriceMinorForTest:function (value) { return amountMinor(value,false); },
    parseDiscountBadgeForTest:function (value) { return parseBadge(value); },
    readDiscountBadgeForTest:function (card) { return readBadge(card); },
    findProductCardForTest:function (anchor,id) { return findProductCard(anchor,id); },
    extractProductCardForTest:function (anchor,id) { return extractCard(anchor,id); },
    version:'0.2.5',start:start,pause:pause,resume:resume,stop:stop,ackBatch:ackBatch,
    pageEndQuietWindowForTest:pageEndQuietWindowMs,utf8ByteLengthForTest:utf8ByteLength,
    maxBatchWireBytesForTest:MAX_BATCH_WIRE_BYTES,
    snapshot:function () {
      return run ? {running:run.running,paused:run.paused,pauseReason:run.pauseReason,scanned:run.scanned,attempted:run.attempted,pendingRetry:pendingRetryCount(run),extracted:run.extracted,stored:run.stored,qualified:run.qualified,enqueued:run.enqueued,steps:run.steps,reason:run.reason} : {running:false};
    }
  };
}());
