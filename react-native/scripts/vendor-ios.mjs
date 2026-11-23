import { cpSync, existsSync, mkdirSync, readdirSync, readFileSync, rmSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const pkgRoot = join(here, '..');
const repoRoot = join(pkgRoot, '..');
const source = join(repoRoot, 'ios', 'Sources', 'GeoIPHubTraffic');
const target = join(pkgRoot, 'ios', 'GeoIPHubTraffic');
const pkg = JSON.parse(readFileSync(join(pkgRoot, 'package.json'), 'utf8'));

if (!existsSync(source)) {
  console.error(`vendor-ios: native iOS sources not found at ${source}`);
  process.exit(1);
}

const pinned = pkg.geoiphub.nativeIos;
const versionFile = readdirSync(source, { recursive: true }).map(String).find((f) => f.endsWith('Version.swift'));
const match = versionFile ? /sdk\s*=\s*"([^"]+)"/.exec(readFileSync(join(source, versionFile), 'utf8')) : null;
if (!match || match[1] !== pinned) {
  console.error(`vendor-ios: native iOS SDK is ${match ? match[1] : 'unknown'}, wrapper pins ${pinned}`);
  process.exit(1);
}

rmSync(target, { recursive: true, force: true });
mkdirSync(target, { recursive: true });
cpSync(source, target, { recursive: true });

const integrity = process.env.GEOIPHUB_INTEGRITY_XCFRAMEWORK;
if (integrity && existsSync(integrity)) {
  const frameworks = join(pkgRoot, 'ios', 'Frameworks', 'GeoIPHubIntegrity.xcframework');
  rmSync(frameworks, { recursive: true, force: true });
  mkdirSync(dirname(frameworks), { recursive: true });
  cpSync(integrity, frameworks, { recursive: true });
}

console.log(`vendor-ios: copied native iOS SDK ${pinned} into ios/GeoIPHubTraffic`);
