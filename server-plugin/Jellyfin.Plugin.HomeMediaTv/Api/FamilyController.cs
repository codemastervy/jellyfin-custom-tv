using System.Net.Mime;
using Jellyfin.Data.Enums;
using Jellyfin.Database.Implementations.Entities;
using Jellyfin.Database.Implementations.Enums;
using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.Family;
using Jellyfin.Plugin.HomeMediaTv.Services;
using MediaBrowser.Common.Api;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Globalization;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;

namespace Jellyfin.Plugin.HomeMediaTv.Api;

/// <summary>Body for PUT Settings.</summary>
public class SettingsBody
{
    /// <summary>Gets or sets the profile ("all" or "tv").</summary>
    public string Profile { get; set; } = "all";

    /// <summary>Gets or sets the changed values.</summary>
    public Dictionary<string, SyncedValue> Values { get; set; } = new();
}

/// <summary>Body for POST Settings/Push.</summary>
public class PushBody
{
    /// <summary>Gets or sets the values.</summary>
    public Dictionary<string, string> Values { get; set; } = new();

    /// <summary>Gets or sets the users (empty = everyone).</summary>
    public List<string> Users { get; set; } = new();
}

/// <summary>Body for the PIN calls.</summary>
public class PinBody
{
    /// <summary>Gets or sets the PIN to check, or the current PIN when changing it.</summary>
    public string? Current { get; set; }

    /// <summary>Gets or sets the new PIN (PUT Pin) or the PIN to check (POST Pin/Verify).</summary>
    public string? Pin { get; set; }
}

/// <summary>Body for POST Messages.</summary>
public class MessageBody
{
    /// <summary>Gets or sets the title.</summary>
    public string? Title { get; set; }

    /// <summary>Gets or sets the text.</summary>
    public string? Text { get; set; }

    /// <summary>Gets or sets the severity.</summary>
    public string? Severity { get; set; }

    /// <summary>Gets or sets the users (empty = everyone).</summary>
    public List<string> Users { get; set; } = new();

    /// <summary>Gets or sets hours until it expires (0 = never).</summary>
    public double ExpiresHours { get; set; }
}

/// <summary>Body for POST Kids/Filter.</summary>
public class IdsBody
{
    /// <summary>Gets or sets item ids.</summary>
    public List<string> Ids { get; set; } = new();
}

/// <summary>One Kids Mode Home row.</summary>
/// <param name="Key">Key.</param>
/// <param name="Title">Title.</param>
/// <param name="ItemIds">Item ids (N format).</param>
public record KidsRow(string Key, string Title, List<string> ItemIds);

/// <summary>Phase 4 "Family and sync" API: settings sync, profile PINs, Kids Mode and server messages.</summary>
[ApiController]
[Route("HomeMediaTv")]
[Authorize]
public class FamilyController : ControllerBase
{
    private readonly FamilyService _family;
    private readonly ILibraryManager _library;
    private readonly IUserManager _users;
    private readonly ILocalizationManager _localization;

    /// <summary>Initializes a new instance of the <see cref="FamilyController"/> class.</summary>
    /// <param name="family">Stores.</param>
    /// <param name="library">Library.</param>
    /// <param name="users">Users.</param>
    /// <param name="localization">Localization (rating names).</param>
    public FamilyController(FamilyService family, ILibraryManager library, IUserManager users, ILocalizationManager localization)
    {
        _family = family;
        _library = library;
        _users = users;
        _localization = localization;
    }

    private static FamilySettings Switches => (Plugin.Instance?.Configuration ?? new PluginConfiguration()).Layout.Normalize().Family;

    private static long Now => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();

    private string? UserId => User.FindFirst("Jellyfin-UserId")?.Value is { } id && Guid.TryParse(id, out var g) ? g.ToString("N") : null;

    private string? DeviceId => User.FindFirst("Jellyfin-DeviceId")?.Value;

    private User? CurrentUser => UserId is { } id ? _users.GetUserById(Guid.Parse(id)) : null;

    // ---- Settings sync ----

    /// <summary>The user's synced settings, admin defaults and pushes for them.</summary>
    /// <returns>Settings.</returns>
    [HttpGet("Settings")]
    public ActionResult GetSettings()
    {
        if (!Switches.SettingsSync || UserId is not { } id)
        {
            return NotFound();
        }

        return Json(_family.Settings.Get(id));
    }

