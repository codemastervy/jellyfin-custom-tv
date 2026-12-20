namespace Jellyfin.Plugin.HomeMediaTv.Look;

/// <summary>One media stream, reduced to what the poster labels need.</summary>
/// <param name="IsVideo">Video stream.</param>
/// <param name="IsAudio">Audio stream.</param>
/// <param name="Width">Width.</param>
/// <param name="Height">Height.</param>
/// <param name="VideoRange">Jellyfin VideoRangeType name (SDR, HDR10, DOVIWithHDR10, ...).</param>
/// <param name="Codec">Codec.</param>
/// <param name="Profile">Profile.</param>
/// <param name="Title">Title / display title.</param>
public record StreamFacts(bool IsVideo, bool IsAudio, int? Width, int? Height, string? VideoRange, string? Codec, string? Profile, string? Title);

/// <summary>Poster label rules (4K, DV, HDR, Atmos) from media streams. Pure; unit-tested.</summary>
public static class LabelRules
{
    /// <summary>Label names, in display order.</summary>
    public const string UHD = "4K", DolbyVision = "DV", Hdr = "HDR", Atmos = "Atmos";

    /// <summary>Labels for one file.</summary>
    /// <param name="streams">Streams.</param>
    /// <returns>Labels in display order.</returns>
    public static IReadOnlyList<string> For(IEnumerable<StreamFacts> streams)
    {
        var list = streams.ToList();
        var video = list.Where(s => s.IsVideo).ToList();
        var labels = new List<string>();
        if (video.Any(v => (v.Width ?? 0) >= 3500 || (v.Height ?? 0) >= 2000))
        {
            labels.Add(UHD);
        }

        var ranges = video.Select(v => v.VideoRange ?? string.Empty).ToList();
        if (ranges.Any(r => r.StartsWith("DOVI", StringComparison.OrdinalIgnoreCase) && !r.Equals("DOVIInvalid", StringComparison.OrdinalIgnoreCase)))
        {
            labels.Add(DolbyVision);
        }
        else if (ranges.Any(r => r.StartsWith("HDR", StringComparison.OrdinalIgnoreCase) || r.Equals("HLG", StringComparison.OrdinalIgnoreCase)))
        {
            labels.Add(Hdr);
        }

        if (list.Any(s => s.IsAudio && (Has(s.Profile, "Atmos") || Has(s.Title, "Atmos"))))
        {
            labels.Add(Atmos);
        }

        return labels;
    }

    /// <summary>Best labels across several files (a series' episodes): a label shows if any file has it.</summary>
    /// <param name="files">Labels per file.</param>
    /// <returns>Merged labels in display order.</returns>
    public static IReadOnlyList<string> Merge(IEnumerable<IReadOnlyList<string>> files)
    {
        var all = files.SelectMany(f => f).ToHashSet();
        if (all.Contains(DolbyVision))
        {
            all.Remove(Hdr);
        }

        return new[] { UHD, DolbyVision, Hdr, Atmos }.Where(all.Contains).ToList();
    }

    private static bool Has(string? text, string word) => text?.Contains(word, StringComparison.OrdinalIgnoreCase) == true;
}
