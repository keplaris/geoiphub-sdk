namespace GeoIPHub.Traffic
{
    public enum Collection { Full, Strict }

    public enum LogLevel { None, Error, Warn, Info, Debug }

    public enum MotionOnCheck { Sensitive, Always, Never }

    public enum Action { Allow, Block }

    public enum DecisionState { Pending, Allow, Block }

    public enum Verdict { Allow, Challenge, Block }

    public enum Mode { Monitor, Enforce }

    public enum ScamRisk { None, Elevated, High }

    public enum Module
    {
        Scam,
        Input,
        Motion,
        NetworkProbes,
        Attestation,
        TouchBehaviour,
        AccessibilitySummary,
        RemoteAccessQuery,
        HostLocation
    }

    public enum ErrorCode
    {
        NotStarted,
        InvalidArgument,
        ConsentRequired,
        Disabled,
        BadKey,
        Offline,
        Timeout,
        Network,
        RateLimited,
        CheckLimit,
        Unavailable,
        Protocol,
        UnsupportedPlatform,
        Internal
    }

    internal static class Wire
    {
        static readonly string[] ModuleNames =
        {
            "scam", "input", "motion", "networkProbes", "attestation",
            "touchBehaviour", "accessibilitySummary", "remoteAccessQuery", "hostLocation"
        };

        static readonly string[] ErrorCodeNames =
        {
            "not_started", "invalid_argument", "consent_required", "disabled", "bad_key", "offline",
            "timeout", "network", "rate_limited", "check_limit", "unavailable", "protocol",
            "unsupported_platform", "internal"
        };

        static readonly string[] LogLevelNames = { "none", "error", "warn", "info", "debug" };

        static readonly string[] MotionOnCheckNames = { "sensitive", "always", "never" };

        public static string Of(Module module)
        {
            int i = (int)module;
            return i >= 0 && i < ModuleNames.Length ? ModuleNames[i] : "scam";
        }

        public static string Of(ErrorCode code)
        {
            int i = (int)code;
            return i >= 0 && i < ErrorCodeNames.Length ? ErrorCodeNames[i] : "internal";
        }

        public static string Of(LogLevel level)
        {
            int i = (int)level;
            return i >= 0 && i < LogLevelNames.Length ? LogLevelNames[i] : "warn";
        }

        public static string Of(MotionOnCheck motionOnCheck)
        {
            int i = (int)motionOnCheck;
            return i >= 0 && i < MotionOnCheckNames.Length ? MotionOnCheckNames[i] : "sensitive";
        }

        public static string Of(Collection collection)
        {
            return collection == Collection.Strict ? "strict" : "full";
        }

        public static ErrorCode ErrorCodeFrom(string value)
        {
            int i = System.Array.IndexOf(ErrorCodeNames, value);
            return i >= 0 ? (ErrorCode)i : ErrorCode.Internal;
        }

        public static Action? ActionFrom(string value)
        {
            if (value == "allow") return Action.Allow;
            if (value == "block") return Action.Block;
            return null;
        }

        public static DecisionState DecisionStateFrom(string value)
        {
            if (value == "pending") return DecisionState.Pending;
            if (value == "block") return DecisionState.Block;
            return DecisionState.Allow;
        }

        public static Verdict? VerdictFrom(string value)
        {
            if (value == "allow") return Verdict.Allow;
            if (value == "challenge") return Verdict.Challenge;
            if (value == "block") return Verdict.Block;
            return null;
        }

        public static Mode ModeFrom(string value)
        {
            return value == "enforce" ? Mode.Enforce : Mode.Monitor;
        }

        public static ScamRisk ScamRiskFrom(string value)
        {
            if (value == "elevated") return ScamRisk.Elevated;
            if (value == "high") return ScamRisk.High;
            return ScamRisk.None;
        }
    }
}
