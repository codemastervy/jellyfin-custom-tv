using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;

namespace Jellyfin.Plugin.HomeMediaTv.Look;

/// <summary>A holiday for the seasonal Home row (editable on the dashboard).</summary>
public class SeasonalHoliday
{
    /// <summary>Gets or sets the key.</summary>
    public string Key { get; set; } = string.Empty;

    /// <summary>Gets or sets the row title.</summary>
    public string Title { get; set; } = string.Empty;

    /// <summary>Gets or sets a value indicating whether the holiday is used.</summary>
    public bool Enabled { get; set; } = true;

    /// <summary>Gets or sets the anchor: "MM-dd" every year, "easter", or a comma list of yyyy-MM-dd dates.</summary>
    public string Anchor { get; set; } = string.Empty;

    /// <summary>Gets or sets how many days before the anchor the row starts.</summary>
    public int DaysBefore { get; set; }

    /// <summary>Gets or sets how many days after the anchor the row ends.</summary>
    public int DaysAfter { get; set; }

    /// <summary>Gets or sets the genres that match.</summary>
    public List<string> Genres { get; set; } = new();

    /// <summary>Gets or sets the tags that match.</summary>
    public List<string> Tags { get; set; } = new();

    /// <summary>Gets or sets the whole words that match in the title or overview.</summary>
    public List<string> Keywords { get; set; } = new();
}

/// <summary>A library item reduced to what holiday matching needs.</summary>
/// <param name="Name">Name.</param>
/// <param name="Overview">Overview.</param>
/// <param name="Genres">Genres.</param>
/// <param name="Tags">Tags.</param>
public record SeasonalCandidate(string Name, string? Overview, IReadOnlyList<string> Genres, IReadOnlyList<string> Tags);

/// <summary>Which holiday is active, and what in the library matches it. Pure; unit-tested.</summary>
public static class SeasonalCalendar
{
    /// <summary>Keys of built-in holidays added after the first release; saved holiday lists get them once.</summary>
    public static readonly string[] AddedLater = { "holi", "lunar-new-year", "eid" };

    /// <summary>Gets the built-in holidays. Diwali (Lakshmi Puja), Holi, Lunar New Year and Eid al-Fitr
    /// (Umm al-Qura; local dates can differ by a day) are listed per year.</summary>
    /// <returns>Holidays.</returns>
    public static List<SeasonalHoliday> BuiltIn() => new()
    {
        new() { Key = "christmas", Title = "Christmas", Anchor = "12-25", DaysBefore = 24, DaysAfter = 1, Genres = { "Christmas", "Holiday" }, Tags = { "christmas", "holiday" }, Keywords = { "christmas", "santa", "xmas", "grinch", "elf", "nativity" } },
        new() { Key = "halloween", Title = "Halloween", Anchor = "10-31", DaysBefore = 30, Genres = { "Horror" }, Tags = { "halloween" }, Keywords = { "halloween", "haunted", "witch", "ghost", "vampire", "zombie" } },
        new() { Key = "diwali", Title = "Diwali", Anchor = "2026-11-08,2027-10-29,2028-10-17,2029-11-05,2030-10-26,2031-11-14,2032-11-02,2033-10-22,2034-11-10,2035-10-30,2036-10-19", DaysBefore = 10, DaysAfter = 3, Tags = { "diwali", "deepavali" }, Keywords = { "diwali", "deepavali", "festival of lights" } },
        new() { Key = "valentines", Title = "Valentine's Day", Anchor = "02-14", DaysBefore = 7, Genres = { "Romance" }, Tags = { "valentine" }, Keywords = { "valentine" } },
        new() { Key = "easter", Title = "Easter", Anchor = "easter", DaysBefore = 7, DaysAfter = 1, Tags = { "easter" }, Keywords = { "easter", "bunny" } },
        new() { Key = "holi", Title = "Holi", Anchor = "2026-03-03,2027-03-22,2028-03-11,2029-03-01,2030-03-20,2031-03-09,2032-03-27,2033-03-16,2034-03-05,2035-03-24,2036-03-12", DaysBefore = 7, DaysAfter = 2, Tags = { "holi" }, Keywords = { "holi", "festival of colours", "festival of colors" } },
        new() { Key = "lunar-new-year", Title = "Lunar New Year", Anchor = "2026-02-17,2027-02-06,2028-01-26,2029-02-13,2030-02-03,2031-01-23,2032-02-11,2033-01-31,2034-02-19,2035-02-08,2036-01-28", DaysBefore = 7, DaysAfter = 7, Tags = { "lunar new year", "chinese new year" }, Keywords = { "lunar new year", "chinese new year", "spring festival" } },
        new() { Key = "eid", Title = "Eid al-Fitr", Anchor = "2026-03-20,2027-03-09,2028-02-26,2029-02-14,2030-02-04,2031-01-24,2032-01-14,2033-01-02,2033-12-23,2034-12-12,2035-12-01,2036-11-19", DaysBefore = 3, DaysAfter = 3, Tags = { "eid", "ramadan" }, Keywords = { "eid", "ramadan" } },
    };

