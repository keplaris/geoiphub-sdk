using System;
using System.IO;
using NUnit.Framework;

namespace GeoIPHub.Traffic.Tests
{
    public class PackageFileTests
    {
        static string PackageRoot()
        {
            var dir = new DirectoryInfo(AppContext.BaseDirectory);
            while (dir != null)
            {
                string candidate = Path.Combine(dir.FullName, "com.geoiphub.traffic");
                if (File.Exists(Path.Combine(candidate, "package.json"))) return candidate;
                dir = dir.Parent;
            }
            throw new InvalidOperationException("Package folder not found.");
        }

        static string Read(string relative)
        {
            return File.ReadAllText(Path.Combine(PackageRoot(), relative));
        }

        [Test]
        public void ManifestVersionMatchesTheCode()
        {
            var manifest = Json.ParseObject(Read("package.json"));
            Assert.AreEqual("com.geoiphub.traffic", manifest["name"]);
            Assert.AreEqual(GeoIPHubTraffic.Version, manifest["version"]);
            Assert.AreEqual("2022.3", manifest["unity"]);
        }

        [Test]
        public void NativePinsMatchTheCode()
        {
            StringAssert.Contains("spec=\"com.geoiphub:traffic-android:" + GeoIPHubTraffic.Version + "\"", Read("Editor/GeoIPHubTrafficDependencies.xml"));
            Assert.AreEqual("com.geoiphub:traffic-android:" + GeoIPHubTraffic.Version, EditorTools.AndroidGradle.Coordinate);
            Assert.AreEqual(GeoIPHubTraffic.Version, EditorTools.XcodeSwiftPackage.PackageVersion);
        }

        [Test]
        public void ShimExportsEveryImportedSymbol()
        {
            string bridge = Read("Runtime/Unity/IosNativeBridge.cs");
            string shim = Read("Plugins/iOS/GHTrafficUnity.swift");
            int index = 0;
            int found = 0;
            const string marker = "static extern ";
            while ((index = bridge.IndexOf(marker, index, StringComparison.Ordinal)) >= 0)
            {
                int nameStart = bridge.IndexOf(' ', index + marker.Length) + 1;
                int nameEnd = bridge.IndexOf('(', nameStart);
                string name = bridge.Substring(nameStart, nameEnd - nameStart);
                StringAssert.Contains("@_cdecl(\"" + name + "\")", shim);
                found++;
                index = nameEnd;
            }
            Assert.AreEqual(14, found);
        }

        [Test]
        public void AndroidBridgeExposesEveryCalledMethod()
        {
            string bridge = Read("Runtime/Unity/AndroidNativeBridge.cs");
            string java = Read("Plugins/Android/GHTrafficUnityBridge.java");
            string[] methods =
            {
                "setEventCallback", "setWrapper", "start", "stop", "decision", "sessionId", "check", "identify",
                "setConsent", "setModuleEnabled", "setLocation", "headers", "linkToken", "showBlockScreen"
            };
            foreach (string method in methods)
            {
                StringAssert.Contains("\"" + method + "\"", bridge);
                StringAssert.Contains("public static ", java);
                StringAssert.IsMatch(@"public static \w+ " + method + @"\(", java);
            }
        }
    }
}
