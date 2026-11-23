using NUnit.Framework;

namespace GeoIPHub.Traffic.Tests
{
    public class EventTests
    {
        FakeBridge bridge;
        QueueDispatcher main;

        [SetUp]
        public void SetUp()
        {
            bridge = new FakeBridge();
            main = new QueueDispatcher();
            GeoIPHubTraffic.InstallForTests(bridge, main);
            GeoIPHubTraffic.Start("ak_xxxxxxxxxxxxxxxxxxxxxxxx");
            main.Drain();
        }

        [TearDown]
        public void TearDown()
        {
            GeoIPHubTraffic.InstallForTests(null, null);
        }

        [Test]
        public void SessionStartedIsRaised()
        {
            string id = null;
            GeoIPHubTraffic.SessionStarted += s => id = s;
            bridge.Emit("sessionStarted", "{\"sessionId\":\"6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab\"}");
            Assert.IsNull(id);
            main.Drain();
            Assert.AreEqual("6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab", id);
        }

        [Test]
        public void DecisionChangedReplaysTheCurrentValueOnce()
        {
            int calls = 0;
            Decision last = null;
            GeoIPHubTraffic.DecisionChanged += d =>
            {
                calls++;
                last = d;
            };
            main.Drain();
            Assert.AreEqual(1, calls);
            Assert.AreEqual(DecisionState.Pending, last.State);
            bridge.Emit("decision", Samples.BlockedDecision);
            main.Drain();
            Assert.AreEqual(2, calls);
            Assert.AreEqual(DecisionState.Block, last.State);
            Assert.IsTrue(last.Enforced);
        }

        [Test]
        public void DecisionChangedDoesNotReplayBeforeStart()
        {
            GeoIPHubTraffic.InstallForTests(bridge, main);
            int calls = 0;
            GeoIPHubTraffic.DecisionChanged += d => calls++;
            main.Drain();
            Assert.AreEqual(0, calls);
        }

        [Test]
        public void RemovedDecisionListenerIsNotCalled()
        {
            int calls = 0;
            System.Action<Decision> listener = d => calls++;
            GeoIPHubTraffic.DecisionChanged += listener;
            main.Drain();
            GeoIPHubTraffic.DecisionChanged -= listener;
            bridge.Emit("decision", Samples.BlockedDecision);
            main.Drain();
            Assert.AreEqual(1, calls);
        }

        [Test]
        public void BlockedIsRaised()
        {
            Decision got = null;
            GeoIPHubTraffic.Blocked += d => got = d;
            bridge.Emit("blocked", Samples.BlockedDecision);
            main.Drain();
            Assert.AreEqual(DecisionState.Block, got.State);
            Assert.AreEqual(Verdict.Block, got.Verdict);
        }

        [Test]
        public void CheckCompletedIsRaised()
        {
            CheckResult got = null;
            GeoIPHubTraffic.CheckCompleted += r => got = r;
            bridge.Emit("checkCompleted", Samples.MonitorCheck);
            main.Drain();
            Assert.AreEqual(81, got.Score);
            Assert.AreEqual(Action.Block, got.Decided);
        }

        [Test]
        public void ErrorIsRaisedWithEveryCode()
        {
            string[] wire =
            {
                "not_started", "invalid_argument", "consent_required", "disabled", "bad_key", "offline",
                "timeout", "network", "rate_limited", "check_limit", "unavailable", "protocol",
                "unsupported_platform", "internal"
            };
            ErrorCode[] codes =
            {
                ErrorCode.NotStarted, ErrorCode.InvalidArgument, ErrorCode.ConsentRequired, ErrorCode.Disabled,
                ErrorCode.BadKey, ErrorCode.Offline, ErrorCode.Timeout, ErrorCode.Network, ErrorCode.RateLimited,
                ErrorCode.CheckLimit, ErrorCode.Unavailable, ErrorCode.Protocol, ErrorCode.UnsupportedPlatform,
                ErrorCode.Internal
            };
            SdkError got = null;
            GeoIPHubTraffic.Error += e => got = e;
            for (int i = 0; i < wire.Length; i++)
            {
                bridge.Emit("error", "{\"code\":\"" + wire[i] + "\",\"message\":\"m\",\"retryable\":true}");
                main.Drain();
                Assert.AreEqual(codes[i], got.Code);
                Assert.IsTrue(got.Retryable);
                Assert.AreEqual("m", got.Message);
            }
        }

        [Test]
        public void UnknownAndBrokenEventsAreIgnored()
        {
            bool raised = false;
            GeoIPHubTraffic.SessionStarted += s => raised = true;
            GeoIPHubTraffic.Error += e => raised = true;
            bridge.Emit("somethingNew", "{}");
            bridge.Emit("sessionStarted", "{}");
            bridge.Emit("error", "broken");
            main.Drain();
            Assert.IsFalse(raised);
        }
    }
}
