const NON_PRODUCT_CONTEXT = /coupon|voucher|shipping|delivery|installment|monthly|per\s*(unit|item|kg|gr|g|lt|l|ml|metre|m2|piece|adet|ad|parça)|(?:\/\s*)(unit|item|kg|gr|g|lt|l|ml|metre|m2|piece|adet|ad|parça)|multi.?buy|2\s*for|3\s*for|kupon|kargo|taksit|bedava/i;

export function normalizeTrendyolDigits(value) {
  return String(value ?? '').replace(/[٠-٩۰-۹]/g, (digit) => {
    const code = digit.charCodeAt(0);
    return String(code >= 0x0660 && code <= 0x0669 ? code - 0x0660 : code - 0x06f0);
  }).replace(/\u00a0/g, ' ');
}

function extractCurrencyToken(value) {
  const source = normalizeTrendyolDigits(value).replace(/\s+/g, ' ').trim();
  if (!source || source.length > 180 || NON_PRODUCT_CONTEXT.test(source)) return '';
  const pattern = /(?:₺\s*)?((?:\d{1,3}(?:[.,\s]\d{3})+|\d+)(?:[.,]\d{1,2})?)(?:\s*(?:TL|₺))/gi;
  const matches = [];
  let match;
  while ((match = pattern.exec(source)) !== null) matches.push({ start: match.index, end: pattern.lastIndex, text: match[1] });
  const excluded = new Set();
  const unit = /(?:\/\s*|per\s*)(?:adet|ad|parça|piece|unit|item|kg|gr|g|lt|l|ml|metre|m2)\b/ig;
  let unitMatch;
  while ((unitMatch = unit.exec(source)) !== null) {
    const previous = matches.filter((item) => item.end <= unitMatch.index).pop();
    if (previous) excluded.add(previous);
  }
  const valid = matches.filter((item) => !excluded.has(item));
  return valid.length === 1 ? valid[0].text : '';
}

export function parseTrendyolMoneyToMinorUnits(value, { allowSemanticNumber = false } = {}) {
  const source = normalizeTrendyolDigits(value).trim();
  if (!source || NON_PRODUCT_CONTEXT.test(source)) return null;
  let numeric = extractCurrencyToken(source);
  if (!numeric && allowSemanticNumber && /^(?:\d{1,3}(?:[.,\s]\d{3})+|\d+)(?:[.,]\d{1,2})?$/.test(source)) numeric = source;
  if (!numeric) return null;
  const clean = numeric.replace(/[^0-9.,]/g, '');
  if (!clean) return null;
  const comma = clean.lastIndexOf(',');
  const dot = clean.lastIndexOf('.');
  let decimal = -1;
  if (comma >= 0 && dot >= 0) decimal = Math.max(comma, dot);
  else if (comma >= 0 && clean.length - comma - 1 <= 2) decimal = comma;
  else if (dot >= 0 && clean.length - dot - 1 <= 2) decimal = dot;
  let normalized = '';
  for (let i = 0; i < clean.length; i++) {
    const char = clean[i];
    if (char >= '0' && char <= '9') normalized += char;
    else if (i === decimal) normalized += '.';
  }
  const amount = Number(normalized);
  if (!Number.isFinite(amount) || amount <= 0 || amount > 100000000) return null;
  const minor = Math.round(amount * 100);
  return Number.isSafeInteger(minor) && minor > 0 ? minor : null;
}

export function parseTrendyolDiscountBadge(value) {
  const source = normalizeTrendyolDigits(value).replace(/[٪％]/g, '%').replace(/[−–—]/g, '-').trim();
  if (!source || NON_PRODUCT_CONTEXT.test(source)) return null;
  const patterns = [
    /-\s*%\s*(\d{1,2})(?![\d.,])/g,
    /-\s*(\d{1,2})(?![\d.,])\s*%/g,
    /%\s*(\d{1,2})(?![\d.,])/g,
    /(?:^|[^\d.,])(\d{1,2})(?![\d.,])\s*%/g,
  ];
  const values = new Set();
  for (const pattern of patterns) {
    let match;
    while ((match = pattern.exec(source)) !== null) {
      const number = Number(match[1]);
      if (number >= 1 && number <= 99) values.add(number);
    }
  }
  return values.size ? Math.max(...values) : null;
}

export function reconcileTrendyolDiscount({ currentPriceMinor, referencePriceMinor, badgePercent, tolerancePercent = 1 }) {
  if (!Number.isSafeInteger(currentPriceMinor) || currentPriceMinor <= 0 ||
      !Number.isSafeInteger(referencePriceMinor) || referencePriceMinor <= currentPriceMinor) {
    return { status: 'UNKNOWN', discountPercent: null, reason: 'PRICE_PAIR_INVALID' };
  }
  const calculated = ((referencePriceMinor - currentPriceMinor) / referencePriceMinor) * 100;
  if (!Number.isFinite(calculated) || calculated <= 0 || calculated >= 100) {
    return { status: 'UNKNOWN', discountPercent: null, reason: 'DISCOUNT_CALCULATION_INVALID' };
  }
  if (badgePercent == null) {
    return { status: 'UNKNOWN', discountPercent: null, calculatedDiscountPercent: calculated, reason: 'DISCOUNT_BADGE_MISSING' };
  }
  if (!Number.isFinite(badgePercent) || badgePercent < 1 || badgePercent > 99 ||
      !Number.isFinite(tolerancePercent) || tolerancePercent < 0 || tolerancePercent > 5) {
    return { status: 'UNKNOWN', discountPercent: null, calculatedDiscountPercent: calculated, reason: 'DISCOUNT_BADGE_INVALID' };
  }
  if (Math.abs(badgePercent - calculated) > tolerancePercent) {
    return { status: 'UNKNOWN', discountPercent: null, calculatedDiscountPercent: calculated, reason: 'BADGE_PRICE_MISMATCH' };
  }
  return { status: 'CONFIRMED', discountPercent: badgePercent, calculatedDiscountPercent: calculated, reason: 'PRICE_PAIR_AND_BADGE_CONFIRMED' };
}

export function isTrendyolNonProductPriceContext(value) {
  return NON_PRODUCT_CONTEXT.test(normalizeTrendyolDigits(value));
}
