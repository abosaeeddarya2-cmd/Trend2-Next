import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
const source = readFileSync(new URL('../../../apps/android/app/src/main/assets/scanner/trendyol-runner.js', import.meta.url), 'utf8');
function parser() {
 const window = {};
 vm.runInNewContext(source, { window, URL, Set, Map, Math, Date, Number, String, RegExp, Promise, Array, Object, JSON, Error, setTimeout, clearTimeout });
 return window.Trend2TrendyolScanner.parsePriceMinorForTest;
}
test('parses Trendyol lira-prefix and suffix prices', () => {
 const parse = parser();
 assert.equal(parse('₺1.299'),129900);
 assert.equal(parse('₺ 1.299,90'),129990);
 assert.equal(parse('1.299 TL'),129900);
 assert.equal(parse('1.299,90 ₺'),129990);
});
test('rejects coupon price text', () => {
 assert.equal(parser()('Kupon ile ₺999'),null);
});
test('rejects shipping price text', () => {
 assert.equal(parser()('kargo ₺49'),null);
});

test('rejects naked numbers and discount percentages as visible currency prices', () => {
 const parse = parser();
 assert.equal(parse('80'),null);
 assert.equal(parse('%80'),null);
 assert.equal(parse('Sepette %80 İndirim'),null);
 assert.equal(parse('80,00'),null);
});
test('parses a cart price but refuses a neighbouring percentage token', () => {
 const parse = parser();
 assert.equal(parse('Sepette %80 İndirim · 499,80 TL'),49980);
});
