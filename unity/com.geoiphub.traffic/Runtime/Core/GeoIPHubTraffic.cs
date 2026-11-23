using System;
using System.Collections.Generic;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;

namespace GeoIPHub.Traffic
{
    public static partial class GeoIPHubTraffic
    {
        public const string Version = "0.9.0";
        public const string ProtocolVersion = "1.0";
        internal const string WrapperName = "unity";

        static readonly object Gate = new object();
        static INativeBridge bridge;
        static IMainThreadDispatcher dispatcher;
        static bool eventsAttached;
        static bool started;
        static Action<Decision> decisionChanged;

        public static event Action<string> SessionStarted;
        public static event Action<Decision> Blocked;
        public static event Action<CheckResult> CheckCompleted;
        public static event Action<SdkError> Error;

        public static event Action<Decision> DecisionChanged
        {
            add
            {
                lock (Gate) decisionChanged += value;
                ReplayDecision(value);
            }
            remove
            {
                lock (Gate) decisionChanged -= value;
            }
        }

        static partial void CreatePlatform(ref INativeBridge nativeBridge, ref IMainThreadDispatcher mainThread);

        public static void Start(string appKey, GeoIPHubOptions options = null)
        {
            INativeBridge b = Bridge();
            try
            {
                b.SetWrapper(WrapperName, Version);
                b.Start(appKey ?? string.Empty, BridgeMapper.OptionsToJson(options));
                lock (Gate) started = true;
            }
            catch (Exception e)
            {
                ReportFailure(e);
            }
        }

        public static void Stop()
        {
            INativeBridge b = Bridge();
            try
            {
                b.Stop();
            }
            catch (Exception e)
            {
                ReportFailure(e);
            }
            lock (Gate) started = false;
        }

        public static Decision Decision
        {
            get
            {
                INativeBridge b = Bridge();
                try
                {
                    return BridgeMapper.DecisionFromJson(b.Decision());
                }
                catch (Exception e)
                {
                    ReportFailure(e);
                    return BridgeMapper.FailOpenDecision(InternalError(e));
                }
            }
        }

        public static string SessionId
        {
            get
            {
                INativeBridge b = Bridge();
                try
                {
                    return b.SessionId();
                }
                catch (Exception e)
                {
                    ReportFailure(e);
                    return null;
                }
            }
        }

        public static Task<CheckResult> CheckAsync(string action, string nonce = null, int timeoutMs = 0)
        {
            var source = new TaskCompletionSource<CheckResult>();
            RunCheck(action, nonce, timeoutMs, r => source.TrySetResult(r));
            return source.Task;
        }

        public static void Check(string action, Action<CheckResult> callback, string nonce = null, int timeoutMs = 0)
        {
            RunCheck(action, nonce, timeoutMs, r =>
            {
                if (callback != null) callback(r);
            });
        }

        public static void Identify(string accountId)
        {
            Run(b => b.Identify(accountId));
        }

        public static string AccountHash(string appKey, string accountId)
        {
            try
            {
                byte[] input = Encoding.UTF8.GetBytes("gh-acct-v1\n" + (appKey ?? string.Empty) + "\n" + (accountId ?? string.Empty));
                byte[] digest;
                using (var sha = SHA256.Create())
                {
                    digest = sha.ComputeHash(input);
                }
                return Convert.ToBase64String(digest).TrimEnd('=').Replace('+', '-').Replace('/', '_');
            }
            catch (Exception)
            {
                return string.Empty;
            }
        }

        public static void SetConsent(bool granted)
        {
            Run(b => b.SetConsent(granted));
        }

        public static void SetModuleEnabled(Module module, bool enabled)
        {
            Run(b => b.SetModuleEnabled(Wire.Of(module), enabled));
        }

        public static void SetLocation(HostLocation location)
        {
            Run(b => b.SetLocation(BridgeMapper.LocationToJson(location)));
        }

        public static IReadOnlyDictionary<string, string> Headers(string url, string method)
        {
            INativeBridge b = Bridge();
            try
            {
                return BridgeMapper.HeadersFromJson(b.Headers(url ?? string.Empty, method ?? "GET"));
            }
            catch (Exception e)
            {
                ReportFailure(e);
                return new Dictionary<string, string>();
            }
        }

        public static Task<string> LinkTokenAsync()
        {
            var source = new TaskCompletionSource<string>();
            INativeBridge b = Bridge();
            IMainThreadDispatcher d = Dispatcher();
            int done = 0;
            Action<string> deliver = token =>
            {
                if (Interlocked.Exchange(ref done, 1) == 0) d.Post(() => source.TrySetResult(token));
            };
            try
            {
                b.LinkToken(deliver);
            }
            catch (Exception e)
            {
                ReportFailure(e);
                deliver(null);
            }
            return source.Task;
        }

