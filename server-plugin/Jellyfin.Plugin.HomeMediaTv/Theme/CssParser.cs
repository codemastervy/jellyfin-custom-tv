using System.Text;
using System.Text.RegularExpressions;

namespace Jellyfin.Plugin.HomeMediaTv.Theme;

/// <summary>One declaration.</summary>
/// <param name="Property">Property.</param>
/// <param name="Value">Value.</param>
/// <param name="Important">!important.</param>
public record CssDeclaration(string Property, string Value, bool Important);

/// <summary>A style rule.</summary>
/// <param name="Selectors">Normalised selectors.</param>
/// <param name="Declarations">Declarations.</param>
public record CssRule(IReadOnlyList<string> Selectors, IReadOnlyList<CssDeclaration> Declarations);

/// <summary>A parsed stylesheet.</summary>
/// <param name="Imports">@import URLs.</param>
/// <param name="Rules">Rules.</param>
/// <param name="BaseUrl">URL of the sheet.</param>
public record CssSheet(IReadOnlyList<string> Imports, IReadOnlyList<CssRule> Rules, string? BaseUrl = null);

/// <summary>Tolerant CSS parser; a port of the app's org.homemedia.tv.theme.css.CssParser. Never throws.</summary>
public static partial class CssParser
{
    /// <summary>Parse a stylesheet.</summary>
    /// <param name="text">CSS.</param>
    /// <param name="baseUrl">Sheet URL.</param>
    /// <returns>Sheet.</returns>
    public static CssSheet Parse(string text, string? baseUrl = null)
    {
        var imports = new List<string>();
        var rules = new List<CssRule>();
        string src;
        try
        {
            src = StripComments(text);
        }
        catch (Exception)
        {
            return new CssSheet(imports, rules, baseUrl);
        }

        var i = 0;
        var n = src.Length;
        try
        {
            while (i < n)
            {
                i = SkipWhitespace(src, i);
                if (i >= n)
                {
                    break;
                }

                if (src[i] == '}')
                {
                    i++;
                    continue;
                }

                if (src[i] == '@')
                {
                    var nameEnd = ScanIdent(src, i + 1);
                    var name = src[(i + 1)..nameEnd].ToLowerInvariant();
                    var (preludeEnd, term) = ScanUntil(src, nameEnd, ";{");
                    var prelude = src[nameEnd..preludeEnd].Trim();
                    if (term == ';' || term == null)
                    {
                        if (name == "import")
                        {
                            var url = ParseImportUrl(prelude);
                            if (url != null)
                            {
                                imports.Add(url);
                            }
                        }

                        i = term == null ? n : preludeEnd + 1;
                    }
                    else
                    {
                        i = FindBlockEnd(src, preludeEnd) + 1;
                    }

                    continue;
                }

                var (selEnd, t) = ScanUntil(src, i, "{;");
                if (t != '{')
                {
                    i = t == null ? n : selEnd + 1;
                    continue;
                }

                var selectorText = src[i..selEnd];
                var blockEnd = FindBlockEnd(src, selEnd);
                var body = src[(selEnd + 1)..Math.Min(blockEnd, n)];
                var selectors = SplitTopLevel(selectorText, ',').Select(NormalizeSelector).Where(s => s.Length > 0).ToList();
                if (selectors.Count > 0)
                {
                    rules.Add(new CssRule(selectors, ParseDeclarations(body)));
                }

                i = blockEnd + 1;
            }
        }
        catch (Exception)
        {
            // keep what we have
        }

        return new CssSheet(imports, rules, baseUrl);
    }

    /// <summary>Parse a declaration block body.</summary>
    /// <param name="body">Body.</param>
    /// <returns>Declarations.</returns>
    public static List<CssDeclaration> ParseDeclarations(string body)
    {
        var output = new List<CssDeclaration>();
        foreach (var part in SplitTopLevel(body, ';'))
        {
            if (part.Contains('{', StringComparison.Ordinal))
            {
                continue;
            }

            var colon = IndexOfTopLevel(part, ':');
            if (colon <= 0)
            {
                continue;
            }

            var rawProp = part[..colon].Trim();
            var prop = rawProp.StartsWith("--", StringComparison.Ordinal) ? rawProp : rawProp.ToLowerInvariant();
            if (prop.Length == 0 || prop.Any(char.IsWhiteSpace))
            {
                continue;
            }

            var value = part[(colon + 1)..].Trim();
            var important = false;
            var bang = ImportantRegex().Match(value);
            if (bang.Success)
            {
                important = true;
                value = value[..bang.Index].Trim();
            }

            output.Add(new CssDeclaration(prop, value, important));
        }

        return output;
    }

    /// <summary>URL of an @import prelude.</summary>
    /// <param name="prelude">Prelude.</param>
    /// <returns>URL or null.</returns>
    public static string? ParseImportUrl(string prelude)
    {
        var p = prelude.Trim();
        var m = ImportUrlRegex().Match(p);
        if (m.Success)
        {
            var v = m.Groups[2].Value.Trim();
            return v.Length == 0 ? null : v;
        }

        var s = ImportStringRegex().Match(p);
        if (!s.Success)
        {
            return null;
        }

        var str = s.Groups[2].Value.Trim();
        return str.Length == 0 ? null : str;
    }

