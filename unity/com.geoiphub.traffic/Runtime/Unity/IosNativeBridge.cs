#if UNITY_IOS && !UNITY_EDITOR
using System.Collections.Generic;
using System.Runtime.InteropServices;
using AOT;

namespace GeoIPHub.Traffic
{
    internal sealed class IosNativeBridge : INativeBridge
    {
        delegate void EventCallback(string name, string json);
        delegate void ResultCallback(int requestId, string json);

        [DllImport("__Internal")] static extern void GHUSetEventCallback(EventCallback callback);
        [DllImport("__Internal")] static extern void GHUSetWrapper(string name, string version);
        [DllImport("__Internal")] static extern void GHUStart(string appKey, string optionsJson);
        [DllImport("__Internal")] static extern void GHUStop();
        [DllImport("__Internal")] static extern string GHUDecision();
        [DllImport("__Internal")] static extern string GHUSessionId();
        [DllImport("__Internal")] static extern void GHUCheck(int requestId, string action, string nonce, int timeoutMs, ResultCallback callback);
        [DllImport("__Internal")] static extern void GHUIdentify(string accountId);
        [DllImport("__Internal")] static extern void GHUSetConsent(int granted);
        [DllImport("__Internal")] static extern void GHUSetModuleEnabled(string module, int enabled);
        [DllImport("__Internal")] static extern void GHUSetLocation(string locationJson);
        [DllImport("__Internal")] static extern string GHUHeaders(string url, string method);
        [DllImport("__Internal")] static extern void GHULinkToken(int requestId, ResultCallback callback);
        [DllImport("__Internal")] static extern void GHUShowBlockScreen();

        static readonly object Gate = new object();
        static readonly Dictionary<int, System.Action<string>> Pending = new Dictionary<int, System.Action<string>>();
        static readonly EventCallback EventThunk = OnEvent;
        static readonly ResultCallback ResultThunk = OnResult;
        static System.Action<string, string> eventHandler;
        static int nextId;

        [MonoPInvokeCallback(typeof(EventCallback))]
        static void OnEvent(string name, string json)
        {
            var handler = eventHandler;
            if (handler != null) handler(name, json);
        }

        [MonoPInvokeCallback(typeof(ResultCallback))]
        static void OnResult(int requestId, string json)
        {
            System.Action<string> completion;
            lock (Gate)
            {
                if (!Pending.TryGetValue(requestId, out completion)) return;
                Pending.Remove(requestId);
            }
            if (completion != null) completion(json);
        }

        static int Register(System.Action<string> completion)
        {
            lock (Gate)
            {
                nextId = nextId == int.MaxValue ? 1 : nextId + 1;
                Pending[nextId] = completion;
                return nextId;
            }
        }

        static void Forget(int requestId)
        {
            lock (Gate) Pending.Remove(requestId);
        }

        public void SetEventHandler(System.Action<string, string> handler)
        {
            eventHandler = handler;
            GHUSetEventCallback(EventThunk);
        }

        public void SetWrapper(string name, string version)
        {
            GHUSetWrapper(name ?? string.Empty, version ?? string.Empty);
        }

        public void Start(string appKey, string optionsJson)
        {
            GHUStart(appKey ?? string.Empty, optionsJson ?? "{}");
        }

        public void Stop()
        {
            GHUStop();
        }

        public string Decision()
        {
            return GHUDecision();
        }

        public string SessionId()
        {
            return GHUSessionId();
        }

        public void Check(string action, string nonce, int timeoutMs, System.Action<string> completion)
        {
            int id = Register(completion);
            try
            {
                GHUCheck(id, action ?? string.Empty, nonce, timeoutMs, ResultThunk);
            }
            catch
            {
                Forget(id);
                throw;
            }
        }

        public void Identify(string accountId)
        {
            GHUIdentify(accountId);
        }

        public void SetConsent(bool granted)
        {
            GHUSetConsent(granted ? 1 : 0);
        }

        public void SetModuleEnabled(string module, bool enabled)
        {
            GHUSetModuleEnabled(module ?? string.Empty, enabled ? 1 : 0);
        }

        public void SetLocation(string locationJson)
        {
            GHUSetLocation(locationJson);
        }

        public string Headers(string url, string method)
        {
            return GHUHeaders(url ?? string.Empty, method ?? "GET");
        }

        public void LinkToken(System.Action<string> completion)
        {
            int id = Register(completion);
            try
            {
                GHULinkToken(id, ResultThunk);
            }
            catch
            {
                Forget(id);
                throw;
            }
        }

        public void ShowBlockScreen()
        {
            GHUShowBlockScreen();
        }
    }
}
#endif
