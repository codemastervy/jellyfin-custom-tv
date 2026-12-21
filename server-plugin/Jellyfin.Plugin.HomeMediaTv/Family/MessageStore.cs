using Jellyfin.Plugin.HomeMediaTv.Services;

namespace Jellyfin.Plugin.HomeMediaTv.Family;

/// <summary>A message from the dashboard.</summary>
public class ServerMessage
{
    /// <summary>Gets or sets the id.</summary>
    public string Id { get; set; } = string.Empty;

    /// <summary>Gets or sets the title.</summary>
    public string Title { get; set; } = string.Empty;

    /// <summary>Gets or sets the text.</summary>
    public string Text { get; set; } = string.Empty;

    /// <summary>Gets or sets the severity: "info", "warning" or "urgent".</summary>
    public string Severity { get; set; } = "info";

    /// <summary>Gets or sets the users it's for (N format); empty = everyone.</summary>
    public List<string> Users { get; set; } = new();

    /// <summary>Gets or sets when it was sent (unix ms).</summary>
    public long At { get; set; }

    /// <summary>Gets or sets when it stops showing (unix ms, 0 = never).</summary>
    public long Expires { get; set; }

    /// <summary>Gets or sets who saw it: "deviceId|userId" keys.</summary>
    public List<string> SeenBy { get; set; } = new();
}

/// <summary>messages.json.</summary>
public class MessageFile
{
    /// <summary>Gets or sets the messages, newest last.</summary>
    public List<ServerMessage> Messages { get; set; } = new();
}

/// <summary>What a TV gets: a message without the seen list.</summary>
/// <param name="Id">Id.</param>
/// <param name="Title">Title.</param>
/// <param name="Text">Text.</param>
/// <param name="Severity">Severity.</param>
/// <param name="At">Sent (unix ms).</param>
public record TvMessage(string Id, string Title, string Text, string Severity, long At);

/// <summary>Server messages from the dashboard, kept until they expire, seen per device and user.</summary>
public class MessageStore
{
    private static readonly string[] Severities = { "info", "warning", "urgent" };
    private readonly JsonFileStore<MessageFile> _store;
    private readonly object _lock = new();

    /// <summary>Initializes a new instance of the <see cref="MessageStore"/> class.</summary>
    /// <param name="path">messages.json path.</param>
    public MessageStore(string path) => _store = new JsonFileStore<MessageFile>(path);

    /// <summary>Unseen, unexpired messages for a user on a device, newest first. Pure over the list.</summary>
    /// <param name="messages">Messages.</param>
    /// <param name="userId">User (N format).</param>
    /// <param name="deviceId">Device id.</param>
    /// <param name="now">Unix ms.</param>
    /// <returns>Messages to show.</returns>
    public static List<TvMessage> For(IEnumerable<ServerMessage> messages, string userId, string deviceId, long now) => messages
        .Where(m => m.Expires == 0 || m.Expires > now)
        .Where(m => m.Users.Count == 0 || m.Users.Contains(userId))
        .Where(m => !m.SeenBy.Contains(SeenKey(deviceId, userId)))
        .OrderByDescending(m => m.At)
        .Select(m => new TvMessage(m.Id, m.Title, m.Text, m.Severity, m.At))
        .ToList();

    /// <summary>The seen key.</summary>
    /// <param name="deviceId">Device.</param>
    /// <param name="userId">User.</param>
    /// <returns>Key.</returns>
    public static string SeenKey(string deviceId, string userId) => deviceId + "|" + userId;

    /// <summary>All messages (dashboard).</summary>
    /// <param name="now">Unix ms; expired ones are dropped.</param>
    /// <returns>Messages, newest first.</returns>
    public List<ServerMessage> All(long now)
    {
        lock (_lock)
        {
            var file = _store.Load();
            var before = file.Messages.Count;
            file.Messages.RemoveAll(m => m.Expires != 0 && m.Expires <= now);
            if (file.Messages.Count != before)
            {
                _store.Save(file);
            }

            return file.Messages.OrderByDescending(m => m.At).ToList();
        }
    }

    /// <summary>Messages for a TV.</summary>
    /// <param name="userId">User.</param>
    /// <param name="deviceId">Device.</param>
    /// <param name="now">Unix ms.</param>
    /// <returns>Messages.</returns>
    public List<TvMessage> ForTv(string userId, string deviceId, long now) => For(All(now), userId, deviceId, now);

    /// <summary>Add a message.</summary>
    /// <param name="title">Title.</param>
    /// <param name="text">Text.</param>
    /// <param name="severity">Severity.</param>
    /// <param name="users">Users (empty = everyone).</param>
    /// <param name="expires">Expiry (unix ms, 0 = never).</param>
    /// <param name="now">Unix ms.</param>
    /// <returns>The message, or null when it has no text.</returns>
    public ServerMessage? Add(string? title, string? text, string? severity, IEnumerable<string>? users, long expires, long now)
    {
        title = (title ?? string.Empty).Trim();
        text = (text ?? string.Empty).Trim();
        if (text.Length == 0 && title.Length == 0)
        {
            return null;
        }

        var message = new ServerMessage
        {
            Id = Guid.NewGuid().ToString("N"),
            Title = title.Length > 120 ? title[..120] : title,
            Text = text.Length > 2000 ? text[..2000] : text,
            Severity = Severities.Contains(severity) ? severity! : "info",
            Users = (users ?? Array.Empty<string>()).Where(u => Guid.TryParse(u, out _)).Select(u => Guid.Parse(u).ToString("N")).Distinct().ToList(),
            At = now,
            Expires = expires > now ? expires : 0,
        };
        lock (_lock)
        {
            var file = _store.Load();
            file.Messages.Add(message);
            if (file.Messages.Count > 200)
            {
                file.Messages = file.Messages.Skip(file.Messages.Count - 200).ToList();
            }

            _store.Save(file);
        }

        return message;
    }

    /// <summary>Delete a message.</summary>
    /// <param name="id">Id.</param>
    /// <returns>True when removed.</returns>
    public bool Delete(string id)
    {
        lock (_lock)
        {
            var file = _store.Load();
            if (file.Messages.RemoveAll(m => m.Id == id) == 0)
            {
                return false;
            }

            _store.Save(file);
            return true;
        }
    }

    /// <summary>Mark a message seen on a device by a user.</summary>
    /// <param name="id">Message id.</param>
    /// <param name="userId">User.</param>
    /// <param name="deviceId">Device.</param>
    /// <returns>True when the message exists.</returns>
    public bool Seen(string id, string userId, string deviceId)
    {
        if (string.IsNullOrWhiteSpace(deviceId) || deviceId.Length > 200)
        {
            return false;
        }

        lock (_lock)
        {
            var file = _store.Load();
            var message = file.Messages.FirstOrDefault(m => m.Id == id);
            if (message == null)
            {
                return false;
            }

            var key = SeenKey(deviceId, userId);
            if (!message.SeenBy.Contains(key))
            {
                message.SeenBy.Add(key);
                if (message.SeenBy.Count > 500)
                {
                    message.SeenBy.RemoveAt(0);
                }

                _store.Save(file);
            }

            return true;
        }
    }
}
