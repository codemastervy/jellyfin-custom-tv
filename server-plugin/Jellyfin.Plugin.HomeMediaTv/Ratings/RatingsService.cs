using Jellyfin.Plugin.HomeMediaTv.Discovery;
using Jellyfin.Plugin.HomeMediaTv.Services;

namespace Jellyfin.Plugin.HomeMediaTv.Ratings;

/// <summary>Which title to rate: "movie" or "show" plus a TMDB and/or IMDb id.</summary>
/// <param name="Kind">"movie" or "show".</param>
/// <param name="TmdbId">TMDB id or null.</param>
/// <param name="ImdbId">IMDb id (tt…) or null.</param>
/// <param name="Year">Release year or null.</param>
public record TitleRef(string Kind, string? TmdbId, string? ImdbId, int? Year)
{
    /// <summary>Gets the cache key, or null when the title has no usable id.</summary>
    public string? Key =>
        !string.IsNullOrWhiteSpace(TmdbId) ? $"tmdb:{Kind}:{TmdbId}" :
        !string.IsNullOrWhiteSpace(ImdbId) ? $"imdb:{ImdbId}" : null;
}

/// <summary>On-disk ratings cache plus the MDBList daily request counter.</summary>
public class RatingsFile
{
    /// <summary>Gets or sets the cached ratings by <see cref="TitleRef.Key"/>.</summary>
    public Dictionary<string, RatingSet> Items { get; set; } = new();

    /// <summary>Gets or sets the UTC day of <see cref="MdbListUsed"/> (yyyy-MM-dd).</summary>
    public string MdbListDay { get; set; } = string.Empty;

    /// <summary>Gets or sets the MDBList requests made that day.</summary>
    public int MdbListUsed { get; set; }
}

/// <summary>
/// MDBList + TMDB ratings, cached in the plugin's data folder for 7 days (30 days for titles older than 2 years).
/// Respects the MDBList daily limit; the background fill stops at 80 % of it so the TVs keep some headroom.
/// </summary>
public class RatingsService
{
    private const double BackgroundShare = 0.8;
    private const double PersonShare = 0.5;
    private static readonly TimeSpan MdbPause = TimeSpan.FromMinutes(10);
    private readonly IApiHttp _http;
    private readonly TmdbClient _tmdb;
    private readonly Func<ServiceSettings> _settings;
    private readonly JsonFileStore<RatingsFile> _store;
    private readonly Func<DateTimeOffset> _now;
    private readonly object _lock = new();
    private readonly Dictionary<string, int> _usedBy = new();
    private string _usedByDay = string.Empty;
    private RatingsFile? _file;
    private DateTimeOffset _mdbPausedUntil = DateTimeOffset.MinValue;

    /// <summary>Initializes a new instance of the <see cref="RatingsService"/> class.</summary>
    /// <param name="http">HTTP.</param>
    /// <param name="settings">Settings source.</param>
    /// <param name="path">Cache file.</param>
    /// <param name="now">Clock.</param>
    public RatingsService(IApiHttp http, Func<ServiceSettings> settings, string path, Func<DateTimeOffset>? now = null)
    {
        _http = http;
        _settings = settings;
        _tmdb = new TmdbClient(http, settings);
        _store = new JsonFileStore<RatingsFile>(path);
        _now = now ?? (() => DateTimeOffset.UtcNow);
    }

    /// <summary>Gets a value indicating whether any ratings source has a key.</summary>
    public bool Enabled => _settings().HasMdbList || _settings().HasTmdb;

    /// <summary>MDBList requests used today and the limit.</summary>
    /// <returns>Used and limit.</returns>
    public (int Used, int Limit) Usage()
    {
        lock (_lock)
        {
            var f = File();
            return (f.MdbListDay == Today ? f.MdbListUsed : 0, Math.Max(0, _settings().MdbListDailyLimit));
        }
    }

