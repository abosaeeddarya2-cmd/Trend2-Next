import test from 'node:test';
import assert from 'node:assert/strict';
import { D1StoreRepository } from '../src/repository.js';

function decodeCursor(value) {
  const normalized = value.replace(/-/g, '+').replace(/_/g, '/');
  const binary = atob(normalized + '='.repeat((4 - normalized.length % 4) % 4));
  return JSON.parse(new TextDecoder().decode(Uint8Array.from(binary, (character) => character.charCodeAt(0))));
}

test('personal library uses a stable owner-scoped keyset cursor and bounded page size', async () => {
  let capturedSql = '';
  let capturedBinds = [];
  const rows = [
    { listing_key: 'offer-a', store_id: 'trendyol', listing_id: '1', is_favorite: 1, last_seen_at: '2026-12-21T11:00:00.000Z', personal_first_seen_at: '2026-12-21T10:59:00.000Z', image_url: 'https://cdn.dsmcdn.com/product.jpg', latest_alert_at: '2026-12-21T19:00:00.000Z', latest_alert_cycle_number: 2, latest_alert_type: 'PRICE_DROP' },
    { listing_key: 'offer-b', store_id: 'trendyol', listing_id: '2', is_favorite: 1, last_seen_at: '2026-12-21T10:00:00.000Z' },
    { listing_key: 'offer-c', store_id: 'trendyol', listing_id: '3', is_favorite: 0, last_seen_at: '2026-12-21T09:00:00.000Z' },
  ];
  const db = {
    prepare(sql) {
      capturedSql = sql;
      return { bind(...values) { capturedBinds = values; return { async all() { return { results: rows }; } }; } };
    },
  };
  const repository = new D1StoreRepository(db);
  const page = await repository.listPersonalListings('owner-7', { status: 'all', limit: 2 });
  assert.equal(page.length, 2);
  assert.equal(page[0].latestAlertAt, '2026-12-21T19:00:00.000Z');
  assert.equal(page[0].latestAlertCycleNumber, 2);
  assert.equal(page[0].latestAlertType, 'PRICE_DROP');
  assert.equal(page[0].personalFirstSeenAt, '2026-12-21T10:59:00.000Z');
  assert.equal(page[0].imageUrl, 'https://cdn.dsmcdn.com/product.jpg');
  assert.equal(capturedBinds[0], 'owner-7');
  assert.match(capturedSql, /ORDER BY ps\.is_favorite DESC,l\.last_seen_at DESC,l\.listing_key ASC LIMIT \?/);
  assert.equal(capturedBinds.at(-1), 3);
  const cursor = decodeCursor(page.nextCursor);
  assert.deepEqual(cursor, { favorite: 1, lastSeenAt: '2026-12-21T10:00:00.000Z', listingKey: 'offer-b' });

  rows.splice(0, rows.length, { ...rows[2] });
  await repository.listPersonalListings('owner-7', { status: 'all', limit: 2, cursor: page.nextCursor });
  assert.match(capturedSql, /ps\.is_favorite < \? OR \(ps\.is_favorite = \?/);
  assert.deepEqual(capturedBinds.slice(1, 6), [
    cursor.favorite, cursor.favorite, cursor.lastSeenAt, cursor.lastSeenAt, cursor.listingKey,
  ]);
  assert.equal(capturedBinds.at(-1), 3);
});

test('personal library includes first discoveries and recent second-cycle price drops before keyset pagination', async () => {
  let capturedSql = '';
  let capturedBinds = [];
  const db = {
    prepare(sql) {
      capturedSql = sql;
      return {
        bind(...values) {
          capturedBinds = values;
          return { async all() { return { results: [] }; } };
        },
      };
    },
  };
  const repository = new D1StoreRepository(db);
  await repository.listPersonalListings('owner-7', {
    storeId: 'trendyol',
    status: 'active',
    discoveredAfter: '2026-12-21T21:00:00+03:00',
    limit: 50,
  });

  assert.match(capturedSql, /ps\.created_at >= \? OR EXISTS \(/);
  assert.match(capturedSql, /listing_alert_history/);
  assert.match(capturedSql, /ah\.cycle_number >= 2 AND ah\.alert_type='PRICE_DROP'/);
  assert.equal(capturedBinds[0], 'owner-7');
  assert.equal(capturedBinds[1], 'active');
  assert.equal(capturedBinds[2], 'trendyol');
  assert.equal(capturedBinds[3], '2026-12-21T18:00:00.000Z');
  assert.match(capturedSql, /COALESCE\(NULLIF\(l\.image_url,''\),\(SELECT json_extract\(p\.evidence_json,'\$\.imageUrl'\)/);
  assert.equal(capturedBinds[4], '2026-12-21T18:00:00.000Z');
  assert.equal(capturedBinds.at(-1), 51);
});

test('personal library rejects an invalid discovery cutoff before querying the database', async () => {
  let prepared = false;
  const repository = new D1StoreRepository({
    prepare() { prepared = true; throw new Error('SHOULD_NOT_QUERY'); },
  });
  await assert.rejects(
    () => repository.listPersonalListings('owner-7', { discoveredAfter: 'not-a-date' }),
    /PERSONAL_LISTING_DISCOVERY_DATE_INVALID/
  );
  assert.equal(prepared, false);
});

test('personal library rejects malformed cursor tokens before querying the database', async () => {
  let prepared = false;
  const repository = new D1StoreRepository({
    prepare() { prepared = true; throw new Error('SHOULD_NOT_QUERY'); },
  });
  await assert.rejects(
    () => repository.listPersonalListings('owner-7', { cursor: 'not a cursor' }),
    /PERSONAL_LISTING_CURSOR_INVALID/
  );
  assert.equal(prepared, false);
});

test('personal price history uses owner checks and stable keyset pagination', async () => {
  let calls = 0;
  let capturedSql = '';
  let capturedBinds = [];
  const db = {
    prepare(sql) {
      calls += 1;
      capturedSql = sql;
      return {
        bind(...values) {
          capturedBinds = values;
          return {
            async first() { return { price_basis: 'CART_CONDITIONAL' }; },
            async all() {
              return { results: [
                { observation_id: 'obs-1', observed_at: '2026-12-20T10:00:00.000Z', price_minor: 10000, currency: 'TRY', confirmed: 1 },
                { observation_id: 'obs-2', observed_at: '2026-12-20T11:00:00.000Z', price_minor: 9000, currency: 'TRY', confirmed: 1 },
              ] };
            },
          };
        },
      };
    },
  };
  const repository = new D1StoreRepository(db);
  const page = await repository.getPersonalPriceHistory('owner-7', 'offer-x', { days: 3650, limit: 1 });
  assert.equal(calls, 2);
  assert.equal(page.length, 1);
  assert.equal(page[0].priceBasis, 'CART_CONDITIONAL');
  assert.equal(capturedBinds.at(-1), 2);
  const cursor = decodeCursor(page.nextCursor);
  assert.deepEqual(cursor, { observedAt: '2026-12-20T10:00:00.000Z', observationId: 'obs-1' });

  await repository.getPersonalPriceHistory('owner-7', 'offer-x', { days: 3650, limit: 1, cursor: page.nextCursor });
  assert.match(capturedSql, /observed_at > \? OR \(observed_at = \? AND observation_id > \?\)/);
  assert.deepEqual(capturedBinds.slice(2, 5), [cursor.observedAt, cursor.observedAt, cursor.observationId]);
});

