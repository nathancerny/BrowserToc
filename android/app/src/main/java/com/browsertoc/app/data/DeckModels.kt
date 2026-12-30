package com.browsertoc.app.data

enum class DeckKind { RSS, GAMES, WEB }
enum class ControlsSide { RIGHT, LEFT }
enum class ControlsMode { BUBBLE, SIDE_RAIL, GESTURES_ONLY }
enum class ReaderTheme { DARK, LIGHT, SEPIA }
enum class ReaderFontSize { SMALL, MEDIUM, LARGE }

data class DeckSource(
    val id: String,
    val title: String,
    val url: String,
    val tags: String = ""
)

data class Deck(
    val id: String,
    var title: String,
    val kind: DeckKind,
    val category: String,
    val sources: MutableList<DeckSource> = mutableListOf()
)

data class FeedArticle(
    val id: String,
    val sourceTitle: String,
    val title: String,
    val link: String,
    val summary: String,
    val contentHtml: String,
    val imageUrl: String?,
    val publishedAtMs: Long,
    val readMinutes: Int
)

data class SavedEntry(
    val title: String,
    val url: String,
    val source: String,
    val savedAtMs: Long
)

data class BrowserSettings(
    val controlsMode: ControlsMode = ControlsMode.BUBBLE,
    val controlsSide: ControlsSide = ControlsSide.RIGHT,
    val autoCollapseControls: Boolean = true,
    val swipeDownForNext: Boolean = true,
    val twoFingerSwipe: Boolean = true,
    val readerTheme: ReaderTheme = ReaderTheme.DARK,
    val readerFontSize: ReaderFontSize = ReaderFontSize.MEDIUM,
    val skipReadItems: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val preloadNext: Boolean = true,
    val desktopUserAgent: Boolean = false,
    val bubbleRightEdge: Boolean = true,
    val bubbleYFraction: Float = 0.24f,
    val showHintSeen: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val endlessScrolling: Boolean = true,
    val selectedGameIds: Set<String> = emptySet(),
    val chessComUsername: String = "",
    val chessComAutoInject: Boolean = true
)

data class ChessDailyGame(
    val id: String,
    val url: String,
    val opponent: String,
    val moveByEpochSec: Long,
    val isYourTurn: Boolean
) {
    fun displayTitle(): String {
        val turnTag = if (isYourTurn) "Your turn" else "Daily"
        return if (opponent.isNotBlank()) "Chess.com vs $opponent ($turnTag)" else "Chess.com Daily ($turnTag)"
    }
}

object StarterDecks {

    /**
     * Individual NYT daily games expanded whenever the user selects "NYT Games" in onboarding.
     */
    val nytGamesPack: List<DeckSource> = listOf(
        DeckSource("nyt-wordle", "NYT Wordle", "https://www.nytimes.com/games/wordle/index.html", "Daily 5-letter word"),
        DeckSource("nyt-connections", "NYT Connections", "https://www.nytimes.com/games/connections", "Word groups"),
        DeckSource("nyt-strands", "NYT Strands", "https://www.nytimes.com/games/strands", "Theme word search"),
        DeckSource("nyt-mini", "NYT Mini Crossword", "https://www.nytimes.com/crosswords/game/mini", "Quick daily crossword"),
        DeckSource("nyt-pips", "NYT Pips", "https://www.nytimes.com/games/pips", "Domino logic grid"),
        DeckSource("nyt-spellingbee", "NYT Spelling Bee", "https://www.nytimes.com/puzzles/spelling-bee", "Letters & pangram"),
        DeckSource("nyt-letterboxed", "NYT Letter Boxed", "https://www.nytimes.com/puzzles/letter-boxed", "Word square"),
        DeckSource("nyt-tiles", "NYT Tiles", "https://www.nytimes.com/puzzles/tiles", "Pattern matching"),
        DeckSource("nyt-sudoku", "NYT Sudoku", "https://www.nytimes.com/puzzles/sudoku", "Daily 9×9 grid"),
        DeckSource("nyt-crossword", "NYT Crossword", "https://www.nytimes.com/crosswords/game/daily", "Full daily crossword")
    )

    fun expandOnboardingSource(src: DeckSource): List<DeckSource> {
        return if (src.id == "g-nyt-games" || src.url.trimEnd('/').equals("https://www.nytimes.com/games", ignoreCase = true)) {
            nytGamesPack
        } else {
            listOf(src)
        }
    }

