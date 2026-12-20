import { writeFile, readFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { dirname, resolve } from 'node:path';
import { BUILTIN_STORES, defaultSettingsFor, settingsSchemaFor } from '../packages/core/src/catalog.js';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const target = resolve(root, 'apps/android/app/src/main/assets/store-catalog.json');
const stores = BUILTIN_STORES.map((store) => ({
  storeId: store.id,
  id: store.id,
  name: store.name,
  readiness: store.readiness,
  description: store.description,
  origins: [...store.origins],
  settings: defaultSettingsFor(store),
  settingsVersion: 1,
  configurationModes: [...(store.configurationModes ?? [])],
  supportedModes: [...(store.supportedModes ?? [])],
  settingsSchema: settingsSchemaFor(store),
  country: store.country,
  currency: store.currency,
  routeRules: store.routeRules ?? [],
}));
const expected = `${JSON.stringify({ schemaVersion: 1, stores }, null, 2)}\n`;
if (process.argv.includes('--check')) {
  let actual = '';
  try { actual = await readFile(target, 'utf8'); } catch {}
  if (actual !== expected) {
    process.stderr.write('ANDROID_STORE_CATALOG_STALE: regenerate with npm run generate:android-catalog\n');
    process.exitCode = 1;
  } else process.stdout.write('ANDROID_STORE_CATALOG_PASS\n');
} else {
  await writeFile(target, expected, 'utf8');
  process.stdout.write(`WROTE ${target}\n`);
}
