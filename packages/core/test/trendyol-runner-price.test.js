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
test('parses Turkish lira prefix prices used by Trendyol cards', () => {
 const parse = parser();
 assert.equal(parse('₺1.299'),129900);
 assert.equal(parse('₺ 1.299,90'),129990);
 assert.equal(parse('1.299 TL'),129900);
 assert.equal(parse('1.299,90 ₺'),129990);
});
test('rejects unlabelled and non-product prices', () => {
 const parse = parser();
 assert.equal(parse('1299'),null);
 assert.equal(parse('₺39,90 / adet'),null);
 assert.equal(parse('Kupon ile ₺999'),null);
 assert.equal(parse('kargo ₺49'),null);
});
