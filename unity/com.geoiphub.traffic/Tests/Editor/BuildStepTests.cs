using System;
using NUnit.Framework;
using GeoIPHub.Traffic.EditorTools;

namespace GeoIPHub.Traffic.Tests
{
    public class BuildStepTests
    {
        const string Project =
            "// !$*UTF8*$!\n" +
            "{\n" +
            "\tarchiveVersion = 1;\n" +
            "\tclasses = {\n" +
            "\t};\n" +
            "\tobjectVersion = 46;\n" +
            "\tobjects = {\n" +
            "\n" +
            "/* Begin PBXBuildFile section */\n" +
            "\t\tAAAA00000000000000000001 /* main.mm in Sources */ = {isa = PBXBuildFile; fileRef = AAAA00000000000000000002 /* main.mm */; };\n" +
            "/* End PBXBuildFile section */\n" +
            "\n" +
            "/* Begin PBXFrameworksBuildPhase section */\n" +
            "\t\tFFFF00000000000000000001 /* Frameworks */ = {\n" +
            "\t\t\tisa = PBXFrameworksBuildPhase;\n" +
            "\t\t\tbuildActionMask = 2147483647;\n" +
            "\t\t\tfiles = (\n" +
            "\t\t\t\tAAAA00000000000000000003 /* Foundation.framework in Frameworks */,\n" +
            "\t\t\t);\n" +
            "\t\t\trunOnlyForDeploymentPostprocessing = 0;\n" +
            "\t\t};\n" +
            "/* End PBXFrameworksBuildPhase section */\n" +
            "\n" +
            "/* Begin PBXNativeTarget section */\n" +
            "\t\tTTTT00000000000000000001 /* UnityFramework */ = {\n" +
            "\t\t\tisa = PBXNativeTarget;\n" +
            "\t\t\tbuildPhases = (\n" +
            "\t\t\t\tFFFF00000000000000000001 /* Frameworks */,\n" +
            "\t\t\t);\n" +
            "\t\t\tname = UnityFramework;\n" +
            "\t\t};\n" +
            "/* End PBXNativeTarget section */\n" +
            "\n" +
            "/* Begin PBXProject section */\n" +
            "\t\tPPPP00000000000000000001 /* Project object */ = {\n" +
            "\t\t\tisa = PBXProject;\n" +
            "\t\t\tattributes = {\n" +
            "\t\t\t\tTargetAttributes = {\n" +
            "\t\t\t\t\tTTTT00000000000000000001 = {\n" +
            "\t\t\t\t\t\tProvisioningStyle = Automatic;\n" +
            "\t\t\t\t\t};\n" +
            "\t\t\t\t};\n" +
            "\t\t\t};\n" +
            "\t\t\ttargets = (\n" +
            "\t\t\t\tTTTT00000000000000000001 /* UnityFramework */,\n" +
            "\t\t\t);\n" +
            "\t\t};\n" +
            "/* End PBXProject section */\n" +
            "\t};\n" +
            "\trootObject = PPPP00000000000000000001 /* Project object */;\n" +
            "}\n";

        static Func<string> Ids()
        {
            int n = 0;
            return () => "1D" + (++n).ToString("D22");
        }

        static string Inject(string project)
        {
            return XcodeSwiftPackage.AddPackage(project, "PPPP00000000000000000001", "TTTT00000000000000000001", "FFFF00000000000000000001", Ids());
        }

        [Test]
        public void AddsTheSwiftPackageToTheFrameworkTarget()
        {
            string text = Inject(Project);
            string reference = "1D0000000000000000000001";
            string dependency = "1D0000000000000000000002";
            string buildFile = "1D0000000000000000000003";
            StringAssert.Contains("objectVersion = 54;", text);
            StringAssert.Contains("\t\t\tpackageReferences = (\n\t\t\t\t" + reference + " /* XCRemoteSwiftPackageReference \"geoiphub-sdk\" */,\n\t\t\t);\n", text);
            StringAssert.Contains("\t\t\tpackageProductDependencies = (\n\t\t\t\t" + dependency + " /* GeoIPHubTraffic */,\n\t\t\t);\n", text);
            StringAssert.Contains("\t\t\tfiles = (\n\t\t\t\t" + buildFile + " /* GeoIPHubTraffic in Frameworks */,\n\t\t\t\tAAAA00000000000000000003", text);
            StringAssert.Contains(buildFile + " /* GeoIPHubTraffic in Frameworks */ = {isa = PBXBuildFile; productRef = " + dependency + " /* GeoIPHubTraffic */; };\n/* End PBXBuildFile section */", text);
            StringAssert.Contains("repositoryURL = \"https://github.com/keplaris/geoiphub-sdk.git\";", text);
            StringAssert.Contains("kind = exactVersion;\n\t\t\t\tversion = 0.9.0;", text);
            StringAssert.Contains("isa = XCSwiftPackageProductDependency;\n\t\t\tpackage = " + reference, text);
            StringAssert.Contains("productName = GeoIPHubTraffic;", text);
            StringAssert.Contains("/* End XCSwiftPackageProductDependency section */\n\n\t};\n\trootObject", text);
            Assert.AreEqual(1, Count(text, "packageProductDependencies = ("));
        }

