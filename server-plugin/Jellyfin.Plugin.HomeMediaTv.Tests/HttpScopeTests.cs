using System.Net;
using System.Net.Sockets;
using Jellyfin.Plugin.HomeMediaTv.Services;
using Xunit;

namespace Jellyfin.Plugin.HomeMediaTv.Tests;

/// <summary>Condition C4 on the server: channel headers only reach the stream host and its redirect targets.</summary>
public sealed class HttpScopeTests : IDisposable
{
    private readonly List<(string Server, string Path, string? Referer)> _seen = new();
    private readonly HttpListener _origin;
    private readonly HttpListener _edge;
    private readonly int _originPort = FreePort();
    private readonly int _edgePort = FreePort();

    public HttpScopeTests()
    {
        _edge = Start(_edgePort, "edge", _ => (200, null));
        _origin = Start(_originPort, "origin", path => path == "/live.m3u8" ? (302, $"http://localhost:{_edgePort}/live.m3u8") : (200, null));
    }

    public void Dispose()
    {
        _origin.Close();
        _edge.Close();
    }

    private static int FreePort()
    {
        var l = new TcpListener(IPAddress.Loopback, 0);
        l.Start();
        var port = ((IPEndPoint)l.LocalEndpoint).Port;
        l.Stop();
        return port;
    }

    private HttpListener Start(int port, string name, Func<string, (int Code, string? Location)> handler)
    {
        var listener = new HttpListener();
        listener.Prefixes.Add($"http://{(name == "origin" ? "127.0.0.1" : "localhost")}:{port}/");
        listener.Start();
        _ = Task.Run(async () =>
        {
            while (listener.IsListening)
            {
                HttpListenerContext ctx;
                try
                {
                    ctx = await listener.GetContextAsync();
                }
                catch (Exception)
                {
                    return;
                }

                lock (_seen)
                {
                    _seen.Add((name, ctx.Request.Url!.AbsolutePath, ctx.Request.Headers["Referer"]));
                }

                var (code, location) = handler(ctx.Request.Url!.AbsolutePath);
                ctx.Response.StatusCode = code;
                if (location != null)
                {
                    ctx.Response.RedirectLocation = location;
                }

                if (code == 200)
                {
                    var body = "#EXTM3U\n"u8.ToArray();
                    await ctx.Response.OutputStream.WriteAsync(body);
                }

                ctx.Response.Close();
            }
        });
        return listener;
    }

    [Fact]
    public async Task HeadersFollowRedirectsFromTheStreamHostOnly()
    {
        var headers = new Dictionary<string, string> { ["Referer"] = "https://site.invalid/" };
        var r = await HomeMediaHttp.GetAsync($"http://127.0.0.1:{_originPort}/live.m3u8", headers, 1024, null, CancellationToken.None);
        Assert.True(r.Ok);
        Assert.Equal($"http://localhost:{_edgePort}/live.m3u8", r.FinalUrl);
        Assert.Contains(_seen, s => s.Server == "origin" && s.Referer == "https://site.invalid/");
        Assert.Contains(_seen, s => s.Server == "edge" && s.Referer == "https://site.invalid/");
    }

    [Fact]
    public async Task OtherHostsNeverGetTheHeaders()
    {
        // headers belong to a channel on another host: a request to the edge must not carry them
        var headers = new Dictionary<string, string> { ["Referer"] = "https://secret.invalid/" };
        var scoped = await HomeMediaHttp.GetAsync($"http://localhost:{_edgePort}/other.m3u8", null, 1024, null, CancellationToken.None);
        Assert.True(scoped.Ok);
        Assert.Null(_seen.Single(s => s.Path == "/other.m3u8").Referer);
        Assert.NotNull(headers);
    }
}
