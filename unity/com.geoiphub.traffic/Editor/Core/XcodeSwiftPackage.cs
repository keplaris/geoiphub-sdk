using System;
using System.Globalization;
using System.Text.RegularExpressions;

namespace GeoIPHub.Traffic.EditorTools
{
    internal static class XcodeSwiftPackage
    {
        internal const string Repository = "https://github.com/keplaris/geoiphub-sdk.git";
        internal const string PackageVersion = GeoIPHubTraffic.Version;
        internal const string Product = "GeoIPHubTraffic";
        internal const int MinimumObjectVersion = 54;
        internal static readonly System.Version MinimumIos = new System.Version(15, 0);

        internal static string AddPackage(string project, string projectGuid, string targetGuid, string frameworksPhaseGuid, Func<string> newGuid)
        {
            return AddPackage(project, projectGuid, targetGuid, frameworksPhaseGuid, Repository, PackageVersion, Product, newGuid);
        }

        internal static string AddPackage(string project, string projectGuid, string targetGuid, string frameworksPhaseGuid,
            string repository, string version, string product, Func<string> newGuid)
        {
            if (project == null) throw new ArgumentNullException("project");
            if (project.Contains("repositoryURL = \"" + repository + "\";")) return project;

            string name = PackageName(repository);
            string referenceId = newGuid();
            string dependencyId = newGuid();
            string buildFileId = newGuid();

            string text = project.Replace("\r\n", "\n");
            text = EnsureObjectVersion(text);
            text = AddToList(text, frameworksPhaseGuid, "files", buildFileId + " /* " + product + " in Frameworks */");
            text = AddToList(text, targetGuid, "packageProductDependencies", dependencyId + " /* " + product + " */");
            text = AddToList(text, projectGuid, "packageReferences", referenceId + " /* XCRemoteSwiftPackageReference \"" + name + "\" */");

            string buildFile = "\t\t" + buildFileId + " /* " + product + " in Frameworks */ = {isa = PBXBuildFile; productRef = "
                + dependencyId + " /* " + product + " */; };\n";
            text = AddToSection(text, "PBXBuildFile", buildFile);

            string reference = "\t\t" + referenceId + " /* XCRemoteSwiftPackageReference \"" + name + "\" */ = {\n"
                + "\t\t\tisa = XCRemoteSwiftPackageReference;\n"
                + "\t\t\trepositoryURL = \"" + repository + "\";\n"
                + "\t\t\trequirement = {\n"
                + "\t\t\t\tkind = exactVersion;\n"
                + "\t\t\t\tversion = " + version + ";\n"
                + "\t\t\t};\n"
                + "\t\t};\n";
            text = AddToSection(text, "XCRemoteSwiftPackageReference", reference);

            string dependency = "\t\t" + dependencyId + " /* " + product + " */ = {\n"
                + "\t\t\tisa = XCSwiftPackageProductDependency;\n"
                + "\t\t\tpackage = " + referenceId + " /* XCRemoteSwiftPackageReference \"" + name + "\" */;\n"
                + "\t\t\tproductName = " + product + ";\n"
                + "\t\t};\n";
            text = AddToSection(text, "XCSwiftPackageProductDependency", dependency);
            return text;
        }

        internal static string PackageName(string repository)
        {
            string trimmed = repository.TrimEnd('/');
            int slash = trimmed.LastIndexOf('/');
            string last = slash >= 0 ? trimmed.Substring(slash + 1) : trimmed;
            return last.EndsWith(".git", StringComparison.Ordinal) ? last.Substring(0, last.Length - 4) : last;
        }

        static string EnsureObjectVersion(string text)
        {
            return Regex.Replace(text, @"objectVersion = (\d+);", m =>
            {
                int current = int.Parse(m.Groups[1].Value, CultureInfo.InvariantCulture);
                return current >= MinimumObjectVersion ? m.Value : "objectVersion = " + MinimumObjectVersion.ToString(CultureInfo.InvariantCulture) + ";";
            });
        }

        static string AddToSection(string text, string isa, string entry)
        {
            string end = "/* End " + isa + " section */";
            int endIndex = text.IndexOf(end, StringComparison.Ordinal);
            if (endIndex >= 0) return text.Insert(endIndex, entry);

            string section = "\n/* Begin " + isa + " section */\n" + entry + end + "\n";
            int root = text.IndexOf("\trootObject = ", StringComparison.Ordinal);
            if (root < 0) throw new InvalidOperationException("The Xcode project has no rootObject.");
            int objectsEnd = text.LastIndexOf("\n\t};", root, StringComparison.Ordinal);
            if (objectsEnd < 0) throw new InvalidOperationException("The Xcode project has no objects list.");
            return text.Insert(objectsEnd, section);
        }

        static string AddToList(string text, string objectGuid, string key, string entry)
        {
            int start = FindObject(text, objectGuid);
            int end = text.IndexOf("\n\t\t};", start, StringComparison.Ordinal);
            if (end < 0) throw new InvalidOperationException("Object " + objectGuid + " is not closed.");

            string listStart = "\n\t\t\t" + key + " = (";
            int list = text.IndexOf(listStart, start, end - start, StringComparison.Ordinal);
            if (list >= 0)
            {
                int insertAt = list + listStart.Length;
                return text.Insert(insertAt, "\n\t\t\t\t" + entry + ",");
            }

            int isa = text.IndexOf("isa = ", start, end - start, StringComparison.Ordinal);
            if (isa < 0) throw new InvalidOperationException("Object " + objectGuid + " has no isa.");
            int lineEnd = text.IndexOf('\n', isa);
            return text.Insert(lineEnd + 1, "\t\t\t" + key + " = (\n\t\t\t\t" + entry + ",\n\t\t\t);\n");
        }

        static int FindObject(string text, string objectGuid)
        {
            if (string.IsNullOrEmpty(objectGuid)) throw new InvalidOperationException("Missing Xcode object id.");
            string marker = "\n\t\t" + objectGuid + " ";
            int index = 0;
            while (true)
            {
                index = text.IndexOf(marker, index, StringComparison.Ordinal);
                if (index < 0) throw new InvalidOperationException("Object " + objectGuid + " not found in the Xcode project.");
                int lineEnd = text.IndexOf('\n', index + 1);
                string line = lineEnd < 0 ? text.Substring(index) : text.Substring(index, lineEnd - index);
                if (line.TrimEnd().EndsWith("= {", StringComparison.Ordinal)) return index;
                index += marker.Length;
            }
        }
    }
}
