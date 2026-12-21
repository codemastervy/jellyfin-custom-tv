using System.Collections.Concurrent;
using System.Text.RegularExpressions;
using Jellyfin.Plugin.HomeMediaTv.Services;

namespace Jellyfin.Plugin.HomeMediaTv.Family;

/// <summary>One synced value and when it was set on a TV (unix ms).</summary>
public class SyncedValue
{
    /// <summary>Gets or sets the value, as text.</summary>
    public string V { get; set; } = string.Empty;

    /// <summary>Gets or sets when it was set (unix ms).</summary>
    public long T { get; set; }
}

/// <summary>A user's synced settings: profile ("all" or "tv") → key → value.</summary>
public class UserSettingsFile
{
    /// <summary>Gets or sets the profiles.</summary>
    public Dictionary<string, Dictionary<string, SyncedValue>> Profiles { get; set; } = new();
}

/// <summary>An admin push: values the TVs apply once, over their own.</summary>
public class SettingsPush
{
    /// <summary>Gets or sets the version (increasing).</summary>
    public int Version { get; set; }

    /// <summary>Gets or sets the values.</summary>
    public Dictionary<string, string> Values { get; set; } = new();

    /// <summary>Gets or sets the users it's for (N format); empty = everyone.</summary>
    public List<string> Users { get; set; } = new();

    /// <summary>Gets or sets when it was made (unix ms).</summary>
    public long At { get; set; }
}

/// <summary>Admin defaults and pushes.</summary>
public class SettingsAdminFile
{
    /// <summary>Gets or sets the defaults (used when a user has no value).</summary>
    public Dictionary<string, string> Defaults { get; set; } = new();

    /// <summary>Gets or sets the pushes, oldest first.</summary>
    public List<SettingsPush> Pushes { get; set; } = new();
}

/// <summary>What a TV gets back.</summary>
/// <param name="Profiles">The user's values.</param>
/// <param name="Defaults">Admin defaults.</param>
/// <param name="Pushes">Pushes for this user.</param>
public record SettingsReply(Dictionary<string, Dictionary<string, SyncedValue>> Profiles, Dictionary<string, string> Defaults, List<SettingsPush> Pushes);

/// <summary>Settings sync, in the plugin's data folder. Never touches Jellyfin's DisplayPreferences.</summary>
public partial class SettingsSync
{
    /// <summary>Profiles a TV can write.</summary>
    public static readonly string[] ProfileNames = { "all", "tv" };

    private const int MaxKeys = 300;
    private const int MaxValue = 4096;
    private const int MaxPushes = 50;

    private readonly string _dir;
    private readonly JsonFileStore<SettingsAdminFile> _admin;
    private readonly object _adminLock = new();
    private readonly ConcurrentDictionary<string, (object Lock, JsonFileStore<UserSettingsFile> Store)> _users = new();

    /// <summary>Initializes a new instance of the <see cref="SettingsSync"/> class.</summary>
    /// <param name="dir">Folder.</param>
    public SettingsSync(string dir)
    {
        _dir = dir;
        _admin = new JsonFileStore<SettingsAdminFile>(Path.Combine(dir, "admin.json"));
    }

    /// <summary>Whether a key name is allowed.</summary>
    /// <param name="key">Key.</param>
    /// <returns>True when valid.</returns>
    public static bool ValidKey(string? key) => key != null && KeyPattern().IsMatch(key);

    /// <summary>Merge incoming values into a profile: per key, the newer time wins. Pure.</summary>
    /// <param name="current">Current values.</param>
    /// <param name="incoming">Incoming values.</param>
    /// <param name="now">Now (unix ms); times in the future are clamped to it.</param>
    /// <returns>Merged values.</returns>
    public static Dictionary<string, SyncedValue> Merge(IReadOnlyDictionary<string, SyncedValue> current, IReadOnlyDictionary<string, SyncedValue>? incoming, long now)
    {
        var merged = current.ToDictionary(kv => kv.Key, kv => kv.Value);
        foreach (var (key, value) in incoming ?? new Dictionary<string, SyncedValue>())
        {
            if (!ValidKey(key) || value == null || (value.V ?? string.Empty).Length > MaxValue)
            {
                continue;
            }

            var t = Math.Min(value.T, now);
            if (merged.TryGetValue(key, out var old) && old.T >= t)
            {
                continue;
            }

            if (!merged.ContainsKey(key) && merged.Count >= MaxKeys)
            {
                continue;
            }

            merged[key] = new SyncedValue { V = value.V ?? string.Empty, T = t };
        }

        return merged;
    }

    /// <summary>Pushes that apply to a user. Pure.</summary>
    /// <param name="pushes">All pushes.</param>
    /// <param name="userId">User (N format).</param>
    /// <returns>Pushes for the user.</returns>
    public static List<SettingsPush> PushesFor(IEnumerable<SettingsPush> pushes, string userId) =>
        pushes.Where(p => p.Users.Count == 0 || p.Users.Contains(userId)).ToList();

