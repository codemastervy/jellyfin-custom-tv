using System.Text.Json.Nodes;
using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.Theme;
using Xunit;

namespace Jellyfin.Plugin.HomeMediaTv.Tests;

public class ThemeTests
{
    private const string NebulaUrl = "https://cdn.jsdelivr.net/gh/kingchenc/JellyThemes@master/Themes/Nebula/Nebula.css";
    private const string ServerCssUrl = "http://your-server:8096/Branding/Css";

    private static string Spec(string path) => File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "spec", path));

    private static JsonObject ResolveFixture() => new ThemeResolver(ThemeSpec.LoadEmbedded()).Resolve(new[]
    {
        CssParser.Parse(Spec("fixtures/nebula.css"), NebulaUrl),
        CssParser.Parse(Spec("fixtures/branding-custom.css"), ServerCssUrl),
    });

    [Fact]
    public void MatchesTheGoldenFileSharedWithTheApp()
    {
        var expected = JsonNode.Parse(Spec("fixtures/expected-tokens.json"));
        var actual = ResolveFixture();
        AssertJsonEqual(expected, actual, "$");
    }

    [Fact]
    public void ParsesImportsAndSkipsAtRules()
    {
        var sheet = CssParser.Parse("@import url('a.css'); @media (x){ .a{color:red} } /* c */ .b , .c { color : #fff !important ; --X: 1 }");
        Assert.Equal(new[] { "a.css" }, sheet.Imports);
        var rule = Assert.Single(sheet.Rules);
        Assert.Equal(new[] { ".b", ".c" }, rule.Selectors);
        Assert.True(rule.Declarations[0].Important);
        Assert.Equal("--X", rule.Declarations[1].Property);
    }

    [Theory]
    [InlineData("")]
    [InlineData("{{{{")]
    [InlineData(".a{color:var(--x)} :root{--x:var(--x)}")]
    [InlineData("@media{")]
    [InlineData("\"unterminated")]
    public void MalformedCssFallsBackToDefaults(string css)
    {
        var t = new ThemeResolver(ThemeSpec.LoadEmbedded()).Resolve(new[] { CssParser.Parse(css) });
        Assert.Equal("#FFFFFFFF", t["colors"]!["accent"]!.GetValue<string>());
        Assert.Equal(14.0, t["lengths"]!["cardRadius"]!.GetValue<double>());
    }

    [Fact]
    public void VarCyclesAndFallbacks()
    {
        var r = new VarResolver(new Dictionary<string, string> { ["--a"] = "var(--b)", ["--b"] = "var(--a)", ["--c"] = "#123" });
        Assert.Null(r.Substitute("var(--a)"));
        Assert.Equal("#123", r.Substitute("var(--missing, var(--c))"));
        Assert.Equal("1px solid #123", r.Substitute("1px solid var(--c)"));
    }

    [Theory]
    [InlineData("#fff", "#FFFFFFFF")]
    [InlineData("rgba(255,255,255,.18)", "#2EFFFFFF")]
    [InlineData("rgb(0 128 255 / 50%)", "#800080FF")]
    [InlineData("#11223344", "#44112233")]
    public void Colours(string css, string hex) => Assert.Equal(hex, CssValues.ParseColor(css)!.Value.ToHex());

    [Fact]
    public void ManualThemeOverridesAccentBackgroundAndLogo()
    {
        var t = ResolveFixture();
        var manual = ThemeResolver.ApplyManual(t, new ThemeSettings { Mode = "manual", Accent = "#ff8800", Background = "#000", LogoUrl = "https://example.invalid/logo.svg" });
        Assert.Equal("#FFFF8800", manual["colors"]!["accent"]!.GetValue<string>());
        Assert.Equal("#FF000000", manual["colors"]!["bg1"]!.GetValue<string>());
        Assert.Equal("url", manual["logo"]!["type"]!.GetValue<string>());
    }

    [Fact]
    public void FontHostsAreNotFollowed()
    {
        var spec = ThemeSpec.LoadEmbedded();
        Assert.False(ThemeResolver.ShouldFollowImport("https://fonts.googleapis.com/css2?family=Inter", spec));
        Assert.True(ThemeResolver.ShouldFollowImport(NebulaUrl, spec));
    }

    private static void AssertJsonEqual(JsonNode? expected, JsonNode? actual, string path)
    {
        switch (expected)
        {
            case null:
                Assert.True(actual == null, $"{path}: expected null, got {actual?.ToJsonString()}");
                break;
            case JsonObject eo:
                var ao = Assert.IsType<JsonObject>(actual);
                Assert.Equal(eo.Select(p => p.Key).OrderBy(k => k, StringComparer.Ordinal), ao.Select(p => p.Key).OrderBy(k => k, StringComparer.Ordinal));
                foreach (var (k, v) in eo)
                {
                    AssertJsonEqual(v, ao[k], path + "." + k);
                }

                break;
            case JsonArray ea:
                var aa = Assert.IsType<JsonArray>(actual);
                Assert.Equal(ea.Count, aa.Count);
                for (var i = 0; i < ea.Count; i++)
                {
                    AssertJsonEqual(ea[i], aa[i], $"{path}[{i}]");
                }

                break;
            default:
                var ev = expected.AsValue();
                Assert.True(actual != null, $"{path}: missing");
                if (ev.TryGetValue<double>(out var d))
                {
                    Assert.True(Math.Abs(d - double.Parse(actual!.ToJsonString(), System.Globalization.CultureInfo.InvariantCulture)) < 1e-9, $"{path}: {d} != {actual}");
                }
                else
                {
                    Assert.Equal(ev.ToJsonString(), actual!.ToJsonString());
                }

                break;
        }
    }
}
