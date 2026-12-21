using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;

namespace Jellyfin.Plugin.HomeMediaTv.Search;

/// <summary>Names from the library that Smart Search can recognise (refreshed daily).</summary>
public class SearchVocabulary
{
    /// <summary>Gets or sets the genre names.</summary>
    public List<string> Genres { get; set; } = new();

    /// <summary>Gets or sets the people names.</summary>
    public List<string> People { get; set; } = new();

    /// <summary>Gets or sets the studio names.</summary>
    public List<string> Studios { get; set; } = new();
}

/// <summary>What a sentence was understood as.</summary>
public class SmartQuery
{
    /// <summary>Gets the item kinds: Movie, Series, Episode (empty = movies and series).</summary>
    public List<string> Types { get; } = new();

    /// <summary>Gets or sets the first year.</summary>
    public int? YearFrom { get; set; }

    /// <summary>Gets or sets the last year.</summary>
    public int? YearTo { get; set; }

    /// <summary>Gets the genres (library names).</summary>
    public List<string> Genres { get; } = new();

    /// <summary>Gets the actors (library names).</summary>
    public List<string> Actors { get; } = new();

    /// <summary>Gets the directors (library names).</summary>
    public List<string> Directors { get; } = new();

    /// <summary>Gets the studios (library names).</summary>
    public List<string> Studios { get; } = new();

    /// <summary>Gets the audio languages (ISO 639-2/B and /T codes, e.g. "hin").</summary>
    public List<string> Languages { get; } = new();

    /// <summary>Gets or sets a value indicating whether only unplayed titles are wanted.</summary>
    public bool Unwatched { get; set; }

    /// <summary>Gets or sets a value indicating whether only kids/family ratings are wanted.</summary>
    public bool Kids { get; set; }

    /// <summary>Gets or sets the longest runtime in minutes.</summary>
    public int? MaxMinutes { get; set; }

    /// <summary>Gets or sets the lowest community rating (0–10).</summary>
    public double? MinRating { get; set; }

    /// <summary>Gets or sets the words left over, used as a name search.</summary>
    public string? Text { get; set; }

    /// <summary>Gets the chips that show what was understood, in order.</summary>
    public List<string> Understood { get; } = new();
}

/// <summary>
/// Smart Search: a local, rule-based parser for plain sentences ("90s comedy with Shah Rukh Khan"). No model,
/// no cloud. Deterministic and unit-tested.
/// </summary>
public static partial class SmartSearchParser
{
    private static readonly Dictionary<string, string> GenreWords = new(StringComparer.Ordinal)
    {
        ["comedy"] = "Comedy", ["comedies"] = "Comedy", ["funny"] = "Comedy", ["hilarious"] = "Comedy", ["comic"] = "Comedy",
        ["horror"] = "Horror", ["scary"] = "Horror", ["spooky"] = "Horror", ["frightening"] = "Horror",
        ["cartoon"] = "Animation", ["cartoons"] = "Animation", ["animated"] = "Animation", ["animation"] = "Animation", ["anime"] = "Animation",
        ["romance"] = "Romance", ["romantic"] = "Romance", ["romcom"] = "Romance", ["love"] = "Romance",
        ["action"] = "Action", ["thriller"] = "Thriller", ["thrillers"] = "Thriller", ["suspense"] = "Thriller", ["suspenseful"] = "Thriller",
        ["scifi"] = "Science Fiction", ["sf"] = "Science Fiction", ["space"] = "Science Fiction",
        ["documentary"] = "Documentary", ["documentaries"] = "Documentary", ["doco"] = "Documentary", ["docos"] = "Documentary",
        ["drama"] = "Drama", ["dramas"] = "Drama", ["crime"] = "Crime", ["gangster"] = "Crime", ["war"] = "War", ["western"] = "Western", ["westerns"] = "Western",
        ["musical"] = "Music", ["musicals"] = "Music", ["fantasy"] = "Fantasy", ["mystery"] = "Mystery", ["mysteries"] = "Mystery", ["whodunit"] = "Mystery",
        ["adventure"] = "Adventure", ["adventures"] = "Adventure", ["historical"] = "History", ["history"] = "History", ["family"] = "Family",
        ["superhero"] = "Action", ["sports"] = "Sport", ["sport"] = "Sport", ["biopic"] = "Biography", ["biography"] = "Biography",
    };

