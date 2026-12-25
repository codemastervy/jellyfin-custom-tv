using System.Text.Json.Serialization;
using System.Xml.Serialization;
using Jellyfin.Plugin.HomeMediaTv.Discovery;
using Jellyfin.Plugin.HomeMediaTv.Look;
using Jellyfin.Plugin.HomeMediaTv.Player;

namespace Jellyfin.Plugin.HomeMediaTv.Configuration;

/// <summary>Screen the app opens into.</summary>
public enum StartScreen
{
    /// <summary>Home.</summary>
    Home,

    /// <summary>Live TV.</summary>
    LiveTv,

    /// <summary>The last channel watched.</summary>
    LastChannel,
}

/// <summary>A home row and whether it is shown.</summary>
public class HomeRowSetting
{
    /// <summary>Gets or sets the row id.</summary>
    public string Id { get; set; } = string.Empty;

    /// <summary>Gets or sets a value indicating whether the row is shown.</summary>
    public bool Enabled { get; set; } = true;
}

/// <summary>A country row.</summary>
public class CountrySetting
{
    /// <summary>Gets or sets the country name.</summary>
    public string Name { get; set; } = string.Empty;

    /// <summary>Gets or sets the display name (null = name).</summary>
    public string? DisplayName { get; set; }

    /// <summary>Gets or sets the flag emoji.</summary>
    public string? Flag { get; set; }

    /// <summary>Gets or sets a value indicating whether the row is shown.</summary>
    public bool Visible { get; set; } = true;
}

/// <summary>Fast-start settings.</summary>
public class FastStartSettings
{
    /// <summary>Gets or sets a value indicating whether TVs may play channels directly.</summary>
    public bool DirectPlay { get; set; } = true;

    /// <summary>Gets or sets how many recent channels (all users) get stream info cached.</summary>
    public int RecentToCache { get; set; } = 30;

    /// <summary>Gets or sets how many channels each TV keeps warm (0-5).</summary>
    public int WarmCount { get; set; } = 2;

    /// <summary>Gets or sets a value indicating whether warming only happens while the TV is in use.</summary>
    public bool WarmOnlyWhileActive { get; set; } = true;

    /// <summary>Gets or sets the direct play fallback timeout.</summary>
    public int WarmupTimeoutSeconds { get; set; } = 8;
}

/// <summary>Screensaver settings.</summary>
public class ScreensaverSettings
{
    /// <summary>Gets or sets the idle minutes.</summary>
    public int IdleMinutes { get; set; } = 5;

    /// <summary>Gets or sets a value indicating whether the clock is shown.</summary>
    public bool ShowClock { get; set; } = true;
}

/// <summary>Theme settings.</summary>
public class ThemeSettings
{
    /// <summary>Gets or sets the mode: "follow" (web theme) or "manual".</summary>
    public string Mode { get; set; } = "follow";

    /// <summary>Gets or sets the manual accent colour.</summary>
    public string? Accent { get; set; }

    /// <summary>Gets or sets the manual background colour.</summary>
    public string? Background { get; set; }

    /// <summary>Gets or sets the manual logo URL.</summary>
    public string? LogoUrl { get; set; }
}

/// <summary>The TV layout chosen by the admin (GET /HomeMediaTv/Layout). Mirrors the app's TvLayout.</summary>
public class TvLayout
{
    /// <summary>Row id.</summary>
    public const string RowFeatured = "featured";

    /// <summary>Row id.</summary>
    public const string RowRecent = "recentChannels";

    /// <summary>Row id.</summary>
    public const string RowFavourites = "favouriteChannels";

    /// <summary>Row id.</summary>
    public const string RowContinue = "continueWatching";

    /// <summary>Row id.</summary>
    public const string RowNextUp = "nextUp";

    /// <summary>Row id.</summary>
    public const string RowLatest = "latestMedia";

    /// <summary>Row id.</summary>
    public const string RowCountries = "countryRows";

    /// <summary>Gets or sets the start screen.</summary>
    public StartScreen StartScreen { get; set; } = StartScreen.Home;

    /// <summary>Gets or sets the home rows in order.</summary>
    [XmlIgnore]
    public List<HomeRowSetting> HomeRows { get; set; } = DefaultHomeRows();

    /// <summary>Gets or sets <see cref="HomeRows"/> for the settings file. An array, because loading XML adds to a list
    /// that already has the default rows, which would put them back in the default order at every restart.</summary>
    [JsonIgnore]
    [XmlArray("HomeRows")]
    public HomeRowSetting[] HomeRowArray
    {
        get => HomeRows.ToArray();
        set => HomeRows = value.ToList();
    }

    /// <summary>Gets or sets the country rows in order.</summary>
    [XmlIgnore]
    public List<CountrySetting> Countries { get; set; } = DefaultCountries();

