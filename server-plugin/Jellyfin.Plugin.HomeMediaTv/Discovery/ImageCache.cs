using System.Text.RegularExpressions;
using Jellyfin.Plugin.HomeMediaTv.Services;

namespace Jellyfin.Plugin.HomeMediaTv.Discovery;

/// <summary>TMDB images fetched by the plugin and kept on disk (plugin data folder, capped at 200 MB), so TVs never call TMDB.</summary>
public partial class ImageCache
{
    private const long CapBytes = 200L * 1024 * 1024;
    private static readonly string[] Sizes = { "w185", "w342", "w500", "w780", "w1280" };
    private readonly IApiHttp _http;
    private readonly string _dir;
    private readonly SemaphoreSlim _gate = new(4);

    /// <summary>Initializes a new instance of the <see cref="ImageCache"/> class.</summary>
    /// <param name="http">HTTP.</param>
    /// <param name="dir">Folder.</param>
    public ImageCache(IApiHttp http, string dir)
    {
        _http = http;
        _dir = dir;
    }

    /// <summary>The TV-facing path for a TMDB image path ("/abc.jpg").</summary>
    /// <param name="size">Size.</param>
    /// <param name="tmdbPath">TMDB path.</param>
    /// <returns>"HomeMediaTv/Image/w342/abc.jpg" or null.</returns>
    public static string? UrlFor(string size, string? tmdbPath)
    {
        var file = tmdbPath?.TrimStart('/');
        return file != null && IsValid(size, file) ? $"HomeMediaTv/Image/{size}/{file}" : null;
    }

    /// <summary>Whether a size and file name are acceptable.</summary>
    /// <param name="size">Size.</param>
    /// <param name="file">File.</param>
    /// <returns>True when valid.</returns>
    public static bool IsValid(string size, string file) => Sizes.Contains(size) && FilePattern().IsMatch(file);

    /// <summary>Get an image, fetching it once from image.tmdb.org.</summary>
    /// <param name="size">Size.</param>
    /// <param name="file">File.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Bytes and type, or null.</returns>
    public async Task<(byte[] Bytes, string Type)?> GetAsync(string size, string file, CancellationToken ct)
    {
        if (!IsValid(size, file))
        {
            return null;
        }

        var type = file.EndsWith(".png", StringComparison.OrdinalIgnoreCase) ? "image/png" : "image/jpeg";
        var path = Path.Combine(_dir, size + "_" + file);
        if (await ReadAsync(path, ct).ConfigureAwait(false) is { } cached)
        {
            return (cached, type);
        }

        await _gate.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            // another request may have fetched it while this one waited
            if (await ReadAsync(path, ct).ConfigureAwait(false) is { } fetched)
            {
                return (fetched, type);
            }

            var reply = await _http.SendAsync(HttpMethod.Get, $"https://image.tmdb.org/t/p/{size}/{file}", null, null, true, ct).ConfigureAwait(false);
            if (!reply.Ok || reply.Bytes is not { Length: > 0 } bytes)
            {
                return null;
            }

            try
            {
                Directory.CreateDirectory(_dir);
                var tmp = path + "." + Guid.NewGuid().ToString("N") + ".tmp"; // never let a half-written picture be served
                await File.WriteAllBytesAsync(tmp, bytes, ct).ConfigureAwait(false);
                File.Move(tmp, path, true);
                Trim();
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                // serve anyway
            }

            return (bytes, type);
        }
        finally
        {
            _gate.Release();
        }
    }

    private static async Task<byte[]?> ReadAsync(string path, CancellationToken ct)
    {
        try
        {
            if (!File.Exists(path))
            {
                return null;
            }

            var bytes = await File.ReadAllBytesAsync(path, ct).ConfigureAwait(false);
            File.SetLastAccessTimeUtc(path, DateTime.UtcNow);
            return bytes;
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            return null; // trimmed meanwhile, or not readable: fetch it again
        }
    }

    private void Trim()
    {
        var files = new DirectoryInfo(_dir).GetFiles().OrderBy(f => f.LastAccessTimeUtc).ToList();
        var total = files.Sum(f => f.Length);
        foreach (var f in files)
        {
            if (total <= CapBytes)
            {
                break;
            }

            total -= f.Length;
            f.Delete();
        }
    }

    [GeneratedRegex("^[A-Za-z0-9_-]{4,64}\\.(jpg|png)$")]
    private static partial Regex FilePattern();
}
