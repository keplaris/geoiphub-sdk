using System.Threading.Tasks;
using UnityEngine;
using UnityEngine.Networking;

namespace GeoIPHubDemo
{
    using GeoIPHub.Traffic;

    public sealed class GeoIPHubDemo : MonoBehaviour
    {
        [SerializeField] string appKey = "ak_test_xxxxxxxxxxxxxxxxxxxxxxxx";
        [SerializeField] string apiUrl = "https://api.example.com/v1/purchase";

        void Awake()
        {
            GeoIPHub.Start(appKey, new GeoIPHubOptions
            {
                Inline = new InlineOptions("api.example.com"),
                LogLevel = LogLevel.Info
            });
            GeoIPHub.SessionStarted += id => Debug.Log("GeoIPHub session " + id);
            GeoIPHub.DecisionChanged += d => Debug.Log("GeoIPHub decision " + d.State + " (" + d.Mode + ")");
            GeoIPHub.Blocked += d => Debug.LogWarning("GeoIPHub blocked this session");
            GeoIPHub.Error += e => Debug.LogWarning("GeoIPHub " + e);
        }

        void OnDestroy()
        {
            GeoIPHub.Stop();
        }

        public async void OnBuyPressed()
        {
            CheckResult r = await GeoIPHub.CheckAsync("test_allow", "demo-nonce-1");
            if (r.Action == Action.Block)
            {
                Debug.LogWarning("Purchase blocked");
                return;
            }
            await Purchase(r.Token);
        }

        public void OnLoginPressed()
        {
            GeoIPHub.Check("test_challenge", r => Debug.Log("Login verdict " + r.Verdict + ", score " + r.Score));
        }

        async Task Purchase(string verdictToken)
        {
            using (var request = new UnityWebRequest(apiUrl, "POST"))
            {
                request.downloadHandler = new DownloadHandlerBuffer();
                if (verdictToken != null) request.SetRequestHeader("X-Verdict-Token", verdictToken);
                foreach (var header in GeoIPHub.Headers(apiUrl, "POST")) request.SetRequestHeader(header.Key, header.Value);
                var operation = request.SendWebRequest();
                while (!operation.isDone) await Task.Yield();
                Debug.Log("Purchase answered " + request.responseCode);
            }
        }
    }
}
