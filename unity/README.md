# GeoIPHub Traffic for Unity

Status: **beta (0.9.0)**. Package `com.geoiphub.traffic` 0.9.0, Unity 2022.3 LTS or later, Android (API 23+) and
iOS (15+). The package forwards every call to the native GeoIPHub SDKs and adds no logic of its own. In the
editor and on standalone platforms every call is a no-op and checks return `Allow` with `UnsupportedPlatform`.

API reference: `../spec/platforms/unity.md`. Shared concepts: `../spec/SDK-API.md`.

## Install

Package Manager > **+** > **Add package from git URL**:

```
https://github.com/keplaris/geoiphub-sdk.git?path=unity/com.geoiphub.traffic#0.9.0
```

or in `Packages/manifest.json`:

```json
{
  "dependencies": {
    "com.geoiphub.traffic": "https://github.com/keplaris/geoiphub-sdk.git?path=unity/com.geoiphub.traffic#0.9.0"
  }
}
```

The package is also published on OpenUPM as `com.geoiphub.traffic`.

### Android

- Player Settings > Android > Other Settings: **Minimum API Level 23** or higher. The build stops with a clear
  message when it is lower.
- The package needs `com.geoiphub:traffic-android:0.9.0` from Maven Central. `Editor/GeoIPHubTrafficDependencies.xml`
  declares it for External Dependency Manager style resolvers. Without a resolver, a build step adds
  `implementation 'com.geoiphub:traffic-android:0.9.0'` to the generated `unityLibrary/build.gradle`, and a keep
  rule for the bridge class to `proguard-unity.txt`. Nothing is added twice.
- No permissions beyond the native SDK's install-time ones (`../spec/SDK-API.md` section 11).

### iOS

- Player Settings > iOS > Other Settings: **Target minimum iOS Version 15.0** or higher. The build stops
  with a clear message otherwise.
- A post-build step adds the `GeoIPHubTraffic` Swift package (`https://github.com/keplaris/geoiphub-sdk.git`, exact
  version 0.9.0) to the `UnityFramework` target of the generated Xcode project. Xcode resolves it on the first
  build. If the step cannot edit the project it logs an error; then add the package in Xcode by hand
  (File > Add Package Dependencies, exact version 0.9.0, product `GeoIPHubTraffic`, target `UnityFramework`).
- The package ships a small Swift file (`Plugins/iOS/GHTrafficUnity.swift`) with C functions over the native SDK.
- No entitlement and no `Info.plist` key are needed.

## Use it

`GeoIPHub` is a static class in the `GeoIPHub.Traffic` namespace. Because the namespace starts with the same word,
write the `using` inside your own namespace (or use an alias) so that `GeoIPHub` means the class:

```csharp
namespace MyGame
{
    using GeoIPHub.Traffic;

    public sealed class Bootstrap : UnityEngine.MonoBehaviour
    {
        void Awake()
        {
            GeoIPHub.Start("ak_xxxxxxxxxxxxxxxxxxxxxxxx", new GeoIPHubOptions
            {
                Inline = new InlineOptions("api.example.com")
            });
        }
    }
}
```

Scripts in the global namespace can use an alias: `using GH = GeoIPHub.Traffic.GeoIPHub;` and then `GH.Start(...)`.

Call `Start` once, as early as possible (for example in `Awake` of the first scene). It returns at once.

### Check a moment

```csharp
async void OnBuyPressed()
{
    var nonce = await Api.PurchaseNonce();
    var r = await GeoIPHub.CheckAsync("payment", nonce);
    if (r.Action == Action.Block) { ShowBlocked(); return; }
    await Api.Purchase(r.Token);
}
```

Callback style: `GeoIPHub.Check("login", r => { ... }, nonce)`. Tasks and callbacks always complete with a value and
never throw. On any failure the result is `Allow` with `FailOpen = true` and `Error` set. Send `r.Token` to your
backend and verify it there (`../docs/backend/verify-token.md`).

