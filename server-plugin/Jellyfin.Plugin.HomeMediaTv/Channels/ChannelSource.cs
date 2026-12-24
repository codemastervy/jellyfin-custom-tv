using Jellyfin.Data.Enums;
using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.Services;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.LiveTv;
using MediaBrowser.Model.LiveTv;
using Microsoft.Extensions.Logging;

namespace Jellyfin.Plugin.HomeMediaTv.Channels;

/// <summary>A Jellyfin channel with its M3U data.</summary>
/// <param name="ChannelId">Item id (N).</param>
/// <param name="Number">Number.</param>
/// <param name="Name">Name.</param>
/// <param name="Entry">M3U entry.</param>
public record KnownChannel(string ChannelId, string? Number, string? Name, M3uEntry Entry);

/// <summary>
/// Reads the M3U tuners configured in Jellyfin (read-only) and matches their entries to the Live TV
/// channels. Refreshed after Jellyfin's guide refresh and daily.
/// </summary>
public class ChannelSource
{
    private readonly IConfigurationManager _config;
    private readonly ILibraryManager _library;
    private readonly ILogger<ChannelSource> _logger;
    private readonly SemaphoreSlim _refreshLock = new(1, 1);
    private static readonly TimeSpan RetryAfter = TimeSpan.FromMinutes(5);
    private Dictionary<string, KnownChannel> _channels = new(StringComparer.OrdinalIgnoreCase);
    private DateTime? _retryAt;

    /// <summary>Initializes a new instance of the <see cref="ChannelSource"/> class.</summary>
    /// <param name="config">Configuration manager.</param>
    /// <param name="library">Library manager.</param>
    /// <param name="logger">Logger.</param>
    public ChannelSource(IConfigurationManager config, ILibraryManager library, ILogger<ChannelSource> logger)
    {
        _config = config;
        _library = library;
        _logger = logger;
    }

    /// <summary>Gets when the channels were last loaded.</summary>
    public DateTime? LoadedAt { get; private set; }

    /// <summary>Gets the matched channels.</summary>
    public IReadOnlyDictionary<string, KnownChannel> Channels => _channels;

    /// <summary>A channel by id (any id format).</summary>
    /// <param name="channelId">Id.</param>
    /// <returns>Channel or null.</returns>
    public KnownChannel? Get(string channelId) => _channels.GetValueOrDefault(RecentStore.Key(channelId));

    /// <summary>Load if never loaded.</summary>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Task.</returns>
    public async Task EnsureLoadedAsync(CancellationToken ct)
    {
        // never loaded, or a playlist couldn't be read last time (the server often starts before the network is up)
        if (LoadedAt == null ? _retryAt is not { } first || DateTime.UtcNow >= first : _retryAt is { } again && DateTime.UtcNow >= again)
        {
            await RefreshAsync(ct).ConfigureAwait(false);
        }
    }

