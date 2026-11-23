using System.Collections.Generic;

namespace GeoIPHub.Traffic
{
    public sealed class Modules
    {
        public bool Scam { get; set; } = true;
        public bool Input { get; set; } = true;
        public bool Motion { get; set; } = true;
        public bool NetworkProbes { get; set; } = true;
        public bool Attestation { get; set; } = true;
        public bool TouchBehaviour { get; set; }
        public bool AccessibilitySummary { get; set; }
        public bool RemoteAccessQuery { get; set; }
        public bool HostLocation { get; set; }
    }

    public sealed class BlockScreenText
    {
        public BlockScreenText(string title, string message)
        {
            Title = title ?? string.Empty;
            Message = message ?? string.Empty;
        }

        public string Title { get; }
        public string Message { get; }
    }

    public sealed class InlineOptions
    {
        public InlineOptions(params string[] hosts)
        {
            Hosts = hosts == null ? new string[0] : (string[])hosts.Clone();
        }

        public InlineOptions(IEnumerable<string> hosts)
        {
            Hosts = hosts == null ? new string[0] : new List<string>(hosts).ToArray();
        }

        public IReadOnlyList<string> Hosts { get; }
    }

    public sealed class GeoIPHubOptions
    {
        public Collection Collection { get; set; } = Collection.Full;
        public bool ConsentRequired { get; set; }
        public bool ChildDirected { get; set; }
        public bool MonitorOnly { get; set; }
        public bool BlockScreen { get; set; }
        public BlockScreenText BlockScreenText { get; set; }
        public Modules Modules { get; set; } = new Modules();
        public InlineOptions Inline { get; set; }
        public int CheckTimeoutMs { get; set; } = 2500;
        public MotionOnCheck MotionOnCheck { get; set; } = MotionOnCheck.Sensitive;
        public LogLevel LogLevel { get; set; } = LogLevel.Warn;
        public long? PlayCloudProjectNumber { get; set; }
        public string Endpoint { get; set; }
    }

    public sealed class HostLocation
    {
        public HostLocation(double latitude, double longitude, double? accuracy = null, long? timestampMs = null, bool mock = false)
        {
            Latitude = latitude;
            Longitude = longitude;
            Accuracy = accuracy;
            TimestampMs = timestampMs;
            Mock = mock;
        }

        public double Latitude { get; }
        public double Longitude { get; }
        public double? Accuracy { get; }
        public long? TimestampMs { get; }
        public bool Mock { get; }
    }

    public sealed class SdkError
    {
        public SdkError(ErrorCode code, string message, bool retryable)
        {
            Code = code;
            Message = message ?? string.Empty;
            Retryable = retryable;
        }

        public ErrorCode Code { get; }
        public string Message { get; }
        public bool Retryable { get; }

        public override string ToString()
        {
            return Wire.Of(Code) + ": " + Message;
        }
    }

    public sealed class Decision
    {
        public Decision(DecisionState state, bool enforced, Action? decided, Mode mode, Verdict? verdict, bool failOpen, SdkError error)
        {
            State = state;
            Enforced = enforced;
            Decided = decided;
            Mode = mode;
            Verdict = verdict;
            FailOpen = failOpen;
            Error = error;
        }

        public DecisionState State { get; }
        public bool Enforced { get; }
        public Action? Decided { get; }
        public Mode Mode { get; }
        public Verdict? Verdict { get; }
        public bool FailOpen { get; }
        public SdkError Error { get; }
    }

    public sealed class CheckResult
    {
        public CheckResult(
            Action action,
            Action? decided,
            Verdict? verdict,
            Mode mode,
            int? score,
            ScamRisk scamRisk,
            string agent,
            IReadOnlyList<string> reasons,
            string token,
            long? tokenExpiresAtMs,
            string sessionId,
            bool failOpen,
            SdkError error)
        {
            Action = action;
            Decided = decided;
            Verdict = verdict;
            Mode = mode;
            Score = score;
            ScamRisk = scamRisk;
            Agent = agent ?? "none";
            Reasons = reasons ?? new string[0];
            Token = token;
            TokenExpiresAtMs = tokenExpiresAtMs;
            SessionId = sessionId;
            FailOpen = failOpen;
            Error = error;
        }

        public Action Action { get; }
        public Action? Decided { get; }
        public Verdict? Verdict { get; }
        public Mode Mode { get; }
        public int? Score { get; }
        public ScamRisk ScamRisk { get; }
        public string Agent { get; }
        public IReadOnlyList<string> Reasons { get; }
        public string Token { get; }
        public long? TokenExpiresAtMs { get; }
        public string SessionId { get; }
        public bool FailOpen { get; }
        public SdkError Error { get; }
    }
}
