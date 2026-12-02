using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;

namespace Jellyfin.Plugin.HomeMediaTv.Theme;

/// <summary>ARGB colour.</summary>
/// <param name="Value">0xAARRGGBB.</param>
public readonly record struct Argb(long Value)
{
    /// <summary>Gets alpha.</summary>
    public int Alpha => (int)((Value >> 24) & 0xFF);

    /// <summary>Gets red.</summary>
    public int Red => (int)((Value >> 16) & 0xFF);

    /// <summary>Gets green.</summary>
    public int Green => (int)((Value >> 8) & 0xFF);

    /// <summary>Gets blue.</summary>
    public int Blue => (int)(Value & 0xFF);

    /// <summary>#AARRGGBB.</summary>
    /// <returns>Hex.</returns>
    public string ToHex() => string.Create(CultureInfo.InvariantCulture, $"#{Alpha:X2}{Red:X2}{Green:X2}{Blue:X2}");

    /// <summary>Create from channels (clamped).</summary>
    /// <param name="a">A.</param>
    /// <param name="r">R.</param>
    /// <param name="g">G.</param>
    /// <param name="b">B.</param>
    /// <returns>Colour.</returns>
    public static Argb Of(int a, int r, int g, int b) => new(
        ((long)Math.Clamp(a, 0, 255) << 24) | ((long)Math.Clamp(r, 0, 255) << 16) | ((long)Math.Clamp(g, 0, 255) << 8) | (long)Math.Clamp(b, 0, 255));
}

/// <summary>Gradient stop.</summary>
/// <param name="Color">Colour.</param>
/// <param name="Position">Fraction or null.</param>
public record GradientStop(Argb Color, double? Position);

/// <summary>Background layer.</summary>
public abstract record BackgroundLayer;

/// <summary>Solid layer.</summary>
/// <param name="Color">Colour.</param>
public record SolidLayer(Argb Color) : BackgroundLayer;

/// <summary>Linear gradient (CSS degrees).</summary>
/// <param name="Angle">Angle.</param>
/// <param name="Stops">Stops.</param>
public record LinearLayer(double Angle, IReadOnlyList<GradientStop> Stops) : BackgroundLayer;

/// <summary>Radial gradient (fractions).</summary>
/// <param name="Cx">Centre x.</param>
/// <param name="Cy">Centre y.</param>
/// <param name="Rx">Radius x.</param>
/// <param name="Ry">Radius y.</param>
/// <param name="Stops">Stops.</param>
public record RadialLayer(double Cx, double Cy, double Rx, double Ry, IReadOnlyList<GradientStop> Stops) : BackgroundLayer;

/// <summary>Box shadow.</summary>
/// <param name="X">X.</param>
/// <param name="Y">Y.</param>
/// <param name="Blur">Blur.</param>
/// <param name="Spread">Spread.</param>
/// <param name="Color">Colour.</param>
/// <param name="Inset">Inset.</param>
public record Shadow(double X, double Y, double Blur, double Spread, Argb? Color, bool Inset);

/// <summary>CSS image: inline SVG or URL.</summary>
/// <param name="Type">"svg" or "url".</param>
/// <param name="Value">SVG text or URL.</param>
public record CssImage(string Type, string Value);

/// <summary>Value parsers; a port of the app's CssValues. All return null on unknown input.</summary>
public static partial class CssValues
{
    private const double RemPx = 16.0;

    private static readonly Dictionary<string, Argb> Named = new()
    {
        ["white"] = Argb.Of(255, 255, 255, 255),
        ["black"] = Argb.Of(255, 0, 0, 0),
        ["transparent"] = Argb.Of(0, 0, 0, 0),
    };

    internal static int RoundToInt(double v) => (int)Math.Floor(v + 0.5);

    internal static double? ToDouble(string s) =>
        double.TryParse(s.Trim(), NumberStyles.Float, CultureInfo.InvariantCulture, out var v) && !double.IsNaN(v) && !double.IsInfinity(v) ? v : null;

