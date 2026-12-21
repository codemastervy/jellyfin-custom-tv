using Jellyfin.Plugin.HomeMediaTv.Search;
using Xunit;

namespace Jellyfin.Plugin.HomeMediaTv.Tests;

public class SmartSearchTests
{
    private static readonly SearchVocabulary Vocab = new()
    {
        Genres = new() { "Comedy", "Horror", "Animation", "Romance", "Action", "Thriller", "Science Fiction", "Documentary", "Drama", "Crime", "Family", "Music", "Mystery", "Adventure", "War" },
        People = new() { "Shah Rukh Khan", "Amitabh Bachchan", "Christopher Nolan", "Tom Hanks", "Penélope Cruz", "Diljit Dosanjh", "Kajol" },
        Studios = new() { "Pixar", "Yash Raj Films" },
    };

    private static SmartQuery P(string s) => SmartSearchParser.Parse(s, Vocab, 2026);

    private static string Describe(SmartQuery q) => string.Join(" | ", new[]
    {
        q.Types.Count > 0 ? "type=" + string.Join(",", q.Types) : null,
        q.YearFrom != null || q.YearTo != null ? $"years={q.YearFrom}-{q.YearTo}" : null,
        q.Genres.Count > 0 ? "genre=" + string.Join(",", q.Genres) : null,
        q.Actors.Count > 0 ? "actor=" + string.Join(",", q.Actors) : null,
        q.Directors.Count > 0 ? "director=" + string.Join(",", q.Directors) : null,
        q.Studios.Count > 0 ? "studio=" + string.Join(",", q.Studios) : null,
        q.Languages.Count > 0 ? "lang=" + string.Join(",", q.Languages) : null,
        q.Unwatched ? "unwatched" : null,
        q.Kids ? "kids" : null,
        q.MaxMinutes != null ? $"max={q.MaxMinutes}" : null,
        q.MinRating != null ? $"min={q.MinRating}" : null,
        q.Text != null ? $"text={q.Text}" : null,
    }.Where(x => x != null));

    [Theory]
    [InlineData("90s comedy with Shah Rukh Khan", "years=1990-1999 | genre=Comedy | actor=Shah Rukh Khan")]
    [InlineData("90s comedy with shahrukh khan", "years=1990-1999 | genre=Comedy | actor=Shah Rukh Khan")]
    [InlineData("90s comedy with shah rukh kahn", "years=1990-1999 | genre=Comedy | actor=Shah Rukh Khan")]
    [InlineData("1990s comedies", "years=1990-1999 | genre=Comedy")]
    [InlineData("nineties romance", "years=1990-1999 | genre=Romance")]
    [InlineData("funny movies from the 80s", "type=Movie | years=1980-1989 | genre=Comedy")]
    [InlineData("scary films from 2005", "type=Movie | years=2005-2005 | genre=Horror")]
    [InlineData("horror before 2000", "years=-1999 | genre=Horror")]
    [InlineData("action after 2010", "years=2011- | genre=Action")]
    [InlineData("thrillers since 2015", "years=2015- | genre=Thriller")]
    [InlineData("sci-fi movies", "type=Movie | genre=Science Fiction")]
    [InlineData("science fiction shows", "type=Series | genre=Science Fiction")]
    [InlineData("cartoons for kids", "genre=Animation | kids")]
    [InlineData("family friendly movies", "type=Movie | kids")]
    [InlineData("family movies", "type=Movie | genre=Family")]
    [InlineData("movies directed by Christopher Nolan", "type=Movie | director=Christopher Nolan")]
    [InlineData("by christopher nolan", "director=Christopher Nolan")]
    [InlineData("starring Tom Hanks", "actor=Tom Hanks")]
    [InlineData("tom hanks drama", "genre=Drama | actor=Tom Hanks")]
    [InlineData("with penelope cruz", "actor=Penélope Cruz")]
    [InlineData("amitabh bachchan 70s action", "years=1970-1979 | genre=Action | actor=Amitabh Bachchan")]
    [InlineData("unwatched comedy", "genre=Comedy | unwatched")]
    [InlineData("new movies I haven't seen", "type=Movie | unwatched")]
    [InlineData("comedy I have not watched", "genre=Comedy | unwatched")]
    [InlineData("short comedies", "genre=Comedy | max=90")]
    [InlineData("horror under 90 minutes", "genre=Horror | max=90")]
    [InlineData("drama less than 2 hours", "genre=Drama | max=120")]
    [InlineData("something under an hour", "max=60")]
    [InlineData("action rated over 7", "genre=Action | min=7")]
    [InlineData("highly rated documentaries", "genre=Documentary | min=7.5")]
    [InlineData("crime over 8 stars", "genre=Crime | min=8")]
    [InlineData("hindi movies", "type=Movie | lang=hin")]
    [InlineData("punjabi comedy with diljit dosanjh", "genre=Comedy | actor=Diljit Dosanjh | lang=pan")]
    [InlineData("tamil thriller", "genre=Thriller | lang=tam")]
    [InlineData("pixar movies", "type=Movie | studio=Pixar")]
    [InlineData("yash raj films romance", "genre=Romance | studio=Yash Raj Films")]
    [InlineData("tv shows from 2020", "type=Series | years=2020-2020")]
    [InlineData("episodes", "type=Episode")]
    [InlineData("recent horror", "years=2024-2026 | genre=Horror")]
    [InlineData("old westerns", "years=-1996 | genre=Western")]
    [InlineData("1994", "years=1994-1994")]
    [InlineData("2000s action movies", "type=Movie | years=2000-2009 | genre=Action")]
    [InlineData("star wars", "text=star wars")]
    [InlineData("the godfather", "text=godfather")]
    [InlineData("", "")]
    [InlineData("with kajol", "actor=Kajol")]
    [InlineData("rom-com with Shah Rukh Khan and Kajol", "genre=Romance | actor=Shah Rukh Khan,Kajol")]
    public void Sentences(string sentence, string expected) => Assert.Equal(expected, Describe(P(sentence)));

    [Fact]
    public void Chips_say_what_was_understood() =>
        Assert.Equal(new[] { "With Shah Rukh Khan", "1990–1999", "Comedy" }, P("90s comedy with Shah Rukh Khan").Understood);

    [Fact]
    public void Fold_strips_accents_and_punctuation() => Assert.Equal("penelope cruz s best", SmartSearchParser.Fold("Penélope Cruz's  best!"));

    [Theory]
    [InlineData("kahn", "khan", 1, 1)]
    [InlineData("kahn", "khna", 1, 2)]
    [InlineData("khan", "khan", 1, 0)]
    [InlineData("abc", "xyz", 1, 2)]
    public void Distance_is_capped(string a, string b, int max, int expected) => Assert.Equal(expected, SmartSearchParser.Distance(a, b, max));
}
