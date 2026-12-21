using System.Net;
using System.Net.Http.Headers;
using System.Text;

namespace Jellyfin.Plugin.HomeMediaTv.Services;

/// <summary>Reply from an API call.</summary>
/// <param name="Status">HTTP status (0 = network error).</param>
/// <param name="Body">Text body (capped) or null.</param>
/// <param name="Bytes">Raw body when bytes were asked for.</param>
/// <param name="ContentType">Content type.</param>
public record ApiReply(int Status, string? Body, byte[]? Bytes = null, string? ContentType = null)
{
    /// <summary>Gets a value indicating whether the call succeeded.</summary>
    public bool Ok => Status is >= 200 and < 300;
}

/// <summary>Outbound JSON/image calls to MDBList, TMDB, Radarr, Sonarr and Seerr. Swappable for tests.</summary>
public interface IApiHttp
{
    /// <summary>Send one request. Redirects are not followed, so keys never go to another host.</summary>
    /// <param name="method">Method.</param>
    /// <param name="url">Absolute URL.</param>
    /// <param name="headers">Headers.</param>
    /// <param name="jsonBody">JSON body or null.</param>
    /// <param name="wantBytes">Return the raw bytes (images).</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Reply.</returns>
    Task<ApiReply> SendAsync(HttpMethod method, string url, IReadOnlyDictionary<string, string>? headers, string? jsonBody, bool wantBytes, CancellationToken ct);
}

/// <summary>Real implementation.</summary>
public class ApiHttp : IApiHttp
{
    private const int MaxBytes = 8 * 1024 * 1024;

    private static readonly HttpClient Client = new(new SocketsHttpHandler
    {
        AllowAutoRedirect = false,
        AutomaticDecompression = DecompressionMethods.All,
        PooledConnectionLifetime = TimeSpan.FromMinutes(5),
    })
    {
        Timeout = TimeSpan.FromSeconds(15),
    };

    /// <inheritdoc />
    public async Task<ApiReply> SendAsync(HttpMethod method, string url, IReadOnlyDictionary<string, string>? headers, string? jsonBody, bool wantBytes, CancellationToken ct)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out var uri) || (uri.Scheme != Uri.UriSchemeHttp && uri.Scheme != Uri.UriSchemeHttps))
        {
            return new ApiReply(0, null);
        }

        try
        {
            using var request = new HttpRequestMessage(method, uri);
            request.Headers.UserAgent.Add(new ProductInfoHeaderValue("HomeMediaTvCompanion", "1.0"));
            request.Headers.Accept.Add(new MediaTypeWithQualityHeaderValue(wantBytes ? "image/*" : "application/json"));
            foreach (var (k, v) in headers ?? new Dictionary<string, string>())
            {
                request.Headers.TryAddWithoutValidation(k, v);
            }

            if (jsonBody != null)
            {
                request.Content = new StringContent(jsonBody, Encoding.UTF8, "application/json");
            }

            using var response = await Client.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, ct).ConfigureAwait(false);
            var code = (int)response.StatusCode;
            var type = response.Content.Headers.ContentType?.MediaType;
            await using var stream = await response.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
            using var buffer = new MemoryStream();
            var chunk = new byte[81920];
            int n;
            while ((n = await stream.ReadAsync(chunk, ct).ConfigureAwait(false)) > 0)
            {
                buffer.Write(chunk, 0, n);
                if (buffer.Length > MaxBytes)
                {
                    return new ApiReply(0, null);
                }
            }

            var bytes = buffer.ToArray();
            return wantBytes ? new ApiReply(code, null, bytes, type) : new ApiReply(code, Encoding.UTF8.GetString(bytes), null, type);
        }
        catch (Exception e) when (e is HttpRequestException or TaskCanceledException or IOException)
        {
            return new ApiReply(0, null);
        }
    }
}
