using Jellyfin.Plugin.HomeMediaTv.Configuration;
using Jellyfin.Plugin.HomeMediaTv.Family;
using Jellyfin.Plugin.HomeMediaTv.Services;
using Xunit;

namespace Jellyfin.Plugin.HomeMediaTv.Tests;

public class FamilyTests : IDisposable
{
    private readonly string _dir = Path.Combine(Path.GetTempPath(), "hmtv-family-" + Guid.NewGuid().ToString("N"));
    private static readonly string Alice = Guid.NewGuid().ToString("N");
    private static readonly string Bob = Guid.NewGuid().ToString("N");

    public void Dispose()
    {
        if (Directory.Exists(_dir))
        {
            Directory.Delete(_dir, true);
        }
    }

    private static Dictionary<string, SyncedValue> V(params (string K, string V, long T)[] values) =>
        values.ToDictionary(v => v.K, v => new SyncedValue { V = v.V, T = v.T });

    [Fact]
    public void Defaults_AreOffWhereTheDesignSaysSo()
    {
        var f = new TvLayout().Normalize().Family;
        Assert.False(f.SettingsSync);
        Assert.False(f.KidsMode);
        Assert.True(f.ProfilePins);
        Assert.True(f.ServerMessages);
        Assert.True(f.KidsBlockUnrated);
        Assert.Equal("PG", f.KidsMaxRating);
    }

    [Fact]
    public void FamilySettings_DropsBadLibraryIds()
    {
        var id = Guid.NewGuid();
        var f = new FamilySettings { KidsLibraries = new() { "nope", id.ToString(), id.ToString("N") }, KidsMaxRating = " " }.Normalize();
        Assert.Equal(new[] { id.ToString("N") }, f.KidsLibraries);
        Assert.Equal("G", f.KidsMaxRating);
    }

    [Fact]
    public void Merge_NewestPerKeyWins()
    {
        var current = V(("a", "1", 100), ("b", "1", 300));
        var merged = SettingsSync.Merge(current, V(("a", "2", 200), ("b", "2", 200), ("c", "3", 50)), 1000);
        Assert.Equal("2", merged["a"].V);
        Assert.Equal("1", merged["b"].V);
        Assert.Equal("3", merged["c"].V);
    }

    [Fact]
    public void Merge_ClampsFutureTimesAndDropsBadKeys()
    {
        var merged = SettingsSync.Merge(new Dictionary<string, SyncedValue>(), V(("ok", "x", 9_999_999), ("Bad Key", "y", 1), ("big", new string('x', 5000), 1)), 1000);
        Assert.Single(merged);
        Assert.Equal(1000, merged["ok"].T);
    }

    [Fact]
    public void Put_KeepsProfilesApartAndPersists()
    {
        var sync = new SettingsSync(_dir);
        sync.Put(Alice, "all", V(("theme", "dark", 1)), 10);
        sync.Put(Alice, "tv", V(("theme", "oled", 2)), 10);
        Assert.Null(sync.Put(Alice, "phone", V(("theme", "x", 3)), 10));
        var again = new SettingsSync(_dir).Get(Alice);
        Assert.Equal("dark", again.Profiles["all"]["theme"].V);
        Assert.Equal("oled", again.Profiles["tv"]["theme"].V);
        Assert.Empty(new SettingsSync(_dir).Get(Bob).Profiles);
    }

    [Fact]
    public void Pushes_AreVersionedAndTargeted()
    {
        var sync = new SettingsSync(_dir);
        var p1 = sync.Push(new() { ["cinema_mode"] = "off" }, null, 1)!;
        var p2 = sync.Push(new() { ["rating_scale"] = "ten" }, new[] { Bob, "nope" }, 2)!;
        Assert.Equal(1, p1.Version);
        Assert.Equal(2, p2.Version);
        Assert.Equal(new[] { Bob }, p2.Users);
        Assert.Single(sync.Get(Alice).Pushes);
        Assert.Equal(2, sync.Get(Bob).Pushes.Count);
        Assert.Null(sync.Push(new() { ["Bad Key"] = "x" }, null, 3));
        Assert.True(sync.RemovePush(1));
        Assert.False(sync.RemovePush(1));
        Assert.Equal(3, sync.Push(new() { ["a"] = "b" }, null, 4)!.Version);
    }

