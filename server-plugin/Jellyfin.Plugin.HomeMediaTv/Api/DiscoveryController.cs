using System.Net.Mime;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Entities;
using Jellyfin.Plugin.HomeMediaTv.Arr;
using Jellyfin.Plugin.HomeMediaTv.Discovery;
using Jellyfin.Plugin.HomeMediaTv.Ratings;
using Jellyfin.Plugin.HomeMediaTv.Search;
using Jellyfin.Plugin.HomeMediaTv.Services;
using MediaBrowser.Common.Api;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;

namespace Jellyfin.Plugin.HomeMediaTv.Api;

/// <summary>What the TV may show (GET /HomeMediaTv/Features). Switches combined with what is set up.</summary>
/// <param name="Ratings">External ratings are on and a key is set.</param>
/// <param name="PersonalRatings">Personal ratings are on.</param>
/// <param name="Charts">Chart rows to show (empty when off or no keys).</param>
/// <param name="ArrAdd">This user may add to Radarr/Sonarr.</param>
/// <param name="Radarr">Radarr is set up.</param>
/// <param name="Sonarr">Sonarr is set up.</param>
/// <param name="Calendar">The calendar is on and an Arr app is set up.</param>
/// <param name="SmartSearch">Smart Search is on.</param>
/// <param name="Seerr">Seerr is set up.</param>
public record FeaturesInfo(bool Ratings, bool PersonalRatings, IReadOnlyList<string> Charts, bool ArrAdd, bool Radarr, bool Sonarr, bool Calendar, bool SmartSearch, bool Seerr);

/// <summary>Ratings for the TV.</summary>
/// <param name="Chips">Text chips ("IMDb 7.8").</param>
/// <param name="Ratings">The numbers.</param>
public record RatingsInfo(IReadOnlyList<string> Chips, RatingSet? Ratings);

/// <summary>Body for PUT /HomeMediaTv/MyRatings/{itemId}.</summary>
public class MyRatingBody
{
    /// <summary>Gets or sets the scale: like, stars5 or ten.</summary>
    public string Kind { get; set; } = "stars5";

    /// <summary>Gets or sets the value.</summary>
    public double Value { get; set; }
}

/// <summary>Body for adding or requesting a title.</summary>
public class TitleBody
{
    /// <summary>Gets or sets "movie" or "show".</summary>
    public string Kind { get; set; } = "movie";

    /// <summary>Gets or sets the TMDB id.</summary>
    public string TmdbId { get; set; } = string.Empty;
}

/// <summary>Details of a title that isn't in the library.</summary>
/// <param name="Title">Title.</param>
/// <param name="Chips">Rating chips.</param>
/// <param name="CanAdd">This user may add it to Radarr/Sonarr.</param>
/// <param name="Seerr">Seerr status, null when Seerr isn't set up.</param>
public record GhostDetails(GhostTitle Title, IReadOnlyList<string> Chips, bool CanAdd, Seerr.SeerrStatus? Seerr);

/// <summary>Smart Search reply.</summary>
/// <param name="Understood">Chips.</param>
/// <param name="ItemIds">Items (N format).</param>
public record SmartSearchResult(IReadOnlyList<string> Understood, IReadOnlyList<string> ItemIds);

/// <summary>Phase 2 "Ratings and discovery" API.</summary>
[ApiController]
[Route("HomeMediaTv")]
[Authorize]
public class DiscoveryController : ControllerBase
{
    private readonly DiscoveryService _discovery;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="DiscoveryController"/> class.</summary>
    /// <param name="discovery">Discovery.</param>
    /// <param name="library">Library.</param>
    /// <param name="users">Users.</param>
    public DiscoveryController(DiscoveryService discovery, ILibraryManager library, IUserManager users)
    {
        _discovery = discovery;
        _library = library;
        _users = users;
    }

    private User? CurrentUser => User.FindFirst("Jellyfin-UserId")?.Value is { } id && Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;

