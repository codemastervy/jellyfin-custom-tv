using System.Collections.Concurrent;
using System.Text.RegularExpressions;
using Jellyfin.Plugin.HomeMediaTv.Services;

namespace Jellyfin.Plugin.HomeMediaTv.Ratings;

/// <summary>One personal rating.</summary>
public class MyRating
{
    /// <summary>Gets or sets the scale: "like", "stars5" or "ten".</summary>
    public string Kind { get; set; } = "stars5";

    /// <summary>Gets or sets the value on that scale (like: 1 = like, 0 = dislike; stars5: 0.5–5 in halves; ten: 1–10).</summary>
    public double Value { get; set; }

    /// <summary>Gets or sets the value on a 0–100 scale (for sorting across scales).</summary>
    public int Normalized { get; set; }

    /// <summary>Gets or sets when it was set (unix ms).</summary>
    public long At { get; set; }
}

/// <summary>A user's ratings file.</summary>
public class MyRatingsFile
{
    /// <summary>Gets or sets the ratings by item id (N format).</summary>
    public Dictionary<string, MyRating> Items { get; set; } = new();
}

/// <summary>Personal ratings, one file per Jellyfin user in the plugin's data folder. Never touches Jellyfin's own likes.</summary>
public partial class PersonalRatings
{
    private readonly string _dir;
    private readonly ConcurrentDictionary<string, (object Lock, JsonFileStore<MyRatingsFile> Store)> _stores = new();

    /// <summary>Initializes a new instance of the <see cref="PersonalRatings"/> class.</summary>
    /// <param name="dir">Folder for the per-user files.</param>
    public PersonalRatings(string dir) => _dir = dir;

    /// <summary>Validate a rating and work out its 0–100 value.</summary>
    /// <param name="kind">Scale.</param>
    /// <param name="value">Value.</param>
    /// <returns>Normalized value, or null when invalid.</returns>
    public static int? Normalize(string? kind, double value) => kind switch
    {
        "like" when value is 0 or 1 => (int)(value * 100),
        "stars5" when value is >= 0.5 and <= 5 && Math.Abs((value * 2) - Math.Round(value * 2)) < 1e-9 => (int)Math.Round(value * 20),
        "ten" when value is >= 1 and <= 10 && Math.Abs(value - Math.Round(value)) < 1e-9 => (int)Math.Round(value * 10),
        _ => null,
    };

    /// <summary>All ratings of a user.</summary>
    /// <param name="userId">User id (N format).</param>
    /// <returns>Ratings by item id.</returns>
    public IReadOnlyDictionary<string, MyRating> All(string userId)
    {
        var (gate, store) = StoreFor(userId);
        lock (gate)
        {
            return new Dictionary<string, MyRating>(store.Load().Items);
        }
    }

    /// <summary>A user's rating of one item.</summary>
    /// <param name="userId">User.</param>
    /// <param name="itemId">Item (N format).</param>
    /// <returns>Rating or null.</returns>
    public MyRating? Get(string userId, string itemId) => All(userId).TryGetValue(itemId, out var r) ? r : null;

    /// <summary>Set a rating.</summary>
    /// <param name="userId">User.</param>
    /// <param name="itemId">Item.</param>
    /// <param name="kind">Scale.</param>
    /// <param name="value">Value.</param>
    /// <param name="now">Unix ms.</param>
    /// <returns>The stored rating, or null when invalid.</returns>
    public MyRating? Set(string userId, string itemId, string kind, double value, long now)
    {
        if (Normalize(kind, value) is not { } normalized || !IdPattern().IsMatch(itemId))
        {
            return null;
        }

        var rating = new MyRating { Kind = kind, Value = value, Normalized = normalized, At = now };
        var (gate, store) = StoreFor(userId);
        lock (gate)
        {
            var file = store.Load();
            file.Items[itemId] = rating;
            store.Save(file);
        }

        return rating;
    }

    /// <summary>Remove a rating.</summary>
    /// <param name="userId">User.</param>
    /// <param name="itemId">Item.</param>
    /// <returns>True when one was removed.</returns>
    public bool Remove(string userId, string itemId)
    {
        var (gate, store) = StoreFor(userId);
        lock (gate)
        {
            var file = store.Load();
            if (!file.Items.Remove(itemId))
            {
                return false;
            }

            store.Save(file);
            return true;
        }
    }

    private (object Lock, JsonFileStore<MyRatingsFile> Store) StoreFor(string userId)
    {
        if (!IdPattern().IsMatch(userId))
        {
            throw new ArgumentException("Bad user id", nameof(userId));
        }

        return _stores.GetOrAdd(userId, u => (new object(), new JsonFileStore<MyRatingsFile>(Path.Combine(_dir, u + ".json"))));
    }

    [GeneratedRegex("^[0-9a-f]{32}$")]
    private static partial Regex IdPattern();
}
