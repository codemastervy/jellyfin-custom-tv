using System.Text.Json.Serialization;
using System.Xml.Serialization;

namespace Jellyfin.Plugin.HomeMediaTv.Look;

/// <summary>Phase 1 "Look" switches and defaults (dashboard › TV app › Look). Served inside the layout.</summary>
public class LookSettings
{
    /// <summary>Gets or sets a value indicating whether the featured media bar is shown.</summary>
    public bool MediaBar { get; set; } = true;

    /// <summary>Gets or sets the media bar layout: FullBleed, Card or Minimal.</summary>
    public string MediaBarLayout { get; set; } = "FullBleed";

    /// <summary>Gets or sets the media bar source: Random, NewReleases, RecentlyAdded or Favourites.</summary>
    public string MediaBarSource { get; set; } = "Random";

    /// <summary>Gets or sets a value indicating whether the New Releases source and NEW labels are available.</summary>
    public bool NewReleases { get; set; } = true;

    /// <summary>Gets or sets how many days after being added a movie counts as new.</summary>
    public int NewMovieDays { get; set; } = 14;

    /// <summary>Gets or sets how many days after its premiere an unplayed movie counts as new.</summary>
    public int NewPremiereDays { get; set; } = 30;

    /// <summary>Gets or sets how many days after being added an unplayed episode counts as new.</summary>
    public int NewEpisodeDays { get; set; } = 7;

    /// <summary>Gets or sets a value indicating whether muted local trailer previews play in the media bar.</summary>
    public bool TrailerPreview { get; set; }

    /// <summary>Gets or sets a value indicating whether per-row styles are available.</summary>
    public bool RowStyles { get; set; } = true;

    /// <summary>Gets or sets the default row style: Classic, Modern or Carousel.</summary>
    public string DefaultRowStyle { get; set; } = "Classic";

    /// <summary>Gets or sets a value indicating whether 4K/HDR/DV/Atmos/NEW poster labels are shown.</summary>
    public bool PosterLabels { get; set; } = true;

    /// <summary>Gets or sets a value indicating whether detail screen styles are available.</summary>
    public bool DetailStyles { get; set; } = true;

    /// <summary>Gets or sets the default detail style: Classic, Spotlight.</summary>
    public string DefaultDetailStyle { get; set; } = "Classic";

    /// <summary>Gets or sets a value indicating whether the seasonal row is shown.</summary>
    public bool SeasonalRow { get; set; } = true;

    /// <summary>Gets or sets a value indicating whether OLED true black is offered.</summary>
    public bool OledAvailable { get; set; } = true;

    /// <summary>Gets or sets a value indicating whether TVs start in OLED black.</summary>
    public bool OledDefault { get; set; }

    /// <summary>Gets or sets a value indicating whether the first-run setup wizard is shown.</summary>
    public bool SetupWizard { get; set; } = true;

    /// <summary>Gets or sets the seasonal holidays (null = built-in list).</summary>
    [XmlIgnore]
    public List<SeasonalHoliday>? Holidays { get; set; }

    /// <summary>Gets or sets <see cref="Holidays"/> for the settings file. An array, because loading XML turns a list
    /// that isn't set into an empty one, which would drop the built-in holidays.</summary>
    [JsonIgnore]
    [XmlArray("Holidays")]
    public SeasonalHoliday[]? HolidayArray
    {
        get => Holidays?.ToArray();
        set => Holidays = value?.ToList();
    }

    /// <summary>Clamp values into the supported ranges.</summary>
    /// <returns>This.</returns>
    public LookSettings Normalize()
    {
        MediaBarLayout = Pick(MediaBarLayout, "FullBleed", "Card", "Minimal");
        MediaBarSource = Pick(MediaBarSource, "Random", "NewReleases", "RecentlyAdded", "Favourites");
        DefaultRowStyle = Pick(DefaultRowStyle, "Classic", "Modern", "Carousel");
        DefaultDetailStyle = Pick(DefaultDetailStyle, "Classic", "Spotlight");
        NewMovieDays = Math.Clamp(NewMovieDays, 1, 365);
        NewPremiereDays = Math.Clamp(NewPremiereDays, 1, 365);
        NewEpisodeDays = Math.Clamp(NewEpisodeDays, 1, 365);
        Holidays ??= SeasonalCalendar.BuiltIn();
        foreach (var added in SeasonalCalendar.BuiltIn().Where(h => SeasonalCalendar.AddedLater.Contains(h.Key)))
        {
            if (!Holidays.Any(h => h.Key == added.Key))
            {
                Holidays.Add(added);
            }
        }

        return this;
    }

    private static string Pick(string? value, params string[] allowed) =>
        allowed.FirstOrDefault(a => string.Equals(a, value, StringComparison.OrdinalIgnoreCase)) ?? allowed[0];
}
