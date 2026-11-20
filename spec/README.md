# Public SDK API

| File | What |
|---|---|
| `SDK-API.md` | Normative behaviour for every platform: lifecycle, options, check, tokens, inline mode, privacy, errors, threading, budgets |
| `wrapper-bridge.md` | The JSON shapes wrappers use to talk to the native SDKs |
| `platforms/kotlin.md` | Android (Kotlin and Java) |
| `platforms/swift.md` | iOS (Swift, plus the Objective-C facade wrappers use) |
| `platforms/react-native.md` | React Native and Expo |
| `platforms/flutter.md` | Flutter |
| `platforms/capacitor.md` | Capacitor and Ionic |
| `platforms/kmp.md` | Kotlin Multiplatform |
| `platforms/unity.md` | Unity |

When a platform file and `SDK-API.md` disagree, `SDK-API.md` wins; fix the platform file.
