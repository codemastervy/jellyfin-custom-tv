using System.Text.Json.Nodes;
using Jellyfin.Plugin.HomeMediaTv.Theme;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Model.Branding;

namespace Jellyfin.Plugin.HomeMediaTv.Services;

/// <summary>Resolves the server's web theme (custom CSS + theme @imports) into tokens for the TVs. Cached 1 hour.</summary>
public class ThemeService
{
    private const int MaxImports = 4;
    private static readonly TimeSpan CacheTime = TimeSpan.FromHours(1);
    private readonly IConfigurationManager _config;
    private readonly ThemeSpec _spec = ThemeSpec.LoadEmbedded();
    private readonly Dictionary<string, string> _lastGoodImports = new();
    private (string Css, DateTime At, JsonObject Tokens)? _cache;

    /// <summary>Initializes a new instance of the <see cref="ThemeService"/> class.</summary>
    /// <param name="config">Configuration manager.</param>
    public ThemeService(IConfigurationManager config) => _config = config;

    /// <summary>Tokens for the current CSS.</summary>
    /// <param name="settings">Theme settings from the layout.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Tokens.</returns>
    public async Task<JsonObject> GetAsync(Configuration.ThemeSettings settings, CancellationToken ct)
    {
        var css = (_config.GetConfiguration("branding") as BrandingOptions)?.CustomCss ?? string.Empty;
        if (_cache is { } c && c.Css == css && DateTime.UtcNow - c.At < CacheTime)
        {
            return ThemeResolver.ApplyManual((JsonObject)c.Tokens.DeepClone(), settings);
        }

        const string serverCssUrl = "http://localhost/Branding/Css";
        var custom = CssParser.Parse(css, serverCssUrl);
        var sheets = new List<CssSheet>();
        foreach (var import in custom.Imports.Take(MaxImports))
        {
            if (!Uri.TryCreate(import, UriKind.Absolute, out var url) || !ThemeResolver.ShouldFollowImport(url.ToString(), _spec))
            {
                continue;
            }

            var fetched = await HomeMediaHttp.GetAsync(url.ToString(), null, 2 * 1024 * 1024, null, ct).ConfigureAwait(false);
            if (fetched.Ok && fetched.Body != null)
            {
                _lastGoodImports[url.ToString()] = fetched.Body;
            }

            if (_lastGoodImports.TryGetValue(url.ToString(), out var text))
            {
                sheets.Add(CssParser.Parse(text, url.ToString()));
            }
        }

        sheets.Add(custom);
        var tokens = new ThemeResolver(_spec).Resolve(sheets);
        _cache = (css, DateTime.UtcNow, tokens);
        return ThemeResolver.ApplyManual((JsonObject)tokens.DeepClone(), settings);
    }
}
