const DISALLOWED_CONTEXT = /coupon|voucher|shipping|delivery|installment|monthly|per\s*(unit|item|kg|gr|g|lt|l|ml|metre|m2|piece|adet|ad|parça)|(?:\/\s*)(unit|item|kg|gr|g|lt|l|ml|metre|m2|piece|adet|ad|parça)|multi.?buy|2\s*for|3\s*for|kupon|kargo|taksit|bedava/i;
export function validatePriceEvidence(raw) {
  const errors = [];
  if (!raw || typeof raw !== 'object') return { ok: false, status: 'UNKNOWN', errors: ['EVIDENCE_REQUIRED'] };
  if (!raw.listingId || typeof raw.listingId !== 'string') errors.push('LISTING_ID_MISSING');
  if (!raw.title || typeof raw.title !== 'string') errors.push('TITLE_MISSING');
  if (!Number.isSafeInteger(raw.currentPriceMinor) || raw.currentPriceMinor <= 0) errors.push('CURRENT_PRICE_INVALID');
  if (!['TRY', 'USD', 'EUR', 'GBP'].includes(raw.currency)) errors.push('CURRENCY_UNSUPPORTED');
  if (!raw.sellerKey || !raw.variantKey || !raw.condition || !raw.priceBasis) errors.push('OFFER_IDENTITY_INCOMPLETE');
  if (raw.priceContextText && DISALLOWED_CONTEXT.test(raw.priceContextText)) errors.push('CONDITIONAL_OR_UNIT_PRICE_CONTEXT');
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