    /// <summary>The user's id when the ratings service should hold them to a share of its daily requests; null for administrators.</summary>
    private static string? LimitedPerson(User user) =>
        user.HasPermission(Jellyfin.Database.Implementations.Enums.PermissionKind.IsAdministrator) ? null : user.Id.ToString("N");

    private static DiscoverySettings Switches => DiscoveryService.Switches;

    private static ServiceSettings Keys => DiscoveryService.Services;

    /// <summary>What this TV may show.</summary>
    /// <returns>Features.</returns>
    [HttpGet("Features")]
    public ActionResult GetFeatures()
    {
        var user = CurrentUser;
        var charts = Switches.ChartRows && Keys.HasTmdb
            ? Switches.Charts.Where(c => c != DiscoverySettings.ImdbTop || (Keys.HasMdbList && !string.IsNullOrWhiteSpace(Keys.ImdbTopList))).ToList()
            : new List<string>();
        var info = new FeaturesInfo(
            Switches.Ratings && _discovery.Ratings.Enabled,
            Switches.PersonalRatings,
            charts,
            user != null && DiscoveryService.CanAdd(user) && (Keys.HasRadarr || Keys.HasSonarr),
            Keys.HasRadarr,
            Keys.HasSonarr,
            Switches.Calendar && (Keys.HasRadarr || Keys.HasSonarr),
            Switches.SmartSearch,
            Keys.HasSeerr);
        return Json(info);
    }

    /// <summary>External ratings of a library item.</summary>
    /// <param name="itemId">Item.</param>
    /// <returns>Ratings.</returns>
    [HttpGet("Ratings/{itemId}")]
    public async Task<ActionResult> GetRatings([FromRoute] Guid itemId)
    {
        var item = _library.GetItemById(itemId);
        var user = CurrentUser;
        if (item == null || user == null || !item.IsVisible(user))
        {
            return NotFound();
        }

        if (!Switches.Ratings || DiscoveryService.TitleOf(item) is not { } title)
        {
            return Json(new RatingsInfo(Array.Empty<string>(), null));
        }

        var r = await _discovery.Ratings.GetAsync(title, false, HttpContext.RequestAborted, LimitedPerson(user)).ConfigureAwait(false);
        return Json(new RatingsInfo(r?.Chips() ?? Array.Empty<string>(), r));
    }

    /// <summary>Library items sorted by a cached rating.</summary>
    /// <param name="parentId">Library (or empty GUID for all).</param>
    /// <param name="sort">imdb, tmdb, rt or my.</param>
    /// <param name="minRating">Lowest score, 0–100.</param>
    /// <param name="type">movie, show or empty.</param>
    /// <returns>Ids.</returns>
    [HttpGet("Library/{parentId}/Ids")]
    public ActionResult GetRatedIds([FromRoute] Guid parentId, [FromQuery] string sort = "imdb", [FromQuery] int minRating = 0, [FromQuery] string? type = null)
    {
        var user = CurrentUser;
        if (user == null)
        {
            return Forbid();
        }

        if (sort is not ("imdb" or "tmdb" or "rt" or "my") || (sort == "my" ? !Switches.PersonalRatings : !Switches.Ratings))
        {
            return BadRequest();
        }

        return Json(new { ids = _discovery.RatedIds(user, parentId, sort, Math.Clamp(minRating, 0, 100), type) });
    }

    /// <summary>All of the user's personal ratings.</summary>
    /// <returns>Ratings by item id.</returns>
    [HttpGet("MyRatings")]
    public ActionResult GetMyRatings() =>
        CurrentUser is { } u ? Json(_discovery.Personal.All(u.Id.ToString("N"))) : Forbid();