    private static readonly Dictionary<string, string[]> LanguageWords = new(StringComparer.Ordinal)
    {
        ["hindi"] = new[] { "hin" }, ["punjabi"] = new[] { "pan" }, ["english"] = new[] { "eng" }, ["tamil"] = new[] { "tam" },
        ["telugu"] = new[] { "tel" }, ["urdu"] = new[] { "urd" }, ["malayalam"] = new[] { "mal" }, ["kannada"] = new[] { "kan" },
        ["bengali"] = new[] { "ben" }, ["marathi"] = new[] { "mar" }, ["gujarati"] = new[] { "guj" }, ["spanish"] = new[] { "spa" },
        ["french"] = new[] { "fre", "fra" }, ["german"] = new[] { "ger", "deu" }, ["italian"] = new[] { "ita" }, ["japanese"] = new[] { "jpn" },
        ["korean"] = new[] { "kor" }, ["chinese"] = new[] { "chi", "zho" }, ["mandarin"] = new[] { "chi", "zho" }, ["maori"] = new[] { "mao", "mri" },
    };

    private static readonly Dictionary<string, int> DecadeWords = new(StringComparer.Ordinal)
    {
        ["fifties"] = 1950, ["sixties"] = 1960, ["seventies"] = 1970, ["eighties"] = 1980, ["nineties"] = 1990,
    };

    private static readonly Dictionary<string, int> NumberWords = new(StringComparer.Ordinal)
    {
        ["one"] = 1, ["two"] = 2, ["three"] = 3, ["four"] = 4, ["five"] = 5, ["six"] = 6, ["seven"] = 7, ["eight"] = 8, ["nine"] = 9, ["ten"] = 10,
    };

    private static readonly HashSet<string> StopWords = new(StringComparer.Ordinal)
    {
        "a", "an", "the", "of", "and", "or", "some", "any", "me", "find", "show", "shows", "i", "want", "to", "watch", "something", "that", "is", "are",
        "give", "please", "like", "for", "good", "great", "best", "movie", "movies", "film", "films", "series", "tv", "episode", "episodes", "one",
        "ones", "all", "my", "we", "can", "could", "you", "in", "on", "about", "kind", "type", "genre", "made", "set", "title", "titles", "stuff", "do", "have",
    };

    /// <summary>Normalise text: lower case, accents removed, punctuation to spaces.</summary>
    /// <param name="s">Text.</param>
    /// <returns>Normalised text.</returns>
    public static string Fold(string s)
    {
        var d = s.Normalize(NormalizationForm.FormD);
        var sb = new StringBuilder(d.Length);
        foreach (var ch in d)
        {
            if (CharUnicodeInfo.GetUnicodeCategory(ch) == UnicodeCategory.NonSpacingMark)
            {
                continue;
            }

            sb.Append(char.IsLetterOrDigit(ch) ? char.ToLowerInvariant(ch) : ' ');
        }

        return Spaces().Replace(sb.ToString(), " ").Trim();
    }

    /// <summary>Levenshtein distance, capped at <paramref name="max"/> + 1.</summary>
    /// <param name="a">A.</param>
    /// <param name="b">B.</param>
    /// <param name="max">Cap.</param>
    /// <returns>Distance.</returns>
    public static int Distance(string a, string b, int max)
    {
        if (Math.Abs(a.Length - b.Length) > max)
        {
            return max + 1;
        }

        // Optimal string alignment: a swap of two neighbouring letters counts as one edit.
        var d = new int[a.Length + 1, b.Length + 1];
        for (var i = 0; i <= a.Length; i++)
        {
            d[i, 0] = i;
        }

        for (var j = 0; j <= b.Length; j++)
        {
            d[0, j] = j;
        }

        for (var i = 1; i <= a.Length; i++)
        {
            var best = int.MaxValue;
            for (var j = 1; j <= b.Length; j++)
            {
                var cost = a[i - 1] == b[j - 1] ? 0 : 1;
                var v = Math.Min(Math.Min(d[i - 1, j] + 1, d[i, j - 1] + 1), d[i - 1, j - 1] + cost);
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1])
                {
                    v = Math.Min(v, d[i - 2, j - 2] + 1);
                }

                d[i, j] = v;
                best = Math.Min(best, v);
            }

