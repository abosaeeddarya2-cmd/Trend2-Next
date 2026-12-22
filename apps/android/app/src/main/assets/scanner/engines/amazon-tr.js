(function (window) {
  'use strict';
  if (!window.Trend2StoreEngineFactory) return;
  window.Trend2StoreEngine = window.Trend2StoreEngineFactory.create({
    storeId: 'amazon_tr',
    allowedHosts: ['amazon.com.tr', 'www.amazon.com.tr'],
    cardSelectors: [
      'div[data-component-type="s-search-result"][data-asin]',
      'div.s-result-item[data-asin]'
    ],
    productLinkSelector: 'a[href*="/dp/"], a[href*="/gp/product/"], h2 a.a-link-normal',
    titleSelectors: ['h2 a span', 'h2 span.a-text-normal', '#productTitle', '[data-cy="title"]'],
    currentPriceSelectors: [
      '.a-price:not(.a-text-price) .a-offscreen',
      '#corePrice_feature_div .a-offscreen',
      '#priceblock_ourprice',
      '#priceblock_dealprice'
    ],
    oldPriceSelectors: [
      '.a-price.a-text-price .a-offscreen',
      'span.a-text-price .a-offscreen',
      'span[data-a-strike="true"] .a-offscreen'
    ],
    imageSelector: 'img.s-image, #landingImage, #imgBlkFront',
    detailContainerSelector: '#dp, #ppd, #centerCol',
    searchPathPattern: /^\/(?:s|gp\/search|s\?)/i,
    productDetailPattern: /\/(?:dp|gp\/product)\/[a-z0-9]{8,14}/i
  });
})(window);
