using System.Net.Mime;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Entities;
using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.Player;
using Jellyfin.Plugin.HomeMediaTv.Services;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Entities.Movies;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Entities;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;

namespace Jellyfin.Plugin.HomeMediaTv.Api;

/// <summary>Phase 3 "Player" API: Cinema Mode.</summary>
[ApiController]
[Route("HomeMediaTv")]
[Authorize]
public class PlayerController : ControllerBase
{
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="PlayerController"/> class.</summary>
    /// <param name="library">Library.</param>
    /// <param name="users">Users.</param>
    public PlayerController(ILibraryManager library, IUserManager users)
    {
        _library = library;
        _users = users;
    }

    private static PluginConfiguration Config => Plugin.Instance?.Configuration ?? new PluginConfiguration();

    private static PlayerSettings Switches => Config.Layout.Normalize().Player;

    private User? CurrentUser => User.FindFirst("Jellyfin-UserId")?.Value is { } id && Guid.TryParse(id, out var g) ? _users.GetUserById(g) : null;

    /// <summary>What plays before a movie (empty when Cinema Mode is off or the item isn't a movie).</summary>
    /// <param name="itemId">The movie.</param>
    /// <returns>Plan.</returns>
    [HttpGet("Cinema/Plan/{itemId}")]
    public ActionResult GetPlan([FromRoute] Guid itemId)
    {
        var empty = new CinemaPlan(Array.Empty<Preroll>(), Array.Empty<string>());
        var user = CurrentUser;
        var s = Switches;
        if (!s.CinemaMode || user == null || _library.GetItemById(itemId) is not Movie movie || !movie.IsVisible(user))
        {
            return Json(empty);
        }

        var random = new Random();
        var prerolls = CinemaPlanner.PickPrerolls(Config.CinemaFolder, s.CinemaPrerolls, random);
        var trailers = s.CinemaTrailers <= 0 ? new List<string>() : TrailersFor(movie, user, s.CinemaTrailers, random);
        return Json(new CinemaPlan(prerolls, trailers));
    }

    /// <summary>Stream a pre-roll file (range requests supported).</summary>
    /// <param name="id">Pre-roll id from the plan.</param>
    /// <returns>File.</returns>
    [HttpGet("Cinema/File/{id}")]
    public ActionResult GetFile([FromRoute] string id)
    {
        if (!Switches.CinemaMode || CurrentUser == null || CinemaPlanner.Resolve(Config.CinemaFolder, id) is not { } path)
        {
            return NotFound();
        }

        return PhysicalFile(path, CinemaPlanner.ContentType(path), enableRangeProcessing: true);
    }

    private List<string> TrailersFor(Movie feature, User user, int count, Random random)
    {
        var limit = feature.InheritedParentalRatingValue;
        var movies = _library.GetItemList(new InternalItemsQuery(user)
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie },
            Recursive = true,
            IsPlayed = false,
            IsVirtualItem = false,
            Limit = 300,
        }).OfType<Movie>().Where(m => m.Id != feature.Id && m.LocalTrailers.Count > 0);
        if (limit is { } max)
        {
            movies = movies.Where(m => m.InheritedParentalRatingValue is { } v && v <= max);
        }

        return movies.OrderBy(_ => random.Next())
            .Select(m => m.LocalTrailers.First().Id.ToString("N"))
            .Take(count)
            .ToList();
    }

    private ContentResult Json<T>(T value) => Content(HomeMediaJson.Serialize(value), MediaTypeNames.Application.Json);
}
