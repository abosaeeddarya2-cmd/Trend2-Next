import test from 'node:test';
import assert from 'node:assert/strict';
import { advanceAlertCycle, createSentAlertCycle } from '../src/alert-cycles.js';

test('first eligible listing alerts exactly once and waits for a rise', () => {
  const first = advanceAlertCycle(null, 10000, true);
  assert.equal(first.action, 'send');
  assert.equal(first.cycleNumber, 1);
  const saved = createSentAlertCycle(10000, 1, '2026-12-21T10:00:00.000Z');
  assert.equal(advanceAlertCycle(saved, 9000, true).action, 'ignore');
  assert.equal(advanceAlertCycle(saved, 10199, true).action, 'ignore');
  assert.equal(advanceAlertCycle(saved, 10200, false).action, 'armed');
});

test('repeat notification requires a rise followed by a qualifying drop from peak', () => {
  const first = createSentAlertCycle(10000, 1, '2026-12-21T10:00:00.000Z');
  const armed = advanceAlertCycle(first, 10500, false, { observedAt: '2026-12-21T11:00:00.000Z' });
  assert.equal(armed.action, 'armed');
  assert.equal(advanceAlertCycle(armed.nextState, 10300, true).action, 'ignore');
  const sent = advanceAlertCycle(armed.nextState, 10290, true);
  assert.equal(sent.action, 'send');
  assert.equal(sent.cycleNumber, 2);
});

test('later peaks move the reference upward and do not send on rising prices', () => {
  const armed = { phase: 'armed', cycleNumber: 2, lastSentPriceMinor: 10000, peakPriceMinor: 10500 };
  const rising = advanceAlertCycle(armed, 11000, true);
  assert.equal(rising.action, 'ignore');
  assert.equal(rising.nextState.peakPriceMinor, 11000);
  assert.equal(advanceAlertCycle(rising.nextState, 10780, true).action, 'send');
});

test('invalid prices never trigger or mutate a cycle', () => {
  assert.equal(advanceAlertCycle(null, 0, true).action, 'ignore');
  assert.equal(advanceAlertCycle(null, 1.5, true).reason, 'INVALID_PRICE');
});