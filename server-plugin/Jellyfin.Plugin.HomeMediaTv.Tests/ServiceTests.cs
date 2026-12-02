using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.FastStart;
using Jellyfin.Plugin.HomeMediaTv.Services;
using Xunit;

namespace Jellyfin.Plugin.HomeMediaTv.Tests;

public sealed class ServiceTests : IDisposable
{
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "homemedia-tests-" + Guid.NewGuid().ToString("N"));

    public void Dispose()
    {
        if (Directory.Exists(_dir))
        {
            Directory.Delete(_dir, true);
        }
    }

    [Fact]
    public void LayoutJsonIsCamelCaseWithStringEnumsAndMatchesTheAppDefaults()
    {
        var json = HomeMediaJson.Serialize(new TvLayout());
        Assert.Contains("\"startScreen\":\"Home\"", json, StringComparison.Ordinal);
        Assert.Contains("\"fastStart\":{\"directPlay\":true", json, StringComparison.Ordinal);
        Assert.Contains("\"id\":\"countryRows\"", json, StringComparison.Ordinal);
        var parsed = HomeMediaJson.TryDeserialize<TvLayout>("{\"startScreen\":\"LiveTv\",\"numberEntryDelayMs\":99999,\"fastStart\":{\"warmCount\":9},\"homeRows\":[{\"id\":\"nextUp\"}],\"unknown\":1}")!.Normalize();
        Assert.Equal(StartScreen.LiveTv, parsed.StartScreen);
        Assert.Equal(5000, parsed.NumberEntryDelayMs);
        Assert.Equal(5, parsed.FastStart.WarmCount);
        Assert.Equal("nextUp", parsed.HomeRows[0].Id);
        Assert.Equal(7, parsed.HomeRows.Count);
        Assert.Null(HomeMediaJson.TryDeserialize<TvLayout>("not json"));
    }

    [Fact]
    public void RecentIsPerUserNewestFirstCappedAndPersisted()
    {
        var path = Path.Combine(_dir, "recent.json");
        var store = new RecentStore(path);
        for (var i = 0; i < 40; i++)
        {
            store.Record("user-A", "ch" + i, 1000 + i);
        }

        store.Record("userB", "AA-BB", 5);
        store.Merge("user-A", new[] { new RecentChannel { ChannelId = "ch0", WatchedAt = 2000 }, new RecentChannel { ChannelId = "ch39", WatchedAt = 1 } });
        var a = new RecentStore(path).Get("USER-A").Channels;
        Assert.Equal(RecentStore.Limit, a.Count);
        Assert.Equal("ch0", a[0].ChannelId);
        Assert.Equal("ch39", a[1].ChannelId);
        Assert.Equal(1039, a[1].WatchedAt);
        Assert.Equal("aabb", store.Get("userB").Channels.Single().ChannelId);
        Assert.Equal("ch0", store.Union(3)[0]);
        Assert.Equal(3, store.Union(3).Count);
    }

    [Fact]
    public void HeartbeatsExpireAfterTwoMinutesAndWarmListIsCapped()
    {
        var t = new HeartbeatTracker();
        t.Record(new Heartbeat { DeviceId = "tv1", DeviceName = "Lounge", WarmChannels = Enumerable.Range(0, 9).Select(i => "c" + i).ToList(), WarmBytesPerSecond = -5 }, "u", 0, 2);
        t.Record(new Heartbeat { DeviceId = string.Empty }, "u", 0, 2);
        var active = Assert.Single(t.Active(1000));
        Assert.Equal(2, active.Beat.WarmChannels.Count);
        Assert.Equal(0, active.Beat.WarmBytesPerSecond);
        Assert.True(t.AnyActive(HeartbeatTracker.ActiveMs));
        Assert.False(t.AnyActive(HeartbeatTracker.ActiveMs + 1));
    }

    [Fact]
    public void FastStartRefreshRules()
    {
        var info = new FastStartInfo { ChannelId = "a", CheckedAt = 0 };
        Assert.True(FastStartCache.NeedsRefresh(null, 0, false));
        Assert.False(FastStartCache.NeedsRefresh(info, FastStartCache.RecheckMs + 1, false));
        Assert.True(FastStartCache.NeedsRefresh(info, FastStartCache.RecheckMs + 1, true));
        Assert.False(FastStartCache.NeedsRefresh(info, FastStartCache.RecheckMs - 1, true));
        Assert.True(FastStartCache.NeedsRefresh(info, FastStartCache.ExpireMs + 1, false));
        info.LastFailureAt = 10;
        Assert.True(FastStartCache.NeedsRefresh(info, 20, false));
    }

    [Fact]
    public void FastStartCacheStoresReportsExpiresAndClears()
    {
        var path = Path.Combine(_dir, "fs.json");
        var cache = new FastStartCache(path);
        cache.Put(new FastStartInfo { ChannelId = "AB-CD", Url = "https://x.invalid/a.m3u8", Container = "hls", CheckedAt = 100 });
        cache.Report(new StartReport { ChannelId = "abcd", Method = "direct", Success = true, Millis = 1600 }, 200);
        cache.Report(new StartReport { ChannelId = "abcd", Method = "direct", Success = false }, 300);
        var reloaded = new FastStartCache(path);
        Assert.Equal(300, reloaded.Get("ab-cd", 400)!.LastFailureAt);
        Assert.Equal(1600, reloaded.Snapshot().Stats["abcd"].LastDirectMs);
        Assert.Equal(1, reloaded.Snapshot().Stats["abcd"].Failures);
        reloaded.Put(new FastStartInfo { ChannelId = "abcd", Url = "u", CheckedAt = 500 });
        Assert.Equal(300, reloaded.Get("abcd", 600)!.LastFailureAt);
        Assert.Null(reloaded.Get("abcd", 500 + FastStartCache.ExpireMs + 1));
        Assert.Equal(1, reloaded.Prune(500 + FastStartCache.ExpireMs + 1));
        reloaded.Clear();
        Assert.Empty(new FastStartCache(path).Snapshot().Entries);
    }

    [Fact]
    public void ProberReadsCodecsFromTheMasterPlaylist()
    {
        const string master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS=\"avc1.4d401e,mp4a.40.2\"\nlow/index.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080,CODECS=\"avc1.640028,mp4a.40.2\"\nhttps://cdn2.invalid/hi.m3u8\n";
        var headers = new Dictionary<string, string> { ["Referer"] = "https://r.invalid/" };
        var info = FastStartProber.FromFetch("AA-BB", "https://a.invalid/live.m3u8", headers, new FetchResult(200, "https://b.invalid/x/live.m3u8", master), 42);
        Assert.Equal("aabb", info.ChannelId);
        Assert.Equal("hls", info.Container);
        Assert.Equal("avc1.640028", info.VideoCodec);
        Assert.Equal("mp4a.40.2", info.AudioCodec);
        Assert.Equal(1080, info.Height);
        Assert.Equal(5000000, info.Bitrate);
        Assert.Equal("https://b.invalid/x/live.m3u8", info.FinalUrl);
        Assert.Equal("https://r.invalid/", info.Headers["Referer"]);
        Assert.Null(info.LastFailureAt);
        Assert.Equal("https://b.invalid/x/low/index.m3u8", HlsInfo.Variants(master, "https://b.invalid/x/live.m3u8")[0].Uri);

        var noCodecs = FastStartProber.FromFetch("a", "u", headers, new FetchResult(200, "https://b.invalid/m.m3u8", "#EXTM3U\n#EXTINF:6,\nseg.ts\n"), 1);
        Assert.Equal("avc1", noCodecs.VideoCodec);
        var ts = FastStartProber.FromFetch("a", "u", headers, new FetchResult(200, "https://b.invalid/live.ts?x=1", "Gbinary"), 1);
        Assert.Equal("ts", ts.Container);
        var dead = FastStartProber.FromFetch("a", "u", headers, new FetchResult(404, "https://b.invalid/m.m3u8", null), 7);
        Assert.Null(dead.Container);
        Assert.Equal(7, dead.LastFailureAt);
    }

    [Fact]
    public void ReleaseParsing()
    {
        const string json = "{\"tag_name\":\"v0.20.1-homemedia.4\",\"draft\":false,\"prerelease\":false,\"body\":\"notes\",\"html_url\":\"https://github.com/o/r/releases/v1\",\"assets\":[{\"name\":\"homemedia-tv-debug.apk\",\"browser_download_url\":\"https://github.com/d.apk\"},{\"name\":\"homemedia-tv-release.apk\",\"browser_download_url\":\"https://github.com/r.apk\"}]}";
        var info = ReleaseInfo.Parse(json, "1.0.0.0");
        Assert.Equal("0.20.1-homemedia.4", info.LatestAppVersion);
        Assert.Equal("https://github.com/r.apk", info.ApkUrl);
        Assert.Equal("1.0.0.0", info.PluginVersion);
        Assert.Null(ReleaseInfo.Parse(json.Replace("\"prerelease\":false", "\"prerelease\":true", StringComparison.Ordinal), "1").LatestAppVersion);
        Assert.Null(ReleaseInfo.Parse("{\"tag_name\":\"v1\",\"assets\":[{\"name\":\"a.zip\",\"browser_download_url\":\"https://x/a.zip\"}]}", "1").ApkUrl);
        Assert.Null(ReleaseInfo.Parse("garbage", "1").LatestAppVersion);
    }
}
