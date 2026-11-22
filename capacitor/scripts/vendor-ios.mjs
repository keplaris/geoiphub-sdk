import { cpSync, existsSync, mkdirSync, readFileSync, readdirSync, rmSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const pkg = JSON.parse(readFileSync(join(root, 'package.json'), 'utf8'));
const source = resolve(process.env.GEOIPHUB_IOS_SOURCES ?? join(root, '..', 'ios', 'Sources', 'GeoIPHubTraffic'));
const integrity = process.env.GEOIPHUB_INTEGRITY_XCFRAMEWORK
  ? resolve(process.env.GEOIPHUB_INTEGRITY_XCFRAMEWORK)
  : join(root, '..', 'ios', 'GeoIPHubIntegrity.xcframework');
const vendor = join(root, 'ios', 'Vendor');
const target = join(vendor, 'GeoIPHubTraffic');

if (!existsSync(source)) {
  console.error(`vendor-ios: native iOS sources not found at ${source}`);
  process.exit(1);
}

const versionFile = readdirSync(source, { recursive: true })
  .map(String)
  .find((f) => f.endsWith('Version.swift'));
if (versionFile) {
  const text = readFileSync(join(source, versionFile), 'utf8');
  if (!text.includes(`"${pkg.version}"`)) {
    console.error(`vendor-ios: native iOS sources are not version ${pkg.version}`);
    process.exit(1);
  }
}

rmSync(vendor, { recursive: true, force: true });
mkdirSync(vendor, { recursive: true });
cpSync(source, target, { recursive: true });
if (existsSync(integrity)) {
  cpSync(integrity, join(vendor, 'GeoIPHubIntegrity.xcframework'), { recursive: true });
}
console.log(`vendor-ios: copied ${source} into ios/Vendor`);
