import { GeoIPHub, geoiphubFetch } from '@geoiphub/traffic-capacitor';

const appKey = 'ak_test_xxxxxxxxxxxxxxxxxxxxxxxx';
const out = document.getElementById('out') as HTMLPreElement;
const show = (label: string, value: unknown) => {
  out.textContent = `${label}\n${JSON.stringify(value, null, 2)}\n\n${out.textContent ?? ''}`;
};

await GeoIPHub.start({ appKey, options: { inline: { hosts: ['api.example.com'] }, logLevel: 'debug' } });
await GeoIPHub.addListener('decision', (d) => show('decision', d));
await GeoIPHub.addListener('blocked', (d) => show('blocked', d));
await GeoIPHub.addListener('error', (e) => show('error', e));

document.getElementById('check')?.addEventListener('click', async () => {
  show('check login', await GeoIPHub.check({ action: 'login', nonce: crypto.randomUUID() }));
});
document.getElementById('block')?.addEventListener('click', async () => {
  show('check test_block', await GeoIPHub.check({ action: 'test_block' }));
});
document.getElementById('link')?.addEventListener('click', async () => {
  show('link token', await GeoIPHub.linkToken());
});
document.getElementById('fetch')?.addEventListener('click', async () => {
  const res = await geoiphubFetch('https://api.example.com/v1/ping', { method: 'GET' });
  show('inline request', { status: res.status });
});