    /// <summary>Merge changes from a TV (newest per key wins).</summary>
    /// <param name="body">Changes.</param>
    /// <returns>The profile after the merge.</returns>
    [HttpPut("Settings")]
    [HttpPost("Settings")]
    public ActionResult PutSettings([FromBody] SettingsBody body)
    {
        if (!Switches.SettingsSync || UserId is not { } id)
        {
            return NotFound();
        }

        return _family.Settings.Put(id, body.Profile, body.Values, Now) is { } merged ? Json(merged) : BadRequest();
    }

    /// <summary>Admin: defaults and pushes.</summary>
    /// <returns>Admin data.</returns>
    [HttpGet("Settings/Admin")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult GetSettingsAdmin() => Json(_family.Settings.Admin());

    /// <summary>Admin: replace the defaults.</summary>
    /// <param name="defaults">Defaults.</param>
    /// <returns>Stored defaults.</returns>
    [HttpPut("Settings/Defaults")]
    [HttpPost("Settings/Defaults")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult PutDefaults([FromBody] Dictionary<string, string> defaults) => Json(_family.Settings.SetDefaults(defaults));

    /// <summary>Admin: push values to all or chosen users (applied once on each TV).</summary>
    /// <param name="body">Push.</param>
    /// <returns>The push.</returns>
    [HttpPost("Settings/Push")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult Push([FromBody] PushBody body) => _family.Settings.Push(body.Values, body.Users, Now) is { } push ? Json(push) : BadRequest();

    /// <summary>Admin: remove a push.</summary>
    /// <param name="version">Version.</param>
    /// <returns>No content.</returns>
    [HttpDelete("Settings/Push/{version:int}")]
    [HttpPost("Settings/Push/{version:int}/Delete")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult RemovePush([FromRoute] int version) => _family.Settings.RemovePush(version) ? NoContent() : NotFound();

    // ---- Profile PINs ----

    /// <summary>Whether the signed-in user has a PIN.</summary>
    /// <returns>Status.</returns>
    [HttpGet("Pin/Status")]
    public ActionResult PinStatus()
    {
        if (UserId is not { } id)
        {
            return Unauthorized();
        }

        var on = Switches.ProfilePins;
        return Json(new { Enabled = on, HasPin = on && _family.Pins.HasPin(id), LockedForSeconds = _family.Pins.LockedFor(id, DateTimeOffset.UtcNow) });
    }

    /// <summary>Check the signed-in user's PIN (5 wrong tries lock it for 60 s, doubling).</summary>
    /// <param name="body">PIN.</param>
    /// <returns>Result.</returns>
    [HttpPost("Pin/Verify")]
    public ActionResult VerifyPin([FromBody] PinBody body)
    {
        if (UserId is not { } id)
        {
            return Unauthorized();
        }

        return Json(_family.Pins.Verify(id, body.Pin ?? body.Current, DateTimeOffset.UtcNow));
    }

    /// <summary>Set or change the signed-in user's PIN (the current one is needed to change it).</summary>
    /// <param name="body">PINs.</param>
    /// <returns>Result.</returns>
    [HttpPut("Pin")]
    [HttpPost("Pin/Set")]
    public ActionResult SetPin([FromBody] PinBody body)
    {
        if (!Switches.ProfilePins || UserId is not { } id)
        {
            return NotFound();
        }

        return Json(_family.Pins.Set(id, body.Current, body.Pin, DateTimeOffset.UtcNow));
    }

    /// <summary>Remove the signed-in user's PIN (needs it).</summary>
    /// <param name="body">Current PIN.</param>
    /// <returns>Result.</returns>
    [HttpPost("Pin/Delete")]
    public ActionResult DeletePin([FromBody] PinBody body)
    {
        if (UserId is not { } id)
        {
            return Unauthorized();
        }

        return Json(_family.Pins.Remove(id, body.Current ?? body.Pin, DateTimeOffset.UtcNow));
    }

    /// <summary>Admin: users with a PIN.</summary>
    /// <returns>User ids and names.</returns>
    [HttpGet("Pin/Users")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult PinUsers() => Json(_family.Pins.UsersWithPin()
        .Select(id => new { Id = id, Name = _users.GetUserById(Guid.Parse(id))?.Username ?? id }).ToList());

    /// <summary>Admin: remove a user's PIN.</summary>
    /// <param name="userId">User.</param>
    /// <returns>No content.</returns>
    [HttpDelete("Pin/{userId:guid}")]
    [HttpPost("Pin/{userId:guid}/Reset")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult ResetPin([FromRoute] Guid userId) => _family.Pins.Reset(userId.ToString("N")) ? NoContent() : NotFound();

    // ---- Server messages ----

    /// <summary>Unseen messages for the signed-in user on this device, newest first.</summary>
    /// <returns>Messages.</returns>
    [HttpGet("Messages")]
    public ActionResult GetMessages()
    {
        if (!Switches.ServerMessages || UserId is not { } id || string.IsNullOrEmpty(DeviceId))
        {
            return Json(Array.Empty<TvMessage>());
        }

        return Json(_family.Messages.ForTv(id, DeviceId!, Now));
    }

    /// <summary>Mark a message seen on this device.</summary>
    /// <param name="id">Message id.</param>
    /// <returns>No content.</returns>
    [HttpPost("Messages/{id}/Seen")]
    public ActionResult Seen([FromRoute] string id)
    {
        if (UserId is not { } user || string.IsNullOrEmpty(DeviceId))
        {
            return Unauthorized();
        }

        return _family.Messages.Seen(id, user, DeviceId!) ? NoContent() : NotFound();
    }

    /// <summary>Admin: all messages.</summary>
    /// <returns>Messages.</returns>
    [HttpGet("Messages/All")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult AllMessages() => Json(_family.Messages.All(Now).Select(m => new
    {
        m.Id, m.Title, m.Text, m.Severity, m.Users, m.At, m.Expires, Seen = m.SeenBy.Count,
    }).ToList());

    /// <summary>Admin: send a message.</summary>
    /// <param name="body">Message.</param>
    /// <returns>The message.</returns>
    [HttpPost("Messages")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult AddMessage([FromBody] MessageBody body)
    {
        var expires = body.ExpiresHours > 0 ? Now + (long)(Math.Min(body.ExpiresHours, 24 * 365) * 3_600_000) : 0;
        return _family.Messages.Add(body.Title, body.Text, body.Severity, body.Users, expires, Now) is { } m ? Json(new { m.Id }) : BadRequest();
    }

    /// <summary>Admin: delete a message.</summary>
    /// <param name="id">Id.</param>
    /// <returns>No content.</returns>
    [HttpDelete("Messages/{id}")]
    [HttpPost("Messages/{id}/Delete")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult DeleteMessage([FromRoute] string id) => _family.Messages.Delete(id) ? NoContent() : NotFound();

    // ---- Kids Mode ----

    /// <summary>Rating names for the dashboard's age-limit picker.</summary>
    /// <returns>Names with scores, lowest first.</returns>
    [HttpGet("Kids/Ratings")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult KidsRatings() => Json(_localization.GetParentalRatings()
        .Where(r => r.RatingScore != null)
        .Select(r => new { r.Name, Score = r.RatingScore!.Score })
        .OrderBy(r => r.Score).ThenBy(r => r.Name).ToList());

    /// <summary>Whether Kids Mode may start something now (viewing hours).</summary>
    /// <returns>Answer.</returns>
    [HttpGet("Kids/Time")]
    public ActionResult KidsTime() => Switches is { KidsMode: true } s
        ? Json(KidsHours.At(s.KidsFrom, s.KidsUntil, TimeOnly.FromDateTime(DateTime.Now)))
        : NotFound();

    /// <summary>Which of these items Kids Mode allows (viewing hours, age limit and kids libraries).</summary>
    /// <param name="body">Item ids.</param>
    /// <returns>Allowed ids (N format).</returns>
    [HttpPost("Kids/Filter")]
    public ActionResult KidsFilterIds([FromBody] IdsBody body)
    {
        var s = Switches;
        var user = CurrentUser;
        if (!s.KidsMode || user == null)
        {
            return NotFound();
        }

        if (!KidsHours.At(s.KidsFrom, s.KidsUntil, TimeOnly.FromDateTime(DateTime.Now)).Open)
        {
            return Json(Array.Empty<string>()); // outside the viewing hours nothing starts, also from an older TV app
        }

        var max = MaxScore(s);
        var allowed = new List<string>();
        foreach (var raw in body.Ids.Take(500))
        {
            if (!Guid.TryParse(raw, out var g) || _library.GetItemById(g) is not { } item || !item.IsVisible(user))
            {
                continue;
            }

            if (Allowed(item, s, max))
            {
                allowed.Add(g.ToString("N"));
            }
        }

        return Json(allowed);
    }

    /// <summary>Kids Mode's Home rows: Continue watching, Favourites and the latest in each kids library.</summary>
    /// <returns>Rows.</returns>
    [HttpGet("Kids/Rows")]
    public ActionResult KidsRows()
    {
        var s = Switches;
        var user = CurrentUser;
        if (!s.KidsMode || user == null)
        {
            return NotFound();
        }

        var max = MaxScore(s);
        var libraries = Libraries(user, s);
        var ancestors = libraries.Select(l => l.Id).ToArray();
        var rows = new List<KidsRow>();

        List<string> Pick(InternalItemsQuery q, int take) => _library.GetItemList(q)
            .Where(i => Allowed(i, s, max)).Take(take).Select(i => i.Id.ToString("N")).ToList();

        var resume = Pick(
            new InternalItemsQuery(user)
            {
                IsResumable = true,
                Recursive = true,
                IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Episode },
                OrderBy = new[] { (ItemSortBy.DatePlayed, SortOrder.Descending) },
                AncestorIds = ancestors,
                Limit = 60,
            },
            20);
        rows.Add(new KidsRow("resume", "Continue watching", resume));

        var favourites = Pick(
            new InternalItemsQuery(user)
            {
                IsFavorite = true,
                Recursive = true,
                IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series },
                OrderBy = new[] { (ItemSortBy.SortName, SortOrder.Ascending) },
                AncestorIds = ancestors,
                Limit = 120,
            },
            40);
        rows.Add(new KidsRow("favourites", "Favourites", favourites));

        foreach (var library in libraries)
        {
            var latest = Pick(
                new InternalItemsQuery(user)
                {
                    Recursive = true,
                    IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series },
                    OrderBy = new[] { (ItemSortBy.DateCreated, SortOrder.Descending) },
                    AncestorIds = new[] { library.Id },
                    IsVirtualItem = false,
                    Limit = 150,
                },
                40);
            rows.Add(new KidsRow("lib-" + library.Id.ToString("N"), library.Name, latest));
        }

        return Json(rows.Where(r => r.ItemIds.Count > 0).ToList());
    }

    /// <summary>A kids library within the age limit: Movies and Shows rows, A to Z, at most 400 each.</summary>
    /// <param name="libraryId">One of the kids libraries.</param>
    /// <returns>Rows.</returns>
    [HttpGet("Kids/Library/{libraryId:guid}")]
    public ActionResult KidsLibrary([FromRoute] Guid libraryId)
    {
        var s = Switches;
        var user = CurrentUser;
        if (!s.KidsMode || user == null || !s.KidsLibraries.Contains(libraryId.ToString("N")))
        {
            return NotFound();
        }

        var max = MaxScore(s);
        var rows = new List<KidsRow>();
        foreach (var (kind, title) in new[] { (BaseItemKind.Movie, "Movies"), (BaseItemKind.Series, "Shows") })
        {
            var ids = _library.GetItemList(new InternalItemsQuery(user)
                {
                    Recursive = true,
                    IncludeItemTypes = new[] { kind },
                    OrderBy = new[] { (ItemSortBy.SortName, SortOrder.Ascending) },
                    AncestorIds = new[] { libraryId },
                    IsVirtualItem = false,
                    Limit = 2000,
                })
                .Where(i => KidsFilter.Allowed(i.InheritedParentalRatingValue, max, s.KidsBlockUnrated))
                .Take(400).Select(i => i.Id.ToString("N")).ToList();
            if (ids.Count > 0)
            {
                rows.Add(new KidsRow(kind == BaseItemKind.Movie ? "movies" : "shows", title, ids));
            }
        }

        return Json(rows);
    }

    private int? MaxScore(FamilySettings s) => _localization.GetRatingScore(s.KidsMaxRating, null)?.Score;

    private bool Allowed(BaseItem item, FamilySettings s, int? max)
    {
        if (!KidsFilter.Allowed(item.InheritedParentalRatingValue, max, s.KidsBlockUnrated))
        {
            return false;
        }

        if (s.KidsLibraries.Count == 0)
        {
            return true;
        }

        return _library.GetCollectionFolders(item).Any(f => s.KidsLibraries.Contains(f.Id.ToString("N")));
    }

    private List<Folder> Libraries(User user, FamilySettings s)
    {
        var views = _library.GetUserRootFolder().GetChildren(user, true).OfType<Folder>().ToList();
        return s.KidsLibraries.Count == 0 ? views : views.Where(v => s.KidsLibraries.Contains(v.Id.ToString("N"))).ToList();
    }

    private ContentResult Json<T>(T value) => Content(HomeMediaJson.Serialize(value), MediaTypeNames.Application.Json);
}
