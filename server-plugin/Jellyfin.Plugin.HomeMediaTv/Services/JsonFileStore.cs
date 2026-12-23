namespace Jellyfin.Plugin.HomeMediaTv.Services;

/// <summary>Small JSON file in the plugin's own data folder (never Jellyfin's config or cache). Atomic writes.</summary>
/// <typeparam name="T">Payload type.</typeparam>
public class JsonFileStore<T>
    where T : class, new()
{
    private readonly string _path;
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="JsonFileStore{T}"/> class.</summary>
    /// <param name="path">File path.</param>
    public JsonFileStore(string path) => _path = path;

    /// <summary>
    /// Gets a value indicating whether the file exists but couldn't be read (permissions, a share that is away).
    /// While that lasts nothing is written, so the data that is there isn't replaced by an empty file.
    /// </summary>
    public bool Unreadable { get; private set; }

    /// <summary>Load, or a new instance when missing or corrupt. A corrupt file is kept as "name.bad".</summary>
    /// <returns>Value.</returns>
    public T Load()
    {
        lock (_lock)
        {
            string text;
            try
            {
                Unreadable = false;
                if (!File.Exists(_path))
                {
                    return new T();
                }

                text = File.ReadAllText(_path);
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                Unreadable = true;
                return new T();
            }

            if (HomeMediaJson.TryDeserialize<T>(text) is { } value)
            {
                return value;
            }

            try
            {
                if (text.Length > 0)
                {
                    File.Move(_path, _path + ".bad", true);
                }
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                Unreadable = true;
            }

            return new T();
        }
    }

    /// <summary>Save atomically.</summary>
    /// <param name="value">Value.</param>
    /// <returns>True when it reached the disk.</returns>
    public bool Save(T value)
    {
        lock (_lock)
        {
            try
            {
                if (Unreadable)
                {
                    using var probe = File.OpenRead(_path); // still away or forbidden: throws, nothing is replaced
                    return false; // readable again, but this value was built without it: the next Load picks it up
                }

                Directory.CreateDirectory(Path.GetDirectoryName(_path)!);
                var tmp = _path + ".tmp";
                File.WriteAllText(tmp, HomeMediaJson.Serialize(value));
                File.Move(tmp, _path, true);
                return true;
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                return false; // best effort; callers that must know check the result
            }
        }
    }
}
