using System.Globalization;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace Jellyfin.Plugin.HomeMediaTv.Theme;

/// <summary>One mapping source.</summary>
/// <param name="Variable">Custom property.</param>
/// <param name="Selector">Selector.</param>
/// <param name="Property">Property.</param>
public record SpecSource(string? Variable, string? Selector, string? Property);

/// <summary>One mapped token.</summary>
/// <param name="Name">Name.</param>
/// <param name="Type">Type.</param>
/// <param name="Sources">Sources in priority order.</param>
/// <param name="Default">Default value.</param>
public record SpecToken(string Name, string Type, IReadOnlyList<SpecSource> Sources, JsonNode? Default);

/// <summary>The shared mapping spec (spec/shared/theme-mapping.json).</summary>
/// <param name="Tokens">Tokens in file order.</param>
/// <param name="ImportSkipHosts">Hosts whose @imports are not followed.</param>
public record ThemeSpec(IReadOnlyList<SpecToken> Tokens, IReadOnlyList<string> ImportSkipHosts)
{
    /// <summary>Parse the spec.</summary>
    /// <param name="json">JSON.</param>
    /// <returns>Spec.</returns>
    public static ThemeSpec Parse(string json)
    {
        var root = JsonNode.Parse(json)!.AsObject();
        var tokens = new List<SpecToken>();
        foreach (var (name, def) in root["tokens"]!.AsObject())
        {
            var o = def!.AsObject();
            var sources = o["sources"]!.AsArray().Select(s => new SpecSource(
                s!["var"]?.GetValue<string>(),
                s["rule"]?.GetValue<string>(),
                s["prop"]?.GetValue<string>())).ToList();
            tokens.Add(new SpecToken(name, o["type"]!.GetValue<string>(), sources, o["default"]?.DeepClone()));
        }

        var skip = root["importSkipHosts"]?.AsArray().Select(x => x!.GetValue<string>()).ToList() ?? new List<string>();
        return new ThemeSpec(tokens, skip);
    }

    /// <summary>Load the spec embedded in the plugin.</summary>
    /// <returns>Spec.</returns>
    public static ThemeSpec LoadEmbedded()
    {
        using var stream = typeof(ThemeSpec).Assembly.GetManifestResourceStream("Jellyfin.Plugin.HomeMediaTv.theme-mapping.json")
            ?? throw new InvalidOperationException("theme-mapping.json missing");
        using var reader = new StreamReader(stream);
        return Parse(reader.ReadToEnd());
    }
}

/// <summary>
/// Resolves theme tokens from stylesheets (imports first, then the custom CSS); a port of the app's
/// ThemeResolver. The output has the same shape as the app's (and the golden fixture).
/// </summary>
public class ThemeResolver
{
    private readonly ThemeSpec _spec;

    /// <summary>Initializes a new instance of the <see cref="ThemeResolver"/> class.</summary>
    /// <param name="spec">Spec.</param>
    public ThemeResolver(ThemeSpec spec) => _spec = spec;

    private record Decl(string Value, bool Important, int Order, string? BaseUrl);

