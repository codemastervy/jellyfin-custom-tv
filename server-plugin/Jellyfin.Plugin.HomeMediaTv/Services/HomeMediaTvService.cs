using Jellyfin.Data.Enums;
using Jellyfin.Plugin.HomeMediaTv.Channels;
using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.FastStart;
using MediaBrowser.Controller.Library;
using MediaBrowser.Controller.Session;
using MediaBrowser.Model.Tasks;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace Jellyfin.Plugin.HomeMediaTv.Services;

/// <summary>
/// Background work: records Live TV starts as recent channels, reloads channels after the guide refresh,
/// and keeps fast-start info fresh for recent channels - only while a TV sent a heartbeat in the last 2 minutes.
/// </summary>
public class HomeMediaTvService : IHostedService, IDisposable
{
    private readonly ISessionManager _sessions;
    private readonly ITaskManager _tasks;
    private readonly ChannelSource _channels;
    private readonly HomeMediaTvState _state;
    private readonly ILogger<HomeMediaTvService> _logger;
    private CancellationTokenSource? _cts;
    private Task? _loop;

    /// <summary>Initializes a new instance of the <see cref="HomeMediaTvService"/> class.</summary>
    /// <param name="sessions">Sessions.</param>
    /// <param name="tasks">Tasks.</param>
    /// <param name="channels">Channels.</param>
    /// <param name="state">State.</param>
    /// <param name="logger">Logger.</param>
    public HomeMediaTvService(ISessionManager sessions, ITaskManager tasks, ChannelSource channels, HomeMediaTvState state, ILogger<HomeMediaTvService> logger)
    {
        _sessions = sessions;
        _tasks = tasks;
        _channels = channels;
        _state = state;
        _logger = logger;
    }

    private static PluginConfiguration Config => Plugin.Instance?.Configuration ?? new PluginConfiguration();

    /// <inheritdoc />
    public Task StartAsync(CancellationToken cancellationToken)
    {
        _sessions.PlaybackStart += OnPlaybackStart;
        _tasks.TaskCompleted += OnTaskCompleted;
        _cts = new CancellationTokenSource();
        _loop = Task.Run(() => LoopAsync(_cts.Token), CancellationToken.None);
        return Task.CompletedTask;
    }

    /// <inheritdoc />
    public async Task StopAsync(CancellationToken cancellationToken)
    {
        _sessions.PlaybackStart -= OnPlaybackStart;
        _tasks.TaskCompleted -= OnTaskCompleted;
        _cts?.Cancel();
        if (_loop != null)
        {
            try
            {
                await _loop.ConfigureAwait(false);
            }
            catch (OperationCanceledException)
            {
            }
        }
    }

    private void OnPlaybackStart(object? sender, PlaybackProgressEventArgs e)
    {
        if (e.Item?.GetBaseItemKind() != BaseItemKind.TvChannel)
        {
            return;
        }

        foreach (var user in e.Users ?? new List<Jellyfin.Database.Implementations.Entities.User>())
        {
            _state.Recent.Record(user.Id.ToString("N"), e.Item.Id.ToString("N"), HomeMediaTvState.Now());
        }
    }

    private void OnTaskCompleted(object? sender, TaskCompletionEventArgs e)
    {
        if (string.Equals(e.Task?.ScheduledTask?.Key, "RefreshGuide", StringComparison.OrdinalIgnoreCase))
        {
            _ = Task.Run(() => _channels.RefreshAsync(CancellationToken.None));
        }
    }

    private async Task LoopAsync(CancellationToken ct)
    {
        await Task.Delay(TimeSpan.FromSeconds(20), ct).ConfigureAwait(false);
        await _channels.EnsureLoadedAsync(ct).ConfigureAwait(false);
        while (!ct.IsCancellationRequested)
        {
            try
            {
                await RefreshFastStartAsync(false, ct).ConfigureAwait(false);
            }
            catch (Exception e) when (e is not OperationCanceledException)
            {
                _logger.LogWarning(e, "Home Media TV: fast-start refresh failed");
            }

            await Task.Delay(TimeSpan.FromMinutes(2), ct).ConfigureAwait(false);
        }
    }

    /// <summary>Refresh fast-start info for the union of users' recent channels.</summary>
    /// <param name="force">Ignore the "TV active" rule (scheduled task).</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Number refreshed.</returns>
    public async Task<int> RefreshFastStartAsync(bool force, CancellationToken ct)
    {
        var now = HomeMediaTvState.Now();
        var active = _state.Heartbeats.AnyActive(now);
        _state.FastStart.Prune(now);
        if (!active && !force)
        {
            return 0;
        }

        var count = 0;
        foreach (var id in _state.Recent.Union(Config.Layout.FastStart.RecentToCache))
        {
            if (ct.IsCancellationRequested)
            {
                break;
            }

            if (FastStartCache.NeedsRefresh(_state.FastStart.Get(id, now), now, active || force) && await RefreshOneAsync(id, ct).ConfigureAwait(false) != null)
            {
                count++;
            }
        }

        return count;
    }

    /// <summary>Probe one channel now.</summary>
    /// <param name="channelId">Channel.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Info or null when unknown.</returns>
    public async Task<FastStartInfo?> RefreshOneAsync(string channelId, CancellationToken ct)
    {
        await _channels.EnsureLoadedAsync(ct).ConfigureAwait(false);
        var channel = _channels.Get(channelId);
        if (channel == null)
        {
            return null;
        }

        var info = await FastStartProber.ProbeAsync(channel.ChannelId, channel.Entry.Url, channel.Entry.Headers, HomeMediaTvState.Now(), ct).ConfigureAwait(false);
        _state.FastStart.Put(info);
        return info;
    }

    /// <inheritdoc />
    public void Dispose()
    {
        _cts?.Dispose();
        GC.SuppressFinalize(this);
    }
}
