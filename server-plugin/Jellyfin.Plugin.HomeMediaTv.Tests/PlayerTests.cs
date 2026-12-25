using System.Text.Json;
using System.Xml.Serialization;
using Jellyfin.Plugin.HomeMediaTv.Configuration;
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

    // Jellyfin keeps plugin settings as XML: a type XmlSerializer can't handle makes every call of the plugin fail.
    [Fact]
    public void Settings_survive_being_saved_and_loaded()
    {
        var config = new PluginConfiguration();
        config.Layout.Player.SegmentDefaults = new() { ["Intro"] = "SKIP", ["Recap"] = "SKIP_AFTER_COUNTDOWN" };
        config.Layout.HomeRows = new() { new() { Id = "nextUp" }, new() { Id = "featured", Enabled = false } };
        config.Layout.Countries = new() { new() { Name = "Fiji", Visible = false } };
        config.Layout.Discovery.Charts = new() { "popular-shows" };
        var xml = new XmlSerializer(typeof(PluginConfiguration));
        using var file = new StringWriter();
        xml.Serialize(file, config);
        var loaded = (PluginConfiguration)xml.Deserialize(new StringReader(file.ToString()))!;
        Assert.Equal(config.Layout.Player.SegmentDefaults, loaded.Layout.Player.SegmentDefaults);
        Assert.Equal(JsonSerializer.Serialize(config), JsonSerializer.Serialize(loaded));
    }

    [Fact]
    public void Settings_file_from_before_the_player_settings_still_loads()
    {
        const string Old = "<PluginConfiguration><Layout><HomeRows><HomeRowSetting><Id>nextUp</Id><Enabled>false</Enabled></HomeRowSetting></HomeRows>"
            + "<Countries><CountrySetting><Name>Fiji</Name><Visible>true</Visible></CountrySetting></Countries></Layout></PluginConfiguration>";
        var layout = ((PluginConfiguration)new XmlSerializer(typeof(PluginConfiguration)).Deserialize(new StringReader(Old))!).Layout.Normalize();
        Assert.Equal("nextUp", layout.HomeRows[0].Id);
        Assert.False(layout.HomeRows[0].Enabled);
        Assert.Equal("Fiji", Assert.Single(layout.Countries).Name);
        Assert.Empty(layout.Player.SegmentDefaults);
        Assert.NotEmpty(layout.Look.Holidays!);
        Assert.Equal(5, layout.Discovery.Charts.Count);
    }

    // The TV app and the dashboard page read an object: {"Intro":"SKIP"}.
    [Fact]
    public void Segment_defaults_stay_an_object_in_json()
    {
        var json = JsonSerializer.Serialize(new PlayerSettings { SegmentDefaults = new() { ["Intro"] = "SKIP" } });
        Assert.Contains("\"SegmentDefaults\":{\"Intro\":\"SKIP\"}", json, StringComparison.Ordinal);
        Assert.DoesNotContain("SegmentDefaultList", json, StringComparison.Ordinal);
        Assert.Equal("SKIP", JsonSerializer.Deserialize<PlayerSettings>(json)!.SegmentDefaults["Intro"]);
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
