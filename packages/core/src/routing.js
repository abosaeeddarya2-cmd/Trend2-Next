export function detectStoreUrl(rawUrl, profiles) {
  let url;
  try { url = new URL(rawUrl); } catch { return { status: 'BROWSE_ONLY', reason: 'INVALID_URL' }; }
  if (url.protocol !== 'https:' || url.username || url.password || (url.port && url.port !== '443')) {
    return { status: 'BROWSE_ONLY', reason: 'UNTRUSTED_URL' };
  }
  const match = profiles.find((profile) => !profile.archived && profile.origins?.some((origin) => {
    try { return new URL(origin).hostname.toLowerCase() === url.hostname.toLowerCase(); } catch { return false; }
  }));
  if (!match) return { status: 'BROWSE_ONLY', reason: 'UNKNOWN_STORE' };
  const store = match;
  const routeRules = store.schema?.routeRules ?? store.routeRules ?? [];
  const rule = routeRules.find((r) => url.pathname.startsWith(r.pathPrefix));
  if (!rule || !rule.scanAllowed || store.readiness !== 'SCAN_READY') {
    return { storeId: store.storeId ?? store.id, status: store.readiness === 'SCAN_READY' ? 'BROWSE_ONLY' : store.readiness, reason: rule?.reason ?? 'ROUTE_OR_ADAPTER_NOT_APPROVED', pageType: rule?.pageType ?? 'unknown' };
  }
  return { storeId: store.storeId ?? store.id, status: 'SCAN_READY', reason: 'APPROVED_ROUTE', pageType: rule.pageType };
}

export function normalizeStoreOrigin(input) {
  const url = new URL(input);
  if (url.protocol !== 'https:' || url.username || url.password || url.port && url.port !== '443') throw new Error('Only a clean HTTPS origin is allowed');
  return url.origin;
}