    /// <summary>The user's rating of one item.</summary>
    /// <param name="itemId">Item.</param>
    /// <returns>Rating or 404.</returns>
    [HttpGet("MyRatings/{itemId}")]
    public ActionResult GetMyRating([FromRoute] Guid itemId) =>
        CurrentUser is not { } u ? Forbid() :
        _discovery.Personal.Get(u.Id.ToString("N"), itemId.ToString("N")) is { } r ? Json(r) : NotFound();

    /// <summary>Set the user's rating of an item.</summary>
    /// <param name="itemId">Item.</param>
    /// <param name="body">Rating.</param>
    /// <returns>Stored rating.</returns>
    [HttpPut("MyRatings/{itemId}")]
    [HttpPost("MyRatings/{itemId}")]
    public ActionResult PutMyRating([FromRoute] Guid itemId, [FromBody] MyRatingBody body)
    {
        var user = CurrentUser;
        if (user == null || !Switches.PersonalRatings)
        {
            return Forbid();
        }

        if (_library.GetItemById(itemId) is not { } item || !item.IsVisible(user))
        {
            return NotFound();
        }

        var stored = _discovery.Personal.Set(user.Id.ToString("N"), itemId.ToString("N"), body?.Kind ?? string.Empty, body?.Value ?? -1, HomeMediaTvState.Now());
        return stored == null ? BadRequest() : Json(stored);
    }

    /// <summary>Remove the user's rating of an item.</summary>
    /// <param name="itemId">Item.</param>
    /// <returns>204.</returns>
    [HttpDelete("MyRatings/{itemId}")]
    [HttpPost("MyRatings/{itemId}/Delete")]
    public ActionResult DeleteMyRating([FromRoute] Guid itemId)
    {
        if (CurrentUser is not { } u)
        {
            return Forbid();
        }

        _discovery.Personal.Remove(u.Id.ToString("N"), itemId.ToString("N"));
        return NoContent();
    }

    /// <summary>One chart row.</summary>
    /// <param name="chart">Chart id.</param>
    /// <returns>Row.</returns>
    [HttpGet("Charts/{chart}")]
    public async Task<ActionResult> GetChart([FromRoute] string chart)
    {
        var user = CurrentUser;
        if (user == null)
        {
            return Forbid();
        }

        if (!Switches.ChartRows || !Switches.Charts.Contains(chart) || !Keys.HasTmdb)
        {
            return Json(new ChartRow(chart, ChartParsers.TitleOf(chart), Array.Empty<ChartEntry>()));
        }

        return Json(await _discovery.ChartAsync(chart, user, HttpContext.RequestAborted).ConfigureAwait(false));
    }

    /// <summary>Details of a title that isn't in the library.</summary>
    /// <param name="kind">movie or show.</param>
    /// <param name="tmdbId">TMDB id.</param>
    /// <returns>Details.</returns>
    [HttpGet("Title/{kind}/{tmdbId}")]
    public async Task<ActionResult> GetTitle([FromRoute] string kind, [FromRoute] string tmdbId)
    {
        var user = CurrentUser;
        if (user == null)
        {
            return Forbid();
        }

        if (kind is not ("movie" or "show") || !TmdbClient.ValidId(tmdbId))
        {
            return BadRequest();
        }

        var ct = HttpContext.RequestAborted;
        var title = await _discovery.TitleDetailsAsync(kind, tmdbId, ct).ConfigureAwait(false);
        if (title == null)
        {
            return NotFound();
        }

        var ratings = Switches.Ratings ? await _discovery.Ratings.GetAsync(title.Ref, false, ct, LimitedPerson(user)).ConfigureAwait(false) : null;
        var seerr = _discovery.Seerr() is { } s ? await s.StatusAsync(kind, tmdbId, ct).ConfigureAwait(false) : null;
        var canAdd = DiscoveryService.CanAdd(user) && (kind == "movie" ? Keys.HasRadarr : Keys.HasSonarr);
        return Json(new GhostDetails(DiscoveryService.Ghost(title), ratings?.Chips() ?? Array.Empty<string>(), canAdd, seerr));
    }

