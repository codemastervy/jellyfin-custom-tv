using System.Globalization;
using System.Text.RegularExpressions;

namespace Jellyfin.Plugin.HomeMediaTv.FastStart;

/// <summary>Best variant of an HLS master playlist.</summary>
/// <param name="Uri">Variant URL.</param>
/// <param name="Bandwidth">Bandwidth.</param>
/// <param name="Width">Width.</param>
/// <param name="Height">Height.</param>
/// <param name="Codecs">CODECS attribute.</param>
public record HlsVariant(string Uri, long? Bandwidth, int? Width, int? Height, string? Codecs);

/// <summary>Reads what fast start needs from an HLS playlist (same rules as the app's HlsPlaylist).</summary>
public static partial class HlsInfo
{
    /// <summary>Whether the text is an HLS playlist.</summary>
    /// <param name="text">Text.</param>
    /// <returns>True for #EXTM3U.</returns>
    public static bool IsPlaylist(string? text) => text != null && text.TrimStart('﻿', ' ', '\r', '\n').StartsWith("#EXTM3U", StringComparison.Ordinal);

    /// <summary>Variants of a master playlist.</summary>
    /// <param name="text">Playlist.</param>
    /// <param name="baseUrl">URL it was read from.</param>
    /// <returns>Variants.</returns>
    public static List<HlsVariant> Variants(string text, string baseUrl)
    {
        var result = new List<HlsVariant>();
        Dictionary<string, string>? pending = null;
        foreach (var raw in text.Split('\n'))
        {
            var line = raw.Trim();
            if (line.StartsWith("#EXT-X-STREAM-INF:", StringComparison.Ordinal))
            {
                pending = Attributes(line["#EXT-X-STREAM-INF:".Length..]);
            }
            else if (pending != null && line.Length > 0 && !line.StartsWith('#'))
            {
                int? w = null, h = null;
                if (pending.TryGetValue("RESOLUTION", out var res))
                {
                    var parts = res.Split('x', 'X');
                    if (parts.Length == 2 && int.TryParse(parts[0], NumberStyles.Integer, CultureInfo.InvariantCulture, out var pw) && int.TryParse(parts[1], NumberStyles.Integer, CultureInfo.InvariantCulture, out var ph))
                    {
                        w = pw;
                        h = ph;
                    }
                }

                long? bw = pending.TryGetValue("BANDWIDTH", out var b) && long.TryParse(b, NumberStyles.Integer, CultureInfo.InvariantCulture, out var pb) ? pb : null;
                result.Add(new HlsVariant(Resolve(baseUrl, line), bw, w, h, pending.GetValueOrDefault("CODECS")));
                pending = null;
            }
        }

        return result;
    }

    /// <summary>Highest resolution, then bandwidth.</summary>
    /// <param name="variants">Variants.</param>
    /// <returns>Best or null.</returns>
    public static HlsVariant? Best(IEnumerable<HlsVariant> variants) =>
        variants.OrderByDescending(v => v.Height ?? 0).ThenByDescending(v => v.Bandwidth ?? 0).FirstOrDefault();

    /// <summary>Split a CODECS list into video and audio codec.</summary>
    /// <param name="codecs">CODECS.</param>
    /// <returns>(video, audio).</returns>
    public static (string? Video, string? Audio) SplitCodecs(string? codecs)
    {
        string? video = null, audio = null;
        foreach (var c in (codecs ?? string.Empty).Split(',').Select(x => x.Trim().ToLowerInvariant()).Where(x => x.Length > 0))
        {
            if (video == null && (c.StartsWith("avc", StringComparison.Ordinal) || c.StartsWith("hvc", StringComparison.Ordinal) || c.StartsWith("hev", StringComparison.Ordinal) || c.StartsWith("dvh", StringComparison.Ordinal) || c.StartsWith("av01", StringComparison.Ordinal) || c.StartsWith("vp", StringComparison.Ordinal)))
            {
                video = c;
            }
            else if (audio == null && (c.StartsWith("mp4a", StringComparison.Ordinal) || c.StartsWith("ac-3", StringComparison.Ordinal) || c.StartsWith("ec-3", StringComparison.Ordinal) || c.StartsWith("opus", StringComparison.Ordinal)))
            {
                audio = c;
            }
        }

        return (video, audio);
    }

    /// <summary>Parse an attribute list.</summary>
    /// <param name="list">Attributes.</param>
    /// <returns>Map.</returns>
    public static Dictionary<string, string> Attributes(string list)
    {
        var map = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        foreach (Match m in AttrRegex().Matches(list))
        {
            map[m.Groups[1].Value] = m.Groups[3].Success ? m.Groups[3].Value : m.Groups[4].Value;
        }

        return map;
    }

    private static string Resolve(string baseUrl, string reference) =>
        Uri.TryCreate(baseUrl, UriKind.Absolute, out var b) && Uri.TryCreate(b, reference, out var u) ? u.AbsoluteUri : reference;

    [GeneratedRegex("([A-Z0-9-]+)=(\"([^\"]*)\"|([^,]*))")]
    private static partial Regex AttrRegex();
}
