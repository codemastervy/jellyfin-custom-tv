namespace Jellyfin.Plugin.HomeMediaTv.Family;

/// <summary>Kids Mode's age-rating rule. Pure, so it's tested.</summary>
public static class KidsFilter
{
    /// <summary>Whether an item passes: its rating score is at or below the limit; unrated passes only when allowed.</summary>
    /// <param name="itemScore">The item's (inherited) rating score, or null when unrated.</param>
    /// <param name="maxScore">The limit's score, or null when the limit name is unknown (then only unrated rules apply, and rated items are blocked).</param>
    /// <param name="blockUnrated">Whether unrated items are blocked.</param>
    /// <returns>True when allowed.</returns>
    public static bool Allowed(int? itemScore, int? maxScore, bool blockUnrated)
    {
        if (itemScore == null)
        {
            return !blockUnrated;
        }

        return maxScore != null && itemScore.Value <= maxScore.Value;
    }
}
