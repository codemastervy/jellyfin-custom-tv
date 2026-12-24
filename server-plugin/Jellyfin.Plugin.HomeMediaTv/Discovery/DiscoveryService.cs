using System.Collections.Concurrent;
using Jellyfin.Data;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Entities;
using Jellyfin.Plugin.HomeMediaTv.Arr;
using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.Ratings;
using Jellyfin.Plugin.HomeMediaTv.Search;
using Jellyfin.Plugin.HomeMediaTv.Seerr;
using Jellyfin.Plugin.HomeMediaTv.Services;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.TV;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Entities;

namespace Jellyfin.Plugin.HomeMediaTv.Discovery;

/// <summary>Phase 2: ratings, charts, calendar, Smart Search and Seerr, all through the plugin.</summary>
public class DiscoveryService
{
    private static readonly TimeSpan ChartLife = TimeSpan.FromHours(12);
    private static readonly TimeSpan IndexLife = TimeSpan.FromMinutes(30);
    private static readonly TimeSpan CalendarLife = TimeSpan.FromMinutes(15);
    private static readonly TimeSpan VocabLife = TimeSpan.FromDays(1);

    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly IApiHttp _http;
    private readonly ConcurrentDictionary<string, (DateTime At, List<ChartTitle> Titles)> _charts = new();
    private readonly SemaphoreSlim _chartGate = new(1);
    private (DateTime At, ProviderIndex Index)? _index;
    private (DateTime At, List<CalendarEntry> Entries)? _calendar;
    private (DateTime At, SearchVocabulary Vocab)? _vocab;

    /// <summary>Initializes a new instance of the <see cref="DiscoveryService"/> class.</summary>
    /// <param name="library">Library.</param>
    /// <param name="users">Users.</param>
    /// <param name="paths">Paths.</param>
    public DiscoveryService(ILibraryManager library, IUserManager users, IApplicationPaths paths)
        : this(library, users, new ApiHttp(), Path.Combine(paths.PluginConfigurationsPath, "HomeMediaTv"))
    {
    }

    /// <summary>Initializes a new instance of the <see cref="DiscoveryService"/> class.</summary>
    /// <param name="library">Library.</param>
    /// <param name="users">Users.</param>
    /// <param name="http">HTTP.</param>
    /// <param name="dataDir">Plugin data folder.</param>
    public DiscoveryService(ILibraryManager library, IUserManager users, IApiHttp http, string dataDir)
    {
        _library = library;
        _users = users;
        _http = http;
        Ratings = new RatingsService(http, () => Services, Path.Combine(dataDir, "ratings-cache.json"));
        Personal = new PersonalRatings(Path.Combine(dataDir, "ratings"));
        Images = new ImageCache(http, Path.Combine(dataDir, "images"));
        Tmdb = new TmdbClient(http, () => Services);
    }

    /// <summary>Gets the ratings service.</summary>
    public RatingsService Ratings { get; }

    /// <summary>Gets the personal ratings.</summary>
    public PersonalRatings Personal { get; }

    /// <summary>Gets the image cache.</summary>
    public ImageCache Images { get; }

    /// <summary>Gets the TMDB client.</summary>
    public TmdbClient Tmdb { get; }

    /// <summary>Gets the keys and addresses.</summary>
    public static ServiceSettings Services => Plugin.Instance?.Configuration.Services ?? new ServiceSettings();

    /// <summary>Gets the switches.</summary>
    public static DiscoverySettings Switches => (Plugin.Instance?.Configuration.Layout ?? new TvLayout()).Normalize().Discovery;

    /// <summary>The Radarr client (null when not set up).</summary>
    /// <returns>Client.</returns>
    public ArrClient? Radarr() => Services.HasRadarr ? new ArrClient(_http, ArrApp.Radarr, Services.RadarrUrl, Services.RadarrKey) : null;

    /// <summary>The Sonarr client (null when not set up).</summary>
    /// <returns>Client.</returns>
    public ArrClient? Sonarr() => Services.HasSonarr ? new ArrClient(_http, ArrApp.Sonarr, Services.SonarrUrl, Services.SonarrKey) : null;

