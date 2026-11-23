using System.Threading.Tasks;
using NUnit.Framework;

namespace GeoIPHub.Traffic.Tests
{
    public class UnsupportedPlatformTests
    {
        [SetUp]
        public void SetUp()
        {
            GeoIPHubTraffic.InstallForTests(new UnsupportedBridge(), new ImmediateDispatcher());
        }

        [TearDown]
        public void TearDown()
        {
            GeoIPHubTraffic.InstallForTests(null, null);
        }

        [Test]
        public void EveryCallIsANoOp()
        {
            Assert.DoesNotThrow(() =>
            {
                GeoIPHubTraffic.Start("ak_xxxxxxxxxxxxxxxxxxxxxxxx");
                GeoIPHubTraffic.Identify("user-42");
                GeoIPHubTraffic.SetConsent(true);
                GeoIPHubTraffic.SetModuleEnabled(Module.Motion, false);
                GeoIPHubTraffic.SetLocation(new HostLocation(1, 2));
                GeoIPHubTraffic.ShowBlockScreen();
                GeoIPHubTraffic.Stop();
            });
            Assert.IsNull(GeoIPHubTraffic.SessionId);
            Assert.AreEqual(0, GeoIPHubTraffic.Headers("https://api.example.com/", "GET").Count);
        }

        [Test]
        public void CheckReturnsAllowWithUnsupportedPlatform()
        {
            Task<CheckResult> task = GeoIPHubTraffic.CheckAsync("login");
            Assert.IsTrue(task.IsCompleted);
            CheckResult r = task.Result;
            Assert.AreEqual(Action.Allow, r.Action);
            Assert.IsTrue(r.FailOpen);
            Assert.IsNull(r.Token);
            Assert.AreEqual(ErrorCode.UnsupportedPlatform, r.Error.Code);
            Assert.IsFalse(r.Error.Retryable);
        }

        [Test]
        public void DecisionIsAllowWithUnsupportedPlatform()
        {
            Decision d = GeoIPHubTraffic.Decision;
            Assert.AreEqual(DecisionState.Allow, d.State);
            Assert.IsTrue(d.FailOpen);
            Assert.AreEqual(ErrorCode.UnsupportedPlatform, d.Error.Code);
        }

        [Test]
        public void LinkTokenIsNull()
        {
            Task<string> task = GeoIPHubTraffic.LinkTokenAsync();
            Assert.IsTrue(task.IsCompleted);
            Assert.IsNull(task.Result);
        }

        [Test]
        public void WithoutAPlatformTheDefaultIsUnsupported()
        {
            GeoIPHubTraffic.InstallForTests(null, null);
            CheckResult r = GeoIPHubTraffic.CheckAsync("login").Result;
            Assert.AreEqual(ErrorCode.UnsupportedPlatform, r.Error.Code);
        }
    }
}
