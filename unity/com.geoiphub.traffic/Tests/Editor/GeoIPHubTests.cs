using System.Collections.Generic;
using System.Threading.Tasks;
using NUnit.Framework;

namespace GeoIPHub.Traffic.Tests
{
    public class GeoIPHubTests
    {
        FakeBridge bridge;
        QueueDispatcher main;

        [SetUp]
        public void SetUp()
        {
            bridge = new FakeBridge();
            main = new QueueDispatcher();
            GeoIPHubTraffic.InstallForTests(bridge, main);
        }

        [TearDown]
        public void TearDown()
        {
            GeoIPHubTraffic.InstallForTests(null, null);
        }

        [Test]
        public void ConstantsMatchTheSpec()
        {
            Assert.AreEqual("0.9.0", GeoIPHubTraffic.Version);
            Assert.AreEqual("1.0", GeoIPHubTraffic.ProtocolVersion);
        }

        [Test]
        public void StartReportsTheWrapperBeforeStarting()
        {
            GeoIPHubTraffic.Start("ak_xxxxxxxxxxxxxxxxxxxxxxxx");
            CollectionAssert.AreEqual(new[] { "setEventHandler", "setWrapper:unity:0.9.0", "start" }, bridge.Calls);
            Assert.AreEqual("ak_xxxxxxxxxxxxxxxxxxxxxxxx", bridge.StartedKey);
        }

        [Test]
        public void DefaultOptionsFollowTheBridgeFormat()
        {
            GeoIPHubTraffic.Start("ak_xxxxxxxxxxxxxxxxxxxxxxxx");
            var o = Json.ParseObject(bridge.StartedOptions);
            Assert.AreEqual("full", o["collection"]);
            Assert.AreEqual(false, o["consentRequired"]);
            Assert.AreEqual(false, o["childDirected"]);
            Assert.AreEqual(false, o["monitorOnly"]);
            Assert.AreEqual(false, o["blockScreen"]);
            Assert.AreEqual(2500L, o["checkTimeoutMs"]);
            Assert.AreEqual("warn", o["logLevel"]);
            Assert.AreEqual("sensitive", o["motionOnCheck"]);
            Assert.IsFalse(o.ContainsKey("inline"));
            Assert.IsFalse(o.ContainsKey("endpoint"));
            Assert.IsFalse(o.ContainsKey("playCloudProjectNumber"));
            var m = (Dictionary<string, object>)o["modules"];
            Assert.AreEqual(true, m["scam"]);
            Assert.AreEqual(true, m["input"]);
            Assert.AreEqual(true, m["motion"]);
            Assert.AreEqual(true, m["networkProbes"]);
            Assert.AreEqual(true, m["attestation"]);
            Assert.AreEqual(false, m["touchBehaviour"]);
            Assert.AreEqual(false, m["accessibilitySummary"]);
            Assert.AreEqual(false, m["remoteAccessQuery"]);
            Assert.AreEqual(false, m["hostLocation"]);
        }

        [Test]
        public void CustomOptionsAreForwarded()
        {
            var options = new GeoIPHubOptions
            {
                Collection = Collection.Strict,
                ConsentRequired = true,
                ChildDirected = true,
                MonitorOnly = true,
                BlockScreen = true,
                BlockScreenText = new BlockScreenText("Gesperrt", "Kein Zugriff \"jetzt\"."),
                Inline = new InlineOptions("api.example.com", "*.example.org"),
                CheckTimeoutMs = 4000,
                MotionOnCheck = MotionOnCheck.Always,
                LogLevel = LogLevel.Debug,
                PlayCloudProjectNumber = 123456789012L,
                Endpoint = "wss://staging.example.com"
            };
            options.Modules.TouchBehaviour = true;
            options.Modules.Motion = false;
            GeoIPHubTraffic.Start("ak_test_abcdefghijklmnopqrstuvwx", options);
            var o = Json.ParseObject(bridge.StartedOptions);
            Assert.AreEqual("strict", o["collection"]);
            Assert.AreEqual(true, o["consentRequired"]);
            Assert.AreEqual(true, o["childDirected"]);
            Assert.AreEqual(true, o["monitorOnly"]);
            Assert.AreEqual(true, o["blockScreen"]);
            var text = (Dictionary<string, object>)o["blockScreenText"];
            Assert.AreEqual("Gesperrt", text["title"]);
            Assert.AreEqual("Kein Zugriff \"jetzt\".", text["message"]);
            var inline = (Dictionary<string, object>)o["inline"];
            CollectionAssert.AreEqual(new object[] { "api.example.com", "*.example.org" }, (List<object>)inline["hosts"]);
            Assert.AreEqual(4000L, o["checkTimeoutMs"]);
            Assert.AreEqual("debug", o["logLevel"]);
            Assert.AreEqual("always", o["motionOnCheck"]);
            Assert.AreEqual(123456789012L, o["playCloudProjectNumber"]);
            Assert.AreEqual("wss://staging.example.com", o["endpoint"]);
            var m = (Dictionary<string, object>)o["modules"];
            Assert.AreEqual(true, m["touchBehaviour"]);
            Assert.AreEqual(false, m["motion"]);
        }

