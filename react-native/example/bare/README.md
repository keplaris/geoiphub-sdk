# Bare React Native example

Uses the wrapper from this repository (`file:../..`). The `android/` and `ios/` app folders are generated
from the React Native 0.76 template and are not committed.

```bash
npx @react-native-community/cli@15 init GeoIPHubExample --version 0.76.9 --skip-install --directory /tmp/rn-template
cp -R /tmp/rn-template/android /tmp/rn-template/ios .
(cd ../.. && npm run vendor:ios)
npm install
(cd ios && pod install)
npm run ios      # or npm run android
```

Replace the app key in `index.js` with an `ak_test_` key from the dashboard.