    /// <summary>Parse a colour.</summary>
    /// <param name="raw">Value.</param>
    /// <returns>Colour.</returns>
    public static Argb? ParseColor(string raw)
    {
        var s = raw.Trim().ToLowerInvariant();
        if (Named.TryGetValue(s, out var named))
        {
            return named;
        }

        if (s.StartsWith('#'))
        {
            return ParseHexColor(s[1..]);
        }

        var fn = RgbRegex().Match(s);
        if (!fn.Success)
        {
            return null;
        }

        var args = fn.Groups[2].Value.Trim();
        List<string> parts;
        string? alphaPart;
        if (args.Contains(',', StringComparison.Ordinal))
        {
            var p = args.Split(',').Select(x => x.Trim()).ToList();
            if (p.Count is < 3 or > 4)
            {
                return null;
            }

            parts = p.Take(3).ToList();
            alphaPart = p.Count > 3 ? p[3] : null;
        }
        else
        {
            var slash = args.Split('/').Select(x => x.Trim()).ToList();
            parts = WsRegex().Split(slash[0]).Where(x => x.Length > 0).ToList();
            if (parts.Count != 3)
            {
                return null;
            }

            alphaPart = slash.Count > 1 ? slash[1] : null;
        }

        var rgb = new int[3];
        for (var k = 0; k < 3; k++)
        {
            var c = Channel(parts[k]);
            if (c == null)
            {
                return null;
            }

            rgb[k] = c.Value;
        }

        var a = 1.0;
        if (alphaPart != null)
        {
            var parsed = Alpha(alphaPart);
            if (parsed == null)
            {
                return null;
            }

            a = parsed.Value;
        }

        return Argb.Of(RoundToInt(a * 255), rgb[0], rgb[1], rgb[2]);
    }

    private static int? Channel(string s) => s.EndsWith('%')
        ? ToDouble(s[..^1]) is { } p ? RoundToInt(p * 2.55) : null
        : ToDouble(s) is { } v ? RoundToInt(v) : null;

    private static double? Alpha(string s) => s.EndsWith('%')
        ? ToDouble(s[..^1]) / 100
        : ToDouble(s);

    private static Argb? ParseHexColor(string h)
    {
        if (h.Any(c => !(c is >= '0' and <= '9' or >= 'a' and <= 'f')))
        {
            return null;
        }

        int D(char c) => Convert.ToInt32(c.ToString(), 16);
        int B(int start) => Convert.ToInt32(h.Substring(start, 2), 16);
        return h.Length switch
        {
            3 => Argb.Of(255, D(h[0]) * 17, D(h[1]) * 17, D(h[2]) * 17),
            4 => Argb.Of(D(h[3]) * 17, D(h[0]) * 17, D(h[1]) * 17, D(h[2]) * 17),
            6 => Argb.Of(255, B(0), B(2), B(4)),
            8 => Argb.Of(B(6), B(0), B(2), B(4)),
            _ => null,
        };
    }

    /// <summary>First colour in a compound value.</summary>
    /// <param name="value">Value.</param>
    /// <returns>Colour.</returns>
    public static Argb? FindFirstColor(string value)
    {
        var direct = ParseColor(value);
        if (direct != null)
        {
            return direct;
        }

        foreach (var token in Tokens(value))
        {
            var c = ParseColor(token);
            if (c != null)
            {
                return c;
            }
        }

        return null;
    }

    /// <summary>Top-level space separated tokens.</summary>
    /// <param name="value">Value.</param>
    /// <returns>Tokens.</returns>
    public static List<string> Tokens(string value)
    {
        var output = new List<string>();
        var sb = new StringBuilder();
        var depth = 0;
        foreach (var c in value)
        {
            if (c == '(')
            {
                depth++;
                sb.Append(c);
            }
            else if (c == ')')
            {
                if (depth > 0)
                {
                    depth--;
                }

                sb.Append(c);
            }
            else if (char.IsWhiteSpace(c) && depth == 0)
            {
                if (sb.Length > 0)
                {
                    output.Add(sb.ToString());
                    sb.Clear();
                }
            }
            else
            {
                sb.Append(c);
            }
        }

        if (sb.Length > 0)
        {
            output.Add(sb.ToString());
        }

        return output;
    }

