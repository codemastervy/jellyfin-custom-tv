using Jellyfin.Plugin.HomeMediaTv.FastStart;
using MediaBrowser.Common.Configuration;

namespace Jellyfin.Plugin.HomeMediaTv.Services;

/// <summary>Shared plugin state (stores in the plugin's own data folder).</summary>
public class HomeMediaTvState
{
    /// <summary>Initializes a new instance of the <see cref="HomeMediaTvState"/> class.</summary>
    /// <param name="paths">Application paths.</param>
    public HomeMediaTvState(IApplicationPaths paths)
    {
        var dir = Path.Combine(paths.PluginConfigurationsPath, "HomeMediaTv");
        Recent = new RecentStore(Path.Combine(dir, "recent.json"));
        FastStart = new FastStartCache(Path.Combine(dir, "faststart.json"));
    }

    /// <summary>Gets the recent store.</summary>
    public RecentStore Recent { get; }

    /// <summary>Gets the fast start cache.</summary>
    public FastStartCache FastStart { get; }

    /// <summary>Gets the heartbeat tracker.</summary>
    public HeartbeatTracker Heartbeats { get; } = new();

    /// <summary>Current unix ms.</summary>
    /// <returns>Now.</returns>
    public static long Now() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
}
