#if UNITY_ANDROID
using System.IO;
using UnityEditor;
using UnityEditor.Android;
using UnityEditor.Build;
using UnityEditor.Build.Reporting;

namespace GeoIPHub.Traffic.EditorTools
{
    internal sealed class AndroidBuildSteps : IPreprocessBuildWithReport, IPostGenerateGradleAndroidProject
    {
        public int callbackOrder { get { return 100; } }

        public void OnPreprocessBuild(BuildReport report)
        {
            if (report.summary.platform != BuildTarget.Android) return;
            if ((int)PlayerSettings.Android.minSdkVersion < AndroidGradle.MinimumApiLevel)
            {
                throw new BuildFailedException("GeoIPHub Traffic needs Android Minimum API Level "
                    + AndroidGradle.MinimumApiLevel + " or higher (Player Settings > Android > Other Settings).");
            }
        }

        public void OnPostGenerateGradleAndroidProject(string path)
        {
            if (!HasBundledLibrary(path))
            {
                string gradle = Path.Combine(path, "build.gradle");
                if (File.Exists(gradle))
                {
                    string text = File.ReadAllText(gradle);
                    string updated = AndroidGradle.EnsureDependency(text);
                    if (updated != text) File.WriteAllText(gradle, updated);
                }
            }
            string proguard = Path.Combine(path, "proguard-unity.txt");
            string rules = File.Exists(proguard) ? File.ReadAllText(proguard) : string.Empty;
            string withKeep = AndroidGradle.EnsureKeepRule(rules);
            if (withKeep != rules) File.WriteAllText(proguard, withKeep);
        }

        static bool HasBundledLibrary(string path)
        {
            string libs = Path.Combine(path, "libs");
            if (!Directory.Exists(libs)) return false;
            foreach (string file in Directory.GetFiles(libs))
            {
                if (Path.GetFileName(file).IndexOf(AndroidGradle.Artifact, System.StringComparison.Ordinal) >= 0) return true;
            }
            return false;
        }
    }
}
#endif
