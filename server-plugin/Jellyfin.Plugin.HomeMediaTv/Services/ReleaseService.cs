namespace Jellyfin.Plugin.HomeMediaTv.Services;

/// <summary>Latest app release from GitHub, cached for 6 hours.</summary>
public class ReleaseService
{
    private static readonly TimeSpan CacheTime = TimeSpan.FromHours(6);
    private (string Repo, DateTime At, string? Json)? _cache;

    /// <summary>Version info for the TVs.</summary>
    /// <param name="repository">"owner/name".</param>
    /// <param name="pluginVersion">Plugin version.</param>
    /// <param name="ct">Cancellation.</param>
    /// <returns>Info.</returns>
    public async Task<PluginVersionInfo> GetAsync(string repository, string pluginVersion, CancellationToken ct)
    {
        if (_cache is not { } c || c.Repo != repository || DateTime.UtcNow - c.At > CacheTime)
        {
            string? json = null;
            if (System.Text.RegularExpressions.Regex.IsMatch(repository, "^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$"))
            {
                var r = await HomeMediaHttp.GetAsync(
                    $"https://api.github.com/repos/{repository}/releases/latest",
                    null,
                    512 * 1024,
                    new Dictionary<string, string> { ["Accept"] = "application/vnd.github+json" },
                    ct).ConfigureAwait(false);
                json = r.Ok ? r.Body : null;
            }

            // keep the previous answer when GitHub cannot be reached
            if (json != null || _cache is not { } old || old.Repo != repository)
            {
                _cache = (repository, DateTime.UtcNow, json);
            }
        }

        return ReleaseInfo.Parse(_cache?.Json, pluginVersion);
    }
}
