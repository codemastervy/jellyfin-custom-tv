using System.Globalization;

namespace Jellyfin.Plugin.HomeMediaTv.Family;

/// <summary>What the TV needs to know about Kids Mode's viewing hours.</summary>
/// <param name="Open">Whether something may be started now.</param>
/// <param name="OpensAt">When it opens next, "HH:mm" (empty when open or without hours).</param>
public record KidsTime(bool Open, string OpensAt);

/// <summary>Kids Mode's viewing hours. A film that is already playing may finish. Pure, so it's tested.</summary>
public static class KidsHours
{
    /// <summary>"HH:mm", or empty for anything that isn't a time.</summary>
    /// <param name="text">Text ("7:30", "19:00").</param>
    /// <returns>Time text.</returns>
    public static string Clean(string? text) =>
        Parse(text) is { } t ? t.ToString("HH:mm", CultureInfo.InvariantCulture) : string.Empty;

    /// <summary>Whether Kids Mode may start something now.</summary>
    /// <param name="from">Start, or empty.</param>
    /// <param name="until">End, or empty. An end before the start runs past midnight.</param>
    /// <param name="now">Time of day on the server.</param>
    /// <returns>Answer.</returns>
    public static KidsTime At(string? from, string? until, TimeOnly now)
    {
        var start = Parse(from);
        var end = Parse(until);
        if ((start == null && end == null) || start == end)
        {
            return new KidsTime(true, string.Empty);
        }

        var a = start ?? TimeOnly.MinValue;
        var open = end is not { } b ? now >= a : a < b ? now >= a && now < b : now >= a || now < b;
        return new KidsTime(open, open ? string.Empty : a.ToString("HH:mm", CultureInfo.InvariantCulture));
    }

    private static TimeOnly? Parse(string? text) =>
        TimeOnly.TryParseExact((text ?? string.Empty).Trim(), new[] { "H:mm", "HH:mm" }, CultureInfo.InvariantCulture, DateTimeStyles.None, out var t) ? t : null;
}
