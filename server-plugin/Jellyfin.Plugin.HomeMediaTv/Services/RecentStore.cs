namespace Jellyfin.Plugin.HomeMediaTv.Services;

/// <summary>Recent channels per user (newest first, 30 max), shared by every TV the user signs in on.</summary>
public class RecentStore
{
    /// <summary>Max entries per user.</summary>
    public const int Limit = 30;

    private readonly JsonFileStore<Dictionary<string, List<RecentChannel>>> _file;
    private readonly Dictionary<string, List<RecentChannel>> _byUser;
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="RecentStore"/> class.</summary>
    /// <param name="path">File path.</param>
    public RecentStore(string path)
    {
        _file = new JsonFileStore<Dictionary<string, List<RecentChannel>>>(path);
        _byUser = _file.Load();
    }

    /// <summary>Normalise an id (no dashes, lower case).</summary>
    /// <param name="id">Id.</param>
    /// <returns>Key.</returns>
    public static string Key(string id) => id.Replace("-", string.Empty, StringComparison.Ordinal).ToLowerInvariant();

    /// <summary>Recent channels of a user.</summary>
    /// <param name="userId">User.</param>
    /// <returns>List.</returns>
    public RecentList Get(string userId)
    {
        lock (_lock)
        {
            return new RecentList { Channels = _byUser.TryGetValue(Key(userId), out var l) ? l.ToList() : new List<RecentChannel>() };
        }
    }

    /// <summary>Merge a TV's list: newest watch time per channel wins.</summary>
    /// <param name="userId">User.</param>
    /// <param name="channels">Channels.</param>
    /// <returns>Merged list.</returns>
    public RecentList Merge(string userId, IEnumerable<RecentChannel> channels)
    {
        lock (_lock)
        {
            var key = Key(userId);
            var existing = _byUser.TryGetValue(key, out var l) ? l : new List<RecentChannel>();
            var merged = existing.Concat(channels.Where(c => c != null && !string.IsNullOrWhiteSpace(c.ChannelId) && c.ChannelId.Length <= 64))
                .GroupBy(c => Key(c.ChannelId))
                .Select(g => g.OrderByDescending(c => c.WatchedAt).First())
                .OrderByDescending(c => c.WatchedAt)
                .Take(Limit)
                .Select(c => new RecentChannel { ChannelId = Key(c.ChannelId), WatchedAt = c.WatchedAt })
                .ToList();
            _byUser[key] = merged;
            _file.Save(_byUser);
            return new RecentList { Channels = merged.ToList() };
        }
    }

    /// <summary>Record one watch.</summary>
    /// <param name="userId">User.</param>
    /// <param name="channelId">Channel.</param>
    /// <param name="now">Unix ms.</param>
    public void Record(string userId, string channelId, long now) =>
        Merge(userId, new[] { new RecentChannel { ChannelId = channelId, WatchedAt = now } });

    /// <summary>Union of all users' recent channels, most recent first.</summary>
    /// <param name="max">Max.</param>
    /// <returns>Channel ids.</returns>
    public List<string> Union(int max)
    {
        lock (_lock)
        {
            return _byUser.Values.SelectMany(x => x)
                .GroupBy(c => c.ChannelId)
                .Select(g => g.OrderByDescending(c => c.WatchedAt).First())
                .OrderByDescending(c => c.WatchedAt)
                .Take(Math.Max(0, max))
                .Select(c => c.ChannelId)
                .ToList();
        }
    }
}
