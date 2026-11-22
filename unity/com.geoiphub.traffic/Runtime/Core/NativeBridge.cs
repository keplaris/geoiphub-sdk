namespace GeoIPHub.Traffic
{
    internal interface INativeBridge
    {
        void SetEventHandler(System.Action<string, string> handler);
        void SetWrapper(string name, string version);
        void Start(string appKey, string optionsJson);
        void Stop();
        string Decision();
        string SessionId();
        void Check(string action, string nonce, int timeoutMs, System.Action<string> completion);
        void Identify(string accountId);
        void SetConsent(bool granted);
        void SetModuleEnabled(string module, bool enabled);
        void SetLocation(string locationJson);
        string Headers(string url, string method);
        void LinkToken(System.Action<string> completion);
        void ShowBlockScreen();
    }

    internal interface IMainThreadDispatcher
    {
        void Post(System.Action action);
    }

    internal sealed class ImmediateDispatcher : IMainThreadDispatcher
    {
        public void Post(System.Action action)
        {
            if (action != null) action();
        }
    }

    internal sealed class UnsupportedBridge : INativeBridge
    {
        internal const string Message = "No native GeoIPHub SDK on this platform.";

        internal static string DecisionJson()
        {
            return "{\"state\":\"allow\",\"enforced\":false,\"decided\":null,\"mode\":\"monitor\",\"verdict\":null,\"failOpen\":true,"
                + "\"error\":{\"code\":\"unsupported_platform\",\"message\":\"" + Message + "\",\"retryable\":false}}";
        }

        internal static string CheckJson()
        {
            return "{\"action\":\"allow\",\"decided\":null,\"verdict\":null,\"mode\":\"monitor\",\"score\":null,\"scamRisk\":\"none\","
                + "\"agent\":\"none\",\"reasons\":[],\"token\":null,\"tokenExpiresAtMs\":null,\"sessionId\":null,\"failOpen\":true,"
                + "\"error\":{\"code\":\"unsupported_platform\",\"message\":\"" + Message + "\",\"retryable\":false}}";
        }

        public void SetEventHandler(System.Action<string, string> handler) { }
        public void SetWrapper(string name, string version) { }
        public void Start(string appKey, string optionsJson) { }
        public void Stop() { }
        public string Decision() { return DecisionJson(); }
        public string SessionId() { return null; }

        public void Check(string action, string nonce, int timeoutMs, System.Action<string> completion)
        {
            if (completion != null) completion(CheckJson());
        }

        public void Identify(string accountId) { }
        public void SetConsent(bool granted) { }
        public void SetModuleEnabled(string module, bool enabled) { }
        public void SetLocation(string locationJson) { }
        public string Headers(string url, string method) { return "{}"; }

        public void LinkToken(System.Action<string> completion)
        {
            if (completion != null) completion(null);
        }

        public void ShowBlockScreen() { }
    }
}
