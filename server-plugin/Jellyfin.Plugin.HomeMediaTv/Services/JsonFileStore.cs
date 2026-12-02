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

    /// <summary>Load, or a new instance when missing or corrupt.</summary>
    /// <returns>Value.</returns>
    public T Load()
    {
        lock (_lock)
        {
            try
            {
                return File.Exists(_path) ? HomeMediaJson.TryDeserialize<T>(File.ReadAllText(_path)) ?? new T() : new T();
            }
            catch (IOException)
            {
                return new T();
            }
        }
    }

    /// <summary>Save atomically.</summary>
    /// <param name="value">Value.</param>
    public void Save(T value)
    {
        lock (_lock)
        {
            try
            {
                Directory.CreateDirectory(Path.GetDirectoryName(_path)!);
                var tmp = _path + ".tmp";
                File.WriteAllText(tmp, HomeMediaJson.Serialize(value));
                File.Move(tmp, _path, true);
            }
            catch (IOException)
            {
                // best effort
            }
        }
    }
}