    [Fact]
    public void Defaults_AreCleaned()
    {
        var sync = new SettingsSync(_dir);
        var stored = sync.SetDefaults(new() { ["detail_style"] = "Spotlight", ["NO"] = "x" });
        Assert.Equal(new[] { "detail_style" }, stored.Keys);
        Assert.Equal("Spotlight", sync.Get(Alice).Defaults["detail_style"]);
    }

    [Fact]
    public void Pin_HashAndMatch()
    {
        var hash = PinStore.HashPin("1234", 1000);
        Assert.True(PinStore.Matches("1234", hash));
        Assert.False(PinStore.Matches("1235", hash));
        Assert.NotEqual(PinStore.HashPin("1234", 1000).Salt, hash.Salt);
        Assert.False(PinStore.Matches("1234", new PinHash { Salt = "!!", Hash = "!!", Iterations = 1 }));
    }

    [Fact]
    public void Pin_Rules()
    {
        Assert.True(PinStore.ValidPin("1234"));
        Assert.True(PinStore.ValidPin("12345678"));
        Assert.False(PinStore.ValidPin("123"));
        Assert.False(PinStore.ValidPin("123456789"));
        Assert.False(PinStore.ValidPin("12a4"));
        Assert.False(PinStore.ValidPin(null));
    }

    [Fact]
    public void Pin_SetChangeRemoveAndNeverStoredPlain()
    {
        var pins = new PinStore(Path.Combine(_dir, "pins.json"));
        var now = DateTimeOffset.UtcNow;
        Assert.False(pins.HasPin(Alice));
        Assert.True(pins.Set(Alice, null, "2468", now).Ok);
        Assert.True(pins.HasPin(Alice));
        Assert.DoesNotContain("2468", File.ReadAllText(Path.Combine(_dir, "pins.json")));
        Assert.Equal(PinStore.Iterations, new JsonFileStore<PinFile>(Path.Combine(_dir, "pins.json")).Load().Users[Alice].Iterations);
        Assert.False(pins.Set(Alice, "0000", "1111", now).Ok);
        Assert.True(pins.Set(Alice, "2468", "1357", now).Ok);
        Assert.True(pins.Verify(Alice, "1357", now).Ok);
        Assert.False(pins.Remove(Alice, "2468", now).Ok);
        Assert.True(pins.Remove(Alice, "1357", now).Ok);
        Assert.False(pins.HasPin(Alice));
    }

    [Fact]
    public void Pin_FiveFailsLockForSixtySecondsThenDouble()
    {
        var pins = new PinStore(Path.Combine(_dir, "pins.json"));
        var now = DateTimeOffset.UtcNow;
        pins.Set(Alice, null, "2468", now);
        for (var i = 0; i < 4; i++)
        {
            Assert.Equal(new PinCheck(false, 0), pins.Verify(Alice, "0000", now));
        }

        Assert.Equal(60, pins.Verify(Alice, "0000", now).LockedForSeconds);
        Assert.False(pins.Verify(Alice, "2468", now.AddSeconds(30)).Ok);
        var later = now.AddSeconds(61);
        for (var i = 0; i < 4; i++)
        {
            pins.Verify(Alice, "0000", later);
        }

        Assert.Equal(120, pins.Verify(Alice, "0000", later).LockedForSeconds);
        Assert.True(pins.Verify(Alice, "2468", later.AddSeconds(121)).Ok);
        Assert.Equal(0, pins.LockedFor(Alice, later.AddSeconds(121)));
    }

