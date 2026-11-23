#if UNITY_ANDROID && !UNITY_EDITOR
using UnityEngine;

namespace GeoIPHub.Traffic
{
    internal sealed class AndroidNativeBridge : INativeBridge
    {
        const string BridgeClass = "com.geoiphub.traffic.unity.GHTrafficUnityBridge";
        const string EventInterface = "com.geoiphub.traffic.unity.GHTrafficUnityEventCallback";
        const string ResultInterface = "com.geoiphub.traffic.unity.GHTrafficUnityResultCallback";

        readonly AndroidJavaClass bridge = new AndroidJavaClass(BridgeClass);
        EventProxy events;

        static AndroidJavaObject CurrentActivity()
        {
            using (var player = new AndroidJavaClass("com.unity3d.player.UnityPlayer"))
            {
                return player.GetStatic<AndroidJavaObject>("currentActivity");
            }
        }

        public void SetEventHandler(System.Action<string, string> handler)
        {
            events = new EventProxy(handler);
            bridge.CallStatic("setEventCallback", events);
        }

        public void SetWrapper(string name, string version)
        {
            bridge.CallStatic("setWrapper", name ?? string.Empty, version ?? string.Empty);
        }

        public void Start(string appKey, string optionsJson)
        {
            using (var activity = CurrentActivity())
            {
                bridge.CallStatic("start", activity, appKey ?? string.Empty, optionsJson ?? "{}");
            }
        }

        public void Stop()
        {
            bridge.CallStatic("stop");
        }

        public string Decision()
        {
            return bridge.CallStatic<string>("decision");
        }

        public string SessionId()
        {
            return bridge.CallStatic<string>("sessionId");
        }

        public void Check(string action, string nonce, int timeoutMs, System.Action<string> completion)
        {
            bridge.CallStatic("check", action ?? string.Empty, nonce ?? string.Empty, (long)timeoutMs, new ResultProxy(completion));
        }

        public void Identify(string accountId)
        {
            bridge.CallStatic("identify", accountId ?? string.Empty);
        }

        public void SetConsent(bool granted)
        {
            bridge.CallStatic("setConsent", granted);
        }

        public void SetModuleEnabled(string module, bool enabled)
        {
            bridge.CallStatic("setModuleEnabled", module ?? string.Empty, enabled);
        }

        public void SetLocation(string locationJson)
        {
            bridge.CallStatic("setLocation", locationJson ?? string.Empty);
        }

        public string Headers(string url, string method)
        {
            return bridge.CallStatic<string>("headers", url ?? string.Empty, method ?? "GET");
        }

        public void LinkToken(System.Action<string> completion)
        {
            bridge.CallStatic("linkToken", new ResultProxy(completion));
        }

        public void ShowBlockScreen()
        {
            using (var activity = CurrentActivity())
            {
                bridge.CallStatic("showBlockScreen", activity);
            }
        }

        sealed class EventProxy : AndroidJavaProxy
        {
            readonly System.Action<string, string> handler;

            public EventProxy(System.Action<string, string> handler) : base(EventInterface)
            {
                this.handler = handler;
            }

            public void onEvent(string name, string json)
            {
                if (handler != null) handler(name, json);
            }
        }

        sealed class ResultProxy : AndroidJavaProxy
        {
            readonly System.Action<string> completion;

            public ResultProxy(System.Action<string> completion) : base(ResultInterface)
            {
                this.completion = completion;
            }

            public void onResult(string json)
            {
                if (completion != null) completion(json);
            }
        }
    }
}
#endif
