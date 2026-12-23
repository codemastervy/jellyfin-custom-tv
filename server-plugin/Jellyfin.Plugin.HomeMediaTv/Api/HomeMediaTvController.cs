using System.Net.Mime;
using System.Text.Json;
using Jellyfin.Plugin.HomeMediaTv.Channels;
using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.Services;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Common.Api;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;

namespace Jellyfin.Plugin.HomeMediaTv.Api;

/// <summary>API used by the Home Media TV app and the "TV app" dashboard page. All JSON is camelCase.</summary>
[ApiController]
[Route("HomeMediaTv")]
[Authorize]
public class HomeMediaTvController : ControllerBase
{
    private readonly ChannelSource _channels;
    private readonly ThemeService _theme;
    private readonly ReleaseService _releases;
    private readonly HomeMediaTvState _state;
    private readonly HomeMediaTvService _service;
    private readonly IUserManager _users;
    private readonly ILibraryManager _library;

    /// <summary>Initializes a new instance of the <see cref="HomeMediaTvController"/> class.</summary>
    /// <param name="channels">Channels.</param>
    /// <param name="theme">Theme.</param>
    /// <param name="releases">Releases.</param>
    /// <param name="state">State.</param>
    /// <param name="service">Service.</param>
    /// <param name="users">Users.</param>
    /// <param name="library">Library.</param>
    public HomeMediaTvController(ChannelSource channels, ThemeService theme, ReleaseService releases, HomeMediaTvState state, HomeMediaTvService service, IUserManager users, ILibraryManager library)
    {
        _users = users;
        _library = library;
        _channels = channels;
        _theme = theme;
        _releases = releases;
        _state = state;
        _service = service;
    }

    private static PluginConfiguration Config => Plugin.Instance?.Configuration ?? new PluginConfiguration();

    private string? UserId => User.FindFirst("Jellyfin-UserId")?.Value is { } id && Guid.TryParse(id, out var g) ? g.ToString("N") : null;

    /// <summary>
    /// The channel when the signed-in user may watch it. Stream addresses and their headers go out through this API, so
    /// the Live TV permission and hidden channels count here too.
    /// </summary>
    private bool MayWatch(string channelId) =>
        UserId is { } id && Guid.TryParse(channelId, out var channel)
        && _users.GetUserById(Guid.Parse(id)) is { } user
        && user.HasPermission(PermissionKind.EnableLiveTvAccess)
        && _library.GetItemById(channel) is { } item && item.IsVisible(user);

    private ContentResult Json<T>(T value) => Content(HomeMediaJson.Serialize(value), MediaTypeNames.Application.Json);

    private async Task<T?> ReadBodyAsync<T>()
        where T : class
    {
        var text = await BoundedText.ReadAsync(Request.Body, 1024 * 1024, HttpContext.RequestAborted).ConfigureAwait(false);
        return text == null ? null : HomeMediaJson.TryDeserialize<T>(text);
    }

    /// <summary>Plugin version and the latest app release (also used for plugin detection).</summary>
    /// <returns>Version.</returns>
    [HttpGet("Version")]
    public async Task<ActionResult> GetVersion() =>
        Json(await _releases.GetAsync(Config.ReleaseRepository, Plugin.Instance?.VersionString ?? "0", HttpContext.RequestAborted).ConfigureAwait(false));

    /// <summary>Country of every channel.</summary>
    /// <returns>Countries.</returns>
    [HttpGet("Countries")]
    public async Task<ActionResult> GetCountries()
    {
        await _channels.EnsureLoadedAsync(HttpContext.RequestAborted).ConfigureAwait(false);
        return Json(_channels.Countries(Config));
    }

    /// <summary>Theme tokens resolved from the web theme.</summary>
    /// <returns>Tokens.</returns>
    [HttpGet("Theme")]
    public async Task<ActionResult> GetTheme()
    {
        var tokens = await _theme.GetAsync(Config.Layout.Theme, HttpContext.RequestAborted).ConfigureAwait(false);
        return Content(tokens.ToJsonString(), MediaTypeNames.Application.Json);
    }

    /// <summary>TV layout.</summary>
    /// <returns>Layout.</returns>
    [HttpGet("Layout")]
    public ActionResult GetLayout() => Json(Config.Layout.Normalize());