    /// <summary>The first enabled holiday whose window contains the date.</summary>
    /// <param name="holidays">Holidays in priority order.</param>
    /// <param name="today">Today (local date).</param>
    /// <returns>The holiday or null.</returns>
    public static SeasonalHoliday? Active(IEnumerable<SeasonalHoliday> holidays, DateOnly today) =>
        holidays.FirstOrDefault(h => h.Enabled && Anchors(h.Anchor, today.Year).Any(a => today >= a.AddDays(-Math.Max(0, h.DaysBefore)) && today <= a.AddDays(Math.Max(0, h.DaysAfter))));

    /// <summary>Anchor dates near the given year (year-1..year+1, so windows can cross New Year).</summary>
    /// <param name="anchor">Anchor text.</param>
    /// <param name="year">Year.</param>
    /// <returns>Dates.</returns>
    public static IEnumerable<DateOnly> Anchors(string anchor, int year)
    {
        anchor = (anchor ?? string.Empty).Trim();
        for (var y = year - 1; y <= year + 1; y++)
        {
            if (anchor.Equals("easter", StringComparison.OrdinalIgnoreCase))
            {
                yield return Easter(y);
            }
            else if (anchor.Length == 5 && DateOnly.TryParseExact($"{y}-{anchor}", "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var d))
            {
                yield return d;
            }
        }

        foreach (var part in anchor.Split(',', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries))
        {
            if (part.Length == 10 && DateOnly.TryParseExact(part, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var d))
            {
                yield return d;
            }
        }
    }

    /// <summary>Western Easter Sunday (anonymous Gregorian algorithm).</summary>
    /// <param name="y">Year.</param>
    /// <returns>Date.</returns>
    public static DateOnly Easter(int y)
    {
        int a = y % 19, b = y / 100, c = y % 100, d = b / 4, e = b % 4, f = (b + 8) / 25, g = (b - f + 1) / 3;
        int h = ((19 * a) + b - d - g + 15) % 30, i = c / 4, k = c % 4, l = (32 + (2 * e) + (2 * i) - h - k) % 7;
        int m = (a + (11 * h) + (22 * l)) / 451, month = (h + l - (7 * m) + 114) / 31, day = ((h + l - (7 * m) + 114) % 31) + 1;
        return new DateOnly(y, month, day);
    }

    /// <summary>Whether an item matches the holiday (genre, tag, or whole keyword in title/overview).</summary>
    /// <param name="h">Holiday.</param>
    /// <param name="c">Item.</param>
    /// <returns>True when it matches.</returns>
    public static bool Matches(SeasonalHoliday h, SeasonalCandidate c)
    {
        if (c.Genres.Any(g => h.Genres.Any(x => Fold(x) == Fold(g))) || c.Tags.Any(t => h.Tags.Any(x => Fold(x) == Fold(t))))
        {
            return true;
        }

        var text = " " + Regex.Replace(Fold(c.Name + " " + c.Overview), "[^a-z0-9]+", " ") + " ";
        return h.Keywords.Any(k => k.Length > 0 && text.Contains(" " + Regex.Replace(Fold(k), "[^a-z0-9]+", " ").Trim() + " ", StringComparison.Ordinal));
    }

    /// <summary>A stable daily order for the row (same order all day, different each day).</summary>
    /// <typeparam name="T">Item type.</typeparam>
    /// <param name="items">Items.</param>
    /// <param name="key">Item key.</param>
    /// <param name="today">Date.</param>
    /// <returns>Ordered items.</returns>
    public static IEnumerable<T> DailyOrder<T>(IEnumerable<T> items, Func<T, string> key, DateOnly today) =>
        items.OrderBy(i => StableHash(today.ToString("yyyyMMdd", CultureInfo.InvariantCulture) + key(i)));

    private static int StableHash(string s)
    {
        unchecked
        {
            var h = (int)2166136261;
            foreach (var ch in s)
            {
                h = (h ^ ch) * 16777619;
            }

            return h;
        }
    }

    private static string Fold(string? s)
    {
        var d = (s ?? string.Empty).Normalize(NormalizationForm.FormD);
        var sb = new StringBuilder(d.Length);
        foreach (var ch in d)
        {
            if (CharUnicodeInfo.GetUnicodeCategory(ch) != UnicodeCategory.NonSpacingMark)
            {
                sb.Append(char.ToLowerInvariant(ch));
            }
        }

        return sb.ToString();
    }
}
