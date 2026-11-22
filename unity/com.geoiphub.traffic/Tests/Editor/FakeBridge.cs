using System;
using System.Collections.Generic;

namespace GeoIPHub.Traffic.Tests
{
    internal sealed class FakeBridge : INativeBridge
    {
        public readonly List<string> Calls = new List<string>();
        public Action<string, string> EventHandler;
        public string StartedKey;
        public string StartedOptions;
        public string DecisionJson = "{\"state\":\"pending\",\"enforced\":false,\"decided\":null,\"mode\":\"monitor\",\"verdict\":null,\"failOpen\":false,\"error\":null}";
        public string SessionIdValue;
        public string HeadersJson = "{}";
        public string LastAction;
        public string LastNonce;
        public int LastTimeoutMs;
        public string LastLocation = "unset";
        public string LastAccountId = "unset";
        public string LastModule;
        public bool LastModuleEnabled;
        public bool? LastConsent;
        public Action<string> PendingCheck;
        public Action<string> PendingLink;
        public bool Throw;

        void Record(string call)
        {
            Calls.Add(call);
            if (Throw) throw new InvalidOperationException("bridge down");
        }

        public void SetEventHandler(Action<string, string> handler)
        {
            Calls.Add("setEventHandler");
            EventHandler = handler;
        }

        public void SetWrapper(string name, string version)
        {
            Record("setWrapper:" + name + ":" + version);
        }

        public void Start(string appKey, string optionsJson)
        {
            Record("start");
            StartedKey = appKey;
            StartedOptions = optionsJson;
        }

        public void Stop()
        {
            Record("stop");
        }

        public string Decision()
        {
            Record("decision");
            return DecisionJson;
        }

        public string SessionId()
        {
            Record("sessionId");
            return SessionIdValue;
        }

        public void Check(string action, string nonce, int timeoutMs, Action<string> completion)
        {
            Record("check");
            LastAction = action;
            LastNonce = nonce;
            LastTimeoutMs = timeoutMs;
            PendingCheck = completion;
        }

        public void Identify(string accountId)
        {
            Record("identify");
            LastAccountId = accountId;
        }

        public void SetConsent(bool granted)
        {
            Record("setConsent");
            LastConsent = granted;
        }

        public void SetModuleEnabled(string module, bool enabled)
        {
            Record("setModuleEnabled");
            LastModule = module;
            LastModuleEnabled = enabled;
        }

        public void SetLocation(string locationJson)
        {
            Record("setLocation");
            LastLocation = locationJson;
        }

        public string Headers(string url, string method)
        {
            Record("headers:" + method + " " + url);
            return HeadersJson;
        }

        public void LinkToken(Action<string> completion)
        {
            Record("linkToken");
            PendingLink = completion;
        }

        public void ShowBlockScreen()
        {
            Record("showBlockScreen");
        }

        public void Emit(string name, string json)
        {
            EventHandler(name, json);
        }
    }

    internal sealed class QueueDispatcher : IMainThreadDispatcher
    {
        readonly Queue<System.Action> queue = new Queue<System.Action>();

        public int Count { get { return queue.Count; } }

        public void Post(System.Action action)
        {
            queue.Enqueue(action);
        }

        public void Drain()
        {
            while (queue.Count > 0) queue.Dequeue()();
        }
    }
}
