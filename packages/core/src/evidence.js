const DISALLOWED_CONTEXT = /coupon|voucher|shipping|delivery|installment|monthly|per\s*(unit|item|kg|gr|g|lt|l|ml|metre|m2|piece|adet|ad|parça)|(?:\/\s*)(unit|item|kg|gr|g|lt|l|ml|metre|m2|piece|adet|ad|parça)|multi.?buy|2\s*for|3\s*for|kupon|kargo|taksit|bedava/i;

const CURRENCY_AMOUNT_PATTERN = '(?:\\d{1,3}(?:[.,\\s]\\d{3})+|\\d+)(?:[.,]\\d{1,2})?';

function parseCurrencyMinor(raw) {
  const compact = String(raw ?? '').replace(/\s+/g, '');
  if (!compact) return null;
  const comma = compact.lastIndexOf(',');
  const dot = compact.lastIndexOf('.');
  let decimalSeparator = '';
  if (comma >= 0 && dot >= 0) decimalSeparator = comma > dot ? ',' : '.';
  else if (comma >= 0 && compact.length - comma - 1 <= 2) decimalSeparator = ',';
  else if (dot >= 0 && compact.length - dot - 1 <= 2) decimalSeparator = '.';
  let whole = compact;
  let fraction = '00';
  if (decimalSeparator) {
    const index = compact.lastIndexOf(decimalSeparator);
    whole = compact.slice(0, index);
    fraction = compact.slice(index + 1).padEnd(2, '0').slice(0, 2);
  }
  whole = whole.replace(/[.,]/g, '');
  if (!/^\d+$/.test(whole) || !/^\d{2}$/.test(fraction)) return null;
  const minor = Number(whole) * 100 + Number(fraction);
  return Number.isSafeInteger(minor) && minor > 0 ? minor : null;
}

function currencyAmountsInContext(value) {
  const text = String(value ?? '').replace(/\s+/g, ' ').trim();
  if (!text || text.length > 500) return [];
  const pattern = new RegExp('(?:₺\\s*(' + CURRENCY_AMOUNT_PATTERN + ')|(' +
    CURRENCY_AMOUNT_PATTERN + ')\\s*(?:TL|TRY|₺)(?![A-Za-z]))', 'gi');
  const amounts = [];
  let match;
  while ((match = pattern.exec(text)) !== null) {
    const parsed = parseCurrencyMinor(match[1] || match[2]);
    if (parsed != null) amounts.push(parsed);
  }
  return amounts;
}

export function validatePriceEvidence(raw) {
  const errors = [];
  if (!raw || typeof raw !== 'object') return { ok: false, status: 'UNKNOWN', errors: ['EVIDENCE_REQUIRED'] };
  if (!raw.listingId || typeof raw.listingId !== 'string') errors.push('LISTING_ID_MISSING');
  if (!raw.title || typeof raw.title !== 'string') errors.push('TITLE_MISSING');
  if (!Number.isSafeInteger(raw.currentPriceMinor) || raw.currentPriceMinor <= 0) errors.push('CURRENT_PRICE_INVALID');
  if (!['TRY', 'USD', 'EUR', 'GBP'].includes(raw.currency)) errors.push('CURRENCY_UNSUPPORTED');
  if (!raw.sellerKey || !raw.variantKey || !raw.condition || !raw.priceBasis) errors.push('OFFER_IDENTITY_INCOMPLETE');
  if (raw.priceContextText && DISALLOWED_CONTEXT.test(raw.priceContextText)) errors.push('CONDITIONAL_OR_UNIT_PRICE_CONTEXT');
  const priceContext = String(raw.priceContextText ?? '');
  const priceLabelContext = String(raw.priceLabelContextText ?? priceContext);
  const cartDiscountContext = (raw.priceBasis === 'CART_CONDITIONAL' || /sepette|sepet/i.test(priceLabelContext)) &&
    /[%٪％]/.test(priceLabelContext);
  if (cartDiscountContext) {
    const currencyAmounts = currencyAmountsInContext(priceLabelContext);
    const hasCurrencyMarker = /(?:₺|\bTL\b|\bTRY\b)/i.test(priceLabelContext);
    if (!hasCurrencyMarker || currencyAmounts.length === 0) {
      errors.push('CART_DISCOUNT_CONTEXT_MISSING_CURRENCY_PRICE');
    } else if (!currencyAmounts.includes(raw.currentPriceMinor)) {
      errors.push('CURRENT_PRICE_NOT_PRESENT_IN_CART_CONTEXT');
    }
  }
  if (raw.imageUrl) {
    try {
      const image = new URL(raw.imageUrl);
      if (image.protocol !== 'https:' || image.username || image.password) errors.push('IMAGE_URL_INVALID');
    } catch { errors.push('IMAGE_URL_INVALID'); }
  }
  return errors.length ? { ok: false, status: 'UNKNOWN', errors } : { ok: true, status: 'VALIDATED', evidence: { ...raw, imageUrl: raw.imageUrl ?? null } };
}

export function createImageJobAfterPersist({ evidence, qualification, persistedListingId, eventId, imageAfterMatch = true }) {
  if (imageAfterMatch !== true || !qualification?.qualified || !persistedListingId || !eventId) return null;
  if (!evidence?.imageUrl) return null;
  return { listingId: persistedListingId, eventId, imageUrl: evidence.imageUrl, createdAfterQualification: true };
}
