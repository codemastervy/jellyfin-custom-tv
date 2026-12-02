using System.Text.Json;
using System.Text.Json.Serialization;

namespace Jellyfin.Plugin.HomeMediaTv;

/// <summary>JSON shared with the Home Media TV app (camelCase, string enums, tolerant reading).</summary>
public static class HomeMediaJson
{
    /// <summary>Gets the serializer options.</summary>
    public static JsonSerializerOptions Options { get; } = new(JsonSerializerDefaults.Web)
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        PropertyNameCaseInsensitive = true,
        DefaultIgnoreCondition = JsonIgnoreCondition.Never,
        Converters = { new JsonStringEnumConverter() },
        WriteIndented = false,
    };

    /// <summary>Serialize with the shared options.</summary>
    /// <typeparam name="T">Type.</typeparam>
    /// <param name="value">Value.</param>
    /// <returns>JSON.</returns>
    public static string Serialize<T>(T value) => JsonSerializer.Serialize(value, Options);

    /// <summary>Deserialize with the shared options; null on bad input.</summary>
    /// <typeparam name="T">Type.</typeparam>
    /// <param name="json">JSON.</param>
    /// <returns>Value or null.</returns>
    public static T? TryDeserialize<T>(string? json)
        where T : class
    {
        if (string.IsNullOrWhiteSpace(json))
        {
            return null;
        }

        try
        {
            return JsonSerializer.Deserialize<T>(json, Options);
        }
        catch (JsonException)
        {
            return null;
        }
    }
}

/// <summary>GET /HomeMediaTv/Version.</summary>
public class PluginVersionInfo
{
    /// <summary>Gets or sets the plugin version.</summary>
    public string? PluginVersion { get; set; }

    /// <summary>Gets or sets the latest released app version.</summary>
    public string? LatestAppVersion { get; set; }

    /// <summary>Gets or sets the release APK URL.</summary>
    public string? ApkUrl { get; set; }

    /// <summary>Gets or sets the release notes.</summary>
    public string? ReleaseNotes { get; set; }

    /// <summary>Gets or sets the release page URL.</summary>
    public string? ReleaseUrl { get; set; }

    /// <summary>Gets or sets when it was published.</summary>
    public string? PublishedAt { get; set; }
}

/// <summary>GET /HomeMediaTv/Countries.</summary>
public class CountriesResponse
{
    /// <summary>Gets or sets the per-channel countries.</summary>
    public List<ChannelCountry> Channels { get; set; } = new();

    /// <summary>Gets or sets the country order.</summary>
    public List<string> Order { get; set; } = new();

    /// <summary>Gets or sets the flags by country.</summary>
    public Dictionary<string, string> Flags { get; set; } = new();

    /// <summary>Gets or sets hidden countries.</summary>
    public List<string> Hidden { get; set; } = new();

    /// <summary>Gets or sets display names by country.</summary>
    public Dictionary<string, string> DisplayNames { get; set; } = new();
}

/// <summary>Country of one channel.</summary>
public class ChannelCountry
{
    /// <summary>Gets or sets the Jellyfin channel item id (N format).</summary>
    public string ChannelId { get; set; } = string.Empty;

    /// <summary>Gets or sets the channel number.</summary>
    public string? Number { get; set; }

    /// <summary>Gets or sets the M3U group-title.</summary>
    public string? Group { get; set; }

    /// <summary>Gets or sets the country.</summary>
    public string Country { get; set; } = string.Empty;

    /// <summary>Gets or sets the flag emoji.</summary>
    public string? Flag { get; set; }
}

/// <summary>Recent channel entry.</summary>
public class RecentChannel
{
    /// <summary>Gets or sets the channel id.</summary>
    public string ChannelId { get; set; } = string.Empty;

    /// <summary>Gets or sets when it was watched (unix ms).</summary>
    public long WatchedAt { get; set; }
}

/// <summary>GET/POST /HomeMediaTv/Recent.</summary>
public class RecentList
{
    /// <summary>Gets or sets the channels, newest first.</summary>
    public List<RecentChannel> Channels { get; set; } = new();
}

/// <summary>GET /HomeMediaTv/FastStart/{id}.</summary>
public class FastStartInfo
{
    /// <summary>Gets or sets the channel id.</summary>
    public string ChannelId { get; set; } = string.Empty;

    /// <summary>Gets or sets the stream URL from the M3U.</summary>
    public string Url { get; set; } = string.Empty;

    /// <summary>Gets or sets the URL after redirects.</summary>
    public string? FinalUrl { get; set; }

    /// <summary>Gets or sets the per-channel HTTP headers (#EXTVLCOPT).</summary>
    public Dictionary<string, string> Headers { get; set; } = new();

    /// <summary>Gets or sets the container (hls / ts).</summary>
    public string? Container { get; set; }

    /// <summary>Gets or sets the video codec.</summary>
    public string? VideoCodec { get; set; }

    /// <summary>Gets or sets the audio codec.</summary>
    public string? AudioCodec { get; set; }

    /// <summary>Gets or sets the width.</summary>
    public int? Width { get; set; }

    /// <summary>Gets or sets the height.</summary>
    public int? Height { get; set; }

    /// <summary>Gets or sets the bitrate.</summary>
    public long? Bitrate { get; set; }

    /// <summary>Gets or sets when it was checked (unix ms).</summary>
    public long CheckedAt { get; set; }

    /// <summary>Gets or sets the last reported failure (unix ms).</summary>
    public long? LastFailureAt { get; set; }

    /// <summary>Gets or sets the source.</summary>
    public string Source { get; set; } = "plugin";
}

/// <summary>POST /HomeMediaTv/Heartbeat.</summary>
public class Heartbeat
{
    /// <summary>Gets or sets the device id.</summary>
    public string DeviceId { get; set; } = string.Empty;

    /// <summary>Gets or sets the device name.</summary>
    public string DeviceName { get; set; } = string.Empty;

    /// <summary>Gets or sets the app version.</summary>
    public string AppVersion { get; set; } = string.Empty;

    /// <summary>Gets or sets the warm channels.</summary>
    public List<string> WarmChannels { get; set; } = new();

    /// <summary>Gets or sets the warm download rate.</summary>
    public long WarmBytesPerSecond { get; set; }

    /// <summary>Gets or sets the channel being watched.</summary>
    public string? WatchingChannelId { get; set; }
}

/// <summary>POST /HomeMediaTv/FastStart/{id}/Result.</summary>
public class StartReport
{
    /// <summary>Gets or sets the channel id.</summary>
    public string ChannelId { get; set; } = string.Empty;

    /// <summary>Gets or sets the method (direct / server).</summary>
    public string Method { get; set; } = string.Empty;

    /// <summary>Gets or sets a value indicating whether it started.</summary>
    public bool Success { get; set; }

    /// <summary>Gets or sets the start time in ms.</summary>
    public long Millis { get; set; }
}