    /// <summary>Gets or sets <see cref="Countries"/> for the settings file (an array, see <see cref="HomeRowArray"/>).</summary>
    [JsonIgnore]
    [XmlArray("Countries")]
    public CountrySetting[] CountryArray
    {
        get => Countries.ToArray();
        set => Countries = value.ToList();
    }

    /// <summary>Gets or sets the channel cap per row.</summary>
    public int MaxChannelsPerRow { get; set; } = 80;

    /// <summary>Gets or sets the channel number entry delay.</summary>
    public int NumberEntryDelayMs { get; set; } = 1500;

    /// <summary>Gets or sets a value indicating whether the starting screen is shown.</summary>
    public bool ShowStartingScreen { get; set; } = true;

    /// <summary>Gets or sets a value indicating whether the mini guide is enabled.</summary>
    public bool MiniGuideEnabled { get; set; } = true;

    /// <summary>Gets or sets the fast-start settings.</summary>
    public FastStartSettings FastStart { get; set; } = new();

    /// <summary>Gets or sets the screensaver settings.</summary>
    public ScreensaverSettings Screensaver { get; set; } = new();

    /// <summary>Gets or sets the theme settings.</summary>
    public ThemeSettings Theme { get; set; } = new();

    /// <summary>Gets or sets the Look switches and defaults (media bar, rows, labels, details, seasonal, OLED).</summary>
    public LookSettings Look { get; set; } = new();

    /// <summary>Gets or sets the Discovery switches (ratings, charts, calendar, Smart Search). No keys.</summary>
    public DiscoverySettings Discovery { get; set; } = new();

    /// <summary>Gets or sets the Player and Live TV switches.</summary>
    public PlayerSettings Player { get; set; } = new();

    /// <summary>Gets or sets the Family and sync switches.</summary>
    public Family.FamilySettings Family { get; set; } = new();

    /// <summary>Gets or sets a value indicating whether each TV may override settings.</summary>
    public bool AllowTvOverrides { get; set; } = true;

    /// <summary>Default home rows.</summary>
    /// <returns>Rows.</returns>
    public static List<HomeRowSetting> DefaultHomeRows() =>
        new[] { RowFeatured, RowRecent, RowFavourites, RowContinue, RowNextUp, RowLatest, RowCountries }
            .Select(id => new HomeRowSetting { Id = id }).ToList();

    /// <summary>Default countries in the agreed order.</summary>
    /// <returns>Countries.</returns>
    public static List<CountrySetting> DefaultCountries() => new()
    {
        new() { Name = "New Zealand", Flag = "🇳🇿" },
        new() { Name = "India", Flag = "🇮🇳" },
        new() { Name = "Australia", Flag = "🇦🇺" },
        new() { Name = "United Kingdom", Flag = "🇬🇧" },
        new() { Name = "Canada", Flag = "🇨🇦" },
        new() { Name = "Pakistan", Flag = "🇵🇰" },
        new() { Name = "United States", Flag = "🇺🇸" },
    };

    /// <summary>Clamp values into the supported ranges and add missing defaults.</summary>
    /// <returns>This layout.</returns>
    public TvLayout Normalize()
    {
        HomeRows ??= DefaultHomeRows();
        foreach (var row in DefaultHomeRows())
        {
            if (!HomeRows.Any(r => r.Id == row.Id))
            {
                HomeRows.Add(row);
            }
        }

        HomeRows = HomeRows.Where(r => !string.IsNullOrWhiteSpace(r.Id)).GroupBy(r => r.Id).Select(g => g.First()).ToList();
        Countries ??= DefaultCountries();
        Countries = Countries.Where(c => !string.IsNullOrWhiteSpace(c.Name)).GroupBy(c => c.Name).Select(g => g.First()).ToList();
        MaxChannelsPerRow = Math.Clamp(MaxChannelsPerRow, 1, 500);
        NumberEntryDelayMs = Math.Clamp(NumberEntryDelayMs, 500, 5000);
        FastStart ??= new FastStartSettings();
        FastStart.WarmCount = Math.Clamp(FastStart.WarmCount, 0, 5);
        FastStart.RecentToCache = Math.Clamp(FastStart.RecentToCache, 0, 200);
        FastStart.WarmupTimeoutSeconds = Math.Clamp(FastStart.WarmupTimeoutSeconds, 3, 30);
        Screensaver ??= new ScreensaverSettings();
        Theme ??= new ThemeSettings();
        Look = (Look ?? new LookSettings()).Normalize();
        Discovery = (Discovery ?? new DiscoverySettings()).Normalize();
        Player = (Player ?? new PlayerSettings()).Normalize();
        Family = (Family ?? new Family.FamilySettings()).Normalize();
        return this;
    }
}