    /// <summary>A TMDB image, fetched and cached by the plugin. Anonymous so the TV's image loader can use it.</summary>
    /// <param name="size">w185, w342, w500, w780 or w1280.</param>
    /// <param name="file">File name.</param>
    /// <returns>Image.</returns>
    [HttpGet("Image/{size}/{file}")]
    [AllowAnonymous]
    public async Task<ActionResult> GetImage([FromRoute] string size, [FromRoute] string file)
    {
        var image = await _discovery.Images.GetAsync(size, file, HttpContext.RequestAborted).ConfigureAwait(false);
        if (image is not { } img)
        {
            return NotFound();
        }

        Response.Headers.CacheControl = "public, max-age=604800";
        return File(img.Bytes, img.Type);
    }

    /// <summary>Put a title on the Radarr/Sonarr list (searching stays off).</summary>
    /// <param name="body">Title.</param>
    /// <returns>Result.</returns>
    [HttpPost("Arr/Add")]
    public async Task<ActionResult> PostArrAdd([FromBody] TitleBody body)
    {
        var user = CurrentUser;
        if (user == null || !DiscoveryService.CanAdd(user))
        {
            return Forbid();
        }

        if (body == null || body.Kind is not ("movie" or "show") || !TmdbClient.ValidId(body.TmdbId))
        {
            return BadRequest();
        }

        var ct = HttpContext.RequestAborted;
        ArrAddResult result;
        if (body.Kind == "movie")
        {
            result = _discovery.Radarr() is { } radarr
                ? await radarr.AddAsync(body.TmdbId, Keys.RadarrQualityProfileId, Keys.RadarrRootFolder, ct).ConfigureAwait(false)
                : new ArrAddResult(false, false, "Radarr isn't set up.");
        }
        else
        {
            var tvdb = await _discovery.TvdbIdAsync(body.TmdbId, ct).ConfigureAwait(false);
            result = _discovery.Sonarr() is not { } sonarr ? new ArrAddResult(false, false, "Sonarr isn't set up.")
                : tvdb == null ? new ArrAddResult(false, false, "This show has no TVDB id, so Sonarr can't add it.")
                : await sonarr.AddAsync(tvdb, Keys.SonarrQualityProfileId, Keys.SonarrRootFolder, ct).ConfigureAwait(false);
        }

        return Json(result);
    }

    /// <summary>Upcoming Radarr and Sonarr releases.</summary>
    /// <returns>Entries.</returns>
    [HttpGet("Calendar")]
    public async Task<ActionResult> GetCalendar()
    {
        if (!Switches.Calendar || CurrentUser == null)
        {
            return Json(Array.Empty<CalendarEntry>());
        }

        return Json(await _discovery.CalendarAsync(Switches.CalendarDays, HttpContext.RequestAborted).ConfigureAwait(false));
    }

    /// <summary>Smart Search: a plain sentence parsed into library filters (local rules, no AI).</summary>
    /// <param name="q">Sentence.</param>
    /// <returns>What was understood and the matching items.</returns>
    [HttpGet("SmartSearch")]
    public ActionResult GetSmartSearch([FromQuery] string? q)
    {
        var user = CurrentUser;
        if (user == null || !Switches.SmartSearch || string.IsNullOrWhiteSpace(q) || q.Length > 200)
        {
            return Json(new SmartSearchResult(Array.Empty<string>(), Array.Empty<string>()));
        }

        var parsed = SmartSearchParser.Parse(q, _discovery.Vocabulary(), DateTime.Now.Year);
        var onlyText = parsed.Understood.Count == (parsed.Text == null ? 0 : 1);
        var ids = onlyText ? Array.Empty<string>() : _discovery.Run(parsed, user);
        return Json(new SmartSearchResult(onlyText ? Array.Empty<string>() : parsed.Understood, ids));
    }

