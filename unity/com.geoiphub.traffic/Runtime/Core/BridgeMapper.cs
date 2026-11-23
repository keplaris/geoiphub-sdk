using System;
using System.Collections.Generic;
using System.Globalization;

namespace GeoIPHub.Traffic
{
    internal static class BridgeMapper
    {
        public static string OptionsToJson(GeoIPHubOptions options)
        {
            var o = options ?? new GeoIPHubOptions();
            var m = o.Modules ?? new Modules();
            var map = new Dictionary<string, object>
            {
                { "collection", Wire.Of(o.Collection) },
                { "consentRequired", o.ConsentRequired },
                { "childDirected", o.ChildDirected },
                { "monitorOnly", o.MonitorOnly },
                { "blockScreen", o.BlockScreen },
                { "modules", new Dictionary<string, object>
                    {
                        { "scam", m.Scam },
                        { "input", m.Input },
                        { "motion", m.Motion },
                        { "networkProbes", m.NetworkProbes },
                        { "attestation", m.Attestation },
                        { "touchBehaviour", m.TouchBehaviour },
                        { "accessibilitySummary", m.AccessibilitySummary },
                        { "remoteAccessQuery", m.RemoteAccessQuery },
                        { "hostLocation", m.HostLocation }
                    }
                },
                { "checkTimeoutMs", (long)o.CheckTimeoutMs },
                { "motionOnCheck", Wire.Of(o.MotionOnCheck) },
                { "logLevel", Wire.Of(o.LogLevel) }
            };
            if (o.BlockScreenText != null)
            {
                map["blockScreenText"] = new Dictionary<string, object>
                {
                    { "title", o.BlockScreenText.Title },
                    { "message", o.BlockScreenText.Message }
                };
            }
            if (o.Inline != null)
            {
                var hosts = new List<object>();
                foreach (string host in o.Inline.Hosts)
                {
                    if (host != null) hosts.Add(host);
                }
                map["inline"] = new Dictionary<string, object> { { "hosts", hosts } };
            }
            if (o.PlayCloudProjectNumber.HasValue) map["playCloudProjectNumber"] = o.PlayCloudProjectNumber.Value;
            if (o.Endpoint != null) map["endpoint"] = o.Endpoint;
            return Json.Write(map);
        }

        public static string LocationToJson(HostLocation location)
        {
            if (location == null) return null;
            var map = new Dictionary<string, object>
            {
                { "latitude", location.Latitude },
                { "longitude", location.Longitude },
                { "mock", location.Mock }
            };
            if (location.Accuracy.HasValue) map["accuracy"] = location.Accuracy.Value;
            if (location.TimestampMs.HasValue) map["timestampMs"] = location.TimestampMs.Value;
            return Json.Write(map);
        }

        public static SdkError Error(ErrorCode code, string message)
        {
            return new SdkError(code, message, false);
        }

        public static Decision FailOpenDecision(SdkError error)
        {
            return new Decision(DecisionState.Allow, false, null, Mode.Monitor, null, true, error);
        }

        public static CheckResult FailOpenCheck(SdkError error)
        {
            return new CheckResult(Action.Allow, null, null, Mode.Monitor, null, ScamRisk.None, "none",
                new string[0], null, null, null, true, error);
        }

        public static Decision DecisionFromJson(string json)
        {
            var map = Json.ParseObject(json);
            if (map == null) return FailOpenDecision(Error(ErrorCode.Internal, "Unreadable decision from the native SDK."));
            return DecisionFromMap(map);
        }

        public static Decision DecisionFromMap(Dictionary<string, object> map)
        {
            if (map == null) return FailOpenDecision(Error(ErrorCode.Internal, "Unreadable decision from the native SDK."));
            return new Decision(
                Wire.DecisionStateFrom(GetString(map, "state")),
                GetBool(map, "enforced"),
                Wire.ActionFrom(GetString(map, "decided")),
                Wire.ModeFrom(GetString(map, "mode")),
                Wire.VerdictFrom(GetString(map, "verdict")),
                GetBool(map, "failOpen"),
                ErrorFrom(Get(map, "error")));
        }

        public static CheckResult CheckResultFromJson(string json)
        {
            var map = Json.ParseObject(json);
            if (map == null) return FailOpenCheck(Error(ErrorCode.Internal, "Unreadable check result from the native SDK."));
            return CheckResultFromMap(map);
        }

        public static CheckResult CheckResultFromMap(Dictionary<string, object> map)
        {
            if (map == null) return FailOpenCheck(Error(ErrorCode.Internal, "Unreadable check result from the native SDK."));
            var reasons = new List<string>();
            var list = Get(map, "reasons") as List<object>;
            if (list != null)
            {
                foreach (object item in list)
                {
                    string s = item as string;
                    if (s != null) reasons.Add(s);
                }
            }
            long? score = GetLong(map, "score");
            return new CheckResult(
                Wire.ActionFrom(GetString(map, "action")) ?? Action.Allow,
                Wire.ActionFrom(GetString(map, "decided")),
                Wire.VerdictFrom(GetString(map, "verdict")),
                Wire.ModeFrom(GetString(map, "mode")),
                score.HasValue ? (int?)(int)score.Value : null,
                Wire.ScamRiskFrom(GetString(map, "scamRisk")),
                GetString(map, "agent") ?? "none",
                reasons,
                GetString(map, "token"),
                GetLong(map, "tokenExpiresAtMs"),
                GetString(map, "sessionId"),
                GetBool(map, "failOpen"),
                ErrorFrom(Get(map, "error")));
        }

        public static SdkError ErrorFromJson(string json)
        {
            return ErrorFrom(Json.ParseObject(json));
        }

        public static SdkError ErrorFrom(object value)
        {
            var map = value as Dictionary<string, object>;
            if (map == null) return null;
            return new SdkError(
                Wire.ErrorCodeFrom(GetString(map, "code")),
                GetString(map, "message") ?? string.Empty,
                GetBool(map, "retryable"));
        }

        public static IReadOnlyDictionary<string, string> HeadersFromJson(string json)
        {
            var result = new Dictionary<string, string>();
            var map = Json.ParseObject(json);
            if (map == null) return result;
            foreach (var pair in map)
            {
                string s = pair.Value as string;
                if (s != null) result[pair.Key] = s;
            }
            return result;
        }

        public static string SessionIdFromJson(string json)
        {
            var map = Json.ParseObject(json);
            return map == null ? null : GetString(map, "sessionId");
        }

        static object Get(Dictionary<string, object> map, string key)
        {
            object value;
            return map != null && map.TryGetValue(key, out value) ? value : null;
        }

        static string GetString(Dictionary<string, object> map, string key)
        {
            return Get(map, key) as string;
        }

        static bool GetBool(Dictionary<string, object> map, string key)
        {
            object value = Get(map, key);
            return value is bool && (bool)value;
        }

        static long? GetLong(Dictionary<string, object> map, string key)
        {
            object value = Get(map, key);
            if (value is long) return (long)value;
            if (value is double)
            {
                double d = (double)value;
                if (double.IsNaN(d) || double.IsInfinity(d)) return null;
                return Convert.ToInt64(Math.Round(d), CultureInfo.InvariantCulture);
            }
            return null;
        }
    }
}
