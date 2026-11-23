using System.Threading.Tasks;
using NUnit.Framework;

namespace GeoIPHub.Traffic.Tests
{
    public class UnsupportedPlatformTests
    {
        [SetUp]
        public void SetUp()
        {
            GeoIPHub.InstallForTests(new UnsupportedBridge(), new ImmediateDispatcher());
        }

        [TearDown]
        public void TearDown()
        {
            GeoIPHub.InstallForTests(null, null);
        }

        [Test]
        public void EveryCallIsANoOp()
        {
            Assert.DoesNotThrow(() =>
            {
                GeoIPHub.Start("ak_xxxxxxxxxxxxxxxxxxxxxxxx");
                GeoIPHub.Identify("user-42");
                GeoIPHub.SetConsent(true);
                GeoIPHub.SetModuleEnabled(Module.Motion, false);
                GeoIPHub.SetLocation(new HostLocation(1, 2));
                GeoIPHub.ShowBlockScreen();
                GeoIPHub.Stop();
            });
            Assert.IsNull(GeoIPHub.SessionId);
            Assert.AreEqual(0, GeoIPHub.Headers("https://api.example.com/", "GET").Count);
        }

        [Test]
        public void CheckReturnsAllowWithUnsupportedPlatform()
        {
            Task<CheckResult> task = GeoIPHub.CheckAsync("login");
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
            Decision d = GeoIPHub.Decision;
            Assert.AreEqual(DecisionState.Allow, d.State);
            Assert.IsTrue(d.FailOpen);
            Assert.AreEqual(ErrorCode.UnsupportedPlatform, d.Error.Code);
        }

        [Test]
        public void LinkTokenIsNull()
        {
            Task<string> task = GeoIPHub.LinkTokenAsync();
            Assert.IsTrue(task.IsCompleted);
            Assert.IsNull(task.Result);
        }

        [Test]
        public void WithoutAPlatformTheDefaultIsUnsupported()
        {
            GeoIPHub.InstallForTests(null, null);
            CheckResult r = GeoIPHub.CheckAsync("login").Result;
            Assert.AreEqual(ErrorCode.UnsupportedPlatform, r.Error.Code);
        }
    }
}
