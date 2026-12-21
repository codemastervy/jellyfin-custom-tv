using System.Text.Json;
using Jellyfin.Plugin.HomeMediaTv.Ratings;

namespace Jellyfin.Plugin.HomeMediaTv.Discovery;

/// <summary>A title from a chart or a calendar (not necessarily in the library).</summary>
public class ChartTitle
{
    /// <summary>Gets or sets "movie" or "show".</summary>
    public string Kind { get; set; } = "movie";

    /// <summary>Gets or sets the TMDB id.</summary>
    public string? TmdbId { get; set; }

    /// <summary>Gets or sets the IMDb id.</summary>
    public string? ImdbId { get; set; }

    /// <summary>Gets or sets the TVDB id.</summary>
    public string? TvdbId { get; set; }

    /// <summary>Gets or sets the title.</summary>
    public string Title { get; set; } = string.Empty;

    /// <summary>Gets or sets the year.</summary>
    public int? Year { get; set; }

    /// <summary>Gets or sets the overview.</summary>
    public string? Overview { get; set; }

    /// <summary>Gets or sets the TMDB poster path ("/abc.jpg").</summary>
    public string? PosterPath { get; set; }

    /// <summary>Gets or sets the TMDB backdrop path.</summary>
    public string? BackdropPath { get; set; }

    /// <summary>Gets the ratings reference for this title.</summary>
    public TitleRef Ref => new(Kind, TmdbId, ImdbId, Year);
}

/// <summary>One chart row entry for the TV: an owned item or a "ghost" title.</summary>
/// <param name="ItemId">Library item (N format) when owned.</param>
/// <param name="Ghost">The title when not owned.</param>
public record ChartEntry(string? ItemId, GhostTitle? Ghost);

/// <summary>A title that isn't in the library.</summary>
/// <param name="Kind">"movie" or "show".</param>
/// <param name="TmdbId">TMDB id.</param>
/// <param name="Title">Title.</param>
/// <param name="Year">Year.</param>
/// <param name="Overview">Overview.</param>
/// <param name="PosterUrl">Poster through the plugin (/HomeMediaTv/Image/…) or null.</param>
/// <param name="BackdropUrl">Backdrop through the plugin or null.</param>
public record GhostTitle(string Kind, string? TmdbId, string Title, int? Year, string? Overview, string? PosterUrl, string? BackdropUrl);

/// <summary>A chart row.</summary>
/// <param name="Id">Chart id.</param>
/// <param name="Title">Row title.</param>
/// <param name="Entries">Entries in chart order.</param>
public record ChartRow(string Id, string Title, IReadOnlyList<ChartEntry> Entries);

/// <summary>Parsers for TMDB lists and MDBList list items.</summary>
public static class ChartParsers
{
    /// <summary>Row titles by chart id.</summary>
    /// <param name="id">Chart id.</param>
    /// <returns>Title.</returns>
    public static string TitleOf(string id) => id switch
    {
        DiscoverySettings.TrendingMovies => "Trending movies",
        DiscoverySettings.TrendingShows => "Trending shows",
        DiscoverySettings.PopularMovies => "Popular movies",
        DiscoverySettings.PopularShows => "Popular shows",
        DiscoverySettings.ImdbTop => "IMDb Top 250",
        _ => id,
    };

