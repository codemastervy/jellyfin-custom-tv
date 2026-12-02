using System.Text.Json;

namespace Jellyfin.Plugin.HomeMediaTv.Services;

/// <summary>Reads the latest app release from the GitHub Releases API response.</summary>
public static class ReleaseInfo
{
    /// <summary>Parse releases/latest; drafts, pre-releases and releases without an APK are ignored.</summary>
    /// <param name="json">Response.</param>
    /// <param name="pluginVersion">This plugin's version.</param>
    /// <returns>Version info.</returns>
    public static PluginVersionInfo Parse(string? json, string pluginVersion)
    {
        var info = new PluginVersionInfo { PluginVersion = pluginVersion };
        if (string.IsNullOrWhiteSpace(json))
        {
            return info;
        }

        try
        {
            using var doc = JsonDocument.Parse(json);
            var r = doc.RootElement;
            if (r.ValueKind != JsonValueKind.Object || Bool(r, "draft") || Bool(r, "prerelease"))
            {
                return info;
            }

            var apks = new List<(string Name, string Url)>();
            if (r.TryGetProperty("assets", out var assets) && assets.ValueKind == JsonValueKind.Array)
            {
                foreach (var a in assets.EnumerateArray())
                {
                    var name = Str(a, "name");
                    var url = Str(a, "browser_download_url");
                    if (name != null && url != null && name.EndsWith(".apk", StringComparison.OrdinalIgnoreCase) && url.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
                    {
                        apks.Add((name, url));
                    }
                }
            }

            var apk = apks.FirstOrDefault(a => a.Name.Contains("release", StringComparison.OrdinalIgnoreCase));
            if (apk.Url == null)
            {
                apk = apks.FirstOrDefault(a => !a.Name.Contains("debug", StringComparison.OrdinalIgnoreCase));
            }

            if (apk.Url == null)
            {
                return info;
            }

            info.LatestAppVersion = Str(r, "tag_name")?.TrimStart('v');
            info.ApkUrl = apk.Url;
            info.ReleaseNotes = Str(r, "body");
            info.ReleaseUrl = Str(r, "html_url");
            info.PublishedAt = Str(r, "published_at");
        }
        catch (JsonException)
        {
            // keep plugin version only
        }

        return info;
    }

    private static bool Bool(JsonElement e, string name) => e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.True;

    private static string? Str(JsonElement e, string name) => e.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() : null;
}
