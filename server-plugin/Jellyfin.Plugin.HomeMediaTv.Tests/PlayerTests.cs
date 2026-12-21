using Jellyfin.Plugin.HomeMediaTv.Player;
using Xunit;

namespace Jellyfin.Plugin.HomeMediaTv.Tests;

public class PlayerTests
{
    private static string MakeFolder(params string[] files)
    {
        var dir = Path.Combine(Path.GetTempPath(), "hmtv-cinema-" + Guid.NewGuid().ToString("N"));
        foreach (var f in files)
        {
            var path = Path.Combine(dir, f);
            Directory.CreateDirectory(Path.GetDirectoryName(path)!);
            File.WriteAllText(path, "x");
        }

        return dir;
    }

    [Fact]
    public void Defaults_match_the_design()
    {
        var s = new PlayerSettings();
        Assert.True(s.DualSubtitles);
        Assert.True(s.SegmentExtras);
        Assert.True(s.RecordingsManager);
        Assert.False(s.CinemaMode);
        Assert.False(s.Timeshift);
        Assert.False(s.StallRecovery);
        Assert.Equal(30, s.TimeshiftMinutes);
        Assert.Equal("Pill", s.SkipButtonStyle);
    }

    [Fact]
    public void Normalize_drops_unknown_values()
    {
        var s = new PlayerSettings
        {
            SkipButtonStyle = "Huge",
            CinemaPrerolls = 9,
            CinemaTrailers = -1,
            SegmentDefaults = new() { ["Intro"] = "SKIP", ["Outro"] = "EXPLODE", ["Bogus"] = "SKIP", ["Recap"] = "SKIP_AFTER_COUNTDOWN" },
        }.Normalize();
        Assert.Equal("Pill", s.SkipButtonStyle);
        Assert.Equal(3, s.CinemaPrerolls);
        Assert.Equal(0, s.CinemaTrailers);
        Assert.Equal(new Dictionary<string, string> { ["Intro"] = "SKIP", ["Recap"] = "SKIP_AFTER_COUNTDOWN" }, s.SegmentDefaults);
    }

    [Fact]
    public void Cinema_lists_only_videos_inside_the_folder()
    {
        var dir = MakeFolder("a.mp4", "b.MKV", "notes.txt", "sub/c.ts", "sub/deeper/d.m4v", "poster.jpg");
        var files = CinemaPlanner.Files(dir).Select(f => Path.GetRelativePath(dir, f).Replace('\\', '/')).ToList();
        Assert.Equal(new[] { "a.mp4", "b.MKV", "sub/c.ts", "sub/deeper/d.m4v" }, files);
        Assert.Empty(CinemaPlanner.Files(Path.Combine(dir, "missing")));
        Assert.Empty(CinemaPlanner.Files(string.Empty));
    }

    [Fact]
    public void Cinema_ids_resolve_by_listing_never_by_path()
    {
        var dir = MakeFolder("intro.mp4", "other.mp4");
        var id = CinemaPlanner.IdOf(dir, Path.Combine(dir, "intro.mp4"));
        Assert.Equal(16, id.Length);
        Assert.Equal(Path.Combine(dir, "intro.mp4"), CinemaPlanner.Resolve(dir, id));
        Assert.Equal(Path.Combine(dir, "intro.mp4"), CinemaPlanner.Resolve(dir, id.ToUpperInvariant()));
        Assert.Null(CinemaPlanner.Resolve(dir, "../../etc/passwd"));
        Assert.Null(CinemaPlanner.Resolve(dir, "0000000000000000"));
        Assert.Null(CinemaPlanner.Resolve(null, id));
    }

    [Fact]
    public void Inside_resolves_dot_dot()
    {
        var root = Path.Combine(Path.GetTempPath(), "root");
        Assert.True(CinemaPlanner.Inside(root, Path.Combine(root, "a.mp4")));
        Assert.False(CinemaPlanner.Inside(root, Path.Combine(root, "..", "a.mp4")));
        Assert.False(CinemaPlanner.Inside(root, root + "-other/a.mp4"));
    }

    [Fact]
    public void Prerolls_are_picked_without_repeats()
    {
        var dir = MakeFolder("1.mp4", "2.mp4", "3.mp4");
        var picked = CinemaPlanner.PickPrerolls(dir, 2, new Random(1));
        Assert.Equal(2, picked.Count);
        Assert.Equal(2, picked.Select(p => p.Id).Distinct().Count());
        Assert.Equal(3, CinemaPlanner.PickPrerolls(dir, 5, new Random(1)).Count);
        Assert.Empty(CinemaPlanner.PickPrerolls(dir, 0, new Random(1)));
    }

    [Theory]
    [InlineData("a.mkv", "video/x-matroska")]
    [InlineData("a.ts", "video/mp2t")]
    [InlineData("a.m4v", "video/mp4")]
    public void Content_types(string file, string type) => Assert.Equal(type, CinemaPlanner.ContentType(file));
}
