using Jellyfin.Plugin.HomeMediaTv.Configuration;
using MediaBrowser.Common.Configuration;
using MediaBrowser.Common.Plugins;
using MediaBrowser.Model.Plugins;
using MediaBrowser.Model.Serialization;

namespace Jellyfin.Plugin.HomeMediaTv;

/// <summary>Home Media TV Companion. Unofficial, not affiliated with the Jellyfin project.</summary>
public class Plugin : BasePlugin<PluginConfiguration>, IHasWebPages
{
    /// <summary>Initializes a new instance of the <see cref="Plugin"/> class.</summary>
    /// <param name="applicationPaths">Paths.</param>
    /// <param name="xmlSerializer">Serializer.</param>
    public Plugin(IApplicationPaths applicationPaths, IXmlSerializer xmlSerializer)
        : base(applicationPaths, xmlSerializer)
    {
        Instance = this;
    }

    /// <summary>Gets the instance.</summary>
    public static Plugin? Instance { get; private set; }

    /// <inheritdoc />
    public override string Name => "Home Media TV Companion";

    /// <inheritdoc />
    public override Guid Id => Guid.Parse("4f8f0f3e-6b0a-4c2e-9a77-b5b1d2a0c7e1");

    /// <inheritdoc />
    public override string Description => "Countries, theme, layout and fast channel start for the Home Media TV app. Unofficial, not affiliated with the Jellyfin project.";

    /// <summary>Gets the plugin's version string.</summary>
    public string VersionString => Version.ToString();

    /// <inheritdoc />
    public IEnumerable<PluginPageInfo> GetPages() => new[]
    {
        new PluginPageInfo { Name = "HomeMediaTv", DisplayName = "TV app", EmbeddedResourcePath = GetType().Namespace + ".Web.configPage.html", EnableInMainMenu = true, MenuSection = "server", MenuIcon = "tv" },
    };
}
