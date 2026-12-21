using System.Globalization;
using System.Text.Json;
using Jellyfin.Plugin.HomeMediaTv.Ratings;

namespace Jellyfin.Plugin.HomeMediaTv.Discovery;

/// <summary>One upcoming release.</summary>
public class CalendarEntry
{
    /// <summary>Gets or sets "movie" or "episode".</summary>
    public string Kind { get; set; } = "movie";

    /// <summary>Gets or sets the movie or series title.</summary>
    public string Title { get; set; } = string.Empty;

    /// <summary>Gets or sets the second line ("S02E05 · Name", "Digital release").</summary>
    public string Subtitle { get; set; } = string.Empty;

    /// <summary>Gets or sets when it comes out (UTC, ISO 8601). Movie release dates are whole days at 00:00 UTC.</summary>
    public string At { get; set; } = string.Empty;

    /// <summary>Gets or sets a value indicating whether <see cref="At"/> is a date only (no time of day).</summary>
    public bool AllDay { get; set; }

    /// <summary>Gets or sets the TMDB id.</summary>
    public string? TmdbId { get; set; }

    /// <summary>Gets or sets the TVDB id (series).</summary>
    public string? TvdbId { get; set; }

    /// <summary>Gets or sets the IMDb id.</summary>
    public string? ImdbId { get; set; }

    /// <summary>Gets or sets the library item (N format) when the movie or series is in the library.</summary>
    public string? ItemId { get; set; }

    /// <summary>Gets or sets a value indicating whether Radarr/Sonarr already has the file.</summary>
    public bool HasFile { get; set; }
}

/// <summary>Turns Radarr and Sonarr calendar replies into one sorted list.</summary>
public static class CalendarParser
{
    /// <summary>Radarr movies: one entry per cinema / digital / physical date inside the window.</summary>
    /// <param name="json">Reply.</param>
    /// <param name="from">Window start.</param>
    /// <param name="to">Window end.</param>
    /// <returns>Entries.</returns>
    public static List<CalendarEntry> ParseRadarr(string? json, DateTimeOffset from, DateTimeOffset to)
    {
        var list = new List<CalendarEntry>();
        foreach (var m in Array(json))
        {
            var title = RatingParsers.Str(m, "title");
            if (string.IsNullOrWhiteSpace(title))
            {
                continue;
            }

            foreach (var (field, label) in new[] { ("inCinemas", "In cinemas"), ("digitalRelease", "Digital release"), ("physicalRelease", "Physical release") })
            {
                if (Date(RatingParsers.Str(m, field)) is not { } at || at < from.AddDays(-1) || at > to)
                {
                    continue;
                }

                list.Add(new CalendarEntry
                {
                    Kind = "movie",
                    Title = title,
                    Subtitle = label,
                    At = at.UtcDateTime.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'", CultureInfo.InvariantCulture),
                    AllDay = true,
                    TmdbId = RatingParsers.Str(m, "tmdbId"),
                    ImdbId = RatingParsers.Str(m, "imdbId"),
                    HasFile = m.TryGetProperty("hasFile", out var hf) && hf.ValueKind == JsonValueKind.True,
                });
            }
        }

        return list;
    }

    /// <summary>Sonarr episodes (calendar?includeSeries=true).</summary>
    /// <param name="json">Reply.</param>
    /// <returns>Entries.</returns>
    public static List<CalendarEntry> ParseSonarr(string? json)
    {
        var list = new List<CalendarEntry>();
        foreach (var e in Array(json))
        {
            if (Date(RatingParsers.Str(e, "airDateUtc")) is not { } at)
            {
                continue;
            }

            var series = e.TryGetProperty("series", out var s) && s.ValueKind == JsonValueKind.Object ? s : default;
            var seriesTitle = series.ValueKind == JsonValueKind.Object ? RatingParsers.Str(series, "title") : null;
            var season = RatingParsers.Int(e, "seasonNumber") ?? 0;
            var number = RatingParsers.Int(e, "episodeNumber") ?? 0;
            var name = RatingParsers.Str(e, "title");
            var code = string.Format(CultureInfo.InvariantCulture, "S{0:00}E{1:00}", season, number);
            list.Add(new CalendarEntry
            {
                Kind = "episode",
                Title = seriesTitle ?? name ?? code,
                Subtitle = string.IsNullOrWhiteSpace(name) || name == "TBA" ? code : code + " · " + name,
                At = at.UtcDateTime.ToString("yyyy-MM-dd'T'HH:mm:ss'Z'", CultureInfo.InvariantCulture),
                TvdbId = series.ValueKind == JsonValueKind.Object ? RatingParsers.Str(series, "tvdbId") : null,
                TmdbId = series.ValueKind == JsonValueKind.Object ? RatingParsers.Str(series, "tmdbId") : null,
                ImdbId = series.ValueKind == JsonValueKind.Object ? RatingParsers.Str(series, "imdbId") : null,
                HasFile = e.TryGetProperty("hasFile", out var hf) && hf.ValueKind == JsonValueKind.True,
            });
        }

        return list;
    }

    /// <summary>Merge, mark owned titles and sort by time.</summary>
    /// <param name="movies">Radarr entries.</param>
    /// <param name="episodes">Sonarr entries.</param>
    /// <param name="index">Library index (optional).</param>
    /// <returns>Sorted list.</returns>
    public static List<CalendarEntry> Merge(IEnumerable<CalendarEntry> movies, IEnumerable<CalendarEntry> episodes, ProviderIndex? index)
    {
        var all = movies.Concat(episodes).ToList();
        if (index != null)
        {
            foreach (var e in all)
            {
                var kind = e.Kind == "episode" ? "show" : "movie";
                e.ItemId = index.Find(kind, e.TmdbId, e.ImdbId, e.TvdbId)?.ToString("N");
            }
        }

        return all.OrderBy(e => e.At, StringComparer.Ordinal).ThenBy(e => e.Title, StringComparer.OrdinalIgnoreCase).ToList();
    }

    private static DateTimeOffset? Date(string? text) =>
        DateTimeOffset.TryParse(text, CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal | DateTimeStyles.AdjustToUniversal, out var d) ? d : null;

    private static List<JsonElement> Array(string? json)
    {
        var list = new List<JsonElement>();
        if (!RatingParsers.TryParse(json, out var doc))
        {
            return list;
        }

        // Clone so the elements outlive the document.
        using (doc)
        {
            if (doc!.RootElement.ValueKind == JsonValueKind.Array)
            {
                list.AddRange(doc.RootElement.EnumerateArray().Select(e => e.Clone()));
            }
        }

        return list;
    }
}
