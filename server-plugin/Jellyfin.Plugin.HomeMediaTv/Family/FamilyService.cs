using MediaBrowser.Common.Configuration;

namespace Jellyfin.Plugin.HomeMediaTv.Family;

/// <summary>Holds the Phase 4 stores, all in the plugin's own data folder.</summary>
public class FamilyService
{
    /// <summary>Initializes a new instance of the <see cref="FamilyService"/> class.</summary>
    /// <param name="paths">Application paths.</param>
    public FamilyService(IApplicationPaths paths)
        : this(Path.Combine(paths.PluginConfigurationsPath, "HomeMediaTv"))
    {
    }

    /// <summary>Initializes a new instance of the <see cref="FamilyService"/> class.</summary>
    /// <param name="dataDir">Plugin data folder.</param>
    public FamilyService(string dataDir)
    {
        Settings = new SettingsSync(Path.Combine(dataDir, "settings"));
        Pins = new PinStore(Path.Combine(dataDir, "pins.json"));
        Messages = new MessageStore(Path.Combine(dataDir, "messages.json"));
    }

    /// <summary>Gets the settings sync store.</summary>
    public SettingsSync Settings { get; }

    /// <summary>Gets the PIN store.</summary>
    public PinStore Pins { get; }

    /// <summary>Gets the message store.</summary>
    public MessageStore Messages { get; }
}