        [Test]
        public void StartNeverThrowsAndReportsAnInternalError()
        {
            bridge.Throw = true;
            SdkError reported = null;
            GeoIPHubTraffic.Error += e => reported = e;
            Assert.DoesNotThrow(() => GeoIPHubTraffic.Start("ak_xxxxxxxxxxxxxxxxxxxxxxxx"));
            main.Drain();
            Assert.IsNotNull(reported);
            Assert.AreEqual(ErrorCode.Internal, reported.Code);
            Assert.IsFalse(reported.Retryable);
        }

        [Test]
        public void CheckForwardsArgumentsAndMapsTheResult()
        {
            Task<CheckResult> task = GeoIPHubTraffic.CheckAsync("login", "n-123", 3000);
            Assert.AreEqual("login", bridge.LastAction);
            Assert.AreEqual("n-123", bridge.LastNonce);
            Assert.AreEqual(3000, bridge.LastTimeoutMs);
            bridge.PendingCheck(Samples.MonitorCheck);
            Assert.IsFalse(task.IsCompleted);
            main.Drain();
            Assert.IsTrue(task.IsCompleted);
            CheckResult r = task.Result;
            Assert.AreEqual(Action.Allow, r.Action);
            Assert.AreEqual(Action.Block, r.Decided);
            Assert.AreEqual(Verdict.Block, r.Verdict);
            Assert.AreEqual(Mode.Monitor, r.Mode);
            Assert.AreEqual(81, r.Score);
            Assert.AreEqual(ScamRisk.None, r.ScamRisk);
            Assert.AreEqual("none", r.Agent);
            CollectionAssert.AreEqual(new[] { "vpn", "emulator" }, r.Reasons);
            Assert.AreEqual("eyJ.test.sig", r.Token);
            Assert.AreEqual(1795000120000L, r.TokenExpiresAtMs);
            Assert.AreEqual("6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab", r.SessionId);
            Assert.IsFalse(r.FailOpen);
            Assert.IsNull(r.Error);
        }

        [Test]
        public void CheckDefaultsPassNullNonceAndZeroTimeout()
        {
            GeoIPHubTraffic.CheckAsync("payment");
            Assert.IsNull(bridge.LastNonce);
            Assert.AreEqual(0, bridge.LastTimeoutMs);
        }

        [Test]
        public void CheckMapsNativeFailures()
        {
            Task<CheckResult> task = GeoIPHubTraffic.CheckAsync("login");
            bridge.PendingCheck(Samples.TimeoutCheck);
            main.Drain();
            CheckResult r = task.Result;
            Assert.AreEqual(Action.Allow, r.Action);
            Assert.IsNull(r.Decided);
            Assert.IsNull(r.Verdict);
            Assert.IsNull(r.Score);
            Assert.IsNull(r.Token);
            Assert.IsTrue(r.FailOpen);
            Assert.AreEqual(ErrorCode.Timeout, r.Error.Code);
            Assert.IsTrue(r.Error.Retryable);
            Assert.AreEqual("No verdict within 2500 ms.", r.Error.Message);
        }

        [Test]
        public void CheckCallbackRunsOnTheMainThreadQueue()
        {
            CheckResult got = null;
            GeoIPHubTraffic.Check("signup", r => got = r, "nonce-1");
            Assert.AreEqual("nonce-1", bridge.LastNonce);
            bridge.PendingCheck(Samples.MonitorCheck);
            Assert.IsNull(got);
            main.Drain();
            Assert.IsNotNull(got);
            Assert.AreEqual(81, got.Score);
        }

