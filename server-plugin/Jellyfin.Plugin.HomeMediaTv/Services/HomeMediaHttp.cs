using System.Net;
using System.Net.Http.Headers;

namespace Jellyfin.Plugin.HomeMediaTv.Services;

/// <summary>Result of a GET.</summary>
/// <param name="Status">HTTP status (0 = network error).</param>
/// <param name="FinalUrl">URL after redirects.</param>
/// <param name="Body">Body (text, capped) or null.</param>
public record FetchResult(int Status, string FinalUrl, string? Body)
{
    /// <summary>Gets a value indicating whether the call succeeded.</summary>
    public bool Ok => Status is >= 200 and < 300;
}

/// <summary>
/// Outbound HTTP for the allowed plugin calls (theme @imports, GitHub releases, the tuner playlist and channel
/// stream URLs). Redirects are followed manually so per-channel headers are only sent to the stream host
/// and hosts it redirected to (approved condition C4).
/// </summary>
public static class HomeMediaHttp
{
    private static readonly HttpClient Client = new(new SocketsHttpHandler
    {
        AllowAutoRedirect = false,
        AutomaticDecompression = DecompressionMethods.All,
        PooledConnectionLifetime = TimeSpan.FromMinutes(5),
    })
    {
        Timeout = TimeSpan.FromSeconds(10),
    };

    /// <summary>GET with scoped headers.</summary>
    /// <param name="url">URL.</param>
    /// <param name="scopedHeaders">Headers for the stream host and its redirect targets only.</param>
    /// <param name="maxBytes">Body cap.</param>
    /// <param name="extraHeaders">Headers for this request only (not carried over redirects to other hosts).</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Result.</returns>
    public static async Task<FetchResult> GetAsync(string url, IReadOnlyDictionary<string, string>? scopedHeaders, int maxBytes, IReadOnlyDictionary<string, string>? extraHeaders, CancellationToken ct)
    {
        var allowedHosts = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        if (Uri.TryCreate(url, UriKind.Absolute, out var first))
        {
            allowedHosts.Add(first.Host);
        }

        var current = url;
        try
        {
            for (var hop = 0; hop < 8; hop++)
            {
                if (!Uri.TryCreate(current, UriKind.Absolute, out var uri) || (uri.Scheme != Uri.UriSchemeHttp && uri.Scheme != Uri.UriSchemeHttps))
                {
                    return new FetchResult(0, current, null);
                }

                using var request = new HttpRequestMessage(HttpMethod.Get, uri);
                request.Headers.UserAgent.Add(new ProductInfoHeaderValue("HomeMediaTvCompanion", "1.0"));
                if (scopedHeaders != null && allowedHosts.Contains(uri.Host))
                {
                    foreach (var (k, v) in scopedHeaders)
                    {
                        request.Headers.Remove(k);
                        request.Headers.TryAddWithoutValidation(k, v);
                    }
                }

                if (extraHeaders != null && hop == 0)
                {
                    foreach (var (k, v) in extraHeaders)
                    {
                        request.Headers.TryAddWithoutValidation(k, v);
                    }
                }

                using var response = await Client.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, ct).ConfigureAwait(false);
                var code = (int)response.StatusCode;
                if (code is >= 300 and < 400 && response.Headers.Location is { } location)
                {
                    var next = new Uri(uri, location);
                    if (allowedHosts.Contains(uri.Host))
                    {
                        allowedHosts.Add(next.Host);
                    }

                    current = next.AbsoluteUri; // ToString() would undo escapes such as %2B in signed links
                    continue;
                }

                string? body = null;
                if (response.IsSuccessStatusCode)
                {
                    await using var stream = await response.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
                    using var buffer = new MemoryStream();
                    var chunk = new byte[Math.Min(maxBytes, 64 * 1024)];
                    int n;
                    while (buffer.Length < maxBytes && (n = await stream.ReadAsync(chunk.AsMemory(0, (int)Math.Min(chunk.Length, maxBytes - buffer.Length)), ct).ConfigureAwait(false)) > 0)
                    {
                        buffer.Write(chunk, 0, n);
                    }

                    body = System.Text.Encoding.UTF8.GetString(buffer.GetBuffer(), 0, (int)buffer.Length);
                }

                return new FetchResult(code, current, body);
            }
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or IOException)
        {
            return new FetchResult(0, current, null);
        }

        return new FetchResult(0, current, null);
    }
}