    /// <summary>A Seerr discover row (hidden unless Seerr is set up).</summary>
    /// <param name="kind">trending, popular-movies, popular-shows, upcoming-movies or upcoming-shows.</param>
    /// <returns>Row.</returns>
    [HttpGet("Seerr/Discover/{kind}")]
    public async Task<ActionResult> GetSeerrDiscover([FromRoute] string kind)
    {
        var user = CurrentUser;
        if (user == null || _discovery.Seerr() is not { } seerr || !Seerr.SeerrClient.Kinds.TryGetValue(kind, out var k))
        {
            return NotFound();
        }

        var titles = await seerr.DiscoverAsync(kind, HttpContext.RequestAborted).ConfigureAwait(false);
        var index = _discovery.Index();
        var entries = titles.Take(40).Select(t => index.Find(t) is { } id && _library.GetItemById(id) is { } item && item.IsVisible(user)
            ? new ChartEntry(id.ToString("N"), null)
            : new ChartEntry(null, DiscoveryService.Ghost(t))).ToList();
        return Json(new ChartRow("seerr-" + kind, k.Title, entries));
    }

    /// <summary>Request a title through Seerr, as the Seerr user linked to this Jellyfin user.</summary>
    /// <param name="body">Title.</param>
    /// <returns>Result.</returns>
    [HttpPost("Seerr/Request")]
    public async Task<ActionResult> PostSeerrRequest([FromBody] TitleBody body)
    {
        var user = CurrentUser;
        if (user == null || _discovery.Seerr() is not { } seerr)
        {
            return NotFound();
        }

        if (body == null || body.Kind is not ("movie" or "show") || !TmdbClient.ValidId(body.TmdbId))
        {
            return BadRequest();
        }

        var ct = HttpContext.RequestAborted;
        var seerrUser = await seerr.FindUserAsync(user.Id.ToString("N"), ct).ConfigureAwait(false);
        if (seerrUser == null)
        {
            return Json(new ArrAddResult(false, false, "Your Jellyfin user isn't linked to a Seerr user. In Seerr, import it under Users."));
        }

        var ok = await seerr.RequestAsync(body.Kind, body.TmdbId, seerrUser.Value, ct).ConfigureAwait(false);
        return Json(new ArrAddResult(ok, false, ok ? "Requested in Seerr." : "Seerr refused the request."));
    }

    /// <summary>Dashboard: test Radarr, Sonarr, TMDB and MDBList, and list Arr profiles and root folders.</summary>
    /// <returns>Status.</returns>
    [HttpGet("Discovery/Status")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public async Task<ActionResult> GetDiscoveryStatus()
    {
        var ct = HttpContext.RequestAborted;
        async Task<object?> ArrInfo(ArrClient? c)
        {
            if (c == null)
            {
                return null;
            }

            var version = await c.StatusAsync(ct).ConfigureAwait(false);
            return new
            {
                ok = version != null,
                version,
                profiles = version == null ? Array.Empty<ArrChoice>() : await c.QualityProfilesAsync(ct).ConfigureAwait(false),
                rootFolders = version == null ? Array.Empty<ArrChoice>() : await c.RootFoldersAsync(ct).ConfigureAwait(false),
            };
        }

        var (used, limit) = _discovery.Ratings.Usage();
        var tmdbOk = Keys.HasTmdb && await _discovery.Tmdb.GetAsync("configuration", null, ct).ConfigureAwait(false) != null;
        return Json(new
        {
            radarr = await ArrInfo(_discovery.Radarr()).ConfigureAwait(false),
            sonarr = await ArrInfo(_discovery.Sonarr()).ConfigureAwait(false),
            tmdb = Keys.HasTmdb ? (bool?)tmdbOk : null,
            mdbList = Keys.HasMdbList ? new { used, limit } : null,
            seerr = Keys.HasSeerr,
        });
    }

    private ContentResult Json<T>(T value) => Content(HomeMediaJson.Serialize(value), MediaTypeNames.Application.Json);
}