        [Test]
        public void CheckCompletesOnlyOnce()
        {
            int calls = 0;
            GeoIPHubTraffic.Check("login", r => calls++);
            bridge.PendingCheck(Samples.MonitorCheck);
            bridge.PendingCheck(Samples.TimeoutCheck);
            main.Drain();
            Assert.AreEqual(1, calls);
        }

        [Test]
        public void CheckFailsOpenWhenTheBridgeThrows()
        {
            bridge.Throw = true;
            CheckResult completed = null;
            SdkError reported = null;
            GeoIPHubTraffic.CheckCompleted += r => completed = r;
            GeoIPHubTraffic.Error += e => reported = e;
            Task<CheckResult> task = GeoIPHubTraffic.CheckAsync("login");
            main.Drain();
            Assert.IsTrue(task.IsCompleted);
            Assert.AreEqual(Action.Allow, task.Result.Action);
            Assert.IsTrue(task.Result.FailOpen);
            Assert.AreEqual(ErrorCode.Internal, task.Result.Error.Code);
            Assert.AreSame(task.Result, completed);
            Assert.AreEqual(ErrorCode.Internal, reported.Code);
        }

        [Test]
        public void CheckFailsOpenOnUnreadableJson()
        {
            Task<CheckResult> task = GeoIPHubTraffic.CheckAsync("login");
            bridge.PendingCheck("not json");
            main.Drain();
            Assert.AreEqual(Action.Allow, task.Result.Action);
            Assert.IsTrue(task.Result.FailOpen);
            Assert.AreEqual(ErrorCode.Internal, task.Result.Error.Code);
        }

        [Test]
        public void CheckFailsOpenOnNullJson()
        {
            Task<CheckResult> task = GeoIPHubTraffic.CheckAsync("login");
            bridge.PendingCheck(null);
            main.Drain();
            Assert.IsTrue(task.Result.FailOpen);
        }

        [Test]
        public void DecisionIsMapped()
        {
            bridge.DecisionJson = Samples.BlockedDecision;
            Decision d = GeoIPHubTraffic.Decision;
            Assert.AreEqual(DecisionState.Block, d.State);
            Assert.IsTrue(d.Enforced);
            Assert.AreEqual(Action.Block, d.Decided);
            Assert.AreEqual(Mode.Enforce, d.Mode);
            Assert.AreEqual(Verdict.Block, d.Verdict);
            Assert.IsFalse(d.FailOpen);
            Assert.IsNull(d.Error);
        }

        [Test]
        public void PendingDecisionIsMapped()
        {
            Decision d = GeoIPHubTraffic.Decision;
            Assert.AreEqual(DecisionState.Pending, d.State);
            Assert.IsNull(d.Decided);
            Assert.IsNull(d.Verdict);
            Assert.AreEqual(Mode.Monitor, d.Mode);
        }

        [Test]
        public void DecisionFailsOpenWhenTheBridgeThrows()
        {
            bridge.Throw = true;
            Decision d = GeoIPHubTraffic.Decision;
            Assert.AreEqual(DecisionState.Allow, d.State);
            Assert.IsTrue(d.FailOpen);
            Assert.AreEqual(ErrorCode.Internal, d.Error.Code);
        }

        [Test]
        public void SessionIdIsForwarded()
        {
            Assert.IsNull(GeoIPHubTraffic.SessionId);
            bridge.SessionIdValue = "6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab";
            Assert.AreEqual("6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab", GeoIPHubTraffic.SessionId);
        }

        [Test]
        public void SimpleCallsAreForwarded()
        {
            GeoIPHubTraffic.Identify("user-42");
            Assert.AreEqual("user-42", bridge.LastAccountId);
            GeoIPHubTraffic.Identify(null);
            Assert.IsNull(bridge.LastAccountId);
            GeoIPHubTraffic.SetConsent(true);
            Assert.AreEqual(true, bridge.LastConsent);
            GeoIPHubTraffic.SetConsent(false);
            Assert.AreEqual(false, bridge.LastConsent);
            GeoIPHubTraffic.ShowBlockScreen();
            GeoIPHubTraffic.Stop();
            CollectionAssert.Contains(bridge.Calls, "showBlockScreen");
            CollectionAssert.Contains(bridge.Calls, "stop");
        }

