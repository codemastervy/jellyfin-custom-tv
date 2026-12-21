namespace Jellyfin.Plugin.HomeMediaTv.Discovery;

/// <summary>Library lookup by provider id (TMDB, IMDb, TVDB) → item id.</summary>
public class ProviderIndex
{
    private readonly Dictionary<string, Guid> _map = new(StringComparer.OrdinalIgnoreCase);

    /// <summary>Add one item's ids.</summary>
    /// <param name="itemId">Item.</param>
    /// <param name="kind">"movie" or "show".</param>
    /// <param name="tmdb">TMDB id.</param>
    /// <param name="imdb">IMDb id.</param>
    /// <param name="tvdb">TVDB id.</param>
    public void Add(Guid itemId, string kind, string? tmdb, string? imdb, string? tvdb)
    {
        if (!string.IsNullOrWhiteSpace(tmdb))
        {
            _map.TryAdd($"tmdb:{kind}:{tmdb}", itemId);
        }

        if (!string.IsNullOrWhiteSpace(imdb))
        {
            _map.TryAdd($"imdb:{imdb}", itemId);
        }

        if (!string.IsNullOrWhiteSpace(tvdb))
        {
            _map.TryAdd($"tvdb:{kind}:{tvdb}", itemId);
        }
    }

    /// <summary>Gets how many keys are indexed.</summary>
    public int Count => _map.Count;

    /// <summary>Find a title in the library.</summary>
    /// <param name="kind">"movie" or "show".</param>
    /// <param name="tmdb">TMDB id.</param>
    /// <param name="imdb">IMDb id.</param>
    /// <param name="tvdb">TVDB id.</param>
    /// <returns>Item id or null.</returns>
    public Guid? Find(string kind, string? tmdb, string? imdb, string? tvdb)
    {
        if (!string.IsNullOrWhiteSpace(tmdb) && _map.TryGetValue($"tmdb:{kind}:{tmdb}", out var a))
        {
            return a;
        }

        if (!string.IsNullOrWhiteSpace(imdb) && _map.TryGetValue($"imdb:{imdb}", out var b))
        {
            return b;
        }

        if (!string.IsNullOrWhiteSpace(tvdb) && _map.TryGetValue($"tvdb:{kind}:{tvdb}", out var c))
        {
            return c;
        }

        return null;
    }

    /// <summary>Find a chart title.</summary>
    /// <param name="t">Title.</param>
    /// <returns>Item id or null.</returns>
    public Guid? Find(ChartTitle t) => Find(t.Kind, t.TmdbId, t.ImdbId, t.TvdbId);
}
