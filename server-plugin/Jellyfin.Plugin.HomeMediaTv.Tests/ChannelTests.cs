using Jellyfin.Plugin.HomeMediaTv.Channels;
using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Xunit;

namespace Jellyfin.Plugin.HomeMediaTv.Tests;

public class ChannelTests
{
    private static List<M3uEntry> Sample() => M3uReader.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "Fixtures", "sample.m3u")));

    [Fact]
    public void ParsesEntriesAttributesAndNames()
    {
        var e = Sample();
        Assert.Equal(4, e.Count);
        Assert.Equal("NZ One (1080p)", e[0].Name);
        Assert.Equal("nz.one", e[0].TvgId);
        Assert.Equal("1", e[0].Number);
        Assert.Equal("NZ", e[0].Group);
        Assert.Equal("Desi Plus, HD", e[1].Name);
    }

    [Fact]
    public void ReadsPerChannelHeadersOnlyForThatChannel()
    {
        var e = Sample();
        Assert.Empty(e[0].Headers);
        Assert.Equal("Mozilla/5.0 (Example TV)", e[1].Headers["User-Agent"]);
        Assert.Equal("https://player.example.invalid/", e[1].Headers["Referer"]);
        Assert.Equal("https://au.example.invalid/", e[2].Headers["Referer"]);
        Assert.Equal("AU Player", e[2].Headers["User-Agent"]);
        Assert.False(e[2].Headers.ContainsKey("Cookie"));
        Assert.Equal("https://au.example.invalid/live/stream.m3u8", e[2].Url);
        Assert.Empty(e[3].Headers);
    }

    [Fact]
    public void MalformedInputNeverThrows()
    {
        Assert.Empty(M3uReader.Parse(string.Empty));
        Assert.Empty(M3uReader.Parse("#EXTINF:-1 tvg-id=\"unterminated,Name\nnot a url\n"));
        Assert.Single(M3uReader.Parse("#EXTINF:-1,Plain\nhttp://x.invalid/a.m3u8"));
    }

    [Theory]
    [InlineData("NZ", "New Zealand")]
    [InlineData("nz", "New Zealand")]
    [InlineData("World - Australia", "Australia")]
    [InlineData("World - UK", "United Kingdom")]
    [InlineData("World-USA", "United States")]
    [InlineData("World", "World")]
    [InlineData("Entertainment", "India")]
    [InlineData(null, "India")]
    public void CountryRules(string? group, string expected) => Assert.Equal(expected, Channels.CountryRules.CountryOf(group));

    [Fact]
    public void AdminOverridesWin()
    {
        var o = new[] { new GroupCountryOverride { Group = "entertainment", Country = "Pakistan" } };
        Assert.Equal("Pakistan", Channels.CountryRules.CountryOf("Entertainment", o));
    }

    [Fact]
    public void JellyfinMd5MatchesTheServer()
    {
        // value seen on a Jellyfin 12.4 dev server: ExternalId = "m3u_" + md5(tuner url) + md5(stream url)
        Assert.Equal(
            "e68d0d3a56979f3cabfd5567b3b26c97",
            ChannelMatcher.JellyfinMd5("https://a57e9c69976649b582a8d7604c00e69a.mediatailor.us-east-1.amazonaws.com/v1/master/44f73ba4d03e9607dcd9bebdcb8494d86964f1d8/RlaxxTV-eu_AdventureEarth/playlist.m3u8"));
    }

    [Fact]
    public void MatchesByExternalIdThenNumberAndName()
    {
        var e = Sample();
        var tuner = ChannelMatcher.JellyfinMd5("http://tuner.invalid/tv.m3u");
        var server = new List<ServerChannel>
        {
            new("aaa", "m3u_" + tuner + ChannelMatcher.JellyfinMd5(e[0].Url), "1", "NZ One (1080p)"),
            new("bbb", "m3u_" + tuner + "nothingmatches00000000000000000", "101", "Desi Plus, HD"),
            new("ccc", "m3u_" + tuner + ChannelMatcher.JellyfinMd5("https://other.invalid/x.m3u8"), "5001", "Different name"),
        };
        var m = ChannelMatcher.Match(e, server);
        Assert.Equal(e[0].Url, m["aaa"].Url);
        Assert.Equal(e[1].Url, m["bbb"].Url);
        Assert.False(m.ContainsKey("ccc"));
    }

    [Fact]
    public void CountriesResponseUsesLayoutOrderFlagsAndHidden()
    {
        var e = Sample();
        var config = new PluginConfiguration();
        config.Layout.Countries.First(c => c.Name == "Canada").Visible = false;
        config.Layout.Countries[0].DisplayName = "Aotearoa";
        var known = e.Select((x, i) => new KnownChannel("id" + i, x.Number, x.Name, x)).ToList();
        var r = ChannelSource.BuildCountries(known, config);
        Assert.Equal(new[] { "New Zealand", "India", "Australia", "United Kingdom" }, r.Channels.Select(c => c.Country));
        Assert.Equal("🇦🇺", r.Channels[2].Flag);
        Assert.Equal(new[] { "New Zealand", "India", "Australia", "United Kingdom", "Canada", "Pakistan", "United States" }, r.Order);
        Assert.Contains("Canada", r.Hidden);
        Assert.Equal("Aotearoa", r.DisplayNames["New Zealand"]);
    }
}
