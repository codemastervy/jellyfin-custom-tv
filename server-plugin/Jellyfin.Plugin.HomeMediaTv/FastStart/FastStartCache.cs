using Jellyfin.Plugin.HomeMediaTv.Services;

namespace Jellyfin.Plugin.HomeMediaTv.FastStart;

/// <summary>Start statistics of one channel (dashboard table).</summary>
public class StartStats
{
    /// <summary>Gets or sets the last direct start (ms).</summary>
    public long? LastDirectMs { get; set; }

    /// <summary>Gets or sets the last server start (ms).</summary>
    public long? LastServerMs { get; set; }

    /// <summary>Gets or sets the failure count.</summary>
    public int Failures { get; set; }
}

/// <summary>Persisted cache content.</summary>
public class FastStartData
{
    /// <summary>Gets or sets the entries by channel key.</summary>
    public Dictionary<string, FastStartInfo> Entries { get; set; } = new();

    /// <summary>Gets or sets the stats by channel key.</summary>
    public Dictionary<string, StartStats> Stats { get; set; } = new();
}

/// <summary>
/// Stream info per channel for direct play, kept in the plugin's own data folder (approved condition C2:
/// nothing is written to Jellyfin's cache). Entries are re-checked after 30 min while a TV is active,
/// after a reported failure, and dropped after 7 days.
/// </summary>
public class FastStartCache
{
    /// <summary>Re-check interval while a TV is active.</summary>
    public const long RecheckMs = 30 * 60 * 1000;

    /// <summary>Entries older than this are dropped.</summary>
    public const long ExpireMs = 7L * 24 * 60 * 60 * 1000;

    private readonly JsonFileStore<FastStartData> _file;
    private readonly FastStartData _data;
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="FastStartCache"/> class.</summary>
    /// <param name="path">File path.</param>
    public FastStartCache(string path)
    {
        _file = new JsonFileStore<FastStartData>(path);
        _data = _file.Load();
    }

    /// <summary>Whether an entry should be fetched again.</summary>
    /// <param name="info">Entry or null.</param>
    /// <param name="now">Unix ms.</param>
    /// <param name="tvActive">Whether any TV is active.</param>
    /// <returns>True to refresh.</returns>
    public static bool NeedsRefresh(FastStartInfo? info, long now, bool tvActive)
    {
        if (info == null || now - info.CheckedAt > ExpireMs)
        {
            return true;
        }

        if (info.LastFailureAt is { } failed && failed > info.CheckedAt)
        {
            return true;
        }

        return tvActive && now - info.CheckedAt > RecheckMs;
    }

    /// <summary>Get an entry that has not expired.</summary>
    /// <param name="channelId">Channel.</param>
    /// <param name="now">Unix ms.</param>
    /// <returns>Entry.</returns>
    public FastStartInfo? Get(string channelId, long now)
    {
        lock (_lock)
        {
            return _data.Entries.TryGetValue(RecentStore.Key(channelId), out var e) && now - e.CheckedAt <= ExpireMs ? e : null;
        }
    }

    /// <summary>Store an entry (keeping an earlier failure mark).</summary>
    /// <param name="info">Entry.</param>
    public void Put(FastStartInfo info)
    {
        lock (_lock)
        {
            var key = RecentStore.Key(info.ChannelId);
            if (_data.Entries.TryGetValue(key, out var old) && info.LastFailureAt == null)
            {
                info.LastFailureAt = old.LastFailureAt;
            }

            info.ChannelId = key;
            _data.Entries[key] = info;
            _file.Save(_data);
        }
    }

    /// <summary>Record a TV's start report.</summary>
    /// <param name="report">Report.</param>
    /// <param name="now">Unix ms.</param>
    public void Report(StartReport report, long now)
    {
        lock (_lock)
        {
            var key = RecentStore.Key(report.ChannelId);
            var stats = _data.Stats.TryGetValue(key, out var s) ? s : _data.Stats[key] = new StartStats();
            if (!report.Success)
            {
                stats.Failures++;
                if (_data.Entries.TryGetValue(key, out var e))
                {
                    e.LastFailureAt = now;
                }
            }
            else if (report.Method == "direct")
            {
                stats.LastDirectMs = report.Millis;
            }
            else
            {
                stats.LastServerMs = report.Millis;
            }

            _file.Save(_data);
        }
    }

    /// <summary>Drop expired entries.</summary>
    /// <param name="now">Unix ms.</param>
    /// <returns>Number removed.</returns>
    public int Prune(long now)
    {
        lock (_lock)
        {
            var old = _data.Entries.Where(e => now - e.Value.CheckedAt > ExpireMs).Select(e => e.Key).ToList();
            foreach (var k in old)
            {
                _data.Entries.Remove(k);
            }

            if (old.Count > 0)
            {
                _file.Save(_data);
            }

            return old.Count;
        }
    }

    /// <summary>Clear everything (dashboard button).</summary>
    public void Clear()
    {
        lock (_lock)
        {
            _data.Entries.Clear();
            _data.Stats.Clear();
            _file.Save(_data);
        }
    }

    /// <summary>Snapshot for the dashboard.</summary>
    /// <returns>Entries and stats.</returns>
    public (List<FastStartInfo> Entries, Dictionary<string, StartStats> Stats) Snapshot()
    {
        lock (_lock)
        {
            return (_data.Entries.Values.ToList(), new Dictionary<string, StartStats>(_data.Stats));
        }
    }
}