    /// <summary>Length in px.</summary>
    /// <param name="raw">Value.</param>
    /// <returns>px.</returns>
    public static double? ParseLength(string raw)
    {
        var s = raw.Trim().ToLowerInvariant();
        if (s == "0")
        {
            return 0.0;
        }

        var m = LengthRegex().Match(s);
        if (!m.Success)
        {
            return null;
        }

        var v = double.Parse(m.Groups[1].Value, CultureInfo.InvariantCulture);
        return m.Groups[2].Value == "px" ? v : v * RemPx;
    }

    /// <summary>Plain number.</summary>
    /// <param name="raw">Value.</param>
    /// <returns>Number.</returns>
    public static double? ParseNumber(string raw) => ToDouble(raw);

    /// <summary>scale(x) or a number within 1.0..1.2.</summary>
    /// <param name="raw">Value.</param>
    /// <returns>Scale.</returns>
    public static double? ParseScale(string raw)
    {
        var s = raw.Trim().ToLowerInvariant();
        var m = ScaleRegex().Match(s);
        var v = (m.Success ? ToDouble(m.Groups[1].Value) : null) ?? ToDouble(s);
        return v is >= 1.0 and <= 1.2 ? v : null;
    }

    /// <summary>Box shadows.</summary>
    /// <param name="raw">Value.</param>
    /// <returns>Shadows.</returns>
    public static List<Shadow> ParseShadows(string raw)
    {
        var result = new List<Shadow>();
        foreach (var part in CssParser.SplitTopLevel(raw, ','))
        {
            var inset = false;
            Argb? color = null;
            var lengths = new List<double>();
            var ok = true;
            foreach (var t in Tokens(part))
            {
                if (t.Equals("inset", StringComparison.OrdinalIgnoreCase))
                {
                    inset = true;
                }
                else if (ParseLength(t) is { } len)
                {
                    lengths.Add(len);
                }
                else if (ParseColor(t) is { } c)
                {
                    color = c;
                }
                else
                {
                    ok = false;
                    break;
                }
            }

            if (!ok || lengths.Count < 2)
            {
                continue;
            }

            result.Add(new Shadow(lengths[0], lengths[1], lengths.Count > 2 ? lengths[2] : 0, lengths.Count > 3 ? lengths[3] : 0, color, inset));
        }

        return result;
    }

    /// <summary>Focus ring: zero offset/blur, positive spread.</summary>
    /// <param name="raw">Value.</param>
    /// <returns>(colour, width).</returns>
    public static (Argb Color, double Width)? ParseRing(string raw)
    {
        var s = ParseShadows(raw).FirstOrDefault(x => !x.Inset && x.X == 0 && x.Y == 0 && x.Blur == 0 && x.Spread > 0 && x.Color != null);
        return s == null ? null : (s.Color!.Value, s.Spread);
    }

    /// <summary>Focus glow: zero offset, positive blur.</summary>
    /// <param name="raw">Value.</param>
    /// <returns>(colour, radius).</returns>
    public static (Argb Color, double Radius)? ParseGlow(string raw)
    {
        var s = ParseShadows(raw).FirstOrDefault(x => !x.Inset && x.X == 0 && x.Y == 0 && x.Blur > 0 && x.Color != null);
        return s == null ? null : (s.Color!.Value, s.Blur);
    }

    /// <summary>First font family.</summary>
    /// <param name="raw">Value.</param>
    /// <returns>Family.</returns>
    public static string? ParseFontFamily(string raw)
    {
        var first = CssParser.SplitTopLevel(raw, ',').FirstOrDefault();
        if (first == null)
        {
            return null;
        }

        var f = first.Trim().Trim('"', '\'').Trim();
        return f.Length == 0 ? null : f;
    }

