using System.Text.Json.Serialization;
using System.Xml.Serialization;

namespace Jellyfin.Plugin.HomeMediaTv.Player;

/// <summary>One default skip action, as it is kept in the settings file.</summary>
public class SegmentDefault
{
    /// <summary>Gets or sets the segment type.</summary>
    [XmlAttribute]
    public string Type { get; set; } = string.Empty;

    /// <summary>Gets or sets the skip action.</summary>
    [XmlAttribute]
    public string Action { get; set; } = string.Empty;
}

/// <summary>Phase 3 "Player and Live TV" switches (dashboard › TV app › Player). Served inside the layout.</summary>
public class PlayerSettings
{
    /// <summary>The skip actions an admin can set as defaults.</summary>
    public static IReadOnlyList<string> SegmentActions { get; } = new[] { "NOTHING", "SKIP", "ASK_TO_SKIP", "SKIP_AFTER_COUNTDOWN" };

    /// <summary>The segment types that can have defaults.</summary>
    public static IReadOnlyList<string> SegmentTypes { get; } = new[] { "Intro", "Outro", "Preview", "Recap", "Commercial" };

    /// <summary>Gets or sets a value indicating whether a second subtitle track can be shown.</summary>
    public bool DualSubtitles { get; set; } = true;

    /// <summary>Gets or sets a value indicating whether the skip extras are on (countdown, button styles, credits → next episode).</summary>
    public bool SegmentExtras { get; set; } = true;

    /// <summary>Gets or sets the default skip button style: Pill, Large or Text.</summary>
    public string SkipButtonStyle { get; set; } = "Pill";

    /// <summary>Gets or sets the default skip action per segment type, applied on a TV that has none of its own yet.</summary>
    [XmlIgnore]
    public Dictionary<string, string> SegmentDefaults { get; set; } = new();

    /// <summary>Gets or sets <see cref="SegmentDefaults"/> for the settings file: Jellyfin saves XML, which has no dictionaries.</summary>
    [JsonIgnore]
    [XmlArray("SegmentDefaults")]
    public SegmentDefault[] SegmentDefaultList
    {
        get => SegmentDefaults.Select(kv => new SegmentDefault { Type = kv.Key, Action = kv.Value }).ToArray();
        set => SegmentDefaults = value.GroupBy(d => d.Type).ToDictionary(g => g.Key, g => g.Last().Action);
    }

    /// <summary>Gets or sets a value indicating whether Cinema Mode (pre-rolls and trailers before a movie) is on.</summary>
    public bool CinemaMode { get; set; }

    /// <summary>Gets or sets how many pre-rolls play (0–3).</summary>
    public int CinemaPrerolls { get; set; } = 1;

    /// <summary>Gets or sets how many trailers from the library play (0–3).</summary>
    public int CinemaTrailers { get; set; } = 1;

    /// <summary>Gets or sets a value indicating whether live channels played straight from their stream can be paused and rewound (local buffer, experimental).</summary>
    public bool Timeshift { get; set; }

    /// <summary>Gets or sets how far back a live channel can be rewound, in minutes (1–120).</summary>
    public int TimeshiftMinutes { get; set; } = 30;

    /// <summary>Gets or sets the TV's buffer size for pause and rewind, in MB (256–8192).</summary>
    public int TimeshiftCacheMb { get; set; } = 1024;

    /// <summary>Gets or sets a value indicating whether a stalled live channel is restarted automatically (experimental).</summary>
    public bool StallRecovery { get; set; }

    /// <summary>Gets or sets a value indicating whether the recordings manager is shown.</summary>
    public bool RecordingsManager { get; set; } = true;

    /// <summary>Clamp values and drop unknown entries.</summary>
    /// <returns>This.</returns>
    public PlayerSettings Normalize()
    {
        SkipButtonStyle = SkipButtonStyle is "Large" or "Text" ? SkipButtonStyle : "Pill";
        SegmentDefaults = (SegmentDefaults ?? new())
            .Where(kv => SegmentTypes.Contains(kv.Key) && SegmentActions.Contains(kv.Value))
            .ToDictionary(kv => kv.Key, kv => kv.Value);
        CinemaPrerolls = Math.Clamp(CinemaPrerolls, 0, 3);
        CinemaTrailers = Math.Clamp(CinemaTrailers, 0, 3);
        TimeshiftMinutes = Math.Clamp(TimeshiftMinutes, 1, 120);
        TimeshiftCacheMb = Math.Clamp(TimeshiftCacheMb, 256, 8192);
        return this;
    }
}