        [Test]
        public void ModuleNamesUseTheWireNames()
        {
            var expected = new Dictionary<Module, string>
            {
                { Module.Scam, "scam" },
                { Module.Input, "input" },
                { Module.Motion, "motion" },
                { Module.NetworkProbes, "networkProbes" },
                { Module.Attestation, "attestation" },
                { Module.TouchBehaviour, "touchBehaviour" },
                { Module.AccessibilitySummary, "accessibilitySummary" },
                { Module.RemoteAccessQuery, "remoteAccessQuery" },
                { Module.HostLocation, "hostLocation" }
            };
            foreach (var pair in expected)
            {
                GeoIPHubTraffic.SetModuleEnabled(pair.Key, true);
                Assert.AreEqual(pair.Value, bridge.LastModule);
                Assert.IsTrue(bridge.LastModuleEnabled);
            }
            GeoIPHubTraffic.SetModuleEnabled(Module.TouchBehaviour, false);
            Assert.IsFalse(bridge.LastModuleEnabled);
        }

        [Test]
        public void LocationIsForwardedAsJson()
        {
            GeoIPHubTraffic.SetLocation(new HostLocation(52.52, 13.405, 12.5, 1795000000000L, true));
            var o = Json.ParseObject(bridge.LastLocation);
            Assert.AreEqual(52.52, (double)o["latitude"], 1e-9);
            Assert.AreEqual(13.405, (double)o["longitude"], 1e-9);
            Assert.AreEqual(12.5, (double)o["accuracy"], 1e-9);
            Assert.AreEqual(1795000000000L, o["timestampMs"]);
            Assert.AreEqual(true, o["mock"]);
            GeoIPHubTraffic.SetLocation(null);
            Assert.IsNull(bridge.LastLocation);
        }

        [Test]
        public void HeadersAreMapped()
        {
            bridge.HeadersJson = "{\"GeoIPHub-Token\":\"tok\",\"GeoIPHub-Proof\":\"proof\"}";
            IReadOnlyDictionary<string, string> h = GeoIPHubTraffic.Headers("https://api.example.com/v1/pay", "POST");
            CollectionAssert.Contains(bridge.Calls, "headers:POST https://api.example.com/v1/pay");
            Assert.AreEqual(2, h.Count);
            Assert.AreEqual("tok", h["GeoIPHub-Token"]);
            Assert.AreEqual("proof", h["GeoIPHub-Proof"]);
        }

        [Test]
        public void HeadersAreEmptyOnFailure()
        {
            bridge.HeadersJson = null;
            Assert.AreEqual(0, GeoIPHubTraffic.Headers("https://api.example.com/", "GET").Count);
            bridge.Throw = true;
            Assert.AreEqual(0, GeoIPHubTraffic.Headers("https://api.example.com/", "GET").Count);
        }

        [Test]
        public void LinkTokenIsDeliveredOnTheMainThreadQueue()
        {
            Task<string> task = GeoIPHubTraffic.LinkTokenAsync();
            bridge.PendingLink("lt_123");
            Assert.IsFalse(task.IsCompleted);
            main.Drain();
            Assert.AreEqual("lt_123", task.Result);
        }

        [Test]
        public void LinkTokenIsNullWhenTheBridgeThrows()
        {
            bridge.Throw = true;
            Task<string> task = GeoIPHubTraffic.LinkTokenAsync();
            main.Drain();
            Assert.IsTrue(task.IsCompleted);
            Assert.IsNull(task.Result);
        }

        [Test]
        public void AccountHashMatchesTheVectors()
        {
            Assert.AreEqual("prAMwGxhbpMjlNWbpj_F0a-EmBLIpgVuWUz66aSjgZ8",
                GeoIPHubTraffic.AccountHash("ak_test_abcdefghijklmnopqrstuvwx", "user-42"));
            Assert.AreEqual("XsnPTsMytjyrgPQs5UGenyYZjabFzdqf1ews_b8WUw4",
                GeoIPHubTraffic.AccountHash("ak_ABCDEFGHIJKLMNOPQRSTUVWX", "8f14e45f-ceea-467f-a0e6-5a7d7e2f9c01"));
        }

        [Test]
        public void AccountHashNeverThrowsOnNull()
        {
            Assert.DoesNotThrow(() => GeoIPHubTraffic.AccountHash(null, null));
            Assert.AreEqual(43, GeoIPHubTraffic.AccountHash(null, null).Length);
        }
    }
}
