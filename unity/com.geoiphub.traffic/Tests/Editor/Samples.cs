namespace GeoIPHub.Traffic.Tests
{
    internal static class Samples
    {
        public const string BlockedDecision =
            "{\"state\":\"block\",\"enforced\":true,\"decided\":\"block\",\"mode\":\"enforce\",\"verdict\":\"block\",\"failOpen\":false,\"error\":null}";

        public const string MonitorCheck =
            "{\"action\":\"allow\",\"decided\":\"block\",\"verdict\":\"block\",\"mode\":\"monitor\",\"score\":81,"
            + "\"scamRisk\":\"none\",\"agent\":\"none\",\"reasons\":[\"vpn\",\"emulator\"],\"token\":\"eyJ.test.sig\",\"tokenExpiresAtMs\":1795000120000,"
            + "\"sessionId\":\"6f1c2a4e-9b3d-4c5e-8a7f-0123456789ab\",\"failOpen\":false,\"error\":null}";

        public const string TimeoutCheck =
            "{\"action\":\"allow\",\"decided\":null,\"verdict\":null,\"mode\":\"enforce\",\"score\":null,"
            + "\"scamRisk\":\"none\",\"agent\":\"none\",\"reasons\":[],\"token\":null,\"tokenExpiresAtMs\":null,"
            + "\"sessionId\":null,\"failOpen\":true,\"error\":{\"code\":\"timeout\",\"message\":\"No verdict within 2500 ms.\",\"retryable\":true}}";
    }
}
