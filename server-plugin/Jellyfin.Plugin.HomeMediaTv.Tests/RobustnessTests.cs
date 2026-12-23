using System.Net;
using System.Text;
using Jellyfin.Plugin.HomeMediaTv.Channels;
using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.Discovery;
using Jellyfin.Plugin.HomeMediaTv.Family;
using Jellyfin.Plugin.HomeMediaTv.FastStart;
using Jellyfin.Plugin.HomeMediaTv.Ratings;
using Jellyfin.Plugin.HomeMediaTv.Services;
using Xunit;

namespace Jellyfin.Plugin.HomeMediaTv.Tests;

public class RobustnessTests : IDisposable
{
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "hmtv-robust-" + Guid.NewGuid().ToString("N"));
    private static readonly string User = Guid.NewGuid().ToString("N");

    public RobustnessTests() => Directory.CreateDirectory(_dir);

    public void Dispose()
    {
        foreach (var f in Directory.EnumerateFiles(_dir))
        {
            if (!OperatingSystem.IsWindows())
            {
                File.SetUnixFileMode(f, UnixFileMode.UserRead | UnixFileMode.UserWrite);
            }
        }

        Directory.Delete(_dir, true);
    }

    private string At(string name) => Path.Combine(_dir, name);

    [Fact]
    public void Store_KeepsACorruptFileAside()
    {
        File.WriteAllText(At("a.json"), "{ not json");
        var store = new JsonFileStore<PinFile>(At("a.json"));
        Assert.Empty(store.Load().Users);
        Assert.True(store.Save(new PinFile()));
        Assert.Equal("{ not json", File.ReadAllText(At("a.json.bad")));
    }

    [Fact]
    public void Pins_StayWhenTheFileCantBeRead()
    {
        if (OperatingSystem.IsWindows() || Environment.IsPrivilegedProcess)
        {
            return; // file modes don't bind here
        }

        var path = At("pins.json");
        var other = Guid.NewGuid().ToString("N");
        Assert.True(new PinStore(path).Set(other, null, "4321", DateTimeOffset.UnixEpoch).Ok);
        File.SetUnixFileMode(path, UnixFileMode.None);
        var pins = new PinStore(path);
        Assert.True(pins.HasPin(User)); // unknown counts as locked
        Assert.False(pins.Set(User, null, "1234", DateTimeOffset.UnixEpoch).Ok);
        File.SetUnixFileMode(path, UnixFileMode.UserRead | UnixFileMode.UserWrite);
        Assert.True(pins.Verify(other, "4321", DateTimeOffset.UnixEpoch.AddHours(2)).Ok); // nobody's PIN was overwritten
    }

    [Fact]
    public async Task Pin_ManyTriesAtOnceStillLock()
    {
        var pins = new PinStore(At("pins.json"));
        var now = DateTimeOffset.UnixEpoch;
        Assert.True(pins.Set(User, null, "0042", now).Ok);
        var tries = Enumerable.Range(0, 43).Select(i => Task.Run(() => pins.Verify(User, i.ToString("0000", System.Globalization.CultureInfo.InvariantCulture), now)));
        await Task.WhenAll(tries);
        Assert.InRange(pins.LockedFor(User, now), 1, 60);
        Assert.False(pins.Verify(User, "0042", now).Ok);
        Assert.True(pins.Verify(User, "0042", now.AddSeconds(61)).Ok);
    }

    [Theory]
    [InlineData("", "", "03:00", true, "")]
    [InlineData("07:00", "19:30", "06:59", false, "07:00")]
    [InlineData("07:00", "19:30", "07:00", true, "")]
    [InlineData("07:00", "19:30", "19:30", false, "07:00")]
    [InlineData("", "19:30", "19:29", true, "")]
    [InlineData("", "19:30", "20:00", false, "00:00")]
    [InlineData("07:00", "", "23:59", true, "")]
    [InlineData("20:00", "01:00", "00:30", true, "")]
    [InlineData("20:00", "01:00", "12:00", false, "20:00")]
    public void KidsHours_OpenAndClose(string from, string until, string now, bool open, string opensAt) =>
        Assert.Equal(new KidsTime(open, opensAt), KidsHours.At(from, until, TimeOnly.Parse(now, System.Globalization.CultureInfo.InvariantCulture)));

    [Fact]
    public void KidsHours_AreCleaned()
    {
        var f = new FamilySettings { KidsFrom = "7:05", KidsUntil = "late" }.Normalize();
        Assert.Equal("07:05", f.KidsFrom);
        Assert.Equal(string.Empty, f.KidsUntil);
    }

    [Fact]
    public void Heartbeats_AreCapped()
    {
        var t = new HeartbeatTracker();
        for (var i = 0; i < 500; i++)
        {
            t.Record(new Heartbeat { DeviceId = "d" + i, DeviceName = new string('n', 5000), WarmChannels = new() { null!, "a" } }, null, i, 5);
        }

        var active = t.Active(500);
        Assert.Equal(200, active.Count);
        Assert.All(active, d => Assert.Equal(200, d.Beat.DeviceName.Length));
        t.Record(new Heartbeat { DeviceId = new string('x', 5000) }, null, 501, 5);
        Assert.Equal(200, t.Active(501).Count);
    }

    [Fact]
    public void Channels_StayWhenAPlaylistIsAway()
    {
        KnownChannel C(string id, string url) => new(id, "1", id, new M3uEntry(id, url, new Dictionary<string, string>(), new Dictionary<string, string>()));
        var known = new Dictionary<string, KnownChannel> { ["a"] = C("a", "old"), ["b"] = C("b", "old"), ["gone"] = C("gone", "old") };
        var merged = ChannelSource.KeepKnown(new() { ["a"] = C("a", "new") }, known, new[] { "a", "b", "c" });
        Assert.Equal(new[] { "a", "b" }, merged.Keys.Order());
        Assert.Equal("new", merged["a"].Entry.Url);
    }

    [Theory]
    [InlineData("603", true)]
    [InlineData("", false)]
    [InlineData(null, false)]
    [InlineData("٦٠٣", false)]
    [InlineData("1234567890123", false)]
    [InlineData("1/../2", false)]
    public void TmdbIds_ArePlainDigits(string? id, bool ok) => Assert.Equal(ok, TmdbClient.ValidId(id));

    [Fact]
    public async Task Body_IsBounded()
    {
        Assert.Equal("hello", await BoundedText.ReadAsync(new MemoryStream(Encoding.UTF8.GetBytes("hello")), 5, default));
        Assert.Null(await BoundedText.ReadAsync(new MemoryStream(new byte[100_000]), 99_999, default));
    }

    [Fact]
    public async Task Ratings_PauseAfterARefusal()
    {
        var http = new CountingHttp(429);
        var now = DateTimeOffset.UnixEpoch.AddYears(56);
        var service = new RatingsService(http, () => new ServiceSettings { MdbListKey = "k", MdbListDailyLimit = 100 }, At("r.json"), () => now);
        for (var i = 1; i < 6; i++)
        {
            await service.GetAsync(new TitleRef("movie", i.ToString(System.Globalization.CultureInfo.InvariantCulture), null, 2020), false, default);
        }

        Assert.Equal(1, http.Calls);
        Assert.Equal(1, service.Usage().Used);
        now = now.AddMinutes(11);
        await service.GetAsync(new TitleRef("movie", "9", null, 2020), false, default);
        Assert.Equal(2, http.Calls);
    }

    [Fact]
    public async Task Images_AreFetchedOnceForManyRequests()
    {
        var http = new CountingHttp(200, new byte[] { 1, 2, 3 });
        var cache = new ImageCache(http, At("images"));
        var all = await Task.WhenAll(Enumerable.Range(0, 20).Select(_ => cache.GetAsync("w342", "abcd.jpg", default)));
        Assert.All(all, i => Assert.Equal(new byte[] { 1, 2, 3 }, i!.Value.Bytes));
        Assert.InRange(http.Calls, 1, 4); // at most the four that may run side by side
        Assert.Single(Directory.GetFiles(At("images")));
    }

    [Fact]
    public void Playlist_LinksKeepTheirEscapes()
    {
        var v = HlsInfo.Variants("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow.m3u8?sig=a%2Bb%3D", "https://x.invalid/live/master.m3u8").Single();
        Assert.Equal("https://x.invalid/live/low.m3u8?sig=a%2Bb%3D", v.Uri);
        Assert.Single(HlsInfo.Variants("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow.m3u8", "not a url"));
    }

    [Fact]
    public async Task Redirects_KeepTheirEscapes()
    {
        using var listener = new HttpListener();
        var port = 20000 + Random.Shared.Next(20000);
        listener.Prefixes.Add($"http://127.0.0.1:{port}/");
        listener.Start();
        string? asked = null;
        var serve = Task.Run(async () =>
        {
            for (var i = 0; i < 2; i++)
            {
                var c = await listener.GetContextAsync();
                if (c.Request.RawUrl == "/start")
                {
                    c.Response.StatusCode = 302;
                    c.Response.Headers["Location"] = "/live?sig=a%2Bb%3D";
                }
                else
                {
                    asked = c.Request.RawUrl;
                }

                c.Response.Close();
            }
        });
        var r = await HomeMediaHttp.GetAsync($"http://127.0.0.1:{port}/start", null, 1000, null, default);
        await serve;
        Assert.Equal("/live?sig=a%2Bb%3D", asked);
        Assert.EndsWith("a%2Bb%3D", r.FinalUrl, StringComparison.Ordinal);
    }

    private sealed class CountingHttp(int status, byte[]? bytes = null) : IApiHttp
    {
        private int _calls;

        public int Calls => _calls;

        public async Task<ApiReply> SendAsync(HttpMethod method, string url, IReadOnlyDictionary<string, string>? headers, string? jsonBody, bool wantBytes, CancellationToken ct)
        {
            Interlocked.Increment(ref _calls);
            await Task.Delay(20, ct);
            return new ApiReply(status, null, bytes);
        }
    }
}