    /**
     * Catalog of selectable game sites shown during onboarding and quick-add.
     */
    val gameCatalog: List<DeckSource> = listOf(
        DeckSource("g-nyt-games", "NYT Games (all 10 games)", "https://www.nytimes.com/games", "Wordle, Connections, Strands, Mini, Pips & more"),
        DeckSource("g-cluesbysam", "Clues by Sam", "https://cluesbysam.com/", "Daily logic deduction"),
        DeckSource("g-2048", "2048", "https://play2048.co/", "Math tile slide"),
        DeckSource("g-minesweeper", "Minesweeper", "https://minesweeperonline.com/", "Classic logic grid"),
        DeckSource("g-nonograms", "Nonograms", "https://www.puzzle-nonograms.com/", "Picross picture logic"),
        DeckSource("g-starbattle", "Star Battle", "https://www.puzzle-star-battle.com/", "Region logic puzzle"),
        DeckSource("g-slitherlink", "Slitherlink", "https://www.puzzle-loop.com/", "Loop logic grid"),
        DeckSource("g-sudoku", "Daily Sudoku", "https://www.puzzle-sudoku.com/", "9×9 number grid"),
        DeckSource("g-guardian-quick", "Quick Crossword", "https://www.theguardian.com/crosswords/series/quick", "Daily crossword"),
        DeckSource("g-chesscom", "Chess.com", "https://www.chess.com/play/online", "Daily & live chess"),
        DeckSource("g-lichess", "Lichess", "https://lichess.org/training", "Open chess & puzzles")
    )

    // All starter feeds and URLs are live HTTP 200 neutral open-web sources (zero trademarked wrappers)
    fun defaultDecks(): MutableList<Deck> = mutableListOf(
        Deck(
            id = "classic-web-games",
            title = "Classic Web Games",
            kind = DeckKind.GAMES,
            category = "Play",
            sources = gameCatalog.filter {
                it.id != "g-chesscom" && it.id != "g-lichess" && it.id != "g-nyt-games" && it.id != "g-cluesbysam"
            }.toMutableList()
        ),
        Deck(
            id = "games-rss",
            title = "Games & Puzzles Feed",
            kind = DeckKind.RSS,
            category = "Games",
            sources = mutableListOf(
                DeckSource("puzzling-se", "Puzzling SE", "https://puzzling.stackexchange.com/feeds", "puzzles riddles logic"),
                DeckSource("futility-closet", "Futility Closet", "https://www.futilitycloset.com/feed/", "lateral puzzles trivia"),
                DeckSource("lichess-blog", "Lichess", "https://lichess.org/blog.atom", "chess puzzles strategy"),
                DeckSource("bgg-blog", "BoardGameGeek", "https://boardgamegeek.com/rss/blog/1", "board games tabletop"),
                DeckSource("rps", "Rock Paper Shotgun", "https://www.rockpapershotgun.com/feed", "indie games pc"),
                DeckSource("eurogamer", "Eurogamer", "https://www.eurogamer.net/feed", "gaming news reviews"),
                DeckSource("polygon", "Polygon", "https://www.polygon.com/rss/index.xml", "games culture"),
                DeckSource("kotaku", "Kotaku", "https://kotaku.com/rss", "games news")
            )
        ),
        Deck(
            id = "top-news",
            title = "Top News",
            kind = DeckKind.RSS,
            category = "News",
            sources = mutableListOf(
                DeckSource("npr", "NPR News", "https://feeds.npr.org/1001/rss.xml", "news us world"),
                DeckSource("bbc", "BBC World", "https://feeds.bbci.co.uk/news/world/rss.xml", "news world"),
                DeckSource("guardian-world", "The Guardian", "https://www.theguardian.com/world/rss", "news world"),
                DeckSource("pbs", "PBS NewsHour", "https://www.pbs.org/newshour/feeds/rss/headlines", "news headlines")
            )
        ),
        Deck(
            id = "tech-maker",
            title = "Tech & Maker",
            kind = DeckKind.RSS,
            category = "Tech",
            sources = mutableListOf(
                DeckSource("hn", "Hacker News", "https://hnrss.org/frontpage", "tech startups code"),
                DeckSource("ars", "Ars Technica", "https://feeds.arstechnica.com/arstechnica/index", "tech science"),
                DeckSource("verge", "The Verge", "https://www.theverge.com/rss/index.xml", "tech gadgets"),
                DeckSource("lobsters", "Lobsters", "https://lobste.rs/rss", "programming systems")
            )
        ),
        Deck(
            id = "science",
            title = "Science & Curiosity",
            kind = DeckKind.RSS,
            category = "Science",
            sources = mutableListOf(
                DeckSource("nasa", "NASA News", "https://www.nasa.gov/rss/dyn/breaking_news.rss", "space science"),
                DeckSource("quanta", "Quanta Magazine", "https://www.quantamagazine.org/feed/", "math physics biology"),
                DeckSource("sciencedaily", "ScienceDaily", "https://www.sciencedaily.com/rss/all.xml", "research science")
            )
        ),
        Deck(
            id = "webcomics",
            title = "Webcomics",
            kind = DeckKind.RSS,
            category = "Comics",
            sources = mutableListOf(
                DeckSource("xkcd", "xkcd", "https://xkcd.com/rss.xml", "comic humor science"),
                DeckSource("smbc", "SMBC", "https://www.smbc-comics.com/comic/rss", "comic humor nerd")
            )
        )
    )
}
