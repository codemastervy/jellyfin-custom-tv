using System.Collections.Concurrent;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using Jellyfin.Plugin.HomeMediaTv.Services;

namespace Jellyfin.Plugin.HomeMediaTv.Family;

/// <summary>A stored PIN hash.</summary>
public class PinHash
{
    /// <summary>Gets or sets the salt (base64).</summary>
    public string Salt { get; set; } = string.Empty;

    /// <summary>Gets or sets the PBKDF2-SHA256 hash (base64).</summary>
    public string Hash { get; set; } = string.Empty;

    /// <summary>Gets or sets the iteration count.</summary>
    public int Iterations { get; set; }
}

/// <summary>pins.json.</summary>
public class PinFile
{
    /// <summary>Gets or sets the hashes by user id (N format).</summary>
    public Dictionary<string, PinHash> Users { get; set; } = new();
}

/// <summary>pins.json.lockouts: wrong tries, kept so that a server restart doesn't end a lockout.</summary>
public class PinLockouts
{
    /// <summary>Gets or sets the state by user id (N format).</summary>
    public Dictionary<string, PinLockout> Users { get; set; } = new();
}

/// <summary>Wrong tries of one user.</summary>
public class PinLockout
{
    /// <summary>Gets or sets the wrong tries since the last lockout.</summary>
    public int Fails { get; set; }

    /// <summary>Gets or sets the number of lockouts since the last right PIN.</summary>
    public int Lockouts { get; set; }

    /// <summary>Gets or sets when the lockout ends (Unix seconds).</summary>
    public long Until { get; set; }
}

/// <summary>Result of a PIN check.</summary>
/// <param name="Ok">Whether the PIN was right.</param>
/// <param name="LockedForSeconds">Seconds until another try is allowed (0 = now).</param>
public record PinCheck(bool Ok, int LockedForSeconds);

/// <summary>
/// Profile PINs: 4–8 digits, PBKDF2-SHA256 with a random 16-byte salt and 210,000 iterations, kept in the plugin's
/// data folder and never returned. Five wrong tries lock the user out for 60 s, doubling each time (up to 1 hour).
/// </summary>
public partial class PinStore
{
    /// <summary>Iterations for new hashes.</summary>
    public const int Iterations = 210_000;

    private const int MaxFails = 5;
    private readonly JsonFileStore<PinFile> _store;
    private readonly JsonFileStore<PinLockouts> _lockouts;
    private readonly object _lock = new();
    private readonly ConcurrentDictionary<string, Throttle> _throttle = new();

    /// <summary>Initializes a new instance of the <see cref="PinStore"/> class.</summary>
    /// <param name="path">pins.json path.</param>
    public PinStore(string path)
    {
        _store = new JsonFileStore<PinFile>(path);
        _lockouts = new JsonFileStore<PinLockouts>(path + ".lockouts"); // its own file, so pins.json is only written when a PIN changes
        foreach (var (id, l) in _lockouts.Load().Users)
        {
            _throttle[id] = new Throttle
            {
                Fails = Math.Clamp(l.Fails, 0, MaxFails - 1),
                Lockouts = Math.Max(0, l.Lockouts),
                Until = DateTimeOffset.FromUnixTimeSeconds(Math.Clamp(l.Until, 0, DateTimeOffset.MaxValue.ToUnixTimeSeconds())),
            };
        }
    }

    /// <summary>Whether a PIN is well formed (4–8 digits).</summary>
    /// <param name="pin">PIN.</param>
    /// <returns>True when valid.</returns>
    public static bool ValidPin(string? pin) => pin != null && PinPattern().IsMatch(pin);

    /// <summary>Hash a PIN.</summary>
    /// <param name="pin">PIN.</param>
    /// <param name="iterations">Iterations (tests may use fewer).</param>
    /// <returns>Hash.</returns>
    public static PinHash HashPin(string pin, int iterations = Iterations)
    {
        var salt = RandomNumberGenerator.GetBytes(16);
        var hash = Rfc2898DeriveBytes.Pbkdf2(Encoding.UTF8.GetBytes(pin), salt, iterations, HashAlgorithmName.SHA256, 32);
        return new PinHash { Salt = Convert.ToBase64String(salt), Hash = Convert.ToBase64String(hash), Iterations = iterations };
    }

    /// <summary>Check a PIN against a hash in constant time.</summary>
    /// <param name="pin">PIN.</param>
    /// <param name="stored">Hash.</param>
    /// <returns>True when it matches.</returns>
    public static bool Matches(string pin, PinHash stored)
    {
        try
        {
            var salt = Convert.FromBase64String(stored.Salt);
            var expected = Convert.FromBase64String(stored.Hash);
            var actual = Rfc2898DeriveBytes.Pbkdf2(Encoding.UTF8.GetBytes(pin), salt, Math.Max(1, stored.Iterations), HashAlgorithmName.SHA256, expected.Length);
            return CryptographicOperations.FixedTimeEquals(actual, expected);
        }
        catch (FormatException)
        {
            return false;
        }
    }

