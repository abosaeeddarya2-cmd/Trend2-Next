(function (window) {
  'use strict';
  if (!window.Trend2StoreEngineFactory) return;
  window.Trend2StoreEngine = window.Trend2StoreEngineFactory.create({
    storeId: 'hepsiburada',
    allowedHosts: ['hepsiburada.com', 'www.hepsiburada.com'],
    cardSelectors: [
      '[data-test-id="product-card"]',
      'li.productListContent-item',
      '.productListContent-item',
      'article[data-product-id]'
    ],
    productLinkSelector: 'a[href*="-p-"], a.productLink, a[href*="/product/"]',
    titleSelectors: [
      '[data-test-id="product-card-name"]',
      '.product-title',
      '.product-name',
      'h3',
      'h2'
    ],
    currentPriceSelectors: [
      '[data-test-id*="price"]',
      '.product-price',
      '.price-value',
      '.price'
    ],
    oldPriceSelectors: [
      '[data-test-id*="old-price"]',
      '.old-price',
      '.price-old',
      '.strike-price',
      'del'
    ],
    imageSelector: 'img.product-image, img[data-src], img',
    detailContainerSelector: '[data-test-id="product-detail"], main, article',
    searchPathPattern: /^\/(?:ara|arama|search|c)\//i,
    productDetailPattern: /-p-[a-z0-9]+(?:\/|$)|\/product\//i
  });
})(window);
