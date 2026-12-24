using System.Collections.Concurrent;
using System.Net.Mime;
using Jellyfin.Data.Enums;
using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.Look;
using Jellyfin.Plugin.HomeMediaTv.Services;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Entities;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;

namespace Jellyfin.Plugin.HomeMediaTv.Api;

/// <summary>Request body for POST /HomeMediaTv/Labels.</summary>
public class LabelsRequest
{
    /// <summary>Gets or sets the item ids.</summary>
    public List<string> Ids { get; set; } = new();
}

/// <summary>The seasonal row (GET /HomeMediaTv/Seasonal).</summary>
/// <param name="Key">Holiday key, empty when none is active.</param>
/// <param name="Title">Row title.</param>
/// <param name="ItemIds">Items (N format).</param>
public record SeasonalRow(string Key, string Title, IReadOnlyList<string> ItemIds);

/// <summary>Phase 1 "Look" API: poster labels and the seasonal row.</summary>
[ApiController]
[Route("HomeMediaTv")]
[Authorize]
public class LookController : ControllerBase
{
    private const int MinSeasonal = 6, MaxSeasonal = 40, MaxLabelIds = 200;
    private static readonly ConcurrentDictionary<Guid, (DateTime At, IReadOnlyList<string> Labels)> LabelCache = new();
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;

    /// <summary>Initializes a new instance of the <see cref="LookController"/> class.</summary>
    /// <param name="library">Library.</param>
    /// <param name="users">Users.</param>
    public LookController(ILibraryManager library, IUserManager users)
    {
        _library = library;
        _users = users;
    }

    private static LookSettings Look => (Plugin.Instance?.Configuration.Layout ?? new TvLayout()).Normalize().Look;

    private Guid? UserId => User.FindFirst("Jellyfin-UserId")?.Value is { } id && Guid.TryParse(id, out var g) ? g : null;

    /// <summary>4K / DV / HDR / Atmos labels for up to 200 items.</summary>
    /// <param name="request">Ids.</param>
    /// <returns>Map of id to labels (items without labels are left out).</returns>
    [HttpPost("Labels")]
    public ActionResult PostLabels([FromBody] LabelsRequest request)
    {
        var result = new Dictionary<string, IReadOnlyList<string>>();
        if (!Look.PosterLabels)
        {
            return Content(HomeMediaJson.Serialize(result), MediaTypeNames.Application.Json);
        }

        if (UserId is not { } uid || _users.GetUserById(uid) is not { } user)
        {
            return Forbid();
        }

        foreach (var raw in (request?.Ids ?? new()).Take(MaxLabelIds))
        {
            if (Guid.TryParse(raw, out var id) && _library.GetItemById(id) is { } item && item.IsVisible(user) && LabelsFor(id) is { Count: > 0 } labels)
            {
                result[id.ToString("N")] = labels;
            }
        }

        return Content(HomeMediaJson.Serialize(result), MediaTypeNames.Application.Json);
    }

    /// <summary>The seasonal row for the signed-in user (empty when no holiday is active or too few titles match).</summary>
    /// <returns>Row.</returns>
    [HttpGet("Seasonal")]
    public ActionResult GetSeasonal()
    {
        var empty = new SeasonalRow(string.Empty, string.Empty, Array.Empty<string>());
        var look = Look;
        var user = UserId is { } uid ? _users.GetUserById(uid) : null;
        var today = DateOnly.FromDateTime(DateTime.Now);
        var holiday = look.SeasonalRow && user != null ? SeasonalCalendar.Active(look.Holidays!, today) : null;
        if (holiday == null)
        {
            return Content(HomeMediaJson.Serialize(empty), MediaTypeNames.Application.Json);
        }

        var items = _library.GetItemList(new InternalItemsQuery(user)
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series },
            Recursive = true,
            IsVirtualItem = false,
        });
        var matches = items.Where(i => SeasonalCalendar.Matches(holiday, new SeasonalCandidate(i.Name ?? string.Empty, i.Overview, i.Genres ?? Array.Empty<string>(), i.Tags ?? Array.Empty<string>())));
        var ids = SeasonalCalendar.DailyOrder(matches.Select(i => i.Id.ToString("N")), s => s, today).Take(MaxSeasonal).ToList();
        var row = ids.Count >= MinSeasonal ? new SeasonalRow(holiday.Key, holiday.Title, ids) : empty;
        return Content(HomeMediaJson.Serialize(row), MediaTypeNames.Application.Json);
    }

    private IReadOnlyList<string> LabelsFor(Guid id)
    {
        if (LabelCache.TryGetValue(id, out var hit) && DateTime.UtcNow - hit.At < TimeSpan.FromHours(6))
        {
            return hit.Labels;
        }

        var item = _library.GetItemById(id);
        IReadOnlyList<string> labels = item switch
        {
            null => Array.Empty<string>(),
            Folder folder when item.GetBaseItemKind() is BaseItemKind.Series or BaseItemKind.Season =>
                LabelRules.Merge(_library.GetItemList(new InternalItemsQuery { AncestorIds = new[] { folder.Id }, IncludeItemTypes = new[] { BaseItemKind.Episode }, Recursive = true, Limit = 30, IsVirtualItem = false })
                    .Select(FileLabels)),
            _ => FileLabels(item),
        };
        LabelCache[id] = (DateTime.UtcNow, labels);
        return labels;
    }

    private static IReadOnlyList<string> FileLabels(BaseItem item) =>
        LabelRules.For(item.GetMediaStreams().Select(s => new StreamFacts(
            s.Type == MediaStreamType.Video,
            s.Type == MediaStreamType.Audio,
            s.Width,
            s.Height,
            s.Type == MediaStreamType.Video ? s.VideoRangeType.ToString() : null,
            s.Codec,
            s.Profile,
            s.Title ?? s.DisplayTitle)));
}
