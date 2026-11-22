using System.Collections.Concurrent;
using UnityEngine;

namespace GeoIPHub.Traffic
{
    internal sealed class UnityMainThreadDispatcher : IMainThreadDispatcher
    {
        internal static readonly UnityMainThreadDispatcher Instance = new UnityMainThreadDispatcher();

        readonly ConcurrentQueue<System.Action> queue = new ConcurrentQueue<System.Action>();

        public void Post(System.Action action)
        {
            if (action != null) queue.Enqueue(action);
        }

        internal void Drain()
        {
            System.Action action;
            while (queue.TryDequeue(out action))
            {
                try
                {
                    action();
                }
                catch (System.Exception e)
                {
                    Debug.LogException(e);
                }
            }
        }
    }
}
