# GeoIPHub Traffic for Unity (beta, 0.9.0)

Session decisions, verdict tokens for your backend and inline request headers on Android and iOS, through the
native GeoIPHub SDKs. Unity 2022.3 LTS or later. In the editor and on standalone platforms every call is a no-op.

```csharp
namespace MyGame
{
    using GeoIPHub.Traffic;

    public sealed class Bootstrap : UnityEngine.MonoBehaviour
    {
        void Awake() => GeoIPHubTraffic.Start("ak_xxxxxxxxxxxxxxxxxxxxxxxx");

        async void OnBuyPressed()
        {
            var r = await GeoIPHubTraffic.CheckAsync("payment");
            if (r.Action == Action.Block) return;
        }
    }
}
```

Install, Android and iOS setup and the full guide: https://github.com/keplaris/geoiphub-sdk/tree/main/unity

Licensed under the Apache License 2.0 (`LICENSE.md`).
