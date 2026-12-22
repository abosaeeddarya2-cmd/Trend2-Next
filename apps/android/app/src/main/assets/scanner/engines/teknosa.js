(function (window) {
  'use strict';
  if (!window.Trend2StoreEngineFactory) return;
  window.Trend2StoreEngine = window.Trend2StoreEngineFactory.create({
    storeId: 'teknosa',
    allowedHosts: ['teknosa.com', 'www.teknosa.com'],
    cardSelectors: [
      '.product-item',
      '.product-card',
      '[data-product-id]',
      'article[data-sku]'
    ],
    productLinkSelector: 'a[href*="/p/"], a[href*="/urun/"], a[href*="product"]',
    titleSelectors: [
      '.product-name',
      '.product-title',
      '[itemprop="name"]',
      'h2',
      'h3'
    ],
    currentPriceSelectors: [
      '.product-price',
      '.price',
      '[data-testid*="price"]',
      '.prc',
      '[itemprop="price"]'
    ],
    oldPriceSelectors: [
      '.old-price',
      '.oldPrice',
      '.price-before',
      '.price-old',
      's',
      'del'
    ],
    imageSelector: '.product-image img, img[data-src], img',
    detailContainerSelector: '.product-detail, main, article',
    searchPathPattern: /^\/(?:arama|ara|search|search-result|c)\//i,
    productDetailPattern: /\/(?:p|urun|product)\//i
  });
})(window);
