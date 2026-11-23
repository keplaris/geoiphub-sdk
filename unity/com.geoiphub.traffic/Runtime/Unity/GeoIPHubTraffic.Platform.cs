using UnityEngine;

namespace GeoIPHub.Traffic
{
    public static partial class GeoIPHubTraffic
    {
        static partial void CreatePlatform(ref INativeBridge nativeBridge, ref IMainThreadDispatcher mainThread)
        {
#if UNITY_ANDROID && !UNITY_EDITOR
            nativeBridge = new AndroidNativeBridge();
#elif UNITY_IOS && !UNITY_EDITOR
            nativeBridge = new IosNativeBridge();
#endif
            bool playing = true;
            try
            {
                playing = Application.isPlaying;
                if (playing) GeoIPHubDispatcher.EnsurePump();
            }
            catch (System.Exception)
            {
            }
            if (playing) mainThread = UnityMainThreadDispatcher.Instance;
        }
    }
}
