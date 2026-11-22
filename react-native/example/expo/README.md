# Expo example (development build)

```bash
(cd ../.. && npm run vendor:ios)
npm install
npx expo prebuild
npx expo run:ios      # or run:android
```

Expo Go has no native code, so the SDK reports `unsupported_platform` there and every check is `allow`.