`Action` here is `GeoIPHub.Traffic.Action` (`Allow` / `Block`). Generic `System.Action<T>` delegates keep working.

### Session decision and events

```csharp
Decision d = GeoIPHub.Decision;
GeoIPHub.DecisionChanged += d => Debug.Log(d.State);
GeoIPHub.Blocked += d => SceneManager.LoadScene("Blocked");
GeoIPHub.SessionStarted += id => Debug.Log(id);
GeoIPHub.CheckCompleted += r => Debug.Log(r.Verdict);
GeoIPHub.Error += e => Debug.LogWarning(e);
```

Events, callbacks and task results run on the Unity main thread. A `DecisionChanged` handler added after `Start`
gets the current decision once, right away.

### Inline headers for your own API

With `Inline` hosts set, `Headers(url, method)` returns the two GeoIPHub headers for that exact request, or an empty
dictionary when the host is not listed or no token is ready yet:

```csharp
var request = UnityWebRequest.PostWwwForm(url, "");
foreach (var h in GeoIPHub.Headers(url, "POST")) request.SetRequestHeader(h.Key, h.Value);
```

### Accounts, privacy and other calls

| Call | What it does |
|---|---|
| `Identify(accountId)` | Your own stable user id (never an email or phone number); `null` on sign-out |
| `AccountHash(appKey, accountId)` | The same hash your backend compares with the token's `uh` claim |
| `SetConsent(granted)` | With `ConsentRequired = true`, nothing runs until `true` |
| `SetModuleEnabled(Module.TouchBehaviour, false)` | Switch a collector at run time |
| `SetLocation(new HostLocation(lat, lon, accuracy))` | Only used with `Modules.HostLocation = true`; the SDK never asks for location |
| `LinkTokenAsync()` | One-use token to join this session with your web page (`?ghl=<token>`) |
| `ShowBlockScreen()` | Shows the built-in block screen on demand |
| `Stop()` | Ends the session and removes the block screen |

Options (`GeoIPHubOptions`): `Collection`, `ConsentRequired`, `ChildDirected`, `MonitorOnly`, `BlockScreen`,
`BlockScreenText`, `Modules`, `Inline`, `CheckTimeoutMs`, `LogLevel`, `PlayCloudProjectNumber` (Android),
`Endpoint`. Defaults and meaning: `../spec/SDK-API.md` section 3.

## Test keys

With an `ak_test_` key the actions `test_allow`, `test_challenge`, `test_block`, `test_scam_high`,
`test_agent_undeclared`, `test_unavailable` and `test_timeout` return fixed results without real traffic.

## Sample

Package Manager > GeoIPHub Traffic > Samples > **Demo** imports `GeoIPHubDemo.cs`: start, events, a callback check,
an awaited check and a `UnityWebRequest` with inline headers.

## Package layout

```
unity/com.geoiphub.traffic/
  package.json                         UPM manifest (0.9.0)
  Runtime/Core/                        public API, types, JSON mapping, fail-open rules (no UnityEngine use)
  Runtime/Unity/                       main-thread dispatcher, Android (AndroidJavaClass) and iOS (DllImport) bridges
  Plugins/Android/                     Java bridge over com.geoiphub:traffic-android
  Plugins/iOS/GHTrafficUnity.swift     @_cdecl C functions over the native iOS facade
  Editor/                              iOS Swift package step, Android Gradle and API level checks, dependency file
  Tests/Editor/                        NUnit tests (Unity Test Framework and dotnet)
  Samples~/Demo/
unity/tests-dotnet/                    runs Runtime/Core, Editor/Core and Tests/Editor with dotnet test
```

## Development

```bash
dotnet test unity/tests-dotnet
```

The same NUnit tests run in the Unity Test Runner (EditMode) when the package is listed in `testables` of a project
manifest. The tests use a mocked native bridge; device runs are part of the release checks.