    /// <summary>Resolve tokens.</summary>
    /// <param name="sheets">Sheets in cascade order.</param>
    /// <returns>Tokens JSON.</returns>
    public JsonObject Resolve(IEnumerable<CssSheet> sheets)
    {
        var vars = new Dictionary<string, Decl>();
        var props = new Dictionary<string, Decl>();
        var order = 0;
        foreach (var sheet in sheets)
        {
            foreach (var rule in sheet.Rules)
            {
                foreach (var d in rule.Declarations)
                {
                    var decl = new Decl(d.Value, d.Important, order++, sheet.BaseUrl);
                    if (d.Property.StartsWith("--", StringComparison.Ordinal))
                    {
                        if (rule.Selectors.Any(s => s == ":root" || s == "html"))
                        {
                            Put(vars, d.Property, decl, false);
                        }
                    }
                    else
                    {
                        foreach (var sel in rule.Selectors)
                        {
                            Put(props, sel + "|" + d.Property, decl, false);
                            if (d.Property == "background-color")
                            {
                                Put(props, sel + "|background", decl, true);
                            }
                        }
                    }
                }
            }
        }

        var resolver = new VarResolver(vars.ToDictionary(k => k.Key, v => v.Value.Value));
        var colors = new JsonObject();
        var lengths = new JsonObject();
        var numbers = new JsonObject();
        var backgrounds = new JsonObject();
        var rings = new JsonObject();
        var glows = new JsonObject();
        JsonNode? font = null;
        JsonNode? logo = null;

        foreach (var token in _spec.Tokens)
        {
            var candidates = new List<(string Value, string? Base)>();
            foreach (var src in token.Sources)
            {
                Decl? decl = null;
                if (src.Variable != null)
                {
                    vars.TryGetValue(src.Variable, out decl);
                }
                else if (src.Selector != null && src.Property != null)
                {
                    props.TryGetValue(src.Selector + "|" + src.Property, out decl);
                }

                if (decl == null)
                {
                    continue;
                }

                var resolved = resolver.Substitute(decl.Value);
                if (resolved != null)
                {
                    candidates.Add((resolved, decl.BaseUrl));
                }
            }

            var defString = token.Default is JsonValue dv && dv.TryGetValue<string>(out var ds) ? ds : null;
            var defNumber = token.Default is JsonValue dn && dn.TryGetValue<double>(out var dd) ? dd : (double?)null;
            switch (token.Type)
            {
                case "color":
                    colors[token.Name] = First(candidates, c => CssValues.FindFirstColor(c.Value))?.ToHex() ?? defString;
                    break;
                case "length":
                    lengths[token.Name] = Round(First(candidates, c => CssValues.ParseLength(c.Value)) ?? (defString != null ? CssValues.ParseLength(defString) : null) ?? 0.0);
                    break;
                case "number":
                    numbers[token.Name] = Round(First(candidates, c => CssValues.ParseNumber(c.Value)) ?? defNumber ?? 0.0);
                    break;
                case "scale":
                    numbers[token.Name] = Round(First(candidates, c => CssValues.ParseScale(c.Value)) ?? defNumber ?? 1.0);
                    break;
                case "font":
                    font = First(candidates, c => CssValues.ParseFontFamily(c.Value)) ?? defString;
                    break;
                case "image":
                    var img = candidates.Select(c => CssValues.ParseImage(c.Value, c.Base)).FirstOrDefault(x => x != null);
                    logo = img == null ? null : new JsonObject { ["type"] = img.Type, ["value"] = img.Value };
                    break;
                case "background":
                    var layers = candidates.Select(c => CssValues.ParseBackground(c.Value)).FirstOrDefault(x => x != null);
                    backgrounds[token.Name] = layers == null ? null : LayersJson(layers);
                    break;
                case "ring":
                    var ring = First(candidates, c => CssValues.ParseRing(c.Value)) ?? (defString != null ? CssValues.ParseRing(defString) : null);
                    rings[token.Name] = ring == null ? null : new JsonObject { ["color"] = ring.Value.Color.ToHex(), ["width"] = Round(ring.Value.Width) };
                    break;
                case "glow":
                    var glow = First(candidates, c => CssValues.ParseGlow(c.Value)) ?? (defString != null ? CssValues.ParseGlow(defString) : null);
                    glows[token.Name] = glow == null ? null : new JsonObject { ["color"] = glow.Value.Color.ToHex(), ["radius"] = Round(glow.Value.Radius) };
                    break;
            }
        }

        return new JsonObject
        {
            ["version"] = 1,
            ["colors"] = colors,
            ["lengths"] = lengths,
            ["numbers"] = numbers,
            ["fontFamily"] = font,
            ["logo"] = logo,
            ["backgrounds"] = backgrounds,
            ["rings"] = rings,
            ["glows"] = glows,
        };
    }

    private static T? First<T>(List<(string Value, string? Base)> candidates, Func<(string Value, string? Base), T?> f)
        where T : struct
    {
        foreach (var c in candidates)
        {
            var v = f(c);
            if (v != null)
            {
                return v;
            }
        }

        return null;
    }

    private static string? First(List<(string Value, string? Base)> candidates, Func<(string Value, string? Base), string?> f)
    {
        foreach (var c in candidates)
        {
            var v = f(c);
            if (v != null)
            {
                return v;
            }
        }

        return null;
    }

    private static void Put(Dictionary<string, Decl> map, string key, Decl decl, bool weaker)
    {
        if (!map.TryGetValue(key, out var existing))
        {
            map[key] = decl;
            return;
        }

        if (weaker || (existing.Important && !decl.Important))
        {
            return;
        }

        map[key] = decl;
    }

    /// <summary>Round to 3 decimals the same way as the app (half up).</summary>
    /// <param name="v">Value.</param>
    /// <returns>Rounded.</returns>
    public static double Round(double v) => Math.Floor((v * 1000) + 0.5) / 1000.0;

    private static JsonArray StopsJson(IReadOnlyList<GradientStop> stops) => new(stops.Select(s => (JsonNode)new JsonObject
    {
        ["color"] = s.Color.ToHex(),
        ["pos"] = s.Position == null ? null : Round(s.Position.Value),
    }).ToArray());

