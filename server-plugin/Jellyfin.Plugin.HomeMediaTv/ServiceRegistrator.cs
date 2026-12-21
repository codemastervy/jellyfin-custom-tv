using Jellyfin.Plugin.HomeMediaTv.Channels;
using Jellyfin.Plugin.HomeMediaTv.Services;
using MediaBrowser.Controller;
using MediaBrowser.Controller.Plugins;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Hosting;

namespace Jellyfin.Plugin.HomeMediaTv;

/// <summary>Registers the plugin's services.</summary>
public class ServiceRegistrator : IPluginServiceRegistrator
{
    /// <inheritdoc />
    public void RegisterServices(IServiceCollection serviceCollection, IServerApplicationHost applicationHost)
    {
        serviceCollection.AddSingleton<HomeMediaTvState>();
        serviceCollection.AddSingleton<ChannelSource>();
        serviceCollection.AddSingleton<ThemeService>();
        serviceCollection.AddSingleton<ReleaseService>();
        serviceCollection.AddSingleton<HomeMediaTvService>();
        serviceCollection.AddSingleton<Discovery.DiscoveryService>();
        serviceCollection.AddSingleton<Family.FamilyService>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<HomeMediaTvService>());
    }
}
