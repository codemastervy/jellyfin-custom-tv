using Jellyfin.Plugin.HomeMediaTv.Services;

namespace Jellyfin.Plugin.HomeMediaTv.FastStart;

/// <summary>Builds <see cref="FastStartInfo"/> by reading a channel's playlist (with its own headers).</summary>
public static class FastStartProber
{
    /// <summary>Probe one stream.</summary>
    /// <param name="channelId">Channel.</param>
    /// <param name="url">Stream URL.</param>
    /// <param name="headers">#EXTVLCOPT headers.</param>
    /// <param name="now">Unix ms.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Info (container null when unusable).</returns>
    public static async Task<FastStartInfo> ProbeAsync(string channelId, string url, IReadOnlyDictionary<string, string> headers, long now, CancellationToken ct)
    {
        var fetched = await HomeMediaHttp.GetAsync(url, headers, 64 * 1024, null, ct).ConfigureAwait(false);
        return FromFetch(channelId, url, headers, fetched, now);
    }

    /// <summary>Interpret a fetch result (pure; unit-tested).</summary>
    /// <param name="channelId">Channel.</param>
    /// <param name="url">Stream URL.</param>
    /// <param name="headers">Headers.</param>
    /// <param name="fetched">Fetch result.</param>
    /// <param name="now">Unix ms.</param>
    /// <returns>Info.</returns>
    public static FastStartInfo FromFetch(string channelId, string url, IReadOnlyDictionary<string, string> headers, FetchResult fetched, long now)
    {
        var info = new FastStartInfo
        {
            ChannelId = RecentStore.Key(channelId),
            Url = url,
            FinalUrl = fetched.FinalUrl,
            Headers = new Dictionary<string, string>(headers),
            CheckedAt = now,
            Source = "plugin",
        };
        if (fetched.Ok && HlsInfo.IsPlaylist(fetched.Body))
        {
            info.Container = "hls";
            var best = HlsInfo.Best(HlsInfo.Variants(fetched.Body!, fetched.FinalUrl));
            var (v, a) = HlsInfo.SplitCodecs(best?.Codecs);
            // No CODECS in the playlist: assume H.264 (nearly all IPTV); the TV's 8 s fallback covers the rest.
            info.VideoCodec = v ?? (best?.Codecs == null ? "avc1" : null);
            info.AudioCodec = a;
            info.Width = best?.Width;
            info.Height = best?.Height;
            info.Bitrate = best?.Bandwidth;
        }
        else if (fetched.FinalUrl.Split('?')[0].EndsWith(".ts", StringComparison.OrdinalIgnoreCase))
        {
            info.Container = "ts";
            info.VideoCodec = "avc1";
        }

        if (!fetched.Ok)
        {
            info.LastFailureAt = now;
        }

        return info;
    }
}
