using Jellyfin.Plugin.HomeMediaTv.Services;

namespace Jellyfin.Plugin.HomeMediaTv.Discovery;

/// <summary>TMDB v3 calls (api.themoviedb.org). Accepts a v3 API key or a v4 read access token.</summary>
public class TmdbClient
{
    /// <summary>The API base.</summary>
    public const string Base = "https://api.themoviedb.org/3/";

    private readonly IApiHttp _http;
    private readonly Func<ServiceSettings> _settings;

    /// <summary>Initializes a new instance of the <see cref="TmdbClient"/> class.</summary>
    /// <param name="http">HTTP.</param>
    /// <param name="settings">Settings source.</param>
    public TmdbClient(IApiHttp http, Func<ServiceSettings> settings)
    {
        _http = http;
        _settings = settings;
    }

    /// <summary>Gets a value indicating whether a key is set.</summary>
    public bool Enabled => _settings().HasTmdb;

    /// <summary>Whether a key is a v4 read access token (a JWT) rather than a v3 API key.</summary>
    /// <param name="key">Key.</param>
    /// <returns>True for a bearer token.</returns>
    public static bool IsBearer(string key) => key.StartsWith("eyJ", StringComparison.Ordinal) && key.Length > 60;

    /// <summary>Build the request URL and headers for a path ("movie/603") and query.</summary>
    /// <param name="key">Key.</param>
    /// <param name="path">Path.</param>
    /// <param name="query">Extra query ("language=en-US").</param>
    /// <returns>URL and headers.</returns>
    public static (string Url, Dictionary<string, string> Headers) Build(string key, string path, string? query)
    {
        var headers = new Dictionary<string, string>();
        var q = string.IsNullOrEmpty(query) ? string.Empty : query;
        if (IsBearer(key))
        {
            headers["Authorization"] = "Bearer " + key;
        }
        else
        {
            q = "api_key=" + Uri.EscapeDataString(key) + (q.Length > 0 ? "&" + q : string.Empty);
        }

        return (Base + path.TrimStart('/') + (q.Length > 0 ? "?" + q : string.Empty), headers);
    }

    /// <summary>GET a TMDB path.</summary>
    /// <param name="path">Path.</param>
    /// <param name="query">Query.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Body or null.</returns>
    public async Task<string?> GetAsync(string path, string? query, CancellationToken ct)
    {
        var key = _settings().TmdbKey;
        if (string.IsNullOrWhiteSpace(key))
        {
            return null;
        }

        var (url, headers) = Build(key.Trim(), path, query);
        var reply = await _http.SendAsync(HttpMethod.Get, url, headers, null, false, ct).ConfigureAwait(false);
        return reply.Ok ? reply.Body : null;
    }
}
