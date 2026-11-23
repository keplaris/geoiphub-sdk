# Unity (C#)

Package: `com.geoiphub.traffic` 0.9.0 (OpenUPM, and git URL
`https://github.com/keplaris/geoiphub-sdk.git?path=unity/com.geoiphub.traffic#0.9.0`). Unity 2022.3 LTS or
later. Android: the AAR through Gradle (External Dependency Manager style `Dependencies.xml`); iOS: the Swift
package is added to the generated Xcode project by a post-build step, and a small `@_cdecl` shim inside the
Unity package exposes C functions over `GHTraffic`.

```csharp
namespace GeoIPHub.Traffic
{
    public static class GeoIPHubTraffic
    {
        public const string Version = "0.9.0";
        public const string ProtocolVersion = "1.0";

        public static void Start(string appKey, GeoIPHubOptions options = null);
        public static void Stop();
        public static Decision Decision { get; }
        public static string SessionId { get; }

        public static Task<CheckResult> CheckAsync(string action, string nonce = null, int timeoutMs = 0);
        public static void Check(string action, Action<CheckResult> callback, string nonce = null, int timeoutMs = 0);

        public static void Identify(string accountId);
        public static string AccountHash(string appKey, string accountId);
        public static void SetConsent(bool granted);
        public static void SetModuleEnabled(Module module, bool enabled);
        public static void SetLocation(HostLocation location);
        public static IReadOnlyDictionary<string, string> Headers(string url, string method);
        public static Task<string> LinkTokenAsync();
        public static void ShowBlockScreen();

        public static event Action<string> SessionStarted;
        public static event Action<Decision> DecisionChanged;
        public static event Action<Decision> Blocked;
        public static event Action<CheckResult> CheckCompleted;
        public static event Action<SdkError> Error;
    }
}
```

The class is named `GeoIPHubTraffic`, not `GeoIPHub`, so it does not clash with the `GeoIPHub` root namespace.
Types (`GeoIPHubOptions` with `MotionOnCheck MotionOnCheck` (default `Sensitive`), `Modules`, `Decision`,
`CheckResult`, `SdkError`, enums `Action`, `MotionOnCheck`, `Verdict`, `Mode`, `ScamRisk`, `Module`, `ErrorCode`)
mirror `../SDK-API.md` in PascalCase. Callbacks, events and task
continuations run on the Unity main thread (a `MonoBehaviour` dispatcher created by `Start`). In the editor
and on standalone platforms every call is a no-op and checks return `Allow` with `UnsupportedPlatform`.
`Headers` returns an empty dictionary when inline mode is off; use it with `UnityWebRequest.SetRequestHeader`.

## Example

```csharp
void Awake() => GeoIPHubTraffic.Start("ak_xxxxxxxxxxxxxxxxxxxxxxxx");

async void OnBuyPressed()
{
    var nonce = await Api.PurchaseNonce();
    var r = await GeoIPHubTraffic.CheckAsync("payment", nonce);
    if (r.Action == Action.Block) { ShowBlocked(); return; }
    await Api.Purchase(r.Token);
}
```
