#if UNITY_IOS
using System;
using System.IO;
using UnityEditor;
using UnityEditor.Callbacks;
using UnityEditor.iOS.Xcode;
using UnityEngine;

namespace GeoIPHub.Traffic.EditorTools
{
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
