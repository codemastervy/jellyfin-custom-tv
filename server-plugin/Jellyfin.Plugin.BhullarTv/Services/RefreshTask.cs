using Jellyfin.Plugin.BhullarTv.Channels;
using MediaBrowser.Model.Tasks;

namespace Jellyfin.Plugin.BhullarTv.Services;

/// <summary>Daily: reload channels from the tuner playlists and refresh fast-start info.</summary>
public class RefreshTask : IScheduledTask
{
    private readonly ChannelSource _channels;
    private readonly BhullarTvService _service;

    /// <summary>Initializes a new instance of the <see cref="RefreshTask"/> class.</summary>
    /// <param name="channels">Channels.</param>
    /// <param name="service">Service.</param>
    public RefreshTask(ChannelSource channels, BhullarTvService service)
    {
        _channels = channels;
        _service = service;
    }

    /// <inheritdoc />
    public string Name => "Refresh Bhullar TV channel data";

    /// <inheritdoc />
    public string Key => "BhullarTvRefresh";

    /// <inheritdoc />
    public string Description => "Reads the M3U tuner playlists (countries, per-channel headers) and checks recent channels for fast start.";

    /// <inheritdoc />
    public string Category => "Live TV";

    /// <inheritdoc />
    public async Task ExecuteAsync(IProgress<double> progress, CancellationToken cancellationToken)
    {
        progress.Report(0);
        await _channels.RefreshAsync(cancellationToken).ConfigureAwait(false);
        progress.Report(50);
        await _service.RefreshFastStartAsync(true, cancellationToken).ConfigureAwait(false);
        progress.Report(100);
    }

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => new[]
    {
        new TaskTriggerInfo { Type = TaskTriggerInfoType.DailyTrigger, TimeOfDayTicks = TimeSpan.FromHours(4).Ticks },
    };
}
