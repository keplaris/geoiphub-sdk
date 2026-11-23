#if UNITY_IOS
using System;
using System.IO;
using UnityEditor;
using UnityEditor.Build;
using UnityEditor.Build.Reporting;
using UnityEditor.Callbacks;
using UnityEditor.iOS.Xcode;
using UnityEngine;

namespace GeoIPHub.Traffic.EditorTools
{
    internal sealed class IosPreBuild : IPreprocessBuildWithReport
    {
        public int callbackOrder { get { return 100; } }

        public void OnPreprocessBuild(BuildReport report)
        {
            if (report.summary.platform != BuildTarget.iOS) return;
            Version target;
            if (Version.TryParse(PlayerSettings.iOS.targetOSVersionString, out target) && target < XcodeSwiftPackage.MinimumIos)
            {
                throw new BuildFailedException("GeoIPHub Traffic needs iOS " + XcodeSwiftPackage.MinimumIos
                    + " or later (Player Settings > iOS > Other Settings > Target minimum iOS Version).");
            }
        }
    }

    internal static class IosPostBuild
    {
        [PostProcessBuild(100)]
        static void OnPostProcessBuild(BuildTarget target, string path)
        {
            if (target != BuildTarget.iOS) return;
            string projectPath = PBXProject.GetPBXProjectPath(path);
            try
            {
                var project = new PBXProject();
                project.ReadFromFile(projectPath);
                string framework = project.GetUnityFrameworkTargetGuid();
                if (string.IsNullOrEmpty(project.GetBuildPropertyForAnyConfig(framework, "SWIFT_VERSION")))
                    project.SetBuildProperty(framework, "SWIFT_VERSION", "5.0");
                string phase = project.GetFrameworksBuildPhaseByTarget(framework);
                string text = project.WriteToString();
                string updated = XcodeSwiftPackage.AddPackage(text, project.ProjectGuid(), framework, phase, PBXProject.GenerateGuid);
                File.WriteAllText(projectPath, updated);
            }
            catch (Exception e)
            {
                Debug.LogError("GeoIPHub Traffic: could not add the " + XcodeSwiftPackage.Product + " Swift package ("
                    + XcodeSwiftPackage.Repository + ", exact " + XcodeSwiftPackage.PackageVersion
                    + ") to the UnityFramework target. Add it in Xcode by hand. " + e.Message);
            }
        }
    }
}
#endif
