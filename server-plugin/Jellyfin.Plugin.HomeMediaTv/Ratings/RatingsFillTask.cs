using Jellyfin.Data.Enums;
using Jellyfin.Plugin.HomeMediaTv.Discovery;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Tasks;

namespace Jellyfin.Plugin.HomeMediaTv.Ratings;

/// <summary>Daily: slowly fill the ratings cache for movies and series, within 80 % of the MDBList daily limit.</summary>
public class RatingsFillTask : IScheduledTask
{
    private readonly DiscoveryService _discovery;
    private readonly ILibraryManager _library;

    /// <summary>Initializes a new instance of the <see cref="RatingsFillTask"/> class.</summary>
    /// <param name="discovery">Discovery.</param>
    /// <param name="library">Library.</param>
    public RatingsFillTask(DiscoveryService discovery, ILibraryManager library)
    {
        _discovery = discovery;
        _library = library;
    }

    /// <inheritdoc />
    public string Name => "Fill Home Media TV ratings";

    /// <inheritdoc />
    public string Key => "HomeMediaTvRatings";

    /// <inheritdoc />
    public string Description => "Fetches MDBList and TMDB ratings for movies and series that have none or old ones, staying within the MDBList daily limit.";

    /// <inheritdoc />
    public string Category => "Home Media TV";

    /// <inheritdoc />
    public async Task ExecuteAsync(IProgress<double> progress, CancellationToken cancellationToken)
    {
        progress.Report(0);
        if (!DiscoveryService.Switches.Ratings || !_discovery.Ratings.Enabled)
        {
            progress.Report(100);
            return;
        }

        var items = _library.GetItemList(new InternalItemsQuery
        {
            IncludeItemTypes = new[] { BaseItemKind.Movie, BaseItemKind.Series },
            Recursive = true,
            IsVirtualItem = false,
        });
        var titles = items.Select(DiscoveryService.TitleOf).Where(t => t != null).Select(t => t!).DistinctBy(t => t.Key).ToList();
        var done = 0;
        foreach (var t in titles)
        {
            cancellationToken.ThrowIfCancellationRequested();
            var (used, limit) = _discovery.Ratings.Usage();
            if (DiscoveryService.Services.HasMdbList && used >= limit * 0.8 && !DiscoveryService.Services.HasTmdb)
            {
                break;
            }

            await _discovery.Ratings.GetAsync(t, true, cancellationToken).ConfigureAwait(false);
            progress.Report(100.0 * ++done / Math.Max(1, titles.Count));
            await Task.Delay(250, cancellationToken).ConfigureAwait(false);
        }

        progress.Report(100);
    }

    /// <inheritdoc />
    public IEnumerable<TaskTriggerInfo> GetDefaultTriggers() => new[]
    {
        new TaskTriggerInfo { Type = TaskTriggerInfoType.DailyTrigger, TimeOfDayTicks = TimeSpan.FromHours(3).Ticks },
    };
}