    private string Today => _now().UtcDateTime.ToString("yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture);

    /// <summary>Cached ratings only (no network).</summary>
    /// <param name="title">Title.</param>
    /// <returns>Ratings or null.</returns>
    public RatingSet? Cached(TitleRef title)
    {
        if (title.Key is not { } key)
        {
            return null;
        }

        lock (_lock)
        {
            return File().Items.TryGetValue(key, out var r) ? r : null;
        }
    }

    /// <summary>Whether a source's cached answer is older than its lifetime (7 days, 30 for titles over 2 years old).</summary>
    /// <param name="askedAt">When the source was last asked (unix ms, 0 = never).</param>
    /// <param name="year">Release year.</param>
    /// <param name="now">Now.</param>
    /// <returns>True when it should be asked again.</returns>
    public static bool IsStale(long askedAt, int? year, DateTimeOffset now)
    {
        var old = year is { } y && y <= now.Year - 2;
        var ttl = TimeSpan.FromDays(old ? 30 : 7).TotalMilliseconds;
        return askedAt <= 0 || now.ToUnixTimeMilliseconds() - askedAt >= ttl;
    }

    /// <summary>Whether a cached entry needs nothing fetched.</summary>
    /// <param name="r">Entry.</param>
    /// <param name="now">Now.</param>
    /// <param name="hasMdb">MDBList is set up.</param>
    /// <param name="hasTmdb">TMDB is set up (and the title has a TMDB id).</param>
    /// <returns>True when fresh.</returns>
    public static bool IsFresh(RatingSet r, DateTimeOffset now, bool hasMdb, bool hasTmdb) =>
        (!hasMdb || !IsStale(r.MdbListAt, r.Year, now)) && (!hasTmdb || !IsStale(r.TmdbAt, r.Year, now));

    /// <summary>Cached ratings, fetching what is missing or stale when the budget allows.</summary>
    /// <param name="title">Title.</param>
    /// <param name="background">True for the scheduled fill (uses at most 80 % of the MDBList limit).</param>
    /// <param name="ct">Cancellation.</param>
    /// <param name="person">Who asked, when they may use only half of the day's requests (so nobody can use them all up); null for no such limit.</param>
    /// <returns>Ratings or null.</returns>
    public async Task<RatingSet?> GetAsync(TitleRef title, bool background, CancellationToken ct, string? person = null)
    {
        if (title.Key is not { } key)
        {
            return null;
        }

        var s = _settings();
        var cached = Cached(title);
        var now = _now();
        var useTmdb = s.HasTmdb && !string.IsNullOrWhiteSpace(title.TmdbId);
        if (cached != null && IsFresh(cached, now, s.HasMdbList, useTmdb))
        {
            return cached;
        }

        var r = cached?.Copy() ?? new RatingSet { Year = title.Year }; // a copy: others may be reading or saving the cached one
        var changed = false;
        if (s.HasMdbList && now >= _mdbPausedUntil && IsStale(r.MdbListAt, r.Year, now) && TakeBudget(background, person))
        {
            var reply = await _http.SendAsync(HttpMethod.Get, MdbListUrl(s.MdbListKey.Trim(), title), null, null, false, ct).ConfigureAwait(false);
            if (reply.Ok && RatingParsers.ApplyMdbList(reply.Body, r))
            {
                r.MdbListAt = now.ToUnixTimeMilliseconds();
                changed = true;
            }
            else if (reply.Status == 404)
            {
                r.MdbListAt = now.ToUnixTimeMilliseconds();
                changed = true;
            }
            else if (!reply.Ok)
            {
                // refused key, limit reached or no network: don't spend the day's requests on more of the same
                _mdbPausedUntil = now + MdbPause;
            }
        }

        if (useTmdb && IsStale(r.TmdbAt, r.Year, now))
        {
            var body = await _tmdb.GetAsync((title.Kind == "show" ? "tv/" : "movie/") + title.TmdbId, null, ct).ConfigureAwait(false);
            if (RatingParsers.ApplyTmdb(body, r))
            {
                r.TmdbAt = now.ToUnixTimeMilliseconds();
                changed = true;
            }
        }

        if (changed)
        {
            lock (_lock)
            {
                File().Items[key] = r;
                _store.Save(File());
            }
        }

        return changed || cached != null ? r : null;
    }

    /// <summary>The MDBList media URL for a title.</summary>
    /// <param name="key">API key.</param>
    /// <param name="title">Title.</param>
    /// <returns>URL.</returns>
    public static string MdbListUrl(string key, TitleRef title)
    {
        var path = !string.IsNullOrWhiteSpace(title.TmdbId)
            ? $"tmdb/{title.Kind}/{Uri.EscapeDataString(title.TmdbId!)}"
            : $"imdb/{title.Kind}/{Uri.EscapeDataString(title.ImdbId!)}";
        return "https://api.mdblist.com/" + path + "?apikey=" + Uri.EscapeDataString(key);
    }

    private bool TakeBudget(bool background, string? person)
    {
        lock (_lock)
        {
            var f = File();
            if (f.MdbListDay != Today)
            {
                f.MdbListDay = Today;
                f.MdbListUsed = 0;
            }

            var limit = Math.Max(0, _settings().MdbListDailyLimit);
            var cap = background ? (int)(limit * BackgroundShare) : limit;
            if (f.MdbListUsed >= cap)
            {
                return false;
            }

            if (person != null)
            {
                if (_usedByDay != Today)
                {
                    _usedByDay = Today;
                    _usedBy.Clear();
                }

                var used = _usedBy.GetValueOrDefault(person);
                if (used >= Math.Max(1, (int)(limit * PersonShare)))
                {
                    return false;
                }

                _usedBy[person] = used + 1;
            }

            f.MdbListUsed++;
            return true;
        }
    }

    private RatingsFile File() => _file ??= _store.Load();
}