    /// <summary>The Seerr client (null when not set up).</summary>
    /// <returns>Client.</returns>
    public SeerrClient? Seerr() => Services.HasSeerr ? new SeerrClient(_http, Services.SeerrUrl, Services.SeerrKey) : null;

    /// <summary>The ratings reference for a library item (episodes and seasons use their series).</summary>
    /// <param name="item">Item.</param>
    /// <returns>Reference or null.</returns>
    public static TitleRef? TitleOf(BaseItem item)
    {
        var target = item switch
        {
            Episode e => (BaseItem?)e.Series,
            Season s => s.Series,
            _ => item,
        };
        if (target == null)
        {
            return null;
        }

        var kind = target.GetBaseItemKind() switch
        {
            BaseItemKind.Movie => "movie",
            BaseItemKind.Series => "show",
            _ => null,
        };
        if (kind == null)
        {
            return null;
        }

        var tmdb = target.GetProviderId(MetadataProvider.Tmdb);
        var imdb = target.GetProviderId(MetadataProvider.Imdb);
        var r = new TitleRef(kind, string.IsNullOrWhiteSpace(tmdb) ? null : tmdb, string.IsNullOrWhiteSpace(imdb) ? null : imdb, target.ProductionYear);
        return r.Key == null ? null : r;
    }

