using UnityEngine;

namespace GeoIPHub.Traffic
{
    [AddComponentMenu("")]
    internal sealed class GeoIPHubDispatcher : MonoBehaviour
    {
        static GeoIPHubDispatcher pump;

        [RuntimeInitializeOnLoadMethod(RuntimeInitializeLoadType.BeforeSceneLoad)]
        static void Boot()
        {
            EnsurePump();
        }

        internal static void EnsurePump()
        {
            if (pump != null) return;
            var host = new GameObject("GeoIPHubDispatcher");
            host.hideFlags = HideFlags.HideInHierarchy;
            DontDestroyOnLoad(host);
            pump = host.AddComponent<GeoIPHubDispatcher>();
        }

        void Update()
        {
            UnityMainThreadDispatcher.Instance.Drain();
        }

        void OnDestroy()
        {
            if (pump == this) pump = null;
        }
    }
}
