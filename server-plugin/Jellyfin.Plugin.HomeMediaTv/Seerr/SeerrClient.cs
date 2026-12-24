using System.Text.Json;
using System.Text.Json.Nodes;
using Jellyfin.Plugin.HomeMediaTv.Discovery;
using Jellyfin.Plugin.HomeMediaTv.Ratings;
using Jellyfin.Plugin.HomeMediaTv.Services;

namespace Jellyfin.Plugin.HomeMediaTv.Seerr;

/// <summary>Request state of a title in Seerr.</summary>
/// <param name="Status">"unknown", "pending", "processing", "partial", "available" or "requested".</param>
/// <param name="CanRequest">Whether a request can be made now.</param>
public record SeerrStatus(string Status, bool CanRequest);

/// <summary>
/// Seerr (Jellyseerr/Overseerr API v1). Hidden unless a URL and key are set. Requests are made as the Seerr user
/// linked to the Jellyfin user; without a link the request is refused. Allow-listed paths only.
/// </summary>
public class SeerrClient
{
    private static readonly string[] AllowedGetPrefixes = { "discover/trending", "discover/movies", "discover/tv", "movie/", "tv/", "user" };

    private readonly IApiHttp _http;
    private readonly string _base;
    private readonly string _key;

    /// <summary>Initializes a new instance of the <see cref="SeerrClient"/> class.</summary>
    /// <param name="http">HTTP.</param>
    /// <param name="baseUrl">Base URL.</param>
    /// <param name="key">API key.</param>
    public SeerrClient(IApiHttp http, string baseUrl, string key)
    {
        _http = http;
        _base = (baseUrl ?? string.Empty).Trim().TrimEnd('/');
        _key = (key ?? string.Empty).Trim();
    }

    /// <summary>Discover kinds the TV may ask for.</summary>
    public static IReadOnlyDictionary<string, (string Path, string Kind, string Title)> Kinds { get; } = new Dictionary<string, (string, string, string)>
    {
        ["trending"] = ("discover/trending", "movie", "Trending on Seerr"),
        ["popular-movies"] = ("discover/movies", "movie", "Popular movies on Seerr"),
        ["popular-shows"] = ("discover/tv", "show", "Popular shows on Seerr"),
        ["upcoming-movies"] = ("discover/movies/upcoming", "movie", "Upcoming movies"),
        ["upcoming-shows"] = ("discover/tv/upcoming", "show", "Upcoming shows"),
    };

    /// <summary>Whether a call is allowed. Only GETs of discover/details/user lists and POST request.</summary>
    /// <param name="method">Method.</param>
    /// <param name="pathAndQuery">Path relative to /api/v1/.</param>
    /// <returns>True when allowed.</returns>
    public static bool IsAllowed(HttpMethod method, string pathAndQuery)
    {
        var path = pathAndQuery.Split('?')[0].Trim('/').ToLowerInvariant();
        if (path.Contains("..", StringComparison.Ordinal))
        {
            return false;
        }

        if (method == HttpMethod.Post)
        {
            return path == "request";
        }

        return method == HttpMethod.Get && AllowedGetPrefixes.Any(p => path == p.TrimEnd('/') || path.StartsWith(p, StringComparison.Ordinal));
    }

    /// <summary>Map Seerr's media status number to text.</summary>
    /// <param name="status">Seerr MediaStatus (1 unknown, 2 pending, 3 processing, 4 partially available, 5 available).</param>
    /// <param name="hasRequest">Whether a request exists.</param>
    /// <returns>Status.</returns>
    public static SeerrStatus StatusOf(long? status, bool hasRequest) => status switch
    {
        2 => new SeerrStatus("pending", false),
        3 => new SeerrStatus("processing", false),
        4 => new SeerrStatus("partial", true),
        5 => new SeerrStatus("available", false),
        _ => hasRequest ? new SeerrStatus("requested", false) : new SeerrStatus("unknown", true),
    };

    /// <summary>One discover page as chart titles.</summary>
    /// <param name="kind">Key of <see cref="Kinds"/>.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Titles.</returns>
    public async Task<List<ChartTitle>> DiscoverAsync(string kind, CancellationToken ct)
    {
        if (!Kinds.TryGetValue(kind, out var k))
        {
            return new List<ChartTitle>();
        }

        var reply = await SendAsync(HttpMethod.Get, k.Path + "?page=1", null, null, ct).ConfigureAwait(false);
        return reply.Ok ? ChartParsers.ParseTmdbList(reply.Body, k.Kind) : new List<ChartTitle>();
    }