    /// <summary>Collapse whitespace in a selector.</summary>
    /// <param name="s">Selector.</param>
    /// <returns>Normalised.</returns>
    public static string NormalizeSelector(string s) => WhitespaceRegex().Replace(s.Trim(), " ");

    internal static string StripComments(string s)
    {
        var sb = new StringBuilder(s.Length);
        var i = 0;
        char? quote = null;
        while (i < s.Length)
        {
            var c = s[i];
            if (quote != null)
            {
                sb.Append(c);
                if (c == '\\' && i + 1 < s.Length)
                {
                    sb.Append(s[i + 1]);
                    i += 2;
                    continue;
                }

                if (c == quote)
                {
                    quote = null;
                }

                i++;
                continue;
            }

            if (c == '"' || c == '\'')
            {
                quote = c;
                sb.Append(c);
                i++;
                continue;
            }

            if (c == '/' && i + 1 < s.Length && s[i + 1] == '*')
            {
                var end = s.IndexOf("*/", i + 2, StringComparison.Ordinal);
                i = end == -1 ? s.Length : end + 2;
                sb.Append(' ');
                continue;
            }

            sb.Append(c);
            i++;
        }

        return sb.ToString();
    }

    private static int SkipWhitespace(string s, int start)
    {
        var i = start;
        while (i < s.Length && char.IsWhiteSpace(s[i]))
        {
            i++;
        }

        return i;
    }

    private static int ScanIdent(string s, int start)
    {
        var i = start;
        while (i < s.Length && (char.IsLetterOrDigit(s[i]) || s[i] == '-' || s[i] == '_'))
        {
            i++;
        }

        return i;
    }

    private static (int Index, char? Stop) ScanUntil(string s, int start, string stops)
    {
        var i = start;
        var depth = 0;
        char? quote = null;
        while (i < s.Length)
        {
            var c = s[i];
            if (quote != null)
            {
                if (c == '\\')
                {
                    i++;
                }
                else if (c == quote)
                {
                    quote = null;
                }
            }
            else if (c == '"' || c == '\'')
            {
                quote = c;
            }
            else if (c == '(')
            {
                depth++;
            }
            else if (c == ')')
            {
                if (depth > 0)
                {
                    depth--;
                }
            }
            else if (depth == 0 && stops.Contains(c, StringComparison.Ordinal))
            {
                return (i, c);
            }

            i++;
        }

        return (s.Length, null);
    }

    private static int FindBlockEnd(string s, int open)
    {
        var i = open + 1;
        var depth = 1;
        char? quote = null;
        while (i < s.Length)
        {
            var c = s[i];
            if (quote != null)
            {
                if (c == '\\')
                {
                    i++;
                }
                else if (c == quote)
                {
                    quote = null;
                }
            }
            else if (c == '"' || c == '\'')
            {
                quote = c;
            }
            else if (c == '{')
            {
                depth++;
            }
            else if (c == '}')
            {
                depth--;
                if (depth == 0)
                {
                    return i;
                }
            }

            i++;
        }

        return s.Length;
    }

    /// <summary>Split on a separator outside strings and parentheses; trimmed, empty parts dropped.</summary>
    /// <param name="s">Text.</param>
    /// <param name="sep">Separator.</param>
    /// <returns>Parts.</returns>
    public static List<string> SplitTopLevel(string s, char sep)
    {
        var output = new List<string>();
        var depth = 0;
        char? quote = null;
        var last = 0;
        var i = 0;
        while (i < s.Length)
        {
            var c = s[i];
            if (quote != null)
            {
                if (c == '\\')
                {
                    i++;
                }
                else if (c == quote)
                {
                    quote = null;
                }
            }
            else if (c == '"' || c == '\'')
            {
                quote = c;
            }
            else if (c == '(')
            {
                depth++;
            }
            else if (c == ')')
            {
                if (depth > 0)
                {
                    depth--;
                }
            }
            else if (depth == 0 && c == sep)
            {
                output.Add(s[last..i]);
                last = i + 1;
            }

            i++;
        }

        output.Add(s[Math.Min(last, s.Length)..]);
        return output.Select(p => p.Trim()).Where(p => p.Length > 0).ToList();
    }

    private static int IndexOfTopLevel(string s, char ch)
    {
        var depth = 0;
        char? quote = null;
        var i = 0;
        while (i < s.Length)
        {
            var c = s[i];
            if (quote != null)
            {
                if (c == '\\')
                {
                    i++;
                }
                else if (c == quote)
                {
                    quote = null;
                }
            }
            else if (c == '"' || c == '\'')
            {
                quote = c;
            }
            else if (c == '(')
            {
                depth++;
            }
            else if (c == ')')
            {
                if (depth > 0)
                {
                    depth--;
                }
            }
            else if (depth == 0 && c == ch)
            {
                return i;
            }

            i++;
        }

        return -1;
    }

    [GeneratedRegex(@"!\s*important\s*$", RegexOptions.IgnoreCase)]
    private static partial Regex ImportantRegex();

    [GeneratedRegex("^url\\(\\s*(['\"]?)(.*?)\\1\\s*\\)", RegexOptions.IgnoreCase)]
    private static partial Regex ImportUrlRegex();

    [GeneratedRegex("^(['\"])(.*?)\\1")]
    private static partial Regex ImportStringRegex();

    [GeneratedRegex(@"\s+")]
    private static partial Regex WhitespaceRegex();
}
