export function calculateDiscountPercent(currentMinor, referenceMinor) {
  if (!Number.isSafeInteger(currentMinor) || !Number.isSafeInteger(referenceMinor) || currentMinor <= 0 || referenceMinor <= 0 || currentMinor >= referenceMinor) return null;
  return ((referenceMinor - currentMinor) / referenceMinor) * 100;
}

export function evaluateAdvertisedDiscount(evidence, settings) {
  if (!evidence || evidence.currency !== 'TRY') return { qualified: false, status: 'UNKNOWN', reason: 'CURRENCY_OR_EVIDENCE_MISSING' };
  const discount = calculateDiscountPercent(evidence.currentPriceMinor, evidence.referencePriceMinor);
  if (discount === null) return { qualified: false, status: 'UNKNOWN', reason: 'PRICE_PAIR_INVALID' };
  let thresholdPercent = discount;
  if (typeof evidence.advertisedDiscountPercent === 'number') {
    if (!Number.isFinite(evidence.advertisedDiscountPercent) || evidence.advertisedDiscountPercent < 1 ||
        evidence.advertisedDiscountPercent > 100 ||
        Math.abs(evidence.advertisedDiscountPercent - discount) > (settings.badgeTolerancePercent ?? 1)) {
      return { qualified: false, status: 'UNKNOWN', reason: 'BADGE_PRICE_MISMATCH', calculatedDiscountPercent: discount };
    }
    // Use the verified retailer badge for inclusive thresholding; price-pair rounding can make
    // a displayed 100% badge calculate as 99.99% in minor currency units.
    thresholdPercent = evidence.advertisedDiscountPercent;
  } else if (settings.discountEvidence === 'price_pair_and_badge') {
    return { qualified: false, status: 'UNKNOWN', reason: 'DISCOUNT_BADGE_MISSING', calculatedDiscountPercent: discount };
  }
  const qualified = thresholdPercent >= settings.minimumDiscountPercent;
  return { qualified, status: 'CONFIRMED', reason: qualified ? 'THRESHOLD_MET' : 'BELOW_THRESHOLD',
    calculatedDiscountPercent: discount, thresholdPercent,
    advertisedDiscountPercent: typeof evidence.advertisedDiscountPercent === 'number' ? evidence.advertisedDiscountPercent : null };
}

export function sameOfferIdentity(a, b) {
  return ['storeId', 'listingId', 'sellerKey', 'variantKey', 'condition', 'currency', 'priceBasis']
    .every((key) => (a?.[key] ?? null) === (b?.[key] ?? null));
}

export function evaluatePriceDrop(current, history, settings) {
  if (!current || !Array.isArray(history) || !history.length) return { qualified: false, status: 'UNKNOWN', reason: 'NO_CONFIRMED_HISTORY' };
  if (!Number.isSafeInteger(current.priceMinor) || current.priceMinor <= 0) return { qualified: false, status: 'UNKNOWN', reason: 'INVALID_CURRENT_PRICE' };
  const since = current.observedAt - settings.historyDays * 86400_000;
  const comparable = history.filter((item) => sameOfferIdentity(current, item)
    && item.confirmed === true && Number.isSafeInteger(item.priceMinor) && item.priceMinor > 0
    && item.observedAt >= since && item.observedAt < current.observedAt);
  if (!comparable.length) return { qualified: false, status: 'UNKNOWN', reason: 'NO_COMPARABLE_CONFIRMED_HISTORY' };
  const baseline = settings.baselinePolicy === 'previous_confirmed'
    ? comparable.reduce((latest, item) => item.observedAt > latest.observedAt ? item : latest)
    : comparable.reduce((highest, item) => item.priceMinor > highest.priceMinor ? item : highest);
  if (current.priceMinor >= baseline.priceMinor) return { qualified: false, status: 'CONFIRMED', reason: 'NO_PRICE_DROP', baselinePriceMinor: baseline.priceMinor };
  const amountDrop = baseline.priceMinor - current.priceMinor;
  const percentDrop = amountDrop / baseline.priceMinor * 100;
  const percentMet = settings.minimumDropPercent > 0 && percentDrop >= settings.minimumDropPercent;
  const amountMet = settings.minimumDropAmountMinor > 0 && amountDrop >= settings.minimumDropAmountMinor;
  const qualified = percentMet && amountMet;
  return { qualified, status: 'CONFIRMED', reason: qualified ? 'DROP_THRESHOLDS_MET' : 'DROP_THRESHOLD_NOT_MET', baselinePriceMinor: baseline.priceMinor, amountDropMinor: amountDrop, percentDrop };
}

export function canonicalListingKey(identity) {
  const required = ['storeId', 'listingId', 'sellerKey', 'variantKey', 'condition', 'currency', 'priceBasis'];
  for (const key of required) if (!identity || typeof identity[key] !== 'string' || !identity[key]) throw new Error(`Missing identity component: ${key}`);
  return required.map((key) => `${key}=${encodeURIComponent(identity[key])}`).join('&');
}