    /// <summary>A user's settings with the admin defaults and pushes.</summary>
    /// <param name="userId">User (N format).</param>
    /// <returns>Reply.</returns>
    public SettingsReply Get(string userId)
    {
        var (gate, store) = StoreFor(userId);
        Dictionary<string, Dictionary<string, SyncedValue>> profiles;
        lock (gate)
        {
            profiles = store.Load().Profiles;
        }

        var admin = Admin();
        return new SettingsReply(profiles, admin.Defaults, PushesFor(admin.Pushes, userId));
    }

    /// <summary>Merge a TV's changes into one profile.</summary>
    /// <param name="userId">User.</param>
    /// <param name="profile">"all" or "tv".</param>
    /// <param name="values">Values.</param>
    /// <param name="now">Unix ms.</param>
    /// <returns>The profile after the merge, or null for a bad profile name.</returns>
    public Dictionary<string, SyncedValue>? Put(string userId, string profile, Dictionary<string, SyncedValue>? values, long now)
    {
        if (!ProfileNames.Contains(profile))
        {
            return null;
        }

        var (gate, store) = StoreFor(userId);
        lock (gate)
        {
            var file = store.Load();
            file.Profiles.TryGetValue(profile, out var current);
            var merged = Merge(current ?? new Dictionary<string, SyncedValue>(), values, now);
            file.Profiles[profile] = merged;
            store.Save(file);
            return merged;
        }
    }

    /// <summary>Admin defaults and pushes.</summary>
    /// <returns>Admin file.</returns>
    public SettingsAdminFile Admin()
    {
        lock (_adminLock)
        {
            return _admin.Load();
        }
    }

    /// <summary>Replace the admin defaults.</summary>
    /// <param name="defaults">Defaults.</param>
    /// <returns>Stored defaults.</returns>
    public Dictionary<string, string> SetDefaults(Dictionary<string, string>? defaults)
    {
        var clean = (defaults ?? new()).Where(kv => ValidKey(kv.Key) && (kv.Value ?? string.Empty).Length <= MaxValue)
            .Take(MaxKeys).ToDictionary(kv => kv.Key, kv => kv.Value ?? string.Empty);
        lock (_adminLock)
        {
            var file = _admin.Load();
            file.Defaults = clean;
            _admin.Save(file);
        }

        return clean;
    }

    /// <summary>Add a push.</summary>
    /// <param name="values">Values.</param>
    /// <param name="users">Users (empty = everyone).</param>
    /// <param name="now">Unix ms.</param>
    /// <returns>The push, or null when it has no valid values.</returns>
    public SettingsPush? Push(Dictionary<string, string>? values, IEnumerable<string>? users, long now)
    {
        var clean = (values ?? new()).Where(kv => ValidKey(kv.Key) && (kv.Value ?? string.Empty).Length <= MaxValue)
            .Take(MaxKeys).ToDictionary(kv => kv.Key, kv => kv.Value ?? string.Empty);
        if (clean.Count == 0)
        {
            return null;
        }

        var ids = (users ?? Array.Empty<string>()).Where(u => Guid.TryParse(u, out _)).Select(u => Guid.Parse(u).ToString("N")).Distinct().ToList();
        lock (_adminLock)
        {
            var file = _admin.Load();
            var push = new SettingsPush { Version = (file.Pushes.Count == 0 ? 0 : file.Pushes.Max(p => p.Version)) + 1, Values = clean, Users = ids, At = now };
            file.Pushes.Add(push);
            if (file.Pushes.Count > MaxPushes)
            {
                file.Pushes = file.Pushes.Skip(file.Pushes.Count - MaxPushes).ToList();
            }

            _admin.Save(file);
            return push;
        }
    }

    /// <summary>Remove a push (TVs that already applied it keep its values).</summary>
    /// <param name="version">Version.</param>
    /// <returns>True when removed.</returns>
    public bool RemovePush(int version)
    {
        lock (_adminLock)
        {
            var file = _admin.Load();
            var removed = file.Pushes.RemoveAll(p => p.Version == version) > 0;
            if (removed)
            {
                _admin.Save(file);
            }

            return removed;
        }
    }

    private (object Lock, JsonFileStore<UserSettingsFile> Store) StoreFor(string userId)
    {
        var id = Guid.Parse(userId).ToString("N");
        return _users.GetOrAdd(id, key => (new object(), new JsonFileStore<UserSettingsFile>(Path.Combine(_dir, "users", key + ".json"))));
    }

    [GeneratedRegex("^[a-z0-9_.]{1,64}$")]
    private static partial Regex KeyPattern();
}