    /// <summary>Whether the user has a PIN.</summary>
    /// <param name="userId">User (N format).</param>
    /// <returns>True when set.</returns>
    public bool HasPin(string userId)
    {
        lock (_lock)
        {
            // when pins.json can't be read, assume there is one: a PIN must not vanish with a disk problem
            return _store.Load().Users.ContainsKey(Id(userId)) || _store.Unreadable;
        }
    }

    /// <summary>Seconds the user is locked out for.</summary>
    /// <param name="userId">User.</param>
    /// <param name="now">Now.</param>
    /// <returns>Seconds (0 = not locked).</returns>
    public int LockedFor(string userId, DateTimeOffset now) =>
        _throttle.TryGetValue(Id(userId), out var t) && t.Until > now ? (int)Math.Ceiling((t.Until - now).TotalSeconds) : 0;

    /// <summary>Check a PIN, with the throttle.</summary>
    /// <param name="userId">User.</param>
    /// <param name="pin">PIN.</param>
    /// <param name="now">Now.</param>
    /// <returns>Result (a user without a PIN never matches).</returns>
    public PinCheck Verify(string userId, string? pin, DateTimeOffset now)
    {
        var id = Id(userId);
        var t = _throttle.GetOrAdd(id, _ => new Throttle());
        lock (t)
        {
            // one check at a time per user, or many requests sent together would all get past the lockout
            return VerifyLocked(id, t, pin, now);
        }
    }

    private PinCheck VerifyLocked(string id, Throttle t, string? pin, DateTimeOffset now)
    {
        if (t.Until > now)
        {
            return new PinCheck(false, LockedFor(id, now));
        }

        PinHash? stored;
        lock (_lock)
        {
            _store.Load().Users.TryGetValue(id, out stored);
        }

        if (stored != null && ValidPin(pin) && Matches(pin!, stored))
        {
            if (t.Fails > 0 || t.Lockouts > 0)
            {
                t.Fails = 0;
                t.Lockouts = 0;
                SaveLockout(id, null);
            }

            return new PinCheck(true, 0);
        }

        t.Fails++;
        if (t.Fails >= MaxFails)
        {
            t.Lockouts++;
            t.Until = now.AddSeconds(Math.Min(3600, 60 * Math.Pow(2, Math.Min(10, t.Lockouts - 1))));
            t.Fails = 0;
        }

        if (stored != null)
        {
            SaveLockout(id, t);
        }

        return new PinCheck(false, LockedFor(id, now));
    }

    private void SaveLockout(string id, Throttle? t)
    {
        lock (_lock)
        {
            var file = _lockouts.Load();
            if (t != null)
            {
                file.Users[id] = new PinLockout { Fails = t.Fails, Lockouts = t.Lockouts, Until = t.Until.ToUnixTimeSeconds() };
            }
            else if (!file.Users.Remove(id))
            {
                return;
            }

            _lockouts.Save(file);
        }
    }

    /// <summary>Set or change a PIN. When the user already has one, the current PIN must match.</summary>
    /// <param name="userId">User.</param>
    /// <param name="current">Current PIN (when one is set).</param>
    /// <param name="pin">New PIN.</param>
    /// <param name="now">Now.</param>
    /// <returns>Result; Ok false with 0 seconds means a bad new PIN or a wrong current PIN.</returns>
    public PinCheck Set(string userId, string? current, string? pin, DateTimeOffset now)
    {
        if (!ValidPin(pin))
        {
            return new PinCheck(false, LockedFor(userId, now));
        }

        if (HasPin(userId))
        {
            var check = Verify(userId, current, now);
            if (!check.Ok)
            {
                return check;
            }
        }

        var hash = HashPin(pin!);
        lock (_lock)
        {
            var file = _store.Load();
            file.Users[Id(userId)] = hash;
            return new PinCheck(_store.Save(file), 0);
        }
    }

    /// <summary>Remove a user's PIN after checking it.</summary>
    /// <param name="userId">User.</param>
    /// <param name="current">Current PIN.</param>
    /// <param name="now">Now.</param>
    /// <returns>Result.</returns>
    public PinCheck Remove(string userId, string? current, DateTimeOffset now)
    {
        var check = Verify(userId, current, now);
        return check.Ok ? new PinCheck(Reset(userId), 0) : check;
    }

    /// <summary>Admin reset: remove a user's PIN without it.</summary>
    /// <param name="userId">User.</param>
    /// <returns>True when a PIN was removed.</returns>
    public bool Reset(string userId)
    {
        var id = Id(userId);
        _throttle.TryRemove(id, out _);
        SaveLockout(id, null);
        lock (_lock)
        {
            var file = _store.Load();
            if (!file.Users.Remove(id))
            {
                return false;
            }

            return _store.Save(file);
        }
    }

    /// <summary>Users with a PIN.</summary>
    /// <returns>User ids (N format).</returns>
    public IReadOnlyCollection<string> UsersWithPin()
    {
        lock (_lock)
        {
            return _store.Load().Users.Keys.ToList();
        }
    }

    private static string Id(string userId) => Guid.Parse(userId).ToString("N");

    [GeneratedRegex("^[0-9]{4,8}$")]
    private static partial Regex PinPattern();

    private sealed class Throttle
    {
        public int Fails { get; set; }

        public int Lockouts { get; set; }

        public DateTimeOffset Until { get; set; }
    }
}
