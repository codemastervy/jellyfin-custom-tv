using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.Look;
using Xunit;

namespace Jellyfin.Plugin.HomeMediaTv.Tests;

public class LookTests
{
    private static StreamFacts V(int w, int h, string range) => new(true, false, w, h, range, "hevc", null, null);

    private static StreamFacts A(string codec, string? profile = null, string? title = null) => new(false, true, null, null, null, codec, profile, title);

    [Theory]
    [InlineData(3840, 2160, "HDR10", "4K,HDR")]
    [InlineData(3840, 1600, "DOVIWithHDR10", "4K,DV")]
    [InlineData(1920, 1080, "SDR", "")]
    [InlineData(1920, 1080, "HLG", "HDR")]
    [InlineData(1920, 1080, "HDR10Plus", "HDR")]
    [InlineData(3996, 1680, "DOVIInvalid", "4K")]
    public void Video_labels(int w, int h, string range, string expected) =>
        Assert.Equal(expected, string.Join(",", LabelRules.For(new[] { V(w, h, range) })));

    [Fact]
    public void Atmos_from_profile_or_title()
    {
        Assert.Contains("Atmos", LabelRules.For(new[] { V(1920, 1080, "SDR"), A("truehd", profile: "TrueHD + Atmos") }));
        Assert.Contains("Atmos", LabelRules.For(new[] { A("eac3", title: "English Dolby Digital Plus Atmos 5.1") }));
        Assert.DoesNotContain("Atmos", LabelRules.For(new[] { A("ac3", profile: "Dolby Digital") }));
    }

    [Fact]
    public void Merge_keeps_order_and_dv_wins_over_hdr() =>
        Assert.Equal(new[] { "4K", "DV", "Atmos" }, LabelRules.Merge(new[] { new[] { "HDR" }, new[] { "4K", "DV" }, new[] { "Atmos" } }));

    [Theory]
    [InlineData(2026, 4, 5)]
    [InlineData(2027, 3, 28)]
    [InlineData(2028, 4, 16)]
    [InlineData(2030, 4, 21)]
    public void Easter_dates(int y, int m, int d) => Assert.Equal(new DateOnly(y, m, d), SeasonalCalendar.Easter(y));

    [Theory]
    [InlineData("2026-12-01", "christmas")]
    [InlineData("2026-12-26", "christmas")]
    [InlineData("2026-12-27", null)]
    [InlineData("2026-10-15", "halloween")]
    [InlineData("2026-11-01", "diwali")]
    [InlineData("2026-11-11", "diwali")]
    [InlineData("2026-11-12", null)]
    [InlineData("2027-02-10", "valentines")]
    [InlineData("2027-03-25", "easter")]
    [InlineData("2027-06-01", null)]
    [InlineData("2027-02-03", "lunar-new-year")]
    [InlineData("2028-03-08", "holi")]
    [InlineData("2027-03-08", "eid")]
    [InlineData("2036-11-18", "eid")]
    [InlineData("2033-12-22", "christmas")]
    public void Active_holiday(string date, string? key) =>
        Assert.Equal(key, SeasonalCalendar.Active(SeasonalCalendar.BuiltIn(), DateOnly.Parse(date, System.Globalization.CultureInfo.InvariantCulture))?.Key);

    [Fact]
    public void Saved_holiday_lists_get_the_new_built_ins_once()
    {
        var look = new LookSettings { Holidays = new() { new SeasonalHoliday { Key = "christmas", Title = "Christmas", Anchor = "12-25", Enabled = false } } }.Normalize();
        Assert.Equal(new[] { "christmas", "holi", "lunar-new-year", "eid" }, look.Holidays!.Select(h => h.Key));
        Assert.False(look.Holidays[0].Enabled);
        Assert.Equal(4, look.Normalize().Holidays!.Count);
    }

    [Fact]
    public void Window_crosses_new_year()
    {
        var h = new SeasonalHoliday { Key = "ny", Anchor = "01-01", DaysBefore = 3, DaysAfter = 1 };
        Assert.NotNull(SeasonalCalendar.Active(new[] { h }, new DateOnly(2026, 12, 30)));
        Assert.NotNull(SeasonalCalendar.Active(new[] { h }, new DateOnly(2027, 1, 2)));
        Assert.Null(SeasonalCalendar.Active(new[] { h }, new DateOnly(2027, 1, 3)));
    }

    [Fact]
    public void Disabled_holiday_is_skipped()
    {
        var list = SeasonalCalendar.BuiltIn();
        list[0].Enabled = false;
        Assert.Null(SeasonalCalendar.Active(list, new DateOnly(2026, 12, 20)));
    }

    [Fact]
    public void Matching_by_genre_tag_and_whole_word()
    {
        var xmas = SeasonalCalendar.BuiltIn()[0];
        Assert.True(SeasonalCalendar.Matches(xmas, new("Home Alone", "A boy is left behind at Christmas.", new[] { "Comedy" }, Array.Empty<string>())));
        Assert.True(SeasonalCalendar.Matches(xmas, new("Anything", null, new[] { "holiday" }, Array.Empty<string>())));
        Assert.True(SeasonalCalendar.Matches(xmas, new("Anything", null, Array.Empty<string>(), new[] { "CHRISTMAS" })));
        Assert.False(SeasonalCalendar.Matches(xmas, new("Elfriede", "Not about elves.", new[] { "Drama" }, Array.Empty<string>())));
        var diwali = SeasonalCalendar.BuiltIn()[2];
        Assert.True(SeasonalCalendar.Matches(diwali, new("Film", "Lights for the Festival of Lights!", Array.Empty<string>(), Array.Empty<string>())));
        Assert.True(SeasonalCalendar.Matches(diwali, new("Dīwālī Special", null, Array.Empty<string>(), Array.Empty<string>())));
    }

    [Fact]
    public void Daily_order_is_stable_per_day()
    {
        var items = Enumerable.Range(0, 20).Select(i => i.ToString(System.Globalization.CultureInfo.InvariantCulture)).ToList();
        var a = SeasonalCalendar.DailyOrder(items, s => s, new DateOnly(2026, 12, 21)).ToList();
        Assert.Equal(a, SeasonalCalendar.DailyOrder(items, s => s, new DateOnly(2026, 12, 21)).ToList());
        Assert.NotEqual(a, SeasonalCalendar.DailyOrder(items, s => s, new DateOnly(2026, 12, 22)).ToList());
    }

    [Fact]
    public void Look_defaults_and_normalize()
    {
        var look = new TvLayout { Look = new LookSettings { MediaBarLayout = "card", DefaultRowStyle = "bogus", NewMovieDays = 0, Holidays = null } }.Normalize().Look;
        Assert.Equal("Card", look.MediaBarLayout);
        Assert.Equal("Classic", look.DefaultRowStyle);
        Assert.Equal(1, look.NewMovieDays);
        Assert.False(look.TrailerPreview);
        Assert.True(look.PosterLabels);
        Assert.NotEmpty(look.Holidays!);
    }
}