    /// <summary>The library index (TMDB/IMDb/TVDB → item), rebuilt every 30 minutes.</summary>
    /// <returns>Index.</returns>
    public ProviderIndex Index()
    {
        if (_index is { } cached && DateTime.UtcNow - cached.At < IndexLife)
        {
            return cached.Index;
        }

        var index = new ProviderIndex();
        foreach (var item in _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series },
            Recursive = true,
            IsVirtualItem = false,
        }))
        {
            var kind = item.GetBaseItemKind() == BaseItemKind.Series ? "show" : "movie";
            index.Add(item.Id, kind, item.GetProviderId(MetadataProvider.Tmdb), item.GetProviderId(MetadataProvider.Imdb), item.GetProviderId(MetadataProvider.Tvdb));
        }

        _index = (DateTime.UtcNow, index);
        return index;
    }

    /// <summary>The titles of a chart (cached 12 hours).</summary>
    /// <param name="chart">Chart id.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Titles.</returns>
    public async Task<List<ChartTitle>> ChartTitlesAsync(string chart, CancellationToken ct)
    {
        if (_charts.TryGetValue(chart, out var hit) && DateTime.UtcNow - hit.At < ChartLife)
        {
            return hit.Titles;
        }

        await _chartGate.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            if (_charts.TryGetValue(chart, out hit) && DateTime.UtcNow - hit.At < ChartLife)
            {
                return hit.Titles;
            }

            var s = Services;
            var region = string.IsNullOrWhiteSpace(s.TmdbRegion) ? string.Empty : "region=" + Uri.EscapeDataString(s.TmdbRegion.Trim());
            List<ChartTitle> titles = chart switch
            {
                DiscoverySettings.TrendingMovies => ChartParsers.ParseTmdbList(await Tmdb.GetAsync("trending/movie/week", null, ct).ConfigureAwait(false), "movie"),
                DiscoverySettings.TrendingShows => ChartParsers.ParseTmdbList(await Tmdb.GetAsync("trending/tv/week", null, ct).ConfigureAwait(false), "show"),
                DiscoverySettings.PopularMovies => ChartParsers.ParseTmdbList(await Tmdb.GetAsync("movie/popular", region, ct).ConfigureAwait(false), "movie"),
                DiscoverySettings.PopularShows => ChartParsers.ParseTmdbList(await Tmdb.GetAsync("tv/popular", null, ct).ConfigureAwait(false), "show"),
                DiscoverySettings.ImdbTop => await ImdbTopAsync(s, ct).ConfigureAwait(false),
                _ => new List<ChartTitle>(),
            };
            if (titles.Count > 0 || !_charts.ContainsKey(chart))
            {
                _charts[chart] = (titles.Count > 0 ? DateTime.UtcNow : DateTime.UtcNow - ChartLife + TimeSpan.FromMinutes(15), titles);
            }

            return _charts[chart].Titles;
        }
        finally
        {
            _chartGate.Release();
        }
    }

    /// <summary>A chart row for a user: owned items (visible to the user) and ghosts.</summary>
    /// <param name="chart">Chart id.</param>
    /// <param name="user">User.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Row.</returns>
    public async Task<ChartRow> ChartAsync(string chart, User user, CancellationToken ct)
    {
        var titles = await ChartTitlesAsync(chart, ct).ConfigureAwait(false);
        var index = Index();
        var entries = new List<ChartEntry>();
        foreach (var t in titles.Take(40))
        {
            if (index.Find(t) is { } id && _library.GetItemById(id) is { } item && item.IsVisible(user))
            {
                entries.Add(new ChartEntry(id.ToString("N"), null));
            }
            else
            {
                entries.Add(new ChartEntry(null, Ghost(t)));
            }
        }

        return new ChartRow(chart, ChartParsers.TitleOf(chart), entries);
    }

    /// <summary>A ghost card for a title.</summary>
    /// <param name="t">Title.</param>
    /// <returns>Ghost.</returns>
    public static GhostTitle Ghost(ChartTitle t) =>
        new(t.Kind, t.TmdbId, t.Title, t.Year, t.Overview, ImageCache.UrlFor("w342", t.PosterPath), ImageCache.UrlFor("w1280", t.BackdropPath));

    /// <summary>Details of a title that isn't in the library (TMDB), with cached ratings.</summary>
    /// <param name="kind">"movie" or "show".</param>
    /// <param name="tmdbId">TMDB id.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Title or null.</returns>
    public async Task<ChartTitle?> TitleDetailsAsync(string kind, string tmdbId, CancellationToken ct)
    {
        foreach (var (_, chart) in _charts)
        {
            if (chart.Titles.FirstOrDefault(t => t.Kind == kind && t.TmdbId == tmdbId) is { } known && known.Overview != null)
            {
                return known;
            }
        }

        var body = await Tmdb.GetAsync((kind == "show" ? "tv/" : "movie/") + tmdbId, kind == "show" ? "append_to_response=external_ids" : null, ct).ConfigureAwait(false);
        var wrapped = body == null ? null : "{\"results\":[" + body + "]}";
        return ChartParsers.ParseTmdbList(wrapped, kind).FirstOrDefault();
    }

    /// <summary>The TVDB id of a TMDB show (Sonarr adds by TVDB id).</summary>
    /// <param name="tmdbId">TMDB id.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>TVDB id or null.</returns>
    public async Task<string?> TvdbIdAsync(string tmdbId, CancellationToken ct)
    {
        var body = await Tmdb.GetAsync("tv/" + tmdbId + "/external_ids", null, ct).ConfigureAwait(false);
        if (!RatingParsers.TryParse(body, out var doc))
        {
            return null;
        }

        using (doc)
        {
            return RatingParsers.Str(doc!.RootElement, "tvdb_id");
        }
    }

    /// <summary>Upcoming Radarr and Sonarr releases (cached 15 minutes).</summary>
    /// <param name="days">Days ahead.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Entries.</returns>
    public async Task<List<CalendarEntry>> CalendarAsync(int days, CancellationToken ct)
    {
        if (_calendar is { } c && DateTime.UtcNow - c.At < CalendarLife)
        {
            return c.Entries;
        }

        var from = DateTimeOffset.UtcNow.Date;
        var to = from.AddDays(Math.Clamp(days, 1, 90) + 1);
        var movies = new List<CalendarEntry>();
        var episodes = new List<CalendarEntry>();
        if (Radarr() is { } radarr)
        {
            movies = CalendarParser.ParseRadarr(await radarr.CalendarAsync(from, to, ct).ConfigureAwait(false), from, to);
        }

        if (Sonarr() is { } sonarr)
        {
            episodes = CalendarParser.ParseSonarr(await sonarr.CalendarAsync(from, to, ct).ConfigureAwait(false));
        }

        var merged = CalendarParser.Merge(movies, episodes, Index());
        // an empty answer may mean Radarr or Sonarr was down: ask again after a minute
        _calendar = (merged.Count > 0 ? DateTime.UtcNow : DateTime.UtcNow - CalendarLife + TimeSpan.FromMinutes(1), merged);
        return merged;
    }

    /// <summary>Library names for Smart Search (refreshed daily).</summary>
    /// <returns>Vocabulary.</returns>
    public SearchVocabulary Vocabulary()
    {
        if (_vocab is { } v && DateTime.UtcNow - v.At < VocabLife)
        {
            return v.Vocab;
        }

        static List<string> Names(IEnumerable<BaseItem> items) => items.Select(i => i.Name).Where(n => !string.IsNullOrWhiteSpace(n)).Distinct(StringComparer.OrdinalIgnoreCase).ToList();
        var vocab = new SearchVocabulary
        {
            Genres = Names(_library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.Genre } })),
            People = Names(_library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.Person } })),
            Studios = Names(_library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.Studio } })),
        };
        _vocab = (DateTime.UtcNow, vocab);
        return vocab;
    }

    /// <summary>Run a parsed Smart Search for a user.</summary>
    /// <param name="q">Query.</param>
    /// <param name="user">User.</param>
    /// <returns>Item ids (N format), best rated first, at most 60.</returns>
    public IReadOnlyList<string> Run(SmartQuery q, User user)
    {
        var types = q.Types.Count == 0
            ? new[] { BaseItemKind.Movie, BaseItemKind.Series }
            : q.Types.Select(t => t switch { "Series" => BaseItemKind.Series, "Episode" => BaseItemKind.Episode, _ => BaseItemKind.Movie }).ToArray();
        var personIds = new List<Guid>();
        var personTypes = new List<string>();
        foreach (var name in q.Actors)
        {
            if (_library.GetPerson(name) is { } p)
            {
                personIds.Add(p.Id);
            }
        }

        foreach (var name in q.Directors)
        {
            if (_library.GetPerson(name) is { } p)
            {
                personIds.Add(p.Id);
            }
        }

        if (q.Directors.Count > 0 && q.Actors.Count == 0)
        {
            personTypes.Add("Director");
        }
        else if (q.Actors.Count > 0 && q.Directors.Count == 0)
        {
            personTypes.Add("Actor");
        }

        var query = new InternalItemsQuery(user)
        {
            IncludeItemTypes = types,
            Recursive = true,
            IsVirtualItem = false,
            Genres = q.Genres.ToArray(),
            PersonIds = personIds.ToArray(),
            PersonTypes = personTypes.ToArray(),
            SearchTerm = q.Text,
            Limit = 500,
        };
        if (q.YearFrom is { } yf)
        {
            query.MinPremiereDate = new DateTime(yf, 1, 1, 0, 0, 0, DateTimeKind.Utc);
        }

        if (q.YearTo is { } yt)
        {
            query.MaxPremiereDate = new DateTime(yt, 12, 31, 23, 59, 59, DateTimeKind.Utc);
        }

        if (q.Unwatched)
        {
            query.IsPlayed = false;
        }

        if (q.MinRating is { } mr)
        {
            query.MinCommunityRating = mr;
        }

        if (q.Studios.Count > 0)
        {
            query.StudioIds = q.Studios.Select(s => _library.GetStudio(s)?.Id ?? Guid.Empty).Where(g => g != Guid.Empty).ToArray();
        }

        if ((q.Actors.Count + q.Directors.Count > 0 && personIds.Count == 0) || (q.Studios.Count > 0 && query.StudioIds.Length == 0))
        {
            return Array.Empty<string>();
        }

        IEnumerable<BaseItem> items = _library.GetItemList(query);
        if (q.MaxMinutes is { } max)
        {
            items = items.Where(i => i.RunTimeTicks is null or 0 || TimeSpan.FromTicks(i.RunTimeTicks.Value).TotalMinutes <= max);
        }

        if (q.Kids)
        {
            items = items.Where(i => KidsRatings.Contains(i.OfficialRating ?? string.Empty));
        }

        if (q.Languages.Count > 0)
        {
            items = items.Where(i => i is Folder || i.GetMediaStreams().Any(s => s.Type == MediaStreamType.Audio && s.Language != null && q.Languages.Contains(s.Language.ToLowerInvariant())));
        }

        return items.OrderByDescending(i => i.CommunityRating ?? 0).Take(60).Select(i => i.Id.ToString("N")).ToList();
    }

    /// <summary>Ids under a library folder sorted by a cached rating (no network).</summary>
    /// <param name="user">User.</param>
    /// <param name="parentId">Library or folder.</param>
    /// <param name="sort">"imdb", "tmdb", "rt" or "my".</param>
    /// <param name="minRating">Lowest score on a 0–100 scale.</param>
    /// <param name="type">"movie", "show" or empty for both.</param>
    /// <returns>Ids (N format), at most 2,000.</returns>
    public IReadOnlyList<string> RatedIds(User user, Guid parentId, string sort, int minRating, string? type)
    {
        var types = type switch
        {
            "movie" => new[] { BaseItemKind.Movie },
            "show" => new[] { BaseItemKind.Series },
            _ => new[] { BaseItemKind.Movie, BaseItemKind.Series },
        };
        var query = new InternalItemsQuery(user) { IncludeItemTypes = types, Recursive = true, IsVirtualItem = false };
        if (parentId != Guid.Empty)
        {
            query.AncestorIds = new[] { parentId };
        }

        var mine = sort == "my" ? Personal.All(user.Id.ToString("N")) : null;
        var scored = new List<(string Id, double Score)>();
        foreach (var item in _library.GetItemList(query))
        {
            var id = item.Id.ToString("N");
            double? score = mine != null
                ? (mine.TryGetValue(id, out var r) ? r.Normalized : null)
                : TitleOf(item) is { } t ? Ratings.Cached(t)?.Score(sort) : null;
            if (score is { } s && s >= minRating)
            {
                scored.Add((id, s));
            }
        }

        return scored.OrderByDescending(x => x.Score).Take(2000).Select(x => x.Id).ToList();
    }

    /// <summary>Whether a user may add titles to Radarr/Sonarr.</summary>
    /// <param name="user">User.</param>
    /// <returns>True when allowed.</returns>
    public static bool CanAdd(User user) =>
        Switches.ArrAdd && (Switches.ArrAddWho == "Everyone" || user.HasPermission(Jellyfin.Database.Implementations.Enums.PermissionKind.IsAdministrator));

    private async Task<List<ChartTitle>> ImdbTopAsync(ServiceSettings s, CancellationToken ct)
    {
        var list = (s.ImdbTopList ?? string.Empty).Trim().Trim('/');
        if (!s.HasMdbList || list.Split('/').Length != 2)
        {
            return new List<ChartTitle>();
        }

        var parts = list.Split('/');
        var url = $"https://api.mdblist.com/lists/{Uri.EscapeDataString(parts[0])}/{Uri.EscapeDataString(parts[1])}/items?limit=250&apikey={Uri.EscapeDataString(s.MdbListKey.Trim())}";
        var reply = await _http.SendAsync(HttpMethod.Get, url, null, null, false, ct).ConfigureAwait(false);
        return reply.Ok ? ChartParsers.ParseMdbListItems(reply.Body) : new List<ChartTitle>();
    }

    private static readonly HashSet<string> KidsRatings = new(StringComparer.OrdinalIgnoreCase)
    {
        "G", "PG", "TV-Y", "TV-Y7", "TV-Y7-FV", "TV-G", "TV-PG", "U", "NZ-G", "NZ-PG", "AU-G", "AU-PG", "GB-U", "GB-PG", "0", "6", "7",
    };
}
