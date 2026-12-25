using System.Text.Json.Nodes;
using Jellyfin.Plugin.HomeMediaTv.Arr;
using Jellyfin.Plugin.HomeMediaTv.Discovery;
using Jellyfin.Plugin.HomeMediaTv.Ratings;
using Jellyfin.Plugin.HomeMediaTv.Seerr;
using Jellyfin.Plugin.HomeMediaTv.Services;
using Xunit;

namespace Jellyfin.Plugin.HomeMediaTv.Tests;

/// <summary>Records every call and answers from a routing function.</summary>
internal sealed class FakeHttp : IApiHttp
{
    private readonly Func<HttpMethod, string, ApiReply> _answer;

    public FakeHttp(Func<HttpMethod, string, ApiReply> answer) => _answer = answer;

    public List<(HttpMethod Method, string Url, IReadOnlyDictionary<string, string>? Headers, string? Body)> Calls { get; } = new();

    public Task<ApiReply> SendAsync(HttpMethod method, string url, IReadOnlyDictionary<string, string>? headers, string? jsonBody, bool wantBytes, CancellationToken ct)
    {
        Calls.Add((method, url, headers, jsonBody));
        return Task.FromResult(_answer(method, url));
    }
}

public class DiscoveryTests
{
    private static string Fixture(string name) => File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "Fixtures", "discovery", name));

    private static string TempFile() => Path.Combine(Path.GetTempPath(), "hmtv-" + Guid.NewGuid().ToString("N"), "file.json");

    [Fact]
    public void Mdblist_ratings_are_parsed()
    {
        var r = new RatingSet();
        Assert.True(RatingParsers.ApplyMdbList(Fixture("mdblist-movie.json"), r));
        Assert.Equal(8.7, r.Imdb);
        Assert.Equal(2100000, r.ImdbVotes);
        Assert.Equal(83, r.RtCritics);
        Assert.Equal(85, r.RtAudience);
        Assert.Equal(73, r.Metacritic);
        Assert.Equal(4.2, r.Letterboxd);
        Assert.Equal(85, r.Trakt);
        Assert.Equal(8.2, r.Tmdb);
        Assert.Equal(1999, r.Year);
        Assert.Equal(new[] { "IMDb 8.7", "RT 83%", "Audience 85%", "Metacritic 73", "TMDB 8.2", "Letterboxd 4.2", "Trakt 85%" }, r.Chips());
    }

    [Fact]
    public void Tmdb_details_override_nothing_but_tmdb()
    {
        var r = new RatingSet();
        Assert.True(RatingParsers.ApplyTmdb(Fixture("tmdb-movie.json"), r));
        Assert.Equal(8.2, r.Tmdb);
        Assert.Equal(26391, r.TmdbVotes);
        Assert.Null(r.Imdb);
    }

    [Theory]
    [InlineData("")]
    [InlineData("not json")]
    [InlineData("[]")]
    [InlineData("{\"ratings\":\"x\"}")]
    public void Bad_replies_never_throw(string json)
    {
        var r = new RatingSet();
        RatingParsers.ApplyMdbList(json, r);
        RatingParsers.ApplyTmdb(json, r);
        Assert.True(r.IsEmpty);
    }

    [Fact]
    public void Scores_use_a_0_to_100_scale()
    {
        var r = new RatingSet { Imdb = 7.8, Tmdb = 6.5, RtCritics = 91 };
        Assert.Equal(78, r.Score("imdb")!.Value, 3);
        Assert.Equal(65, r.Score("tmdb")!.Value, 3);
        Assert.Equal(91, r.Score("rt"));
        Assert.Null(r.Score("letterboxd"));
    }

    [Fact]
    public void Cache_lifetime_is_7_days_or_30_for_old_titles()
    {
        var now = new DateTimeOffset(2026, 12, 21, 0, 0, 0, TimeSpan.Zero);
        var eightDaysAgo = now.AddDays(-8).ToUnixTimeMilliseconds();
        Assert.True(RatingsService.IsStale(eightDaysAgo, 2026, now));
        Assert.False(RatingsService.IsStale(eightDaysAgo, 2020, now));
        Assert.True(RatingsService.IsStale(now.AddDays(-31).ToUnixTimeMilliseconds(), 2020, now));
        Assert.True(RatingsService.IsStale(0, 2020, now));
    }

    [Fact]
    public void Mdblist_url_prefers_tmdb()
    {
        Assert.Equal("https://api.mdblist.com/tmdb/movie/603?apikey=K", RatingsService.MdbListUrl("K", new TitleRef("movie", "603", "tt0133093", 1999)));
        Assert.Equal("https://api.mdblist.com/imdb/show/tt1?apikey=K", RatingsService.MdbListUrl("K", new TitleRef("show", null, "tt1", null)));
        Assert.Null(new TitleRef("movie", null, null, null).Key);
    }

    [Fact]
    public async Task Ratings_are_fetched_once_then_cached_and_the_daily_limit_holds()
    {
        var http = new FakeHttp((_, url) => url.Contains("mdblist", StringComparison.Ordinal)
            ? new ApiReply(200, Fixture("mdblist-movie.json"))
            : new ApiReply(200, Fixture("tmdb-movie.json")));
        var settings = new ServiceSettings { MdbListKey = "m", TmdbKey = "t", MdbListDailyLimit = 2 };
        var now = new DateTimeOffset(2026, 12, 21, 10, 0, 0, TimeSpan.Zero);
        var path = TempFile();
        var svc = new RatingsService(http, () => settings, path, () => now);

        var first = await svc.GetAsync(new TitleRef("movie", "603", null, null), false, CancellationToken.None);
        Assert.Equal(8.7, first!.Imdb);
        Assert.Equal(2, http.Calls.Count);

        await svc.GetAsync(new TitleRef("movie", "603", null, null), false, CancellationToken.None);
        Assert.Equal(2, http.Calls.Count); // cached

        // A new service reads the same file.
        var again = new RatingsService(http, () => settings, path, () => now);
        Assert.Equal(8.7, again.Cached(new TitleRef("movie", "603", null, null))!.Imdb);

        // Background fill stops at 80 % of the limit (1 of 2 used → floor(1.6) = 1).
        await svc.GetAsync(new TitleRef("movie", "604", null, null), true, CancellationToken.None);
        Assert.DoesNotContain(http.Calls, c => c.Url.Contains("mdblist.com/tmdb/movie/604", StringComparison.Ordinal));

        // On demand may use the rest, then stops.
        await svc.GetAsync(new TitleRef("movie", "605", null, null), false, CancellationToken.None);
        await svc.GetAsync(new TitleRef("movie", "606", null, null), false, CancellationToken.None);
        Assert.Contains(http.Calls, c => c.Url.Contains("mdblist.com/tmdb/movie/605", StringComparison.Ordinal));
        Assert.DoesNotContain(http.Calls, c => c.Url.Contains("mdblist.com/tmdb/movie/606", StringComparison.Ordinal));
        Assert.Equal((2, 2), svc.Usage());

        // The counter resets the next UTC day.
        now = now.AddDays(1);
        Assert.Equal((0, 2), svc.Usage());
    }

    [Fact]
    public async Task One_person_cannot_use_up_the_daily_limit_for_everyone()
    {
        var http = new FakeHttp((_, _) => new ApiReply(200, Fixture("mdblist-movie.json")));
        var now = new DateTimeOffset(2026, 12, 21, 10, 0, 0, TimeSpan.Zero);
        var svc = new RatingsService(http, () => new ServiceSettings { MdbListKey = "m", MdbListDailyLimit = 10 }, TempFile(), () => now);
        var id = 0;
        async Task<int> Ask(string? person, int times)
        {
            var before = http.Calls.Count;
            for (var i = 0; i < times; i++)
            {
                await svc.GetAsync(new TitleRef("movie", (++id).ToString(System.Globalization.CultureInfo.InvariantCulture), null, null), false, CancellationToken.None, person);
            }

            return http.Calls.Count - before;
        }

        Assert.Equal(5, await Ask("greedy", 20)); // half
        Assert.Equal(3, await Ask("other", 3));
        Assert.Equal(2, await Ask(null, 5)); // an administrator may use the rest
        now = now.AddDays(1);
        Assert.Equal(5, await Ask("greedy", 20));
    }

    [Fact]
    public async Task Nothing_is_fetched_without_keys()
    {
        var http = new FakeHttp((_, _) => new ApiReply(200, "{}"));
        var svc = new RatingsService(http, () => new ServiceSettings(), TempFile());
        Assert.False(svc.Enabled);
        Assert.Null(await svc.GetAsync(new TitleRef("movie", "1", null, null), false, CancellationToken.None));
        Assert.Empty(http.Calls);
    }

    [Theory]
    [InlineData("abc123", false)]
    [InlineData("eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiIxMjM0NTY3ODkwIiwic3ViIjoiYWJjIn0.sig_sig_sig", true)]
    public void Tmdb_key_kind(string key, bool bearer)
    {
        var (url, headers) = TmdbClient.Build(key, "movie/603", "language=en");
        Assert.Equal(bearer, TmdbClient.IsBearer(key));
        if (bearer)
        {
            Assert.Equal("https://api.themoviedb.org/3/movie/603?language=en", url);
            Assert.StartsWith("Bearer ", headers["Authorization"], StringComparison.Ordinal);
        }
        else
        {
            Assert.Equal("https://api.themoviedb.org/3/movie/603?api_key=abc123&language=en", url);
            Assert.Empty(headers);
        }
    }

    [Theory]
    [InlineData("like", 1, 100)]
    [InlineData("like", 0, 0)]
    [InlineData("like", 0.5, null)]
    [InlineData("stars5", 3.5, 70)]
    [InlineData("stars5", 5, 100)]
    [InlineData("stars5", 0.5, 10)]
    [InlineData("stars5", 3.25, null)]
    [InlineData("stars5", 0, null)]
    [InlineData("ten", 7, 70)]
    [InlineData("ten", 0, null)]
    [InlineData("ten", 7.5, null)]
    [InlineData("other", 5, null)]
    public void Personal_rating_normalisation(string kind, double value, int? expected) => Assert.Equal(expected, PersonalRatings.Normalize(kind, value));

    [Fact]
    public void Personal_ratings_are_per_user()
    {
        var dir = Path.GetDirectoryName(TempFile())!;
        var store = new PersonalRatings(dir);
        var alice = Guid.NewGuid().ToString("N");
        var bob = Guid.NewGuid().ToString("N");
        var item = Guid.NewGuid().ToString("N");
        Assert.NotNull(store.Set(alice, item, "stars5", 4, 1));
        Assert.Null(store.Set(alice, item, "stars5", 9, 2));
        Assert.Null(store.Set(alice, "../etc", "stars5", 4, 2));
        Assert.Equal(80, store.Get(alice, item)!.Normalized);
        Assert.Null(store.Get(bob, item));
        Assert.Equal(80, new PersonalRatings(dir).Get(alice, item)!.Normalized);
        Assert.True(store.Remove(alice, item));
        Assert.False(store.Remove(alice, item));
        Assert.Throws<ArgumentException>(() => store.All("../../x"));
    }

    [Fact]
    public async Task Personal_ratings_survive_parallel_writes()
    {
        var store = new PersonalRatings(Path.GetDirectoryName(TempFile())!);
        var user = Guid.NewGuid().ToString("N");
        var items = Enumerable.Range(0, 40).Select(_ => Guid.NewGuid().ToString("N")).ToList();
        await Task.WhenAll(items.Select(i => Task.Run(() => store.Set(user, i, "ten", 8, 1))));
        Assert.Equal(40, store.All(user).Count);
    }

    [Fact]
    public void Tmdb_lists_skip_people_and_untitled_entries()
    {
        var list = ChartParsers.ParseTmdbList(Fixture("tmdb-trending.json"), "movie");
        Assert.Equal(2, list.Count);
        Assert.Equal(("movie", "1022789", "Inside Out 2", 2024), (list[0].Kind, list[0].TmdbId, list[0].Title, list[0].Year!.Value));
        Assert.Equal(("show", "94997", "House of the Dragon", 2022), (list[1].Kind, list[1].TmdbId, list[1].Title, list[1].Year!.Value));
        Assert.Equal("HomeMediaTv/Image/w342/vpnVM9B6NMmQpWeZvzLvDESb2QY.jpg", DiscoveryService.Ghost(list[0]).PosterUrl);
    }

    [Fact]
    public void Mdblist_list_items_keep_rank_order()
    {
        var list = ChartParsers.ParseMdbListItems(Fixture("mdblist-items.json"));
        Assert.Equal(new[] { "The Shawshank Redemption", "The Godfather", "The Godfather Part II" }, list.Select(t => t.Title));
        Assert.Equal("tt0068646", list[1].ImdbId);
        Assert.Equal("238", list[1].TmdbId);
        Assert.Empty(ChartParsers.ParseMdbListItems("oops"));
    }

    [Fact]
    public void Provider_index_matches_by_any_id()
    {
        var index = new ProviderIndex();
        var a = Guid.NewGuid();
        var b = Guid.NewGuid();
        index.Add(a, "movie", "603", "tt0133093", null);
        index.Add(b, "show", "1399", null, "121361");
        Assert.Equal(a, index.Find("movie", "603", null, null));
        Assert.Equal(a, index.Find("movie", "999", "tt0133093", null));
        Assert.Equal(b, index.Find("show", null, null, "121361"));
        Assert.Null(index.Find("show", "603", null, null)); // same TMDB number, other kind
    }

    [Theory]
    [InlineData("GET", "system/status", true)]
    [InlineData("GET", "qualityprofile", true)]
    [InlineData("GET", "rootfolder", true)]
    [InlineData("GET", "movie/lookup?term=tmdb:1", true)]
    [InlineData("GET", "series/lookup?term=tvdb:1", true)]
    [InlineData("GET", "calendar?start=x", true)]
    [InlineData("GET", "movie?tmdbId=1", true)]
    [InlineData("POST", "movie", true)]
    [InlineData("POST", "series", true)]
    [InlineData("GET", "indexer", false)]
    [InlineData("POST", "indexer", false)]
    [InlineData("GET", "downloadclient", false)]
    [InlineData("POST", "downloadclient", false)]
    [InlineData("POST", "command", false)]
    [InlineData("POST", "release", false)]
    [InlineData("GET", "release?movieId=1", false)]
    [InlineData("PUT", "movie", false)]
    [InlineData("DELETE", "movie", false)]
    [InlineData("POST", "movie/import", false)]
    [InlineData("GET", "movie/../indexer", false)]
    public void Arr_allow_list(string method, string path, bool allowed) => Assert.Equal(allowed, ArrClient.IsAllowed(new HttpMethod(method), path));

    [Fact]
    public async Task Radarr_add_puts_the_movie_on_the_list_without_searching()
    {
        var http = new FakeHttp((m, url) => url switch
        {
            _ when url.Contains("movie?tmdbId=603", StringComparison.Ordinal) => new ApiReply(200, "[]"),
            _ when url.Contains("movie/lookup", StringComparison.Ordinal) => new ApiReply(200, "[{\"title\":\"The Matrix\",\"tmdbId\":603,\"year\":1999,\"id\":0,\"images\":[]}]"),
            _ when m == HttpMethod.Post => new ApiReply(201, "{}"),
            _ => new ApiReply(404, null),
        });
        var radarr = new ArrClient(http, ArrApp.Radarr, "http://radarr:7878/", "KEY");
        var result = await radarr.AddAsync("603", 4, "/movies", CancellationToken.None);
        Assert.True(result.Ok);
        Assert.Equal(
            new[] { "GET http://radarr:7878/api/v3/movie?tmdbId=603", "GET http://radarr:7878/api/v3/movie/lookup?term=tmdb:603", "POST http://radarr:7878/api/v3/movie" },
            http.Calls.Select(c => c.Method.Method + " " + c.Url));
        Assert.All(http.Calls, c => Assert.Equal("KEY", c.Headers!["X-Api-Key"]));
        var body = JsonNode.Parse(http.Calls[2].Body!)!.AsObject();
        Assert.False(body["addOptions"]!["searchForMovie"]!.GetValue<bool>());
        Assert.Equal(4, body["qualityProfileId"]!.GetValue<int>());
        Assert.Equal("/movies", body["rootFolderPath"]!.GetValue<string>());
        Assert.True(body["monitored"]!.GetValue<bool>());
        Assert.False(body.ContainsKey("id"));
    }

    [Fact]
    public async Task Sonarr_add_never_searches_and_skips_existing()
    {
        var body = ArrClient.BuildAddBody(ArrApp.Sonarr, new JsonObject { ["title"] = "Show", ["tvdbId"] = 1 }, 2, "/tv");
        Assert.False(body["addOptions"]!["searchForMissingEpisodes"]!.GetValue<bool>());
        Assert.False(body["addOptions"]!["searchForCutoffUnmetEpisodes"]!.GetValue<bool>());

        var http = new FakeHttp((_, _) => new ApiReply(200, "[{\"id\":5}]"));
        var sonarr = new ArrClient(http, ArrApp.Sonarr, "http://sonarr:8989", "K");
        var result = await sonarr.AddAsync("121361", 2, "/tv", CancellationToken.None);
        Assert.True(result.AlreadyThere);
        Assert.Single(http.Calls);
        Assert.DoesNotContain(http.Calls, c => c.Method == HttpMethod.Post);
    }

    [Fact]
    public async Task Arr_add_needs_profile_and_folder_and_a_numeric_id()
    {
        var http = new FakeHttp((_, _) => new ApiReply(200, "[]"));
        var radarr = new ArrClient(http, ArrApp.Radarr, "http://radarr:7878", "K");
        Assert.False((await radarr.AddAsync("603", 0, "/movies", CancellationToken.None)).Ok);
        Assert.False((await radarr.AddAsync("603", 1, string.Empty, CancellationToken.None)).Ok);
        Assert.False((await radarr.AddAsync("6;03", 1, "/m", CancellationToken.None)).Ok);
        Assert.Empty(http.Calls);
    }

    [Fact]
    public void Calendar_merges_sorts_and_marks_owned()
    {
        var from = new DateTimeOffset(2026, 12, 21, 0, 0, 0, TimeSpan.Zero);
        var movies = CalendarParser.ParseRadarr(Fixture("radarr-calendar.json"), from, from.AddDays(31));
        var episodes = CalendarParser.ParseSonarr(Fixture("sonarr-calendar.json"));
        var index = new ProviderIndex();
        var owned = Guid.NewGuid();
        index.Add(owned, "movie", "222", null, null);
        var all = CalendarParser.Merge(movies, episodes, index);

        Assert.Equal(
            new[] { "Future Film|In cinemas", "Another Show|S01E01", "Some Show|S02E05 · The Return", "Owned Film|Digital release", "Future Film|Digital release" },
            all.Select(e => e.Title + "|" + e.Subtitle));
        Assert.Equal(owned.ToString("N"), all.Single(e => e.Title == "Owned Film").ItemId);
        Assert.True(all.Single(e => e.Title == "Owned Film").HasFile);
        Assert.True(all[0].AllDay);
        Assert.Equal("2026-12-21T20:30:00Z", all[1].At);
        Assert.Equal("333", all[2].TvdbId);
        Assert.DoesNotContain(all, e => e.Subtitle == "Physical release"); // 1 March is outside the window
    }

    [Theory]
    [InlineData("GET", "discover/trending?page=1", true)]
    [InlineData("GET", "discover/movies/upcoming", true)]
    [InlineData("GET", "movie/603", true)]
    [InlineData("GET", "tv/1399", true)]
    [InlineData("GET", "user?take=500", true)]
    [InlineData("POST", "request", true)]
    [InlineData("POST", "settings/main", false)]
    [InlineData("GET", "settings/radarr", false)]
    [InlineData("DELETE", "request/1", false)]
    [InlineData("POST", "request/1/approve", false)]
    [InlineData("GET", "movie/../settings", false)]
    public void Seerr_allow_list(string method, string path, bool allowed) => Assert.Equal(allowed, SeerrClient.IsAllowed(new HttpMethod(method), path));

    [Fact]
    public void Seerr_user_match_prefers_the_jellyfin_id()
    {
        var id = Guid.NewGuid();
        var json = "{\"results\":[{\"id\":3,\"jellyfinUsername\":\"dad\"},{\"id\":9,\"jellyfinUserId\":\"" + id.ToString("D") + "\",\"jellyfinUsername\":\"other\"}]}";
        Assert.Equal(9, SeerrClient.MatchUser(json, id.ToString("N"), "dad"));
        Assert.Equal(3, SeerrClient.MatchUser(json, Guid.NewGuid().ToString("N"), "DAD"));
        Assert.Null(SeerrClient.MatchUser(json, Guid.NewGuid().ToString("N"), "nobody"));
    }

    [Theory]
    [InlineData(5L, false, "available", false)]
    [InlineData(2L, false, "pending", false)]
    [InlineData(4L, true, "partial", true)]
    [InlineData(null, true, "requested", false)]
    [InlineData(null, false, "unknown", true)]
    public void Seerr_status(long? status, bool hasRequest, string text, bool canRequest)
    {
        var s = SeerrClient.StatusOf(status, hasRequest);
        Assert.Equal(text, s.Status);
        Assert.Equal(canRequest, s.CanRequest);
    }

    [Theory]
    [InlineData("w342", "abc123.jpg", true)]
    [InlineData("w1280", "x_y-z9.png", true)]
    [InlineData("original", "abc123.jpg", false)]
    [InlineData("w342", "../secret.jpg", false)]
    [InlineData("w342", "a.gif", false)]
    [InlineData("w342", "abc123.jpg?x=1", false)]
    public void Image_paths_are_checked(string size, string file, bool ok) => Assert.Equal(ok, ImageCache.IsValid(size, file));

    [Fact]
    public void Discovery_settings_normalise()
    {
        var s = new DiscoverySettings { Charts = new() { "imdb-top", "bogus", "imdb-top" }, ArrAddWho = "x", CalendarDays = 500 }.Normalize();
        Assert.Equal(new[] { "imdb-top" }, s.Charts);
        Assert.Equal("Admins", s.ArrAddWho);
        Assert.Equal(90, s.CalendarDays);
        var d = new DiscoverySettings();
        Assert.True(d.Ratings && d.PersonalRatings && d.ChartRows && d.Calendar);
        Assert.False(d.ArrAdd);
        Assert.False(d.SmartSearch);
    }

    [Fact]
    public void Layout_json_never_contains_keys()
    {
        var config = new Configuration.PluginConfiguration();
        config.Services.MdbListKey = "SECRET-MDB";
        config.Services.RadarrKey = "SECRET-RADARR";
        var json = HomeMediaJson.Serialize(config.Layout.Normalize());
        Assert.DoesNotContain("SECRET", json, StringComparison.Ordinal);
        Assert.Contains("\"discovery\"", json, StringComparison.Ordinal);
    }
}
