using Jellyfin.Plugin.BhullarTv.Channels;
using Jellyfin.Plugin.BhullarTv.Services;
using MediaBrowser.Controller;
using MediaBrowser.Controller.Plugins;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Hosting;

namespace Jellyfin.Plugin.BhullarTv;

/// <summary>Registers the plugin's services.</summary>
public class ServiceRegistrator : IPluginServiceRegistrator
{
    /// <inheritdoc />
    public void RegisterServices(IServiceCollection serviceCollection, IServerApplicationHost applicationHost)
    {
        serviceCollection.AddSingleton<BhullarTvState>();
        serviceCollection.AddSingleton<ChannelSource>();
        serviceCollection.AddSingleton<ThemeService>();
        serviceCollection.AddSingleton<ReleaseService>();
        serviceCollection.AddSingleton<BhullarTvService>();
        serviceCollection.AddHostedService(sp => sp.GetRequiredService<BhullarTvService>());
    }
}
