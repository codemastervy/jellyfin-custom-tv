using System.Security.Cryptography;
using System.Text;

namespace Jellyfin.Plugin.HomeMediaTv.Channels;

/// <summary>A Jellyfin Live TV channel as the matcher needs it.</summary>
/// <param name="Id">Item id (N format).</param>
/// <param name="ExternalId">Tuner channel id, e.g. "m3u_{tuner}{stream}".</param>
/// <param name="Number">Channel number.</param>
/// <param name="Name">Name.</param>
public record ServerChannel(string Id, string? ExternalId, string? Number, string? Name);

/// <summary>
/// Matches M3U entries to Jellyfin channels. Jellyfin's M3U tuner names channels
/// "m3u_" + Guid(MD5(UTF-16 tuner URL)) + Guid(MD5(UTF-16 stream URL)) (or the tvg-id / channel-id
/// when the tuner uses them); number + name is the backup match.
/// </summary>
public static class ChannelMatcher
{
    /// <summary>Jellyfin's GetMD5().ToString("N") for a string.</summary>
    /// <param name="value">Value.</param>
    /// <returns>32 hex chars.</returns>
    public static string JellyfinMd5(string value) => new Guid(MD5.HashData(Encoding.Unicode.GetBytes(value))).ToString("N");

    /// <summary>Match entries to channels.</summary>
    /// <param name="entries">M3U entries.</param>
    /// <param name="channels">Server channels.</param>
    /// <returns>Channel id to entry.</returns>
    public static Dictionary<string, M3uEntry> Match(IReadOnlyList<M3uEntry> entries, IReadOnlyList<ServerChannel> channels)
    {
        var result = new Dictionary<string, M3uEntry>(StringComparer.OrdinalIgnoreCase);
        var byExternalSuffix = new Dictionary<string, ServerChannel>(StringComparer.OrdinalIgnoreCase);
        foreach (var c in channels)
        {
            if (string.IsNullOrEmpty(c.ExternalId))
            {
                continue;
            }

            // "m3u_" + 32 hex tuner hash + channel part
            var ext = c.ExternalId;
            if (ext.StartsWith("m3u_", StringComparison.OrdinalIgnoreCase) && ext.Length > 36)
            {
                byExternalSuffix.TryAdd(ext[36..], c);
            }

            byExternalSuffix.TryAdd(ext, c);
        }

        var byNumberName = channels
            .Where(c => c.Number != null && c.Name != null)
            .GroupBy(c => Key(c.Number, c.Name))
            .ToDictionary(g => g.Key, g => g.First(), StringComparer.OrdinalIgnoreCase);
        var used = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        foreach (var e in entries)
        {
            ServerChannel? match = null;
            foreach (var candidate in new[] { JellyfinMd5(e.Url), e.TvgId, e.Attributes.GetValueOrDefault("channel-id") })
            {
                if (!string.IsNullOrEmpty(candidate) && byExternalSuffix.TryGetValue(candidate, out var c))
                {
                    match = c;
                    break;
                }
            }

            if (match == null && e.Number != null)
            {
                byNumberName.TryGetValue(Key(e.Number, e.Name), out match);
            }

            if (match != null && used.Add(match.Id))
            {
                result[match.Id] = e;
            }
        }

        return result;
    }

    private static string Key(string? number, string? name) => $"{number?.Trim()}|{name?.Trim()}";
}