    private static JsonArray LayersJson(List<BackgroundLayer> layers) => new(layers.Select(l => (JsonNode)(l switch
    {
        SolidLayer s => new JsonObject { ["type"] = "solid", ["color"] = s.Color.ToHex() },
        LinearLayer lin => new JsonObject { ["type"] = "linear", ["angle"] = Round(lin.Angle), ["stops"] = StopsJson(lin.Stops) },
        RadialLayer r => new JsonObject
        {
            ["type"] = "radial", ["cx"] = Round(r.Cx), ["cy"] = Round(r.Cy), ["rx"] = Round(r.Rx), ["ry"] = Round(r.Ry),
            ["stops"] = StopsJson(r.Stops),
        },
        _ => throw new InvalidOperationException(),
    })).ToArray());

    /// <summary>Whether an @import URL is followed (not a font host).</summary>
    /// <param name="url">URL.</param>
    /// <param name="spec">Spec.</param>
    /// <returns>True to follow.</returns>
    public static bool ShouldFollowImport(string url, ThemeSpec spec)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out var u) || string.IsNullOrEmpty(u.Host))
        {
            return false;
        }

        var host = u.Host.ToLowerInvariant();
        return !spec.ImportSkipHosts.Any(h => host == h || host.EndsWith("." + h, StringComparison.Ordinal));
    }

    /// <summary>Apply manual theme settings (accent / background / logo URL) on top of resolved tokens.</summary>
    /// <param name="tokens">Tokens.</param>
    /// <param name="settings">Settings.</param>
    /// <returns>Tokens.</returns>
    public static JsonObject ApplyManual(JsonObject tokens, Configuration.ThemeSettings settings)
    {
        if (!string.Equals(settings.Mode, "manual", StringComparison.OrdinalIgnoreCase))
        {
            return tokens;
        }

        var colors = tokens["colors"]!.AsObject();
        if (settings.Accent != null && CssValues.ParseColor(settings.Accent) is { } accent)
        {
            foreach (var key in new[] { "accent", "pillFocusedBackground", "playButtonBackground", "progress", "badgeBackground" })
            {
                colors[key] = accent.ToHex();
            }
        }

        if (settings.Background != null && CssValues.ParseColor(settings.Background) is { } bg)
        {
            colors["bg1"] = bg.ToHex();
            tokens["backgrounds"]!.AsObject()["pageBackground"] = new JsonArray(new JsonObject { ["type"] = "solid", ["color"] = bg.ToHex() });
        }

        if (!string.IsNullOrWhiteSpace(settings.LogoUrl) && Uri.TryCreate(settings.LogoUrl, UriKind.Absolute, out _))
        {
            tokens["logo"] = new JsonObject { ["type"] = "url", ["value"] = settings.LogoUrl };
        }

        return tokens;
    }
}

/// <summary>var(--x, fallback) substitution with cycle protection.</summary>
public class VarResolver
{
    private readonly Dictionary<string, string> _vars;

    /// <summary>Initializes a new instance of the <see cref="VarResolver"/> class.</summary>
    /// <param name="vars">Variables.</param>
    public VarResolver(Dictionary<string, string> vars) => _vars = vars;

    /// <summary>Substitute var() references.</summary>
    /// <param name="value">Value.</param>
    /// <param name="depth">Depth.</param>
    /// <param name="seen">Seen names.</param>
    /// <returns>Value or null when unresolvable.</returns>
    public string? Substitute(string value, int depth = 0, IReadOnlySet<string>? seen = null)
    {
        seen ??= new HashSet<string>();
        if (depth > 16)
        {
            return null;
        }

        var sb = new System.Text.StringBuilder();
        var i = 0;
        while (i < value.Length)
        {
            var idx = value.IndexOf("var(", i, StringComparison.OrdinalIgnoreCase);
            if (idx == -1)
            {
                sb.Append(value, i, value.Length - i);
                break;
            }

            sb.Append(value, i, idx - i);
            var depthP = 0;
            var j = idx + 3;
            var end = -1;
            while (j < value.Length)
            {
                if (value[j] == '(')
                {
                    depthP++;
                }
                else if (value[j] == ')')
                {
                    depthP--;
                    if (depthP == 0)
                    {
                        end = j;
                        break;
                    }
                }

                j++;
            }

            if (end == -1)
            {
                return null;
            }

            var inner = value[(idx + 4)..end];
            var comma = inner.IndexOf(',', StringComparison.Ordinal);
            var name = (comma == -1 ? inner : inner[..comma]).Trim();
            var fallback = comma == -1 ? null : inner[(comma + 1)..].Trim();
            string? fromVar = null;
            if (!seen.Contains(name) && _vars.TryGetValue(name, out var raw))
            {
                fromVar = Substitute(raw, depth + 1, new HashSet<string>(seen) { name });
            }

            var replacement = fromVar ?? (fallback != null ? Substitute(fallback, depth + 1, seen) : null);
            if (replacement == null)
            {
                return null;
            }

            sb.Append(replacement);
            i = end + 1;
        }

        return sb.ToString();
    }
}