            if (best > max)
            {
                return max + 1;
            }
        }

        return Math.Min(d[a.Length, b.Length], max + 1);
    }

    /// <summary>Parse a sentence.</summary>
    /// <param name="sentence">Sentence.</param>
    /// <param name="vocab">Library names.</param>
    /// <param name="thisYear">The current year (for "recent").</param>
    /// <returns>The query.</returns>
    public static SmartQuery Parse(string? sentence, SearchVocabulary vocab, int thisYear)
    {
        var q = new SmartQuery();
        var text = Fold((sentence ?? string.Empty).Replace("sci-fi", "scifi", StringComparison.OrdinalIgnoreCase)
            .Replace("science fiction", "scifi", StringComparison.OrdinalIgnoreCase)
            .Replace("rom-com", "romcom", StringComparison.OrdinalIgnoreCase)
            .Replace("'", string.Empty, StringComparison.Ordinal)
            .Replace("’", string.Empty, StringComparison.Ordinal));
        var words = text.Length == 0 ? new List<string>() : text.Split(' ').ToList();
        var used = new bool[words.Count];
        var people = vocab.People.Select(p => (Name: p, Folded: Fold(p))).Where(p => p.Folded.Length > 0).ToList();
        var studios = vocab.Studios.Select(p => (Name: p, Folded: Fold(p))).Where(p => p.Folded.Length > 0).ToList();

        // 1. People after a cue word ("with", "starring", "by", "directed by").
        for (var i = 0; i < words.Count; i++)
        {
            var w = words[i];
            var director = w is "by" || (w == "directed" && i + 1 < words.Count && words[i + 1] == "by");
            var actor = w is "with" or "starring" or "featuring" or "feat" or "ft";
            if (!director && !actor)
            {
                continue;
            }

            var start = w == "directed" ? i + 2 : i + 1;
            var at = start;
            var from = i;
            while (MatchName(words, used, at, people) is { } hit)
            {
                (director ? q.Directors : q.Actors).Add(hit.Name);
                MarkUsed(used, from, hit.End);
                q.Understood.Add((director ? "Directed by " : "With ") + hit.Name);

                // "with X and Y"
                if (hit.End < words.Count && words[hit.End] is "and" or "n")
                {
                    from = hit.End;
                    at = hit.End + 1;
                    continue;
                }

                break;
            }
        }

        // 2. Bare full names of people or studios anywhere (exact, two words or more).
        for (var i = 0; i < words.Count; i++)
        {
            if (used[i])
            {
                continue;
            }

            if (MatchName(words, used, i, people, exactOnly: true, minWords: 2) is { } hit)
            {
                q.Actors.Add(hit.Name);
                MarkUsed(used, i, hit.End);
                q.Understood.Add("With " + hit.Name);
            }
            else if (MatchName(words, used, i, studios, exactOnly: true, minWords: 1) is { } studio && studio.Name.Length > 3)
            {
                q.Studios.Add(studio.Name);
                MarkUsed(used, i, studio.End);
                q.Understood.Add("From " + studio.Name);
            }
        }

        // 3. Everything else, word by word.
        for (var i = 0; i < words.Count; i++)
        {
            if (used[i])
            {
                continue;
            }

            var w = words[i];
            var next = i + 1 < words.Count ? words[i + 1] : null;
            var next2 = i + 2 < words.Count ? words[i + 2] : null;

            if (Decade(w) is { } decade)
            {
                SetYears(q, decade, decade + 9, $"{decade}–{decade + 9}");
                used[i] = true;
                continue;
            }

            if (w is "before" or "after" or "since" or "from" or "until" or "pre" or "post" && next != null && Year(next) is { } y)
            {
                switch (w)
                {
                    case "before" or "pre" or "until":
                        SetYears(q, q.YearFrom, w == "until" ? y : y - 1, (w == "until" ? "Up to " : "Before ") + y.ToString(CultureInfo.InvariantCulture));
                        break;
                    case "after" or "post":
                        SetYears(q, y + 1, q.YearTo, "After " + y.ToString(CultureInfo.InvariantCulture));
                        break;
                    case "since":
                        SetYears(q, y, q.YearTo, "Since " + y.ToString(CultureInfo.InvariantCulture));
                        break;
                    default:
                        SetYears(q, y, y, y.ToString(CultureInfo.InvariantCulture));
                        break;
                }

                used[i] = used[i + 1] = true;
                continue;
            }

            if (w is "before" or "after" && next != null && Decade(next) is { } d2)
            {
                if (w == "before")
                {
                    SetYears(q, q.YearFrom, d2 - 1, "Before " + d2.ToString(CultureInfo.InvariantCulture));
                }
                else
                {
                    SetYears(q, d2 + 10, q.YearTo, "After " + (d2 + 9).ToString(CultureInfo.InvariantCulture));
                }

                used[i] = used[i + 1] = true;
                continue;
            }

            if (Year(w) is { } exact)
            {
                SetYears(q, exact, exact, exact.ToString(CultureInfo.InvariantCulture));
                used[i] = true;
                continue;
            }

            if (w is "recent" or "latest" or "newest")
            {
                SetYears(q, thisYear - 2, thisYear, "Recent");
                used[i] = true;
                continue;
            }

            if (w is "old" or "classic" or "classics" or "vintage")
            {
                SetYears(q, q.YearFrom, thisYear - 30, "Before " + (thisYear - 29).ToString(CultureInfo.InvariantCulture));
                used[i] = true;
                continue;
            }

            if (w is "movie" or "movies" or "film" or "films")
            {
                AddType(q, "Movie", "Movies");
                used[i] = true;
                continue;
            }

            if (w is "show" or "shows" or "series" || (w == "tv" && next is "show" or "shows" or "series"))
            {
                AddType(q, "Series", "Shows");
                used[i] = true;
                if (w == "tv")
                {
                    used[i + 1] = true;
                }

                continue;
            }

            if (w is "episode" or "episodes")
            {
                AddType(q, "Episode", "Episodes");
                used[i] = true;
                continue;
            }

            if (w is "unwatched" or "unseen" or "unplayed" or "new" || (w is "not" && next is "watched" or "seen") || (w is "havent" or "never" && next is "seen" or "watched"))
            {
                if (!q.Unwatched)
                {
                    q.Unwatched = true;
                    q.Understood.Add("Unwatched");
                }

                used[i] = true;
                if (w is "not" or "havent" or "never")
                {
                    used[i + 1] = true;
                }

                continue;
            }

            if (w is "kids" or "kid" or "children" or "childrens" || (w == "family" && next is "friendly"))
            {
                if (!q.Kids)
                {
                    q.Kids = true;
                    q.Understood.Add("Kids");
                }

                used[i] = true;
                if (next == "friendly")
                {
                    used[i + 1] = true;
                }

                continue;
            }

            if (w == "short")
            {
                SetMinutes(q, 90);
                used[i] = true;
                continue;
            }

            if (w is "under" or "below" or "shorter" or "less" && Duration(words, i + 1) is { } dur)
            {
                SetMinutes(q, dur.Minutes);
                MarkUsed(used, i, dur.End);
                continue;
            }

            if (w is "rated" or "rating" or "score" or "scored" && next is "over" or "above" or "at" && next2 != null && Num(next2) is { } r1)
            {
                SetRating(q, r1);
                MarkUsed(used, i, i + 3 < words.Count && words[i + 3] == "least" ? i + 4 : i + 3);
                continue;
            }

            if (w is "over" or "above" && next != null && Num(next) is { } r2 && r2 <= 10 && next2 is "stars" or "star" or "rating" or "rated")
            {
                SetRating(q, r2);
                MarkUsed(used, i, i + 3);
                continue;
            }

            if (w is "highly" or "top" && next is "rated")
            {
                SetRating(q, 7.5);
                MarkUsed(used, i, i + 2);
                continue;
            }

            if (LanguageWords.TryGetValue(w, out var codes))
            {
                foreach (var c in codes.Where(c => !q.Languages.Contains(c)))
                {
                    q.Languages.Add(c);
                }

                q.Understood.Add(CultureInfo.InvariantCulture.TextInfo.ToTitleCase(w));
                used[i] = true;
                continue;
            }

            if (GenreFor(w, vocab) is { } genre)
            {
                if (!q.Genres.Contains(genre))
                {
                    q.Genres.Add(genre);
                    q.Understood.Add(genre);
                }

                used[i] = true;
            }
        }

        var left = words.Where((w, i) => !used[i] && !StopWords.Contains(w) && w is not ("with" or "by" or "starring" or "directed" or "from" or "rated" or "minutes" or "mins" or "min" or "hours" or "hour")).ToList();
        q.Text = left.Count > 0 ? string.Join(' ', left) : null;
        if (q.Text != null)
        {
            q.Understood.Add("\"" + q.Text + "\"");
        }

        return q;
    }

    private static void AddType(SmartQuery q, string type, string chip)
    {
        if (!q.Types.Contains(type))
        {
            q.Types.Add(type);
            q.Understood.Add(chip);
        }
    }

    private static void SetYears(SmartQuery q, int? from, int? to, string chip)
    {
        q.YearFrom = from;
        q.YearTo = to;
        q.Understood.RemoveAll(c => c.Length > 0 && char.IsDigit(c[0]) || c.StartsWith("Before ", StringComparison.Ordinal) || c.StartsWith("After ", StringComparison.Ordinal) || c.StartsWith("Since ", StringComparison.Ordinal) || c.StartsWith("Up to ", StringComparison.Ordinal) || c == "Recent");
        q.Understood.Add(chip);
    }

    private static void SetMinutes(SmartQuery q, int minutes)
    {
        q.MaxMinutes = minutes;
        q.Understood.RemoveAll(c => c.StartsWith("Under ", StringComparison.Ordinal));
        q.Understood.Add("Under " + minutes.ToString(CultureInfo.InvariantCulture) + " min");
    }

    private static void SetRating(SmartQuery q, double rating)
    {
        q.MinRating = Math.Clamp(rating, 0, 10);
        q.Understood.RemoveAll(c => c.StartsWith("Rated ", StringComparison.Ordinal));
        q.Understood.Add("Rated " + q.MinRating.Value.ToString("0.#", CultureInfo.InvariantCulture) + "+");
    }

    private static void MarkUsed(bool[] used, int from, int toExclusive)
    {
        for (var i = from; i < Math.Min(toExclusive, used.Length); i++)
        {
            used[i] = true;
        }
    }

    private static int? Decade(string w)
    {
        if (DecadeWords.TryGetValue(w, out var d))
        {
            return d;
        }

        var m = DecadePattern().Match(w);
        if (!m.Success)
        {
            return null;
        }

        var n = int.Parse(m.Groups[1].Value, CultureInfo.InvariantCulture);
        return m.Groups[1].Value.Length switch
        {
            2 => n >= 30 ? 1900 + n : 2000 + n,
            4 when n % 10 == 0 && n is >= 1900 and <= 2090 => n,
            _ => null,
        };
    }

    private static int? Year(string w) =>
        w.Length == 4 && int.TryParse(w, NumberStyles.None, CultureInfo.InvariantCulture, out var y) && y is >= 1900 and <= 2100 ? y : null;

    private static double? Num(string w) =>
        NumberWords.TryGetValue(w, out var n) ? n :
        double.TryParse(w, NumberStyles.Float, CultureInfo.InvariantCulture, out var d) && d is >= 0 and <= 100 ? d : null;

    private static (int Minutes, int End)? Duration(List<string> words, int i)
    {
        if (i < words.Count && words[i] == "than")
        {
            i++;
        }

        if (i >= words.Count)
        {
            return null;
        }

        if (words[i] is "an" or "a" && i + 1 < words.Count && words[i + 1] is "hour")
        {
            return (60, i + 2);
        }

        if (i + 1 < words.Count && Num(words[i]) is { } n && n > 0)
        {
            return words[i + 1] switch
            {
                "hours" or "hour" or "hrs" or "hr" => ((int)Math.Round(n * 60), i + 2),
                "minutes" or "minute" or "mins" or "min" => ((int)Math.Round(n), i + 2),
                _ => null,
            };
        }

        return null;
    }

    private static string? GenreFor(string w, SearchVocabulary vocab)
    {
        string? canonical = GenreWords.TryGetValue(w, out var g) ? g : null;
        if (canonical == null)
        {
            // A library genre named by a single word ("Bollywood", "Thriller").
            var direct = vocab.Genres.FirstOrDefault(x => Fold(x) == w);
            return direct;
        }

        if (vocab.Genres.Count == 0)
        {
            return canonical;
        }

        var folded = Fold(canonical);
        return vocab.Genres.FirstOrDefault(x => Fold(x) == folded)
            ?? vocab.Genres.FirstOrDefault(x => Fold(x).Split(' ').Contains(folded.Split(' ')[0]))
            ?? canonical;
    }

    private static (string Name, int End)? MatchName(List<string> words, bool[] used, int start, List<(string Name, string Folded)> names, bool exactOnly = false, int minWords = 1)
    {
        for (var len = Math.Min(4, words.Count - start); len >= minWords; len--)
        {
            if (Enumerable.Range(start, len).Any(k => used[k]))
            {
                continue;
            }

            var phrase = string.Join(' ', words.Skip(start).Take(len));
            var exact = names.FirstOrDefault(n => n.Folded == phrase);
            if (exact.Name != null)
            {
                return (exact.Name, start + len);
            }

            if (!exactOnly && phrase.Length >= 5)
            {
                var fuzzy = names.FirstOrDefault(n => Distance(n.Folded, phrase, 1) <= 1);
                if (fuzzy.Name != null)
                {
                    return (fuzzy.Name, start + len);
                }
            }
        }

        return null;
    }

    [GeneratedRegex(@"\s+")]
    private static partial Regex Spaces();

    [GeneratedRegex(@"^(\d{2}|\d{4})s$")]
    private static partial Regex DecadePattern();
}