    /// <summary>Save the TV layout (admin).</summary>
    /// <returns>Saved layout.</returns>
    [HttpPost("Layout")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public async Task<ActionResult> PostLayout()
    {
        var layout = await ReadBodyAsync<TvLayout>().ConfigureAwait(false);
        if (layout == null || Plugin.Instance == null)
        {
            return BadRequest();
        }

        Plugin.Instance.Configuration.Layout = layout.Normalize();
        Plugin.Instance.SaveConfiguration();
        return Json(Plugin.Instance.Configuration.Layout);
    }

    /// <summary>The signed-in user's recent channels.</summary>
    /// <returns>Recent.</returns>
    [HttpGet("Recent")]
    public ActionResult GetRecent() => UserId is { } u ? Json(_state.Recent.Get(u)) : Forbid();

    /// <summary>Merge a TV's recent channels.</summary>
    /// <returns>Merged list.</returns>
    [HttpPost("Recent")]
    public async Task<ActionResult> PostRecent()
    {
        if (UserId is not { } u)
        {
            return Forbid();
        }

        var list = await ReadBodyAsync<RecentList>().ConfigureAwait(false);
        if (list?.Channels == null)
        {
            return BadRequest();
        }

        // a TV with a wrong clock must not pin its channels to the top for ever
        var now = HomeMediaTvState.Now();
        foreach (var c in list.Channels.Where(c => c != null))
        {
            c.WatchedAt = Math.Clamp(c.WatchedAt, 0, now);
        }

        return Json(_state.Recent.Merge(u, list.Channels.Take(RecentStore.Limit)));
    }

    /// <summary>TV heartbeat (every 60 s while the app is in front).</summary>
    /// <returns>No content.</returns>
    [HttpPost("Heartbeat")]
    public async Task<ActionResult> PostHeartbeat()
    {
        var beat = await ReadBodyAsync<Heartbeat>().ConfigureAwait(false);
        if (beat == null)
        {
            return BadRequest();
        }

        _state.Heartbeats.Record(beat, UserId, HomeMediaTvState.Now(), Config.Layout.FastStart.WarmCount);
        return NoContent();
    }

    /// <summary>Fast-start info of one channel (probed on demand when missing or stale).</summary>
    /// <param name="channelId">Channel id.</param>
    /// <returns>Info or 404.</returns>
    [HttpGet("FastStart/{channelId}")]
    public async Task<ActionResult> GetFastStart([FromRoute] string channelId)
    {
        if (!Config.Layout.FastStart.DirectPlay || !MayWatch(channelId))
        {
            return NotFound();
        }

        var now = HomeMediaTvState.Now();
        var info = _state.FastStart.Get(channelId, now);
        if (FastStart.FastStartCache.NeedsRefresh(info, now, true))
        {
            info = await _service.RefreshOneAsync(channelId, HttpContext.RequestAborted).ConfigureAwait(false) ?? info;
        }

        return info == null || info.Container == null ? NotFound() : Json(info);
    }

    /// <summary>A TV's start report (timing or failure).</summary>
    /// <param name="channelId">Channel id.</param>
    /// <returns>No content.</returns>
    [HttpPost("FastStart/{channelId}/Result")]
    public async Task<ActionResult> PostResult([FromRoute] string channelId)
    {
        var report = await ReadBodyAsync<StartReport>().ConfigureAwait(false);
        if (report == null)
        {
            return BadRequest();
        }

        if (!MayWatch(channelId))
        {
            return NotFound();
        }

        report.ChannelId = channelId;
        _state.FastStart.Report(report, HomeMediaTvState.Now());
        return NoContent();
    }

    /// <summary>Dashboard status: cached channels, start times, active TVs (admin).</summary>
    /// <returns>Status.</returns>
    [HttpGet("Status")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult GetStatus()
    {
        var now = HomeMediaTvState.Now();
        var (entries, stats) = _state.FastStart.Snapshot();
        var names = _channels.Channels;
        return Json(new
        {
            channelsLoadedAt = _channels.LoadedAt,
            matchedChannels = names.Count,
            channels = entries.OrderBy(e => names.TryGetValue(e.ChannelId, out var c) ? c.Number : "~").Select(e => new
            {
                e.ChannelId,
                name = names.TryGetValue(e.ChannelId, out var c) ? c.Name : null,
                number = c?.Number,
                e.Container,
                e.VideoCodec,
                e.AudioCodec,
                e.Height,
                hasHeaders = e.Headers.Count > 0,
                e.CheckedAt,
                e.LastFailureAt,
                lastDirectMs = stats.GetValueOrDefault(e.ChannelId)?.LastDirectMs,
                lastServerMs = stats.GetValueOrDefault(e.ChannelId)?.LastServerMs,
                failures = stats.GetValueOrDefault(e.ChannelId)?.Failures ?? 0,
            }),
            devices = _state.Heartbeats.Active(now).Select(d => new
            {
                d.Beat.DeviceName,
                d.Beat.AppVersion,
                d.Beat.WarmChannels,
                d.Beat.WarmBytesPerSecond,
                d.Beat.WatchingChannelId,
                d.ReceivedAt,
            }),
        });
    }

    /// <summary>Clear the fast-start cache (admin).</summary>
    /// <returns>No content.</returns>
    [HttpPost("FastStart/Clear")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public ActionResult ClearFastStart()
    {
        _state.FastStart.Clear();
        return NoContent();
    }

    /// <summary>Reload channels from the tuner playlists now (admin).</summary>
    /// <returns>Count.</returns>
    [HttpPost("Channels/Refresh")]
    [Authorize(Policy = Policies.RequiresElevation)]
    public async Task<ActionResult> RefreshChannels()
    {
        await _channels.RefreshAsync(HttpContext.RequestAborted).ConfigureAwait(false);
        return Json(new { matchedChannels = _channels.Channels.Count });
    }
}