    [Fact]
    public void Pin_LockoutSurvivesARestart()
    {
        var path = Path.Combine(_dir, "pins.json");
        var now = DateTimeOffset.UtcNow;
        var pins = new PinStore(path);
        pins.Set(Alice, null, "2468", now);
        pins.Set(Bob, null, "9999", now);
        for (var i = 0; i < 4; i++)
        {
            pins.Verify(Alice, "0000", now);
        }

        // the wrong tries count on after a restart, and so does the lockout
        Assert.InRange(new PinStore(path).Verify(Alice, "0000", now).LockedForSeconds, 59, 60);
        var restarted = new PinStore(path);
        Assert.InRange(restarted.LockedFor(Alice, now), 59, 60);
        Assert.False(restarted.Verify(Alice, "2468", now.AddSeconds(30)).Ok);
        Assert.True(restarted.Verify(Bob, "9999", now).Ok);

        // the right PIN after the wait clears it for good
        Assert.True(restarted.Verify(Alice, "2468", now.AddSeconds(61)).Ok);
        Assert.Empty(new JsonFileStore<PinLockouts>(path + ".lockouts").Load().Users);
        Assert.DoesNotContain("2468", File.ReadAllText(path + ".lockouts"));
    }

    [Fact]
    public void Pin_AdminResetEndsTheLockoutAndADamagedFileIsHarmless()
    {
        var path = Path.Combine(_dir, "pins.json");
        var now = DateTimeOffset.UtcNow;
        var pins = new PinStore(path);
        pins.Set(Alice, null, "2468", now);
        for (var i = 0; i < 5; i++)
        {
            pins.Verify(Alice, "0000", now);
        }

        Assert.True(pins.Reset(Alice));
        Assert.Equal(0, new PinStore(path).LockedFor(Alice, now));
        pins.Set(Alice, null, "2468", now);
        File.WriteAllText(path + ".lockouts", "not json");
        Assert.True(new PinStore(path).Verify(Alice, "2468", now).Ok);
    }

    [Fact]
    public void Pin_AdminReset()
    {
        var pins = new PinStore(Path.Combine(_dir, "pins.json"));
        pins.Set(Bob, null, "9999", DateTimeOffset.UtcNow);
        Assert.Equal(new[] { Bob }, pins.UsersWithPin());
        Assert.True(pins.Reset(Bob));
        Assert.False(pins.Reset(Bob));
        Assert.False(pins.Verify(Bob, "9999", DateTimeOffset.UtcNow).Ok);
    }

    [Fact]
    public void Messages_TargetingExpiryAndSeenPerDevice()
    {
        var store = new MessageStore(Path.Combine(_dir, "messages.json"));
        var all = store.Add("Hello", "Dinner at 7", "info", null, 0, 1000)!;
        var bobOnly = store.Add("", "Bob only", "urgent", new[] { Bob }, 0, 2000)!;
        store.Add("Old", "Gone", "nope", null, 2500, 2000);
        Assert.Null(store.Add(" ", " ", null, null, 0, 1));

        var aliceTv = store.ForTv(Alice, "tv1", 3000);
        Assert.Equal(new[] { all.Id }, aliceTv.Select(m => m.Id));
        Assert.Equal(new[] { bobOnly.Id, all.Id }, store.ForTv(Bob, "tv1", 3000).Select(m => m.Id));

        Assert.True(store.Seen(all.Id, Alice, "tv1"));
        Assert.Empty(store.ForTv(Alice, "tv1", 3000));
        Assert.Single(store.ForTv(Alice, "tv2", 3000));
        Assert.False(store.Seen("missing", Alice, "tv1"));
        Assert.Equal(2, store.All(3000).Count);
        Assert.True(store.Delete(all.Id));
        Assert.Empty(store.ForTv(Alice, "tv2", 3000));
    }

    [Fact]
    public void Messages_SeverityIsChecked()
    {
        var store = new MessageStore(Path.Combine(_dir, "messages.json"));
        Assert.Equal("info", store.Add("t", "x", "<script>", null, 0, 1)!.Severity);
        Assert.Equal("warning", store.Add("t", "x", "warning", null, 0, 1)!.Severity);
    }

    [Theory]
    [InlineData(0, 10, true, true)]
    [InlineData(10, 10, true, true)]
    [InlineData(13, 10, true, false)]
    [InlineData(null, 10, true, false)]
    [InlineData(null, 10, false, true)]
    [InlineData(5, null, false, false)]
    public void Kids_RatingRule(int? item, int? max, bool blockUnrated, bool allowed)
    {
        Assert.Equal(allowed, KidsFilter.Allowed(item, max, blockUnrated));
    }
}
