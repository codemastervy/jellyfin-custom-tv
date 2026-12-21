using System.Security.Cryptography;
using System.Text;

namespace Jellyfin.Plugin.HomeMediaTv.Player;

/// <summary>One pre-roll file.</summary>
/// <param name="Id">Stable id (hash of the path inside the folder).</param>
/// <param name="Name">File name without extension.</param>
public record Preroll(string Id, string Name);

/// <summary>What plays before a movie.</summary>
/// <param name="Prerolls">Pre-rolls, in order.</param>
/// <param name="Trailers">Library trailer item ids (N format), in order.</param>
public record CinemaPlan(IReadOnlyList<Preroll> Prerolls, IReadOnlyList<string> Trailers);

/// <summary>Cinema Mode: picks pre-rolls from a folder on the server (read-only) and resolves them safely.</summary>
public static class CinemaPlanner
{
    private static readonly string[] Extensions = { ".mp4", ".mkv", ".ts", ".m4v" };

    /// <summary>Video files directly inside or below the folder (at most 500).</summary>
    /// <param name="folder">Folder.</param>
    /// <returns>Absolute paths.</returns>
    public static IReadOnlyList<string> Files(string? folder)
    {
        if (string.IsNullOrWhiteSpace(folder) || !Directory.Exists(folder))
        {
            return Array.Empty<string>();
        }

        try
        {
            var root = Path.GetFullPath(folder);
            return Directory.EnumerateFiles(root, "*", new EnumerationOptions { RecurseSubdirectories = true, MaxRecursionDepth = 3, IgnoreInaccessible = true })
                .Where(f => Extensions.Contains(Path.GetExtension(f).ToLowerInvariant()))
                .Where(f => Inside(root, f))
                .OrderBy(f => f, StringComparer.Ordinal)
                .Take(500)
                .ToList();
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            return Array.Empty<string>();
        }
    }

    /// <summary>The id of a file: the first 16 hex digits of SHA-256 of its path relative to the folder.</summary>
    /// <param name="root">Folder.</param>
    /// <param name="file">File.</param>
    /// <returns>Id.</returns>
    public static string IdOf(string root, string file)
    {
        var rel = Path.GetRelativePath(Path.GetFullPath(root), Path.GetFullPath(file)).Replace('\\', '/');
        return Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(rel)))[..16].ToLowerInvariant();
    }

    /// <summary>Find a file by id by listing the folder (never by joining paths from the request).</summary>
    /// <param name="folder">Folder.</param>
    /// <param name="id">Id.</param>
    /// <returns>Absolute path or null.</returns>
    public static string? Resolve(string? folder, string id)
    {
        if (string.IsNullOrWhiteSpace(folder) || id.Length != 16 || !id.All(Uri.IsHexDigit))
        {
            return null;
        }

        return Files(folder).FirstOrDefault(f => IdOf(folder, f) == id.ToLowerInvariant());
    }

    /// <summary>Pick pre-rolls at random (no repeats).</summary>
    /// <param name="folder">Folder.</param>
    /// <param name="count">How many.</param>
    /// <param name="random">Random source.</param>
    /// <returns>Pre-rolls.</returns>
    public static IReadOnlyList<Preroll> PickPrerolls(string? folder, int count, Random random)
    {
        if (count <= 0 || string.IsNullOrWhiteSpace(folder))
        {
            return Array.Empty<Preroll>();
        }

        return Files(folder).OrderBy(_ => random.Next()).Take(count)
            .Select(f => new Preroll(IdOf(folder, f), Path.GetFileNameWithoutExtension(f))).ToList();
    }

    /// <summary>Whether a path is inside a folder (after resolving "..").</summary>
    /// <param name="root">Folder.</param>
    /// <param name="path">Path.</param>
    /// <returns>True when inside.</returns>
    public static bool Inside(string root, string path)
    {
        var r = Path.GetFullPath(root).TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar;
        return Path.GetFullPath(path).StartsWith(r, StringComparison.Ordinal);
    }

    /// <summary>Content type by extension.</summary>
    /// <param name="path">Path.</param>
    /// <returns>MIME type.</returns>
    public static string ContentType(string path) => Path.GetExtension(path).ToLowerInvariant() switch
    {
        ".mkv" => "video/x-matroska",
        ".ts" => "video/mp2t",
        _ => "video/mp4",
    };
}
