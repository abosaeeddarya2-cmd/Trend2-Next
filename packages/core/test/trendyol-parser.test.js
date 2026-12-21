import test from 'node:test';
import assert from 'node:assert/strict';
import {
  parseTrendyolMoneyToMinorUnits,
  parseTrendyolDiscountBadge,
  reconcileTrendyolDiscount,
  isTrendyolNonProductPriceContext,
} from '../src/trendyol-parser.js';

test('parses Turkish thousands and decimal separators into minor units', () => {
  assert.equal(parseTrendyolMoneyToMinorUnits('1.234,56 TL'), 123456);
  assert.equal(parseTrendyolMoneyToMinorUnits('1.234 TL'), 123400);
  assert.equal(parseTrendyolMoneyToMinorUnits('89,90 ₺'), 8990);
});

test('supports western separators and semantic digits only when explicitly requested', () => {
  assert.equal(parseTrendyolMoneyToMinorUnits('1,234.56 TL'), 123456);
  assert.equal(parseTrendyolMoneyToMinorUnits('1234.5'), null);
  assert.equal(parseTrendyolMoneyToMinorUnits('1234.5', { allowSemanticNumber: true }), 123450);
});

test('normalizes Arabic and Persian numerals', () => {
  assert.equal(parseTrendyolMoneyToMinorUnits('١.٢٣٤,٥٦ TL'), 123456);
  assert.equal(parseTrendyolMoneyToMinorUnits('۱۲۳,۴۵ TL'), 12345);
});

test('rejects coupon, shipping, installment and unit-price contexts', () => {
  assert.equal(parseTrendyolMoneyToMinorUnits('999 TL kupon fiyatı'), null);
  assert.equal(parseTrendyolMoneyToMinorUnits('999 TL kargo dahil'), null);
  assert.equal(parseTrendyolMoneyToMinorUnits('12 x 99 TL taksit'), null);
  assert.equal(parseTrendyolMoneyToMinorUnits('39,87 TL / adet'), null);
  assert.equal(isTrendyolNonProductPriceContext('39,87 TL / adet'), true);
});

test('rejects ambiguous multiple payable prices instead of guessing', () => {
  assert.equal(parseTrendyolMoneyToMinorUnits('119,60 TL / 149,90 TL'), null);
});

test('parses whole-percent discount badges and rejects 100 percent', () => {
  assert.equal(parseTrendyolDiscountBadge('-%80'), 80);
  assert.equal(parseTrendyolDiscountBadge('% 75'), 75);
  assert.equal(parseTrendyolDiscountBadge('−70%'), 70);
  assert.equal(parseTrendyolDiscountBadge('100%'), null);
  assert.equal(parseTrendyolDiscountBadge('Kupon ile %80'), null);
});

test('discount qualification requires a price pair and a reconciled badge', () => {
  const good = reconcileTrendyolDiscount({
    currentPriceMinor: 20000, referencePriceMinor: 100000, badgePercent: 80, tolerancePercent: 1,
  });
  assert.equal(good.status, 'CONFIRMED');
  assert.equal(good.discountPercent, 80);
  assert.equal(reconcileTrendyolDiscount({
    currentPriceMinor: 20000, referencePriceMinor: 100000, badgePercent: 90, tolerancePercent: 1,
  }).reason, 'BADGE_PRICE_MISMATCH');
  assert.equal(reconcileTrendyolDiscount({
    currentPriceMinor: 20000, referencePriceMinor: 100000, badgePercent: null,
  }).reason, 'DISCOUNT_BADGE_MISSING');
  assert.equal(reconcileTrendyolDiscount({
    currentPriceMinor: 100000, referencePriceMinor: 20000, badgePercent: 80,
  }).reason, 'PRICE_PAIR_INVALID');
});

test('accepts every whole advertised discount from 70 through 99 percent', () => {
  for (let percent = 70; percent <= 99; percent += 1) {
    assert.equal(parseTrendyolDiscountBadge(`-${percent}%`), percent);
    assert.equal(parseTrendyolDiscountBadge(`% ${percent}`), percent);
  }
});
