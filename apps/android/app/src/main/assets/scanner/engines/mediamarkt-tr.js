(function (window) {
  'use strict';
  if (!window.Trend2StoreEngineFactory) return;
  window.Trend2StoreEngine = window.Trend2StoreEngineFactory.create({
    storeId: 'mediamarkt_tr',
    allowedHosts: ['mediamarkt.com.tr', 'www.mediamarkt.com.tr'],
    cardSelectors: [
      '.product-wrapper',
      '[data-test="mms-product-card"]',
      '.product-card',
      'article[data-product-id]'
    ],
    productLinkSelector: 'a[href*="/product/"], a[href*="/p/"], a[href*="/tr/product/"]',
    titleSelectors: [
      '.product-title',
      '[data-test="product-title"]',
      '[itemprop="name"]',
      'h2',
      'h3'
    ],
    currentPriceSelectors: [
      '[data-test="price"]',
      '.price__value',
      '.price',
      '[itemprop="price"]'
    ],
    oldPriceSelectors: [
      '[data-test="old-price"]',
      '.strike-price',
      '.price--old',
      's',
      'del'
    ],
    imageSelector: '.product-image img, img[data-src], img',
    detailContainerSelector: '.product-detail, main, article',
    searchPathPattern: /^\/(?:search|arama|s|category)\//i,
    productDetailPattern: /\/(?:product|p)\//i
  });
})(window);
