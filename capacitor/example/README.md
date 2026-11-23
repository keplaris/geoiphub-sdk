# Capacitor example

Minimal app for `@geoiphub/traffic-capacitor` 0.9.0 (beta).

```bash
npm install
npx cap add android
npx cap add ios
npm run sync
npx cap run android
npx cap run ios
```

Set `appKey` in `src/main.ts` to your `ak_test_` key. The buttons run a login check, a forced block on the
test key, a link token request and an inline request to `api.example.com`. Android needs `minSdkVersion 23`
in `android/variables.gradle`.
