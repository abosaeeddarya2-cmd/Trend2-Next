/**
 * Notification re-arm state machine. A listing can notify once, then remains quiet
 * until a confirmed rise and a later confirmed fall from the new peak.
 * All prices are integer minor units (TRY kuruş) to avoid floating-point drift.
 */
export const DEFAULT_ALERT_CYCLE_SETTINGS = Object.freeze({
  rearmRisePercent: 2,
  repeatDropPercent: 2,
});

function percentSetting(value, fallback) {
  const number = Number(value);
  return Number.isFinite(number) ? Math.max(0.5, Math.min(50, number)) : fallback;
}

export function advanceAlertCycle(state, currentPriceMinor, qualifying, settings = {}) {
  if (!Number.isSafeInteger(currentPriceMinor) || currentPriceMinor <= 0) {
    return { action: 'ignore', reason: 'INVALID_PRICE', nextState: state ?? null };
  }
  const rise = percentSetting(settings.rearmRisePercent, DEFAULT_ALERT_CYCLE_SETTINGS.rearmRisePercent);
  const drop = percentSetting(settings.repeatDropPercent, DEFAULT_ALERT_CYCLE_SETTINGS.repeatDropPercent);
  if (!state) {
    return qualifying
      ? { action: 'send', reason: 'FIRST_QUALIFIED_ALERT', cycleNumber: 1, nextState: null }
      : { action: 'ignore', reason: 'NOT_QUALIFIED_YET', nextState: null };
  }

  const cycleNumber = Math.max(1, Number(state.cycleNumber) || 1);
  const lastSentPriceMinor = Number(state.lastSentPriceMinor);
  const peakPriceMinor = Math.max(lastSentPriceMinor, Number(state.peakPriceMinor) || lastSentPriceMinor);
  if (!Number.isSafeInteger(lastSentPriceMinor) || lastSentPriceMinor <= 0) {
    return { action: 'reset_required', reason: 'INVALID_CYCLE_STATE', nextState: null };
  }

  if (state.phase !== 'armed') {
    const hasRisen = currentPriceMinor * 100 >= lastSentPriceMinor * (100 + rise);
    if (!hasRisen) {
      return { action: 'ignore', reason: 'WAITING_FOR_CONFIRMED_RISE', nextState: { ...state, peakPriceMinor } };
    }
    return { action: 'armed', reason: 'PRICE_ROSE_AFTER_ALERT', nextState: {
      ...state, phase: 'armed', peakPriceMinor: Math.max(peakPriceMinor, currentPriceMinor),
      armedAt: settings.observedAt ?? null,
    } };
  }

  const nextPeak = Math.max(peakPriceMinor, currentPriceMinor);
  const hasFallen = currentPriceMinor * 100 <= nextPeak * (100 - drop);
  if (qualifying && hasFallen) {
    return { action: 'send', reason: 'REPEAT_DROP_AFTER_REARM', cycleNumber: cycleNumber + 1, nextState: null };
  }
  return { action: 'ignore', reason: hasFallen ? 'DROP_NOT_QUALIFIED' : 'WAITING_FOR_DROP_FROM_PEAK', nextState: {
    ...state, phase: 'armed', peakPriceMinor: nextPeak,
  } };
}

export function createSentAlertCycle(currentPriceMinor, cycleNumber, observedAt) {
  if (!Number.isSafeInteger(currentPriceMinor) || currentPriceMinor <= 0) throw new Error('ALERT_PRICE_INVALID');
  if (!Number.isSafeInteger(cycleNumber) || cycleNumber < 1) throw new Error('ALERT_CYCLE_NUMBER_INVALID');
  return {
    phase: 'waiting_rise', cycleNumber, lastSentPriceMinor: currentPriceMinor,
    peakPriceMinor: currentPriceMinor, lastSentAt: observedAt, armedAt: null,
  };
}