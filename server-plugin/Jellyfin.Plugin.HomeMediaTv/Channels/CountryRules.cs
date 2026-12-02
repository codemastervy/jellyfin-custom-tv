using Jellyfin.Plugin.HomeMediaTv.Configuration;

namespace Jellyfin.Plugin.HomeMediaTv.Channels;

/// <summary>Maps an M3U group-title to a country.</summary>
public static class CountryRules
{
    /// <summary>Built-in flags.</summary>
    public static readonly IReadOnlyDictionary<string, string> Flags = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase)
    {
        ["New Zealand"] = "🇳🇿", ["India"] = "🇮🇳", ["Australia"] = "🇦🇺", ["United Kingdom"] = "🇬🇧",
        ["Canada"] = "🇨🇦", ["Pakistan"] = "🇵🇰", ["United States"] = "🇺🇸", ["Fiji"] = "🇫🇯",
        ["Ireland"] = "🇮🇪", ["South Africa"] = "🇿🇦", ["Singapore"] = "🇸🇬", ["Malaysia"] = "🇲🇾",
        ["United Arab Emirates"] = "🇦🇪", ["Bangladesh"] = "🇧🇩", ["Sri Lanka"] = "🇱🇰", ["Nepal"] = "🇳🇵",
        ["World"] = "🌐",
    };

    private static readonly Dictionary<string, string> Aliases = new(StringComparer.OrdinalIgnoreCase)
    {
        ["NZ"] = "New Zealand", ["UK"] = "United Kingdom", ["GB"] = "United Kingdom", ["US"] = "United States",
        ["USA"] = "United States", ["AU"] = "Australia", ["CA"] = "Canada", ["PK"] = "Pakistan", ["IN"] = "India",
        ["UAE"] = "United Arab Emirates",
    };

    /// <summary>
    /// "NZ" = New Zealand, "World - X" = X, anything else = India (the family's provider groups Indian
    /// channels by genre). Admin overrides win.
    /// </summary>
    /// <param name="group">group-title.</param>
    /// <param name="overrides">Admin overrides.</param>
    /// <returns>Country.</returns>
    public static string CountryOf(string? group, IEnumerable<GroupCountryOverride>? overrides = null)
    {
        var g = (group ?? string.Empty).Trim();
        var over = overrides?.FirstOrDefault(o => string.Equals(o.Group.Trim(), g, StringComparison.OrdinalIgnoreCase) && !string.IsNullOrWhiteSpace(o.Country));
        if (over != null)
        {
            return over.Country.Trim();
        }

        if (string.Equals(g, "NZ", StringComparison.OrdinalIgnoreCase) || string.Equals(g, "New Zealand", StringComparison.OrdinalIgnoreCase))
        {
            return "New Zealand";
        }

        if (g.StartsWith("World", StringComparison.OrdinalIgnoreCase))
        {
            var rest = g[5..].TrimStart(' ', '-', '–', ':', '|').Trim();
            if (rest.Length == 0)
            {
                return "World";
            }

            return Aliases.TryGetValue(rest, out var full) ? full : rest;
        }

        return "India";
    }

    /// <summary>Flag for a country, from the layout first.</summary>
    /// <param name="country">Country.</param>
    /// <param name="layout">Layout.</param>
    /// <returns>Flag or null.</returns>
    public static string? FlagOf(string country, TvLayout layout) =>
        layout.Countries.FirstOrDefault(c => string.Equals(c.Name, country, StringComparison.OrdinalIgnoreCase))?.Flag
        ?? Flags.GetValueOrDefault(country);
}