    /// <summary>Parse a TMDB paged list ("results").</summary>
    /// <param name="json">Reply.</param>
    /// <param name="defaultKind">Kind when the entry has no media_type.</param>
    /// <returns>Titles.</returns>
    public static List<ChartTitle> ParseTmdbList(string? json, string defaultKind)
    {
        var list = new List<ChartTitle>();
        if (!RatingParsers.TryParse(json, out var doc))
        {
            return list;
        }

        using (doc)
        {
            if (!doc!.RootElement.TryGetProperty("results", out var results) || results.ValueKind != JsonValueKind.Array)
            {
                return list;
            }

            foreach (var r in results.EnumerateArray())
            {
                var media = RatingParsers.Str(r, "media_type");
                if (media is "person")
                {
                    continue;
                }

                var kind = media switch { "tv" => "show", "movie" => "movie", _ => defaultKind };
                var title = RatingParsers.Str(r, kind == "show" ? "name" : "title") ?? RatingParsers.Str(r, "title") ?? RatingParsers.Str(r, "name");
                var id = RatingParsers.Str(r, "id");
                if (string.IsNullOrWhiteSpace(title) || id == null)
                {
                    continue;
                }

                list.Add(new ChartTitle
                {
                    Kind = kind,
                    TmdbId = id,
                    Title = title,
                    Year = YearOf(RatingParsers.Str(r, "release_date") ?? RatingParsers.Str(r, "first_air_date")),
                    Overview = RatingParsers.Str(r, "overview"),
                    PosterPath = RatingParsers.Str(r, "poster_path"),
                    BackdropPath = RatingParsers.Str(r, "backdrop_path"),
                });
            }
        }

        return list;
    }

    /// <summary>Parse MDBList list items (either a plain array or {movies:[…], shows:[…]}).</summary>
    /// <param name="json">Reply.</param>
    /// <returns>Titles in list order.</returns>
    public static List<ChartTitle> ParseMdbListItems(string? json)
    {
        var list = new List<ChartTitle>();
        if (!RatingParsers.TryParse(json, out var doc))
        {
            return list;
        }

        using (doc)
        {
            var root = doc!.RootElement;
            var arrays = new List<JsonElement>();
            if (root.ValueKind == JsonValueKind.Array)
            {
                arrays.Add(root);
            }
            else if (root.ValueKind == JsonValueKind.Object)
            {
                foreach (var name in new[] { "movies", "shows", "items" })
                {
                    if (root.TryGetProperty(name, out var a) && a.ValueKind == JsonValueKind.Array)
                    {
                        arrays.Add(a);
                    }
                }
            }

            var ranked = new List<(long Rank, int Order, ChartTitle Title)>();
            var order = 0;
            foreach (var a in arrays)
            {
                foreach (var e in a.EnumerateArray())
                {
                    var media = RatingParsers.Str(e, "mediatype") ?? RatingParsers.Str(e, "media_type") ?? "movie";
                    var kind = media is "show" or "tv" ? "show" : "movie";
                    var ids = e.TryGetProperty("ids", out var i) && i.ValueKind == JsonValueKind.Object ? i : default;
                    var tmdb = (ids.ValueKind == JsonValueKind.Object ? RatingParsers.Str(ids, "tmdb") : null) ?? RatingParsers.Str(e, "id");
                    var imdb = (ids.ValueKind == JsonValueKind.Object ? RatingParsers.Str(ids, "imdb") : null) ?? RatingParsers.Str(e, "imdb_id");
                    var tvdb = (ids.ValueKind == JsonValueKind.Object ? RatingParsers.Str(ids, "tvdb") : null) ?? RatingParsers.Str(e, "tvdb_id");
                    var title = RatingParsers.Str(e, "title");
                    if (string.IsNullOrWhiteSpace(title) || (tmdb == null && imdb == null))
                    {
                        continue;
                    }

                    var year = RatingParsers.Int(e, "release_year") ?? RatingParsers.Int(e, "year");
                    ranked.Add((RatingParsers.Int(e, "rank") ?? long.MaxValue, order++, new ChartTitle
                    {
                        Kind = kind,
                        TmdbId = tmdb,
                        ImdbId = imdb,
                        TvdbId = tvdb,
                        Title = title,
                        Year = year is > 0 ? (int)year : null,
                    }));
                }
            }

            list.AddRange(ranked.OrderBy(r => r.Rank).ThenBy(r => r.Order).Select(r => r.Title));
        }

        return list;
    }

    /// <summary>Year from "2024-05-01".</summary>
    /// <param name="date">Date text.</param>
    /// <returns>Year or null.</returns>
    public static int? YearOf(string? date) =>
        date is { Length: >= 4 } && int.TryParse(date.AsSpan(0, 4), out var y) && y > 1800 ? y : null;
}
