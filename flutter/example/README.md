# geoiphub_traffic example

Skeleton app showing `start`, `check`, the session decision, events and an inline-signed request.

The platform folders are generated, not committed:

```bash
cd example
flutter create --platforms=android,ios --org com.geoiphub.example .
flutter run
```

Replace the test key in `lib/main.dart` with your own `ak_test_` key from the dashboard.
