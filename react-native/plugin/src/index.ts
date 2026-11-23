import { AndroidConfig, createRunOncePlugin, withAndroidManifest, type ConfigPlugin } from '@expo/config-plugins';

const pkg: { name: string; version: string } = require('../../package.json');
const queries: { packages: string[] } = require('../remote-access-queries.json');

export const PLAY_PROJECT_META = 'com.geoiphub.traffic.PLAY_CLOUD_PROJECT_NUMBER';

export interface GeoIPHubPluginProps {
  remoteAccessQuery?: boolean;
  playCloudProjectNumber?: number;
}

type Manifest = AndroidConfig.Manifest.AndroidManifest;
type QueryBlock = { package?: Array<{ $: { 'android:name': string } }>; [k: string]: unknown };

export function addRemoteAccessQueries(manifest: Manifest, packages: readonly string[] = queries.packages): Manifest {
  const root = manifest.manifest as Manifest['manifest'] & { queries?: QueryBlock[] };
  const blocks: QueryBlock[] = Array.isArray(root.queries) ? root.queries : [];
  const present = new Set<string>();
  for (const b of blocks) for (const p of b.package ?? []) present.add(p.$['android:name']);
  const missing = packages.filter((p) => !present.has(p));
  if (missing.length > 0) {
    blocks.push({ package: missing.map((name) => ({ $: { 'android:name': name } })) });
  }
  root.queries = blocks;
  return manifest;
}

export function setPlayProjectNumber(manifest: Manifest, value: number | undefined): Manifest {
  const app = AndroidConfig.Manifest.getMainApplicationOrThrow(manifest);
  if (value && value > 0) {
    AndroidConfig.Manifest.addMetaDataItemToMainApplication(app, PLAY_PROJECT_META, String(Math.trunc(value)));
  } else {
    AndroidConfig.Manifest.removeMetaDataItemFromMainApplication(app, PLAY_PROJECT_META);
  }
  return manifest;
}

const withGeoIPHub: ConfigPlugin<GeoIPHubPluginProps | void> = (config, props) => {
  const opts = props ?? {};
  return withAndroidManifest(config, (c) => {
    if (opts.remoteAccessQuery === true) addRemoteAccessQueries(c.modResults);
    setPlayProjectNumber(c.modResults, opts.playCloudProjectNumber);
    return c;
  });
};

export default createRunOncePlugin(withGeoIPHub, pkg.name, pkg.version);
