using System;

namespace GeoIPHub.Traffic.EditorTools
{
    internal static class AndroidGradle
    {
        internal const string Group = "com.geoiphub";
        internal const string Artifact = "traffic-android";
        internal const string Coordinate = Group + ":" + Artifact + ":" + GeoIPHubTraffic.Version;
        internal const string KeepRule = "-keep class com.geoiphub.traffic.unity.** { *; }";
        internal const int MinimumApiLevel = 23;

        internal static bool DeclaresDependency(string buildGradle)
        {
            return buildGradle != null && buildGradle.IndexOf(Group + ":" + Artifact, StringComparison.Ordinal) >= 0;
        }

        internal static string EnsureDependency(string buildGradle)
        {
            string text = buildGradle ?? string.Empty;
            if (DeclaresDependency(text)) return text;
            string line = "    implementation '" + Coordinate + "'\n";
            int block = FindTopLevelDependencies(text);
            if (block >= 0)
            {
                int lineEnd = text.IndexOf('\n', block);
                if (lineEnd < 0) return text + "\n" + line + "}\n";
                return text.Insert(lineEnd + 1, line);
            }
            string separator = text.Length == 0 || text.EndsWith("\n", StringComparison.Ordinal) ? string.Empty : "\n";
            return text + separator + "\ndependencies {\n" + line + "}\n";
        }

        internal static string EnsureKeepRule(string proguard)
        {
            string text = proguard ?? string.Empty;
            if (text.IndexOf(KeepRule, StringComparison.Ordinal) >= 0) return text;
            string separator = text.Length == 0 || text.EndsWith("\n", StringComparison.Ordinal) ? string.Empty : "\n";
            return text + separator + KeepRule + "\n";
        }

        static int FindTopLevelDependencies(string text)
        {
            int depth = 0;
            for (int i = 0; i < text.Length; i++)
            {
                char c = text[i];
                if (c == '{') depth++;
                else if (c == '}') depth--;
                else if (depth == 0 && c == 'd' && (i == 0 || text[i - 1] == '\n' || char.IsWhiteSpace(text[i - 1]))
                    && string.CompareOrdinal(text, i, "dependencies", 0, 12) == 0)
                {
                    int j = i + 12;
                    while (j < text.Length && (text[j] == ' ' || text[j] == '\t')) j++;
                    if (j < text.Length && text[j] == '{') return j;
                }
            }
            return -1;
        }
    }
}