        [Test]
        public void IsIdempotent()
        {
            string once = Inject(Project);
            Assert.AreEqual(once, Inject(once));
        }

        [Test]
        public void ExtendsExistingPackageLists()
        {
            string withPackages = Inject(Project).Replace("https://github.com/keplaris/geoiphub-sdk.git", "https://example.com/other.git");
            int n = 0;
            string text = XcodeSwiftPackage.AddPackage(withPackages, "PPPP00000000000000000001", "TTTT00000000000000000001", "FFFF00000000000000000001", () => "2E" + (++n).ToString("D22"));
            Assert.AreEqual(1, Count(text, "packageReferences = ("));
            Assert.AreEqual(1, Count(text, "/* Begin XCRemoteSwiftPackageReference section */"));
            Assert.AreEqual(2, Count(text, "isa = XCRemoteSwiftPackageReference;"));
        }

        [Test]
        public void KeepsNewerObjectVersions()
        {
            string text = Inject(Project.Replace("objectVersion = 46;", "objectVersion = 77;"));
            StringAssert.Contains("objectVersion = 77;", text);
        }

        [Test]
        public void FailsLoudlyWhenTheTargetIsMissing()
        {
            Assert.Throws<InvalidOperationException>(() =>
                XcodeSwiftPackage.AddPackage(Project, "PPPP00000000000000000001", "XXXX00000000000000000001", "FFFF00000000000000000001", Ids()));
        }

        [Test]
        public void PackageNameComesFromTheRepository()
        {
            Assert.AreEqual("geoiphub-sdk", XcodeSwiftPackage.PackageName("https://github.com/keplaris/geoiphub-sdk.git"));
            Assert.AreEqual("geoiphub-sdk", XcodeSwiftPackage.PackageName("https://github.com/keplaris/geoiphub-sdk/"));
        }

        [Test]
        public void GradleDependencyIsAddedOnce()
        {
            string gradle = "apply plugin: 'com.android.library'\n\ndependencies {\n    implementation fileTree(dir: 'libs', include: ['*.jar'])\n}\n\nandroid {\n    defaultConfig {\n    }\n}\n";
            string updated = AndroidGradle.EnsureDependency(gradle);
            StringAssert.Contains("dependencies {\n    implementation 'com.geoiphub:traffic-android:0.9.0'\n    implementation fileTree", updated);
            Assert.AreEqual(updated, AndroidGradle.EnsureDependency(updated));
        }

        [Test]
        public void GradleDependencyBlockIsCreatedWhenMissing()
        {
            string updated = AndroidGradle.EnsureDependency("android {\n    dependencies {\n    }\n}");
            StringAssert.EndsWith("}\n\ndependencies {\n    implementation 'com.geoiphub:traffic-android:0.9.0'\n}\n", updated);
        }

        [Test]
        public void GradleDependencyIsNotDuplicatedWhenDeclaredElsewhere()
        {
            string gradle = "dependencies {\n    implementation 'com.geoiphub:traffic-android:0.9.0'\n}\n";
            Assert.AreEqual(gradle, AndroidGradle.EnsureDependency(gradle));
        }

        [Test]
        public void KeepRuleIsAddedOnce()
        {
            string rules = AndroidGradle.EnsureKeepRule("-keep class bitter.jnibridge.* { *; }");
            StringAssert.EndsWith("\n-keep class com.geoiphub.traffic.unity.** { *; }\n", rules);
            Assert.AreEqual(rules, AndroidGradle.EnsureKeepRule(rules));
        }

        static int Count(string text, string value)
        {
            int count = 0;
            int index = 0;
            while ((index = text.IndexOf(value, index, StringComparison.Ordinal)) >= 0)
            {
                count++;
                index += value.Length;
            }
            return count;
        }
    }
}
