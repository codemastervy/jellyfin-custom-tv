using System.Text.Json;
using System.Text.Json.Nodes;
using Jellyfin.Plugin.HomeMediaTv.Ratings;
using Jellyfin.Plugin.HomeMediaTv.Services;

namespace Jellyfin.Plugin.HomeMediaTv.Arr;

/// <summary>Which Arr app.</summary>
public enum ArrApp
{
    /// <summary>Radarr (movies).</summary>
    Radarr,

    /// <summary>Sonarr (shows).</summary>
    Sonarr,
}

/// <summary>A quality profile or root folder choice for the dashboard.</summary>
/// <param name="Id">Id (profiles) or 0.</param>
/// <param name="Name">Name or path.</param>
public record ArrChoice(int Id, string Name);

/// <summary>Outcome of an add.</summary>
/// <param name="Ok">Added (or already there).</param>
/// <param name="AlreadyThere">The title was already on the list.</param>
/// <param name="Message">Short message for the TV.</param>
public record ArrAddResult(bool Ok, bool AlreadyThere, string Message);

/// <summary>
/// Radarr/Sonarr v3 API client with a hard allow-list. It can only read status, profiles, root folders, lookups,
/// existing titles and the calendar, and add a movie or series with searching switched off. It never calls
/// indexer, download-client, command or release endpoints, so it can't add sources or start downloads.
/// </summary>
public class ArrClient
{
    private static readonly string[] AllowedGet =
    {
        "system/status", "qualityprofile", "rootfolder", "movie/lookup", "series/lookup", "calendar", "movie", "series",
    };

    private static readonly string[] AllowedPost = { "movie", "series" };

    private readonly IApiHttp _http;
    private readonly ArrApp _app;
    private readonly string _base;
    private readonly string _key;

    /// <summary>Initializes a new instance of the <see cref="ArrClient"/> class.</summary>
    /// <param name="http">HTTP.</param>
    /// <param name="app">Radarr or Sonarr.</param>
    /// <param name="baseUrl">Base URL ("http://radarr:7878").</param>
    /// <param name="key">API key.</param>
    public ArrClient(IApiHttp http, ArrApp app, string baseUrl, string key)
    {
        _http = http;
        _app = app;
        _base = (baseUrl ?? string.Empty).Trim().TrimEnd('/');
        _key = (key ?? string.Empty).Trim();
    }

    /// <summary>Whether a call is on the allow-list. Paths are relative to /api/v3/ and may carry a query.</summary>
    /// <param name="method">Method.</param>
    /// <param name="pathAndQuery">Path.</param>
    /// <returns>True when allowed.</returns>
    public static bool IsAllowed(HttpMethod method, string pathAndQuery)
    {
        var path = pathAndQuery.Split('?')[0].Trim('/').ToLowerInvariant();
        if (path.Contains("..", StringComparison.Ordinal))
        {
            return false;
        }

        if (method == HttpMethod.Get)
        {
            return AllowedGet.Contains(path);
        }

        return method == HttpMethod.Post && AllowedPost.Contains(path);
    }

    /// <summary>Test the connection.</summary>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Version text, or null when it failed.</returns>
    public async Task<string?> StatusAsync(CancellationToken ct)
    {
        var reply = await SendAsync(HttpMethod.Get, "system/status", null, ct).ConfigureAwait(false);
        return reply.Ok && RatingParsers.TryParse(reply.Body, out var doc) ? Using(doc!, d => RatingParsers.Str(d.RootElement, "version") ?? "ok") : null;
    }

    /// <summary>Quality profiles.</summary>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Choices.</returns>
    public async Task<IReadOnlyList<ArrChoice>> QualityProfilesAsync(CancellationToken ct) =>
        Choices((await SendAsync(HttpMethod.Get, "qualityprofile", null, ct).ConfigureAwait(false)).Body, "name");

    /// <summary>Root folders.</summary>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Choices.</returns>
    public async Task<IReadOnlyList<ArrChoice>> RootFoldersAsync(CancellationToken ct) =>
        Choices((await SendAsync(HttpMethod.Get, "rootfolder", null, ct).ConfigureAwait(false)).Body, "path");

    /// <summary>Raw calendar between two instants.</summary>
    /// <param name="from">Start.</param>
    /// <param name="to">End.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>JSON or null.</returns>
    public async Task<string?> CalendarAsync(DateTimeOffset from, DateTimeOffset to, CancellationToken ct)
    {
        var q = "calendar?start=" + Uri.EscapeDataString(from.UtcDateTime.ToString("o")) + "&end=" + Uri.EscapeDataString(to.UtcDateTime.ToString("o")) + "&unmonitored=false";
        if (_app == ArrApp.Sonarr)
        {
            q += "&includeSeries=true";
        }

        var reply = await SendAsync(HttpMethod.Get, q, null, ct).ConfigureAwait(false);
        return reply.Ok ? reply.Body : null;
    }