        public static void ShowBlockScreen()
        {
            Run(b => b.ShowBlockScreen());
        }

        internal static void InstallForTests(INativeBridge nativeBridge, IMainThreadDispatcher mainThread)
        {
            lock (Gate)
            {
                bridge = nativeBridge;
                dispatcher = mainThread;
                eventsAttached = false;
                started = false;
                decisionChanged = null;
                SessionStarted = null;
                Blocked = null;
                CheckCompleted = null;
                Error = null;
            }
        }

        static INativeBridge Bridge()
        {
            INativeBridge b;
            bool attach = false;
            lock (Gate)
            {
                if (bridge == null)
                {
                    INativeBridge created = null;
                    IMainThreadDispatcher mainThread = null;
                    try
                    {
                        CreatePlatform(ref created, ref mainThread);
                    }
                    catch (Exception)
                    {
                        created = null;
                    }
                    bridge = created ?? new UnsupportedBridge();
                    if (dispatcher == null) dispatcher = mainThread;
                }
                if (dispatcher == null) dispatcher = new ImmediateDispatcher();
                if (!eventsAttached)
                {
                    eventsAttached = true;
                    attach = true;
                }
                b = bridge;
            }
            if (attach)
            {
                try
                {
                    b.SetEventHandler(OnNativeEvent);
                }
                catch (Exception e)
                {
                    ReportFailure(e);
                }
            }
            return b;
        }

        static IMainThreadDispatcher Dispatcher()
        {
            lock (Gate)
            {
                if (dispatcher == null) dispatcher = new ImmediateDispatcher();
                return dispatcher;
            }
        }

        static void Run(Action<INativeBridge> call)
        {
            INativeBridge b = Bridge();
            try
            {
                call(b);
            }
            catch (Exception e)
            {
                ReportFailure(e);
            }
        }

        static void RunCheck(string action, string nonce, int timeoutMs, Action<CheckResult> onMainThread)
        {
            INativeBridge b = Bridge();
            IMainThreadDispatcher d = Dispatcher();
            int done = 0;
            Action<CheckResult> deliver = result =>
            {
                if (Interlocked.Exchange(ref done, 1) == 0) d.Post(() => onMainThread(result));
            };
            try
            {
                b.Check(action ?? string.Empty, nonce, timeoutMs < 0 ? 0 : timeoutMs, json => deliver(BridgeMapper.CheckResultFromJson(json)));
            }
            catch (Exception e)
            {
                ReportFailure(e);
                CheckResult failed = BridgeMapper.FailOpenCheck(InternalError(e));
                deliver(failed);
                d.Post(() =>
                {
                    var handler = CheckCompleted;
                    if (handler != null) handler(failed);
                });
            }
        }

        static void ReplayDecision(Action<Decision> listener)
        {
            if (listener == null) return;
            bool replay;
            lock (Gate) replay = started && bridge != null;
            if (!replay) return;
            Decision current = Decision;
            Dispatcher().Post(() => listener(current));
        }

        static SdkError InternalError(Exception e)
        {
            return BridgeMapper.Error(ErrorCode.Internal, "Native bridge call failed: " + e.GetType().Name);
        }

        static void ReportFailure(Exception e)
        {
            SdkError error = InternalError(e);
            Dispatcher().Post(() =>
            {
                var handler = Error;
                if (handler != null) handler(error);
            });
        }

        internal static void OnNativeEvent(string name, string json)
        {
            System.Action raise = null;
            switch (name)
            {
                case "sessionStarted":
                {
                    string id = BridgeMapper.SessionIdFromJson(json);
                    if (id == null) return;
                    raise = () =>
                    {
                        var handler = SessionStarted;
                        if (handler != null) handler(id);
                    };
                    break;
                }
                case "decision":
                {
                    Decision d = BridgeMapper.DecisionFromJson(json);
                    raise = () =>
                    {
                        Action<Decision> handler;
                        lock (Gate) handler = decisionChanged;
                        if (handler != null) handler(d);
                    };
                    break;
                }
                case "blocked":
                {
                    Decision d = BridgeMapper.DecisionFromJson(json);
                    raise = () =>
                    {
                        var handler = Blocked;
                        if (handler != null) handler(d);
                    };
                    break;
                }
                case "checkCompleted":
                {
                    CheckResult r = BridgeMapper.CheckResultFromJson(json);
                    raise = () =>
                    {
                        var handler = CheckCompleted;
                        if (handler != null) handler(r);
                    };
                    break;
                }
                case "error":
                {
                    SdkError err = BridgeMapper.ErrorFromJson(json);
                    if (err == null) return;
                    raise = () =>
                    {
                        var handler = Error;
                        if (handler != null) handler(err);
                    };
                    break;
                }
            }
            if (raise != null) Dispatcher().Post(raise);
        }
    }
}
