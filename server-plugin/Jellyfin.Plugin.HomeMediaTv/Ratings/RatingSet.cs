using System.Globalization;

namespace Jellyfin.Plugin.HomeMediaTv.Ratings;

/// <summary>External ratings for one title (from MDBList and TMDB). Null means unknown.</summary>
public class RatingSet
{
    /// <summary>Gets or sets the IMDb rating (0–10).</summary>
    public double? Imdb { get; set; }

    /// <summary>Gets or sets the IMDb vote count.</summary>
    public long? ImdbVotes { get; set; }

    /// <summary>Gets or sets the TMDB vote average (0–10).</summary>
    public double? Tmdb { get; set; }

    /// <summary>Gets or sets the TMDB vote count.</summary>
    public long? TmdbVotes { get; set; }

    /// <summary>Gets or sets the Rotten Tomatoes critics score (0–100).</summary>
    public int? RtCritics { get; set; }

    /// <summary>Gets or sets the Rotten Tomatoes audience score (0–100).</summary>
    public int? RtAudience { get; set; }

    /// <summary>Gets or sets the Metacritic score (0–100).</summary>
    public int? Metacritic { get; set; }

    /// <summary>Gets or sets the Letterboxd rating (0–5).</summary>
    public double? Letterboxd { get; set; }

    /// <summary>Gets or sets the Trakt score (0–100).</summary>
    public int? Trakt { get; set; }

    /// <summary>Gets or sets when MDBList was last asked (unix ms, 0 = never).</summary>
    public long MdbListAt { get; set; }

    /// <summary>Gets or sets when TMDB was last asked (unix ms, 0 = never).</summary>
    public long TmdbAt { get; set; }

    /// <summary>Gets or sets the release year, used for the cache lifetime.</summary>
    public int? Year { get; set; }

    /// <summary>Gets a value indicating whether nothing is known.</summary>
    public bool IsEmpty => Imdb == null && Tmdb == null && RtCritics == null && RtAudience == null && Metacritic == null && Letterboxd == null && Trakt == null;

    /// <summary>Score on a 0–100 scale for sorting by a source ("imdb", "tmdb", "rt").</summary>
    /// <param name="source">Source.</param>
    /// <returns>Score or null.</returns>
    public double? Score(string source) => source switch
    {
        "imdb" => Imdb * 10,
        "tmdb" => Tmdb * 10,
        "rt" => RtCritics,
        _ => null,
    };

    /// <summary>A copy that can be changed without touching this one.</summary>
    /// <returns>Copy.</returns>
    public RatingSet Copy() => (RatingSet)MemberwiseClone();

    /// <summary>Text chips for the TV, best known sources first ("IMDb 7.8", "RT 91%").</summary>
    /// <returns>Chips.</returns>
    public IReadOnlyList<string> Chips()
    {
        var c = CultureInfo.InvariantCulture;
        var chips = new List<string>();
        if (Imdb is { } imdb)
        {
            chips.Add("IMDb " + imdb.ToString("0.0", c));
        }

        if (RtCritics is { } rt)
        {
            chips.Add("RT " + rt.ToString(c) + "%");
        }

        if (RtAudience is { } pop)
        {
            chips.Add("Audience " + pop.ToString(c) + "%");
        }

        if (Metacritic is { } mc)
        {
            chips.Add("Metacritic " + mc.ToString(c));
        }

        if (Tmdb is { } tmdb && (TmdbVotes ?? 0) > 0)
        {
            chips.Add("TMDB " + tmdb.ToString("0.0", c));
        }

        if (Letterboxd is { } lb)
        {
            chips.Add("Letterboxd " + lb.ToString("0.0", c));
        }

        if (Trakt is { } trakt)
        {
            chips.Add("Trakt " + trakt.ToString(c) + "%");
        }

        return chips;
    }
}