    /// <summary>Request status of a title.</summary>
    /// <param name="kind">"movie" or "show".</param>
    /// <param name="tmdbId">TMDB id.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Status or null.</returns>
    public async Task<SeerrStatus?> StatusAsync(string kind, string tmdbId, CancellationToken ct)
    {
        if (!tmdbId.All(char.IsAsciiDigit))
        {
            return null;
        }

        var reply = await SendAsync(HttpMethod.Get, (kind == "show" ? "tv/" : "movie/") + tmdbId, null, null, ct).ConfigureAwait(false);
        if (!reply.Ok || !RatingParsers.TryParse(reply.Body, out var doc))
        {
            return null;
        }

        using (doc)
        {
            var root = doc!.RootElement;
            if (!root.TryGetProperty("mediaInfo", out var info) || info.ValueKind != JsonValueKind.Object)
            {
                return StatusOf(null, false);
            }

            var hasRequest = info.TryGetProperty("requests", out var r) && r.ValueKind == JsonValueKind.Array && r.GetArrayLength() > 0;
            return StatusOf(RatingParsers.Int(info, "status"), hasRequest);
        }
    }

    /// <summary>Find the Seerr user linked to a Jellyfin user (by Jellyfin user id or user name).</summary>
    /// <param name="jellyfinUserId">Jellyfin user id (N format).</param>
    /// <param name="jellyfinUserName">Jellyfin user name.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Seerr user id or null.</returns>
    public async Task<long?> FindUserAsync(string jellyfinUserId, string jellyfinUserName, CancellationToken ct)
    {
        var reply = await SendAsync(HttpMethod.Get, "user?take=500&skip=0", null, null, ct).ConfigureAwait(false);
        return reply.Ok ? MatchUser(reply.Body, jellyfinUserId, jellyfinUserName) : null;
    }

    /// <summary>Pick the Seerr user for a Jellyfin user from a user list reply.</summary>
    /// <param name="json">Reply of GET /api/v1/user.</param>
    /// <param name="jellyfinUserId">Jellyfin user id.</param>
    /// <param name="jellyfinUserName">Jellyfin user name.</param>
    /// <returns>Seerr user id or null.</returns>
    public static long? MatchUser(string? json, string jellyfinUserId, string jellyfinUserName)
    {
        if (!RatingParsers.TryParse(json, out var doc))
        {
            return null;
        }

        using (doc)
        {
            var root = doc!.RootElement;
            var results = root.ValueKind == JsonValueKind.Object && root.TryGetProperty("results", out var r) ? r : root;
            if (results.ValueKind != JsonValueKind.Array)
            {
                return null;
            }

            foreach (var u in results.EnumerateArray())
            {
                var jfId = RatingParsers.Str(u, "jellyfinUserId")?.Replace("-", string.Empty, StringComparison.Ordinal);
                if (jfId != null && string.Equals(jfId, jellyfinUserId, StringComparison.OrdinalIgnoreCase))
                {
                    return RatingParsers.Int(u, "id");
                }
            }

            foreach (var u in results.EnumerateArray())
            {
                if (string.Equals(RatingParsers.Str(u, "jellyfinUsername"), jellyfinUserName, StringComparison.OrdinalIgnoreCase))
                {
                    return RatingParsers.Int(u, "id");
                }
            }
        }

        return null;
    }

    /// <summary>Make a request as a Seerr user.</summary>
    /// <param name="kind">"movie" or "show".</param>
    /// <param name="tmdbId">TMDB id.</param>
    /// <param name="seerrUserId">Seerr user.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>True when Seerr accepted it.</returns>
    public async Task<bool> RequestAsync(string kind, string tmdbId, long seerrUserId, CancellationToken ct)
    {
        if (!int.TryParse(tmdbId, out var id))
        {
            return false;
        }

        var body = new JsonObject { ["mediaType"] = kind == "show" ? "tv" : "movie", ["mediaId"] = id, ["userId"] = seerrUserId };
        if (kind == "show")
        {
            body["seasons"] = "all";
        }

        var reply = await SendAsync(HttpMethod.Post, "request", body.ToJsonString(), seerrUserId, ct).ConfigureAwait(false);
        return reply.Ok;
    }

    private async Task<ApiReply> SendAsync(HttpMethod method, string pathAndQuery, string? json, long? asUser, CancellationToken ct)
    {
        if (!IsAllowed(method, pathAndQuery) || _base.Length == 0 || _key.Length == 0)
        {
            return new ApiReply(403, null);
        }

        var headers = new Dictionary<string, string> { ["X-Api-Key"] = _key };
        if (asUser is { } u)
        {
            headers["X-Api-User"] = u.ToString(System.Globalization.CultureInfo.InvariantCulture);
        }

        return await _http.SendAsync(method, _base + "/api/v1/" + pathAndQuery, headers, json, false, ct).ConfigureAwait(false);
    }
}
