using System.Text;

namespace Jellyfin.Plugin.HomeMediaTv.Services;

/// <summary>Reads a request body without keeping more than a set size in memory.</summary>
public static class BoundedText
{
    /// <summary>Read UTF-8 text.</summary>
    /// <param name="stream">Stream.</param>
    /// <param name="maxBytes">Largest size accepted.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Text, or null when it's larger than <paramref name="maxBytes"/>.</returns>
    public static async Task<string?> ReadAsync(Stream stream, int maxBytes, CancellationToken ct)
    {
        using var buffer = new MemoryStream();
        var chunk = new byte[16 * 1024];
        int n;
        while ((n = await stream.ReadAsync(chunk, ct).ConfigureAwait(false)) > 0)
        {
            if (buffer.Length + n > maxBytes)
            {
                return null;
            }

            buffer.Write(chunk, 0, n);
        }

        return Encoding.UTF8.GetString(buffer.GetBuffer(), 0, (int)buffer.Length);
    }
}
