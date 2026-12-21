using System.Text.Json;

namespace Jellyfin.Plugin.HomeMediaTv.Ratings;

/// <summary>Parsers for MDBList and TMDB replies. Never throw; unknown fields are ignored.</summary>
public static class RatingParsers
{
    /// <summary>Copy the ratings from an MDBList media reply (GET /{source}/{type}/{id}) into <paramref name="into"/>.</summary>
    /// <param name="json">Reply.</param>
    /// <param name="into">Target.</param>
    /// <returns>True when the reply was understood.</returns>
    public static bool ApplyMdbList(string? json, RatingSet into)
    {
        if (!TryParse(json, out var doc))
        {
            return false;
        }

        using (doc)
        {
            var root = doc!.RootElement;
            if (root.ValueKind != JsonValueKind.Object)
            {
                return false;
            }

            if (Int(root, "year") is { } year)
            {
                into.Year = (int)year;
            }

            if (!root.TryGetProperty("ratings", out var ratings) || ratings.ValueKind != JsonValueKind.Array)
            {
                return true;
            }

            foreach (var r in ratings.EnumerateArray())
            {
                if (r.ValueKind != JsonValueKind.Object)
                {
                    continue;
                }

                var source = Str(r, "source")?.ToLowerInvariant();
                var value = Num(r, "value");
                var votes = Int(r, "votes");
                if (value == null || value <= 0)
                {
                    continue;
                }

                switch (source)
                {
                    case "imdb":
                        into.Imdb = Math.Round(value.Value, 1);
                        into.ImdbVotes = votes;
                        break;
                    case "tomatoes":
                        into.RtCritics = (int)Math.Round(value.Value);
                        break;
                    case "popcorn":
                    case "tomatoesaudience":
                        into.RtAudience = (int)Math.Round(value.Value);
                        break;
                    case "metacritic":
                        into.Metacritic = (int)Math.Round(value.Value);
                        break;
                    case "letterboxd":
                        into.Letterboxd = Math.Round(value.Value, 1);
                        break;
                    case "trakt":
                        into.Trakt = (int)Math.Round(value.Value);
                        break;
                    case "tmdb" when into.Tmdb == null:
                        // MDBList gives TMDB on a 0-100 scale.
                        into.Tmdb = Math.Round(value.Value > 10 ? value.Value / 10 : value.Value, 1);
                        into.TmdbVotes = votes;
                        break;
                }
            }

            return true;
        }
    }

    /// <summary>Copy vote_average/vote_count and the year from a TMDB details reply.</summary>
    /// <param name="json">Reply.</param>
    /// <param name="into">Target.</param>
    /// <returns>True when understood.</returns>
    public static bool ApplyTmdb(string? json, RatingSet into)
    {
        if (!TryParse(json, out var doc))
        {
            return false;
        }

        using (doc)
        {
            var root = doc!.RootElement;
            if (root.ValueKind != JsonValueKind.Object || !root.TryGetProperty("id", out _))
            {
                return false;
            }

            var votes = Int(root, "vote_count");
            var avg = Num(root, "vote_average");
            if (avg is > 0 && votes is > 0)
            {
                into.Tmdb = Math.Round(avg.Value, 1);
                into.TmdbVotes = votes;
            }

            var date = Str(root, "release_date") ?? Str(root, "first_air_date");
            if (date is { Length: >= 4 } && int.TryParse(date.AsSpan(0, 4), out var y))
            {
                into.Year ??= y;
            }

            return true;
        }
    }

    internal static bool TryParse(string? json, out JsonDocument? doc)
    {
        doc = null;
        if (string.IsNullOrWhiteSpace(json))
        {
            return false;
        }

        try
        {
            doc = JsonDocument.Parse(json);
            return true;
        }
        catch (JsonException)
        {
            return false;
        }
    }

    internal static string? Str(JsonElement e, string name) =>
        e.ValueKind == JsonValueKind.Object && e.TryGetProperty(name, out var v) ? v.ValueKind switch
        {
            JsonValueKind.String => v.GetString(),
            JsonValueKind.Number => v.GetRawText(),
            _ => null,
        } : null;

    internal static double? Num(JsonElement e, string name)
    {
        if (e.ValueKind != JsonValueKind.Object || !e.TryGetProperty(name, out var v))
        {
            return null;
        }

        return v.ValueKind switch
        {
            JsonValueKind.Number => v.GetDouble(),
            JsonValueKind.String when double.TryParse(v.GetString(), System.Globalization.NumberStyles.Float, System.Globalization.CultureInfo.InvariantCulture, out var d) => d,
            _ => null,
        };
    }

    internal static long? Int(JsonElement e, string name) => Num(e, name) is { } d ? (long)d : null;
}