    /// <summary>url(...) image.</summary>
    /// <param name="raw">Value.</param>
    /// <param name="baseUrl">Base.</param>
    /// <returns>Image.</returns>
    public static CssImage? ParseImage(string raw, string? baseUrl)
    {
        var m = UrlRegex().Match(raw.Trim());
        if (!m.Success)
        {
            return null;
        }

        var url = m.Groups[2].Value.Trim();
        if (url.StartsWith("data:image/svg+xml", StringComparison.OrdinalIgnoreCase))
        {
            var comma = url.IndexOf(',', StringComparison.Ordinal);
            if (comma == -1)
            {
                return null;
            }

            var meta = url[..comma];
            var data = url[(comma + 1)..];
            string svg;
            try
            {
                svg = meta.Contains(";base64", StringComparison.OrdinalIgnoreCase)
                    ? Encoding.UTF8.GetString(Convert.FromBase64String(data))
                    : PercentDecode(data);
            }
            catch (FormatException)
            {
                return null;
            }

            return svg.Contains("<svg", StringComparison.OrdinalIgnoreCase) ? new CssImage("svg", svg) : null;
        }

        if (url.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || url.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
        {
            return new CssImage("url", url);
        }

        if (url.StartsWith("data:", StringComparison.OrdinalIgnoreCase) || baseUrl == null)
        {
            return null;
        }

        return Uri.TryCreate(new Uri(baseUrl), url, out var resolved) ? new CssImage("url", resolved.ToString()) : null;
    }

    /// <summary>Percent-decode as UTF-8 (invalid escapes kept).</summary>
    /// <param name="s">Text.</param>
    /// <returns>Decoded.</returns>
    public static string PercentDecode(string s)
    {
        var bytes = new List<byte>(s.Length);
        var i = 0;
        while (i < s.Length)
        {
            var c = s[i];
            if (c == '%' && i + 2 < s.Length && int.TryParse(s.AsSpan(i + 1, 2), NumberStyles.HexNumber, CultureInfo.InvariantCulture, out var v))
            {
                bytes.Add((byte)v);
                i += 3;
                continue;
            }

            bytes.AddRange(Encoding.UTF8.GetBytes(c.ToString()));
            i++;
        }

        return Encoding.UTF8.GetString(bytes.ToArray());
    }

    /// <summary>Background layers, top first.</summary>
    /// <param name="raw">Value.</param>
    /// <returns>Layers.</returns>
    public static List<BackgroundLayer>? ParseBackground(string raw)
    {
        var layers = new List<BackgroundLayer>();
        foreach (var part in CssParser.SplitTopLevel(raw, ','))
        {
            var p = part.Trim();
            BackgroundLayer? layer;
            if (p.StartsWith("linear-gradient(", StringComparison.OrdinalIgnoreCase))
            {
                layer = ParseLinear(Inner(p));
            }
            else if (p.StartsWith("radial-gradient(", StringComparison.OrdinalIgnoreCase))
            {
                layer = ParseRadial(Inner(p));
            }
            else
            {
                var c = FindFirstColor(p);
                layer = c == null ? null : new SolidLayer(c.Value);
            }

            if (layer == null)
            {
                return null;
            }

            layers.Add(layer);
        }

        return layers.Count == 0 ? null : layers;
    }

    private static string Inner(string fn)
    {
        var start = fn.IndexOf('(', StringComparison.Ordinal) + 1;
        var end = fn.LastIndexOf(')');
        if (end == -1)
        {
            end = fn.Length;
        }

        return fn[start..end];
    }

    private static LinearLayer? ParseLinear(string args)
    {
        var parts = CssParser.SplitTopLevel(args, ',');
        if (parts.Count == 0)
        {
            return null;
        }

        var angle = 180.0;
        IEnumerable<string> stopParts = parts;
        var first = parts[0].Trim().ToLowerInvariant();
        var deg = DegRegex().Match(first);
        if (deg.Success)
        {
            angle = double.Parse(deg.Groups[1].Value, CultureInfo.InvariantCulture);
            stopParts = parts.Skip(1);
        }
        else if (first.StartsWith("to ", StringComparison.Ordinal))
        {
            angle = first[3..].Trim() switch
            {
                "top" => 0, "right" => 90, "bottom" => 180, "left" => 270,
                "top right" or "right top" => 45, "bottom right" or "right bottom" => 135,
                "bottom left" or "left bottom" => 225, "top left" or "left top" => 315,
                _ => 180,
            };
            stopParts = parts.Skip(1);
        }

        var stops = ParseStops(stopParts.ToList());
        return stops == null ? null : new LinearLayer(angle, stops);
    }

    private static RadialLayer? ParseRadial(string args)
    {
        var parts = CssParser.SplitTopLevel(args, ',');
        if (parts.Count == 0)
        {
            return null;
        }

        double cx = 0.5, cy = 0.5, rx = 0.5, ry = 0.5;
        IEnumerable<string> stopParts = parts;
        var first = parts[0].Trim().ToLowerInvariant();
        if (ParseColor(Tokens(first).FirstOrDefault() ?? string.Empty) == null)
        {
            stopParts = parts.Skip(1);
            var atIdx = first.StartsWith("at ", StringComparison.Ordinal) ? 0 : first.IndexOf(" at ", StringComparison.Ordinal);
            var sizePart = atIdx == -1 ? first : first[..atIdx].Trim();
            var posPart = atIdx == -1 ? string.Empty : TrimAt(first[atIdx..].Trim());
            var sizes = Tokens(sizePart).Select(Fraction).Where(x => x != null).Select(x => x!.Value).ToList();
            if (sizes.Count == 1)
            {
                rx = sizes[0];
                ry = sizes[0];
            }

            if (sizes.Count >= 2)
            {
                rx = sizes[0];
                ry = sizes[1];
            }

            var pos = Tokens(posPart).Select(t => KeywordPos(t) ?? Fraction(t)).ToList();
            if (pos.Count > 0 && pos[0] != null)
            {
                cx = pos[0]!.Value;
            }

            if (pos.Count >= 2 && pos[1] != null)
            {
                cy = pos[1]!.Value;
            }
        }

        var stops = ParseStops(stopParts.ToList());
        return stops == null ? null : new RadialLayer(cx, cy, rx, ry, stops);
    }

    private static string TrimAt(string s) => (s.StartsWith("at", StringComparison.Ordinal) ? s[2..] : s).Trim();

    private static double? KeywordPos(string t) => t switch
    {
        "left" or "top" => 0.0,
        "center" => 0.5,
        "right" or "bottom" => 1.0,
        _ => null,
    };

    private static double? Fraction(string t)
    {
        var s = t.Trim().ToLowerInvariant();
        if (s == "0")
        {
            return 0.0;
        }

        var m = FractionRegex().Match(s);
        if (!m.Success)
        {
            return null;
        }

        var v = double.Parse(m.Groups[1].Value, CultureInfo.InvariantCulture);
        return m.Groups[2].Value == "px" ? v / 1080.0 : v / 100.0;
    }

    private static List<GradientStop>? ParseStops(List<string> parts)
    {
        if (parts.Count == 0)
        {
            return null;
        }

        var stops = new List<GradientStop>();
        foreach (var part in parts)
        {
            var toks = Tokens(part);
            if (toks.Count == 0)
            {
                return null;
            }

            var color = ParseColor(toks[0]);
            if (color == null)
            {
                return null;
            }

            stops.Add(new GradientStop(color.Value, toks.Count > 1 ? Fraction(toks[1]) : null));
        }

        return stops;
    }

    [GeneratedRegex(@"^(rgba?)\((.*)\)$")]
    private static partial Regex RgbRegex();

    [GeneratedRegex(@"\s+")]
    private static partial Regex WsRegex();

    [GeneratedRegex(@"^(-?[0-9]*\.?[0-9]+)(px|em|rem)$")]
    private static partial Regex LengthRegex();

    [GeneratedRegex(@"scale\(\s*([0-9]*\.?[0-9]+)")]
    private static partial Regex ScaleRegex();

    [GeneratedRegex("^url\\(\\s*(['\"]?)(.*)\\1\\s*\\)$", RegexOptions.Singleline)]
    private static partial Regex UrlRegex();

    [GeneratedRegex(@"^(-?[0-9]*\.?[0-9]+)deg$")]
    private static partial Regex DegRegex();

    [GeneratedRegex(@"^(-?[0-9]*\.?[0-9]+)(%|vw|vh|px)$")]
    private static partial Regex FractionRegex();
}
