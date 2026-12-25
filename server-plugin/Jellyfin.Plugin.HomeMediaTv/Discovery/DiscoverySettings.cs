using System.Text.Json.Serialization;
using System.Xml.Serialization;

namespace Jellyfin.Plugin.HomeMediaTv.Discovery;

/// <summary>Phase 2 "Discovery" switches (dashboard › TV app › Discovery). Served inside the layout; holds no keys.</summary>
public class DiscoverySettings
{
    /// <summary>Chart id: TMDB trending movies (week).</summary>
    public const string TrendingMovies = "trending-movies";

    /// <summary>Chart id: TMDB trending shows (week).</summary>
    public const string TrendingShows = "trending-shows";

    /// <summary>Chart id: TMDB popular movies.</summary>
    public const string PopularMovies = "popular-movies";

    /// <summary>Chart id: TMDB popular shows.</summary>
    public const string PopularShows = "popular-shows";

    /// <summary>Chart id: IMDb Top 250 (an MDBList list).</summary>
    public const string ImdbTop = "imdb-top";

    /// <summary>Gets all chart ids in their default order.</summary>
    public static IReadOnlyList<string> AllCharts { get; } = new[] { TrendingMovies, TrendingShows, PopularMovies, PopularShows, ImdbTop };

    /// <summary>Gets or sets a value indicating whether MDBList/TMDB ratings are shown (idle until keys are set).</summary>
    public bool Ratings { get; set; } = true;

    /// <summary>Gets or sets a value indicating whether personal ratings are available.</summary>
    public bool PersonalRatings { get; set; } = true;

    /// <summary>Gets or sets a value indicating whether chart rows are shown on Home (idle until keys are set).</summary>
    public bool ChartRows { get; set; } = true;

    /// <summary>Gets or sets the chart rows to show, in order.</summary>
    [XmlIgnore]
    public List<string> Charts { get; set; } = AllCharts.ToList();

    /// <summary>Gets or sets <see cref="Charts"/> for the settings file. An array, because loading XML adds to a list
    /// that already has every chart, which would bring hidden charts back at every restart.</summary>
    [JsonIgnore]
    [XmlArray("Charts")]
    public string[] ChartArray
    {
        get => Charts.ToArray();
        set => Charts = value.ToList();
    }

    /// <summary>Gets or sets a value indicating whether titles can be added to Radarr/Sonarr (experimental, off by default).</summary>
    public bool ArrAdd { get; set; }

    /// <summary>Gets or sets who may add titles: "Admins" or "Everyone".</summary>
    public string ArrAddWho { get; set; } = "Admins";

    /// <summary>Gets or sets a value indicating whether the calendar of upcoming Radarr/Sonarr releases is shown.</summary>
    public bool Calendar { get; set; } = true;

    /// <summary>Gets or sets how many days ahead the calendar shows.</summary>
    public int CalendarDays { get; set; } = 30;

    /// <summary>Gets or sets a value indicating whether Smart Search is on (experimental, off by default).</summary>
    public bool SmartSearch { get; set; }

    /// <summary>Clamp values and drop unknown charts.</summary>
    /// <returns>This.</returns>
    public DiscoverySettings Normalize()
    {
        Charts = (Charts ?? AllCharts.ToList()).Where(c => AllCharts.Contains(c)).Distinct().ToList();
        ArrAddWho = ArrAddWho == "Everyone" ? "Everyone" : "Admins";
        CalendarDays = Math.Clamp(CalendarDays, 1, 90);
        return this;
    }
}