    /// <summary>Reload tuner playlists and re-match.</summary>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Task.</returns>
    public async Task RefreshAsync(CancellationToken ct)
    {
        await _refreshLock.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            var entries = new List<M3uEntry>();
            var missing = 0;
            var options = _config.GetConfiguration("livetv") as LiveTvOptions;
            foreach (var tuner in options?.TunerHosts ?? Array.Empty<TunerHostInfo>())
            {
                if (!string.Equals(tuner.Type, "m3u", StringComparison.OrdinalIgnoreCase) || string.IsNullOrWhiteSpace(tuner.Url))
                {
                    continue;
                }

                var text = await ReadPlaylistAsync(tuner.Url, ct).ConfigureAwait(false);
                if (text != null)
                {
                    entries.AddRange(M3uReader.Parse(text));
                }
                else
                {
                    missing++;
                }
            }

            var items = _library.GetItemList(new InternalItemsQuery { IncludeItemTypes = new[] { BaseItemKind.TvChannel } });
            var server = items.OfType<LiveTvChannel>()
                .Select(c => new ServerChannel(c.Id.ToString("N"), c.ExternalId, c.Number, c.Name))
                .ToList();
            var matched = ChannelMatcher.Match(entries, server);
            var byId = server.ToDictionary(s => s.Id, StringComparer.OrdinalIgnoreCase);
            var fresh = matched.ToDictionary(
                m => m.Key,
                m => new KnownChannel(m.Key, byId[m.Key].Number, byId[m.Key].Name, m.Value),
                StringComparer.OrdinalIgnoreCase);
            _channels = missing > 0 ? KeepKnown(fresh, _channels, byId.Keys) : fresh;
            _retryAt = missing > 0 ? DateTime.UtcNow + RetryAfter : null;
            LoadedAt = DateTime.UtcNow;
            if (missing > 0)
            {
                _logger.LogWarning("Home Media TV: {Missing} tuner playlist(s) could not be read; keeping the channels already known and trying again in 5 minutes", missing);
            }

            _logger.LogInformation("Home Media TV: matched {Matched} of {Entries} playlist channels to {Channels} Live TV channels", _channels.Count, entries.Count, server.Count);
        }
        catch (Exception e) when (e is not OperationCanceledException)
        {
            _retryAt = DateTime.UtcNow + RetryAfter;
            _logger.LogWarning(e, "Home Media TV: could not read the tuner playlists");
        }
        finally
        {
            _refreshLock.Release();
        }
    }

    /// <summary>The new channels plus the ones known before that are still on the server. Used when a playlist couldn't be read.</summary>
    /// <param name="fresh">Channels just matched.</param>
    /// <param name="known">Channels known before.</param>
    /// <param name="onServer">Ids of the server's channels.</param>
    /// <returns>Channels.</returns>
    public static Dictionary<string, KnownChannel> KeepKnown(Dictionary<string, KnownChannel> fresh, IReadOnlyDictionary<string, KnownChannel> known, IEnumerable<string> onServer)
    {
        var result = new Dictionary<string, KnownChannel>(fresh, StringComparer.OrdinalIgnoreCase);
        foreach (var id in onServer)
        {
            if (known.TryGetValue(id, out var old))
            {
                result.TryAdd(id, old);
            }
        }

        return result;
    }

    private static async Task<string?> ReadPlaylistAsync(string location, CancellationToken ct)
    {
        if (location.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || location.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
        {
            var r = await HomeMediaHttp.GetAsync(location, null, 32 * 1024 * 1024, null, ct).ConfigureAwait(false);
            return r.Ok ? r.Body : null;
        }

        return File.Exists(location) ? await File.ReadAllTextAsync(location, ct).ConfigureAwait(false) : null;
    }

    /// <summary>Countries response for the app.</summary>
    /// <param name="config">Plugin configuration.</param>
    /// <returns>Response.</returns>
    public CountriesResponse Countries(PluginConfiguration config) => BuildCountries(_channels.Values, config);

    /// <summary>Build the countries response (pure; unit-tested).</summary>
    /// <param name="channels">Channels.</param>
    /// <param name="config">Configuration.</param>
    /// <returns>Response.</returns>
    public static CountriesResponse BuildCountries(IEnumerable<KnownChannel> channels, PluginConfiguration config)
    {
        var layout = config.Layout;
        var response = new CountriesResponse();
        foreach (var c in channels.OrderBy(c => double.TryParse(c.Number, System.Globalization.NumberStyles.Float, System.Globalization.CultureInfo.InvariantCulture, out var n) ? n : double.MaxValue))
        {
            var country = CountryRules.CountryOf(c.Entry.Group, config.GroupOverrides);
            response.Channels.Add(new ChannelCountry
            {
                ChannelId = c.ChannelId,
                Number = c.Number,
                Group = c.Entry.Group,
                Country = country,
                Flag = CountryRules.FlagOf(country, layout),
            });
        }

        response.Order = layout.Countries.Select(c => c.Name)
            .Concat(response.Channels.Select(c => c.Country).Distinct().OrderBy(x => x, StringComparer.Ordinal))
            .Distinct().ToList();
        foreach (var country in response.Order)
        {
            var flag = CountryRules.FlagOf(country, layout);
            if (flag != null)
            {
                response.Flags[country] = flag;
            }
        }

        response.Hidden = layout.Countries.Where(c => !c.Visible).Select(c => c.Name).ToList();
        response.DisplayNames = layout.Countries.Where(c => !string.IsNullOrWhiteSpace(c.DisplayName)).ToDictionary(c => c.Name, c => c.DisplayName!);
        return response;
    }
}
