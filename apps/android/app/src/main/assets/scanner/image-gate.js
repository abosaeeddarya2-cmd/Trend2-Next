(function installTrend2MatchedImageGate() {
  'use strict';
  var KEY = '__TREND2_IMAGE_GATE_V1__';
  if (window[KEY] && window[KEY].version === 1) return;

  var PLACEHOLDER = 'data:image/gif;base64,R0lGODlhAQABAAD/ACwAAAAAAQABAAACADs=';
  var imageStates = new WeakMap();
  var sourceStates = new WeakMap();
  var nativeSetAttribute = Element.prototype.setAttribute;
  var nativeRemoveAttribute = Element.prototype.removeAttribute;
  var nativeSetAttributeNS = Element.prototype.setAttributeNS;
  var releasedImages = 0;
  var deferredSourceCount = 0;
  var releasedSourceCount = 0;
  var cardSourceCount = 0;
  var MAX_RELEASED_IMAGES = 500;

  function isImage(node) {
    return !!node && node.nodeType === 1 && String(node.tagName).toUpperCase() === 'IMG';
  }
  function isSource(node) {
    return !!node && node.nodeType === 1 && String(node.tagName).toUpperCase() === 'SOURCE';
  }
  function isProductImageUrl(value) {
    try {
      var url = new URL(String(value || ''), location.href);
      var host = String(url.hostname || '').toLowerCase();
      var path = String(url.pathname || '').toLowerCase();
      return url.protocol === 'https:' &&
        (host === 'dsmcdn.com' || host.endsWith('.dsmcdn.com')) &&
        (path.indexOf('/mnresize/') >= 0 || path.indexOf('/pim/') >= 0 ||
          /\.(?:jpe?g|png|webp|avif|gif)$/.test(path));
    } catch (_) { return false; }
  }
  function srcsetHasProductImage(value) {
    return String(value || '').split(',').some(function (candidate) {
      return isProductImageUrl(candidate.trim().split(/\s+/)[0]);
    });
  }
  function stateFor(node, map) {
    var state = map.get(node);
    if (!state) {
      state = { src: '', hasSrc: false, srcset: '', hasSrcset: false, released: false };
      map.set(node, state);
    }
    return state;
  }
  function capture(node, attribute, value) {
    var name = String(attribute || '').toLowerCase();
    var image = isImage(node);
    var source = isSource(node);
    if (!((image && (name === 'src' || name === 'srcset')) || (source && name === 'srcset'))) return false;
    var text = String(value == null ? '' : value);
    var productImage = name === 'src' ? isProductImageUrl(text) : srcsetHasProductImage(text);
    if (!productImage) return false;

    var state = stateFor(node, image ? imageStates : sourceStates);
    if (state.released) return false;
    if (name === 'src') {
      state.src = text;
      state.hasSrc = !!text;
      if (text) nativeSetAttribute.call(node, 'src', PLACEHOLDER);
      else nativeRemoveAttribute.call(node, 'src');
    } else {
      state.srcset = text;
      state.hasSrcset = !!text;
      // Persist the deferred candidate on the element as a non-fetching data attribute
      // as well as in the WeakMap. This lets the adoption/release path recover it even
      // when the DOM wrapper is recreated by the browser.
      nativeSetAttribute.call(node, 'data-t2-gate-srcset', text);
      if (source) deferredSourceCount++;
      nativeRemoveAttribute.call(node, 'srcset');
    }
    return true;
  }
  Element.prototype.setAttribute = function (name, value) {
    if (capture(this, name, value)) return;
    return nativeSetAttribute.call(this, name, value);
  };
  if (typeof nativeSetAttributeNS === 'function') {
    Element.prototype.setAttributeNS = function (namespace, qualifiedName, value) {
      var localName = String(qualifiedName || '').split(':').pop();
      if ((!namespace || namespace === 'http://www.w3.org/1999/xhtml') &&
          capture(this, localName, value)) return;
      return nativeSetAttributeNS.call(this, namespace, qualifiedName, value);
    };
  }
  function patchUrlProperty(proto, property, attribute) {
    try {
      var descriptor = Object.getOwnPropertyDescriptor(proto, property);
      if (!descriptor || typeof descriptor.set !== 'function' || !descriptor.configurable) return;
      Object.defineProperty(proto, property, {
        configurable: descriptor.configurable,
        enumerable: descriptor.enumerable,
        get: descriptor.get,
        set: function (value) {
          if (capture(this, attribute, value)) return;
          return descriptor.set.call(this, value);
        }
      });
    } catch (_) {}
  }
  patchUrlProperty(HTMLImageElement.prototype, 'src', 'src');
  patchUrlProperty(HTMLImageElement.prototype, 'srcset', 'srcset');
  if (typeof HTMLSourceElement !== 'undefined') {
    patchUrlProperty(HTMLSourceElement.prototype, 'srcset', 'srcset');
  }

  function rewriteMarkup(markup) {
    return String(markup).replace(/<(img|source)\b[^>]*>/gi, function (tag) {
      var found = /^<\s*([a-z]+)/i.exec(tag);
      var kind = found ? found[1].toLowerCase() : '';
      return tag.replace(/\s+(src|srcset)(\s*=\s*)(?:"([^"]*)"|'([^']*)'|([^\s>]+))/gi,
        function (whole, rawName, equals, doubleQuoted, singleQuoted, unquoted) {
          var name = String(rawName).toLowerCase();
          var relevant = kind === 'img' ? (name === 'src' || name === 'srcset') :
            (kind === 'source' && name === 'srcset');
          if (!relevant) return whole;
          var value = doubleQuoted !== undefined ? doubleQuoted :
            (singleQuoted !== undefined ? singleQuoted : (unquoted || ''));
          var productImage = name === 'src' ? isProductImageUrl(value) : srcsetHasProductImage(value);
          if (!productImage) return whole;
          var quote = singleQuoted !== undefined ? "'" : '"';
          var dataName = ' data-t2-gate-' + name + '=' + quote + value + quote;
          return dataName + (kind === 'img' && name === 'src' ? ' src="' + PLACEHOLDER + '"' : '');
        });
    });
  }
  function patchMarkupSetter(proto, property) {
    try {
      var descriptor = Object.getOwnPropertyDescriptor(proto, property);
      if (!descriptor || typeof descriptor.set !== 'function' || !descriptor.configurable) return;
      Object.defineProperty(proto, property, {
        configurable: descriptor.configurable,
        enumerable: descriptor.enumerable,
        get: descriptor.get,
        set: function (value) { return descriptor.set.call(this, rewriteMarkup(value)); }
      });
    } catch (_) {}
  }
  patchMarkupSetter(Element.prototype, 'innerHTML');
  patchMarkupSetter(Element.prototype, 'outerHTML');
  if (typeof Element.prototype.insertAdjacentHTML === 'function') {
    var nativeInsertAdjacentHTML = Element.prototype.insertAdjacentHTML;
    Element.prototype.insertAdjacentHTML = function (position, text) {
      return nativeInsertAdjacentHTML.call(this, position, rewriteMarkup(text));
    };
  }
  if (typeof Range !== 'undefined' && Range.prototype.createContextualFragment) {
    var nativeCreateContextualFragment = Range.prototype.createContextualFragment;
    Range.prototype.createContextualFragment = function (text) {
      return nativeCreateContextualFragment.call(this, rewriteMarkup(text));
    };
  }
  if (typeof Document !== 'undefined') {
    ['write', 'writeln'].forEach(function (method) {
      var nativeMethod = Document.prototype[method];
      if (typeof nativeMethod !== 'function') return;
      Document.prototype[method] = function () {
        var parts = Array.prototype.slice.call(arguments).map(rewriteMarkup);
        return nativeMethod.apply(this, parts);
      };
    });
  }

  function adopt(node) {
    if (!node || node.nodeType !== 1) return;
    if (isImage(node)) {
      var src = node.getAttribute('data-t2-gate-src');
      var srcset = node.getAttribute('data-t2-gate-srcset');
      if (src !== null || srcset !== null) {
        var state = stateFor(node, imageStates);
        if (src !== null) {
          state.src = src;
          state.hasSrc = !!src;
          nativeRemoveAttribute.call(node, 'data-t2-gate-src');
        }
        if (srcset !== null) {
          state.srcset = srcset;
          state.hasSrcset = !!srcset;
          nativeRemoveAttribute.call(node, 'data-t2-gate-srcset');
        }
        if (state.hasSrc) nativeSetAttribute.call(node, 'src', PLACEHOLDER);
        if (state.hasSrcset) nativeRemoveAttribute.call(node, 'srcset');
      }
    } else if (isSource(node)) {
      var sourceSet = node.getAttribute('data-t2-gate-srcset');
      if (sourceSet !== null) {
        var sourceState = stateFor(node, sourceStates);
        sourceState.srcset = sourceSet;
        sourceState.hasSrcset = !!sourceSet;
        nativeRemoveAttribute.call(node, 'data-t2-gate-srcset');
        nativeRemoveAttribute.call(node, 'srcset');
      }
    }
    var descendants = [];
    try { descendants = node.querySelectorAll('img[data-t2-gate-src],img[data-t2-gate-srcset],source[data-t2-gate-srcset]'); } catch (_) {}
    for (var i = 0; i < descendants.length && i < 80; i++) adopt(descendants[i]);
  }
  var observer = new MutationObserver(function (records) {
    for (var r = 0; r < records.length; r++) {
      var record = records[r];
      if (record.type === 'childList') {
        for (var n = 0; n < record.addedNodes.length; n++) {
          var added = record.addedNodes[n];
          if (added && added.nodeType === 1) adopt(added);
        }
      } else if (record.type === 'attributes') {
        adopt(record.target);
      }
    }
  });
  try {
    observer.observe(document, {
      subtree: true, childList: true, attributes: true,
      attributeFilter: ['data-t2-gate-src', 'data-t2-gate-srcset']
    });
  } catch (_) {}

  function appendSrcsetCandidates(output, value) {
    String(value || '').split(',').map(function (entry) {
      return entry.trim().split(/\\s+/)[0];
    }).filter(Boolean).reverse().forEach(function (candidate) {
      if (output.indexOf(candidate) < 0) output.push(candidate);
    });
  }

  // Read deferred product-image URLs without releasing/loading them. The visible-page
  // scanner can save the real URL while the image gate continues to prevent network fetches.
  function getImageSources(image) {
    if (!isImage(image)) return [];
    adopt(image);
    var output = [];
    var imageState = imageStates.get(image);
    var picture = null;
    try { picture = image.closest ? image.closest('picture') : null; } catch (_) {}
    if (picture) {
      var sourceNodes = [];
      try { sourceNodes = Array.from(picture.querySelectorAll('source')); } catch (_) {}
      for (var i = 0; i < sourceNodes.length && i < 8; i++) {
        var sourceNode = sourceNodes[i];
        adopt(sourceNode);
        var sourceState = sourceStates.get(sourceNode);
        if (sourceState && sourceState.hasSrcset) appendSrcsetCandidates(output, sourceState.srcset);
        var deferredSet = sourceNode.getAttribute('data-t2-gate-srcset');
        if (deferredSet) appendSrcsetCandidates(output, deferredSet);
      }
    }
    if (imageState) {
      if (imageState.hasSrcset) appendSrcsetCandidates(output, imageState.srcset);
      if (imageState.hasSrc) output.push(imageState.src);
    }
    // The attributes cover gate states recovered after a WebView recreated an element.
    var deferredSrc = image.getAttribute('data-t2-gate-src');
    if (deferredSrc) output.push(deferredSrc);
    var deferredSrcset = image.getAttribute('data-t2-gate-srcset');
    if (deferredSrcset) appendSrcsetCandidates(output, deferredSrcset);
    // If this image has already been released, use the resolved browser source first.
    try {
      if (image.currentSrc && imageStates.get(image) && imageStates.get(image).released) output.unshift(image.currentSrc);
    } catch (_) {}
    var unique = [];
    output.forEach(function (candidate) {
      if (candidate && unique.indexOf(candidate) < 0 && unique.length < 12) unique.push(candidate);
    });
    return unique;
  }

  function releaseImage(image) {
    if (!isImage(image)) return false;
    adopt(image);
    var state = imageStates.get(image);
    if (!state || state.released || releasedImages >= MAX_RELEASED_IMAGES) return false;
    state.released = true;
    if (state.hasSrcset) nativeSetAttribute.call(image, 'srcset', state.srcset);
    if (state.hasSrc) nativeSetAttribute.call(image, 'src', state.src);
    releasedImages++;
    return true;
  }
  function releaseSource(source) {
    if (!isSource(source)) return false;
    adopt(source);
    var state = sourceStates.get(source);
    if (!state || state.released) return false;
    state.released = true;
    if (state.hasSrcset) nativeSetAttribute.call(source, 'srcset', state.srcset);
    return true;
  }
  function releaseCard(card, maxImages) {
    if (!card || typeof card.querySelectorAll !== 'function') return 0;
    var requestedLimit = maxImages == null ? 1 : Number(maxImages);
    if (!Number.isFinite(requestedLimit)) requestedLimit = 1;
    var limit = Math.max(0, Math.min(2, Math.floor(requestedLimit)));
    if (!limit) return 0;
    var images = [];
    try { images = Array.from(card.querySelectorAll('img')); } catch (_) {}
    var released = 0;
    for (var i = 0; i < images.length && released < limit; i++) {
      var image = images[i];
      adopt(image);
      var state = imageStates.get(image);
      if (!state || state.released) continue;
      // A product card is already isolated by the scanner's product-ID resolver.
      // Release its deferred <source srcset> candidates together with the selected image,
      // without relying on a particular nesting shape for <picture> elements.
      var sources = [];
      try { sources = Array.from(card.querySelectorAll('source')); } catch (_) {}
      cardSourceCount += sources.length;
      for (var sourceIndex = 0; sourceIndex < sources.length && sourceIndex < 8; sourceIndex++) {
        var sourceNode = sources[sourceIndex];
        adopt(sourceNode);
        var sourceState = sourceStates.get(sourceNode);
        if (sourceState && !sourceState.released) {
          sourceState.released = true;
          if (sourceState.hasSrcset) nativeSetAttribute.call(sourceNode, 'srcset', sourceState.srcset);
          releasedSourceCount++;
        }
      }
      if (releaseImage(image)) released++;
    }
    return released;
  }

  window[KEY] = Object.freeze({
    version: 1,
    releaseImage: releaseImage,
    releaseCard: releaseCard,
    getImageSources: getImageSources,
    getStats: function () { return { releasedImages: releasedImages, maxReleasedImages: MAX_RELEASED_IMAGES, deferredSourceCount: deferredSourceCount, releasedSourceCount: releasedSourceCount, cardSourceCount: cardSourceCount }; }
  });
}());
