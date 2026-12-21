using Jellyfin.Plugin.HomeMediaTv.Discovery;
using MediaBrowser.Model.Plugins;

namespace Jellyfin.Plugin.HomeMediaTv.Configuration;

/// <summary>M3U group-title to country override.</summary>
public class GroupCountryOverride
{
    /// <summary>Gets or sets the group-title (exact, case-insensitive).</summary>
    public string Group { get; set; } = string.Empty;

    /// <summary>Gets or sets the country.</summary>
    public string Country { get; set; } = string.Empty;
}

/// <summary>Plugin configuration (stored by Jellyfin as the plugin's own XML file).</summary>
public class PluginConfiguration : BasePluginConfiguration
{
    /// <summary>Gets or sets the TV layout.</summary>
    public TvLayout Layout { get; set; } = new();

    /// <summary>Gets or sets the group-title overrides.</summary>
    public List<GroupCountryOverride> GroupOverrides { get; set; } = new();

    /// <summary>Gets or sets the GitHub repository used for app updates ("owner/name").</summary>
    public string ReleaseRepository { get; set; } = "codemastervy/jellyfin-custom-tv";

    /// <summary>Gets or sets the keys and addresses for MDBList, TMDB, Radarr, Sonarr and Seerr (admin only).</summary>
    public ServiceSettings Services { get; set; } = new();

    /// <summary>Gets or sets the Cinema Mode pre-roll folder on the server (read only; admin only, never sent to the TV).</summary>
    public string CinemaFolder { get; set; } = string.Empty;
}