    /// <summary>
    /// Put a title on the list: monitored, with the dashboard's quality profile and root folder, and searching off
    /// (searchForMovie / searchForMissingEpisodes = false). Skips titles already there.
    /// </summary>
    /// <param name="id">TMDB id (Radarr) or TVDB id (Sonarr).</param>
    /// <param name="qualityProfileId">Quality profile.</param>
    /// <param name="rootFolder">Root folder.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Result.</returns>
    public async Task<ArrAddResult> AddAsync(string id, int qualityProfileId, string rootFolder, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(id) || !id.All(char.IsAsciiDigit))
        {
            return new ArrAddResult(false, false, "This title has no usable id.");
        }

        if (qualityProfileId <= 0 || string.IsNullOrWhiteSpace(rootFolder))
        {
            return new ArrAddResult(false, false, "Pick a quality profile and root folder on the dashboard first.");
        }

        var movie = _app == ArrApp.Radarr;
        var existing = await SendAsync(HttpMethod.Get, (movie ? "movie?tmdbId=" : "series?tvdbId=") + id, null, ct).ConfigureAwait(false);
        if (!existing.Ok)
        {
            return new ArrAddResult(false, false, $"Couldn't reach {_app}.");
        }

        if (SafeArray(existing.Body) is { Count: > 0 })
        {
            return new ArrAddResult(true, true, $"Already in {_app}.");
        }

        var lookup = await SendAsync(HttpMethod.Get, (movie ? "movie/lookup?term=tmdb:" : "series/lookup?term=tvdb:") + id, null, ct).ConfigureAwait(false);
        var found = lookup.Ok ? SafeArray(lookup.Body)?.FirstOrDefault() as JsonObject : null;
        if (found == null)
        {
            return new ArrAddResult(false, false, $"{_app} couldn't find this title.");
        }

        var body = BuildAddBody(_app, found, qualityProfileId, rootFolder);
        var add = await SendAsync(HttpMethod.Post, movie ? "movie" : "series", body.ToJsonString(), ct).ConfigureAwait(false);
        return add.Ok ? new ArrAddResult(true, false, $"Added to {_app}.") : new ArrAddResult(false, false, $"{_app} refused the add ({add.Status}).");
    }

    /// <summary>The add body: the lookup result plus our settings, with every search switched off.</summary>
    /// <param name="app">App.</param>
    /// <param name="lookup">Lookup result.</param>
    /// <param name="qualityProfileId">Profile.</param>
    /// <param name="rootFolder">Root folder.</param>
    /// <returns>Body.</returns>
    public static JsonObject BuildAddBody(ArrApp app, JsonObject lookup, int qualityProfileId, string rootFolder)
    {
        var body = (JsonObject)lookup.DeepClone();
        body.Remove("id");
        body["qualityProfileId"] = qualityProfileId;
        body["rootFolderPath"] = rootFolder;
        body["monitored"] = true;
        if (app == ArrApp.Radarr)
        {
            body["minimumAvailability"] = "released";
            body["addOptions"] = new JsonObject { ["searchForMovie"] = false, ["monitor"] = "movieOnly" };
        }
        else
        {
            body["seasonFolder"] = true;
            body["addOptions"] = new JsonObject
            {
                ["searchForMissingEpisodes"] = false,
                ["searchForCutoffUnmetEpisodes"] = false,
                ["monitor"] = "all",
            };
        }

        return body;
    }

    private async Task<ApiReply> SendAsync(HttpMethod method, string pathAndQuery, string? json, CancellationToken ct)
    {
        if (!IsAllowed(method, pathAndQuery) || _base.Length == 0 || _key.Length == 0)
        {
            return new ApiReply(403, null);
        }

        var headers = new Dictionary<string, string> { ["X-Api-Key"] = _key };
        return await _http.SendAsync(method, _base + "/api/v3/" + pathAndQuery, headers, json, false, ct).ConfigureAwait(false);
    }

    private static IReadOnlyList<ArrChoice> Choices(string? json, string nameField)
    {
        var list = new List<ArrChoice>();
        if (!RatingParsers.TryParse(json, out var doc))
        {
            return list;
        }

        using (doc)
        {
            if (doc!.RootElement.ValueKind != JsonValueKind.Array)
            {
                return list;
            }

            foreach (var e in doc.RootElement.EnumerateArray())
            {
                if (RatingParsers.Str(e, nameField) is { } name)
                {
                    list.Add(new ArrChoice((int)(RatingParsers.Int(e, "id") ?? 0), name));
                }
            }
        }

        return list;
    }

    private static JsonArray? SafeArray(string? json)
    {
        try
        {
            return JsonNode.Parse(json ?? "[]") as JsonArray;
        }
        catch (JsonException)
        {
            return null;
        }
    }

    private static T Using<T>(JsonDocument doc, Func<JsonDocument, T> f)
    {
        using (doc)
        {
            return f(doc);
        }
    }
}
