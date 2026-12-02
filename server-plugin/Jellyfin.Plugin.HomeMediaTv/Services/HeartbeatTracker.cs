namespace Jellyfin.Plugin.HomeMediaTv.Services;

/// <summary>A TV seen recently.</summary>
/// <param name="Beat">Last heartbeat.</param>
/// <param name="UserId">User.</param>
/// <param name="ReceivedAt">Unix ms.</param>
public record DeviceStatus(Heartbeat Beat, string? UserId, long ReceivedAt);

/// <summary>Tracks TVs from their 60 s heartbeat (in memory). A TV counts as active for 2 minutes.</summary>
public class HeartbeatTracker
{
    /// <summary>Activity window.</summary>
    public const long ActiveMs = 2 * 60 * 1000;

    private readonly Dictionary<string, DeviceStatus> _devices = new();
    private readonly object _lock = new();

    /// <summary>Record a heartbeat; warm channels are capped at <paramref name="maxWarm"/>.</summary>
    /// <param name="beat">Heartbeat.</param>
    /// <param name="userId">User.</param>
    /// <param name="now">Unix ms.</param>
    /// <param name="maxWarm">Warm limit from the layout.</param>
    public void Record(Heartbeat beat, string? userId, long now, int maxWarm)
    {
        if (string.IsNullOrWhiteSpace(beat.DeviceId))
        {
            return;
        }

        beat.WarmChannels = (beat.WarmChannels ?? new List<string>()).Take(Math.Clamp(maxWarm, 0, 5)).ToList();
        beat.WarmBytesPerSecond = Math.Max(0, beat.WarmBytesPerSecond);
        lock (_lock)
        {
            _devices[beat.DeviceId] = new DeviceStatus(beat, userId, now);
        }
    }

    /// <summary>TVs active now.</summary>
    /// <param name="now">Unix ms.</param>
    /// <returns>Devices.</returns>
    public List<DeviceStatus> Active(long now)
    {
        lock (_lock)
        {
            foreach (var stale in _devices.Where(d => now - d.Value.ReceivedAt > 24 * 60 * 60 * 1000).Select(d => d.Key).ToList())
            {
                _devices.Remove(stale);
            }

            return _devices.Values.Where(d => now - d.ReceivedAt <= ActiveMs).OrderBy(d => d.Beat.DeviceName).ToList();
        }
    }

    /// <summary>Whether any TV is active (background re-checks pause otherwise).</summary>
    /// <param name="now">Unix ms.</param>
    /// <returns>True when active.</returns>
    public bool AnyActive(long now) => Active(now).Count > 0;
}
