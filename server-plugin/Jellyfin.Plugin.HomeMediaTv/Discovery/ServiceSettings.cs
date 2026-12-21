namespace Jellyfin.Plugin.HomeMediaTv.Discovery;

/// <summary>
/// Keys and addresses for MDBList, TMDB, Radarr, Sonarr and Seerr. Stored only in the plugin configuration
/// (admin only); never served in the layout, never sent to the TV.
/// </summary>
public class ServiceSettings
{
    /// <summary>Gets or sets the MDBList API key.</summary>
    public string MdbListKey { get; set; } = string.Empty;

    /// <summary>Gets or sets the MDBList daily request limit (1,000 on the free plan).</summary>
    public int MdbListDailyLimit { get; set; } = 1000;

    /// <summary>Gets or sets the MDBList list used for the IMDb Top chart ("user/list-name"); empty hides that chart.</summary>
    public string ImdbTopList { get; set; } = string.Empty;

    /// <summary>Gets or sets the TMDB API key (v3 key) or read access token (v4).</summary>
    public string TmdbKey { get; set; } = string.Empty;

    /// <summary>Gets or sets the TMDB region for popular lists (ISO 3166-1, optional).</summary>
    public string TmdbRegion { get; set; } = "NZ";

    /// <summary>Gets or sets the Radarr base URL.</summary>
    public string RadarrUrl { get; set; } = "http://radarr:7878";

    /// <summary>Gets or sets the Radarr API key.</summary>
    public string RadarrKey { get; set; } = string.Empty;

    /// <summary>Gets or sets the Radarr quality profile id used when adding.</summary>
    public int RadarrQualityProfileId { get; set; }

    /// <summary>Gets or sets the Radarr root folder used when adding.</summary>
    public string RadarrRootFolder { get; set; } = string.Empty;

    /// <summary>Gets or sets the Sonarr base URL.</summary>
    public string SonarrUrl { get; set; } = "http://sonarr:8989";

    /// <summary>Gets or sets the Sonarr API key.</summary>
    public string SonarrKey { get; set; } = string.Empty;

    /// <summary>Gets or sets the Sonarr quality profile id used when adding.</summary>
    public int SonarrQualityProfileId { get; set; }

    /// <summary>Gets or sets the Sonarr root folder used when adding.</summary>
    public string SonarrRootFolder { get; set; } = string.Empty;

    /// <summary>Gets or sets the Seerr base URL; empty keeps every Seerr feature hidden.</summary>
    public string SeerrUrl { get; set; } = string.Empty;

    /// <summary>Gets or sets the Seerr API key.</summary>
    public string SeerrKey { get; set; } = string.Empty;

    /// <summary>Gets a value indicating whether MDBList is set up.</summary>
    public bool HasMdbList => !string.IsNullOrWhiteSpace(MdbListKey);

    /// <summary>Gets a value indicating whether TMDB is set up.</summary>
    public bool HasTmdb => !string.IsNullOrWhiteSpace(TmdbKey);

    /// <summary>Gets a value indicating whether Radarr is set up.</summary>
    public bool HasRadarr => !string.IsNullOrWhiteSpace(RadarrUrl) && !string.IsNullOrWhiteSpace(RadarrKey);

    /// <summary>Gets a value indicating whether Sonarr is set up.</summary>
    public bool HasSonarr => !string.IsNullOrWhiteSpace(SonarrUrl) && !string.IsNullOrWhiteSpace(SonarrKey);

    /// <summary>Gets a value indicating whether Seerr is set up.</summary>
    public bool HasSeerr => !string.IsNullOrWhiteSpace(SeerrUrl) && !string.IsNullOrWhiteSpace(SeerrKey);
}
