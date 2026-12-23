namespace Jellyfin.Plugin.HomeMediaTv.Family;

/// <summary>Phase 4 "Family and sync" switches, served inside the TV layout. No PINs or messages here.</summary>
public class FamilySettings
{
    /// <summary>Gets or sets a value indicating whether TV settings sync per user through the plugin.</summary>
    public bool SettingsSync { get; set; }

    /// <summary>Gets or sets a value indicating whether Kids Mode can be switched on on the TVs.</summary>
    public bool KidsMode { get; set; }

    /// <summary>Gets or sets the libraries Kids Mode shows (ids, N format). Empty = all libraries.</summary>
    public List<string> KidsLibraries { get; set; } = new();

    /// <summary>Gets or sets the highest age rating Kids Mode allows (a rating name such as "PG"). Empty = "G".</summary>
    public string KidsMaxRating { get; set; } = "PG";

    /// <summary>Gets or sets a value indicating whether unrated titles are blocked in Kids Mode.</summary>
    public bool KidsBlockUnrated { get; set; } = true;

    /// <summary>Gets or sets a value indicating whether Kids Mode hides Live TV.</summary>
    public bool KidsHideLiveTv { get; set; } = true;

    /// <summary>Gets or sets a value indicating whether Kids Mode hides Search.</summary>
    public bool KidsHideSearch { get; set; } = true;

    /// <summary>Gets or sets when Kids Mode may start playing something, "HH:mm" server time (empty = any time).</summary>
    public string KidsFrom { get; set; } = string.Empty;

    /// <summary>Gets or sets when Kids Mode stops starting anything new, "HH:mm" server time (empty = any time).</summary>
    public string KidsUntil { get; set; } = string.Empty;

    /// <summary>Gets or sets a value indicating whether profile PINs are offered (no effect until a user sets one).</summary>
    public bool ProfilePins { get; set; } = true;

    /// <summary>Gets or sets a value indicating whether server messages are shown on the TVs.</summary>
    public bool ServerMessages { get; set; } = true;

    /// <summary>Drop bad values.</summary>
    /// <returns>This.</returns>
    public FamilySettings Normalize()
    {
        KidsLibraries = (KidsLibraries ?? new()).Where(id => Guid.TryParse(id, out _)).Select(id => Guid.Parse(id).ToString("N")).Distinct().Take(50).ToList();
        KidsMaxRating = string.IsNullOrWhiteSpace(KidsMaxRating) ? "G" : KidsMaxRating.Trim();
        if (KidsMaxRating.Length > 32)
        {
            KidsMaxRating = KidsMaxRating[..32];
        }

        KidsFrom = KidsHours.Clean(KidsFrom);
        KidsUntil = KidsHours.Clean(KidsUntil);
        return this;
    }
}
