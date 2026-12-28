import Foundation
import WebKit

enum DeckKind: String, Codable, CaseIterable {
    case rss
    case games
    case web

    var badge: String {
        switch self {
        case .rss: return "R"
        case .games: return "G"
        case .web: return "W"
        }
    }

    var label: String {
        switch self {
        case .rss: return "RSS Reader"
        case .games: return "Web Games"
        case .web: return "Web Deck"
        }
    }
}

enum ControlsSide: String, Codable, CaseIterable { case right, left }

enum ControlsMode: String, Codable, CaseIterable {
    case bubble, sideRail, gesturesOnly
    var displayName: String {
        switch self {
        case .bubble: return "Bubble"
        case .sideRail: return "Side Rail"
        case .gesturesOnly: return "Gestures"
        }
    }
}

enum ReaderTheme: String, Codable, CaseIterable {
    case dark, light, sepia
    var displayName: String { rawValue.capitalized }
}

enum ReaderFontSize: String, Codable, CaseIterable {
    case small, medium, large
}

struct DeckSource: Identifiable, Codable, Equatable {
    var id: String
    var title: String
    var url: String
    var tags: String = ""
}

struct Deck: Identifiable, Codable, Equatable {
    var id: String
    var title: String
    var kind: DeckKind
    var category: String
    var sources: [DeckSource]
}

struct FeedArticle: Identifiable, Codable, Equatable {
    var id: String
    var sourceTitle: String
    var title: String
    var link: String
    var summary: String
    var imageUrl: String?
    var publishedAtMs: Double
    var readMinutes: Int
}

struct SavedEntry: Identifiable, Codable, Equatable {
    var id: String { url }
    var title: String
    var url: String
    var source: String
    var savedAtMs: Double
}

struct BrowserSettings: Codable, Equatable {
    var controlsMode: ControlsMode = .bubble
    var controlsSide: ControlsSide = .right
    var autoCollapseControls: Bool = true
    var swipeDownForNext: Bool = true
    var twoFingerSwipe: Bool = true
    var readerTheme: ReaderTheme = .dark
    var readerFontSize: ReaderFontSize = .medium
    var skipReadItems: Bool = false
    var hapticsEnabled: Bool = true
    var preloadNext: Bool = true
    var desktopUserAgent: Bool = false
    var bubbleRightEdge: Bool = true
    var bubbleYFraction: Double = 0.24
    var showHintSeen: Bool = false
}

enum StarterDecks {
    static let defaults: [Deck] = [
        Deck(
            id: "games-rss",
            title: "Games & Puzzles Feed",
            kind: .rss,
            category: "Games",
            sources: [
                DeckSource(id: "puzzling-se", title: "Puzzling SE", url: "https://puzzling.stackexchange.com/feeds", tags: "puzzles riddles logic"),
                DeckSource(id: "futility-closet", title: "Futility Closet", url: "https://www.futilitycloset.com/feed/", tags: "lateral puzzles trivia"),
                DeckSource(id: "lichess-blog", title: "Lichess", url: "https://lichess.org/blog.atom", tags: "chess puzzles strategy"),
                DeckSource(id: "bgg-blog", title: "BoardGameGeek", url: "https://boardgamegeek.com/rss/blog/1", tags: "board games"),
                DeckSource(id: "rps", title: "Rock Paper Shotgun", url: "https://www.rockpapershotgun.com/feed", tags: "indie games"),
                DeckSource(id: "eurogamer", title: "Eurogamer", url: "https://www.eurogamer.net/feed", tags: "gaming news"),
                DeckSource(id: "polygon", title: "Polygon", url: "https://www.polygon.com/rss/index.xml", tags: "games culture"),
                DeckSource(id: "kotaku", title: "Kotaku", url: "https://kotaku.com/rss", tags: "games news")
            ]
        ),
        Deck(
            id: "classic-web-games",
            title: "Classic Web Games",
            kind: .games,
            category: "Play",
            sources: [
                DeckSource(id: "g-2048", title: "2048", url: "https://play2048.co/", tags: "math tile"),
                DeckSource(id: "g-minesweeper", title: "Minesweeper", url: "https://minesweeperonline.com/", tags: "logic grid"),
                DeckSource(id: "g-nonograms", title: "Nonograms", url: "https://www.puzzle-nonograms.com/", tags: "picross logic"),
                DeckSource(id: "g-starbattle", title: "Star Battle", url: "https://www.puzzle-star-battle.com/", tags: "logic grid"),
                DeckSource(id: "g-slitherlink", title: "Slitherlink", url: "https://www.puzzle-loop.com/", tags: "loop logic"),
                DeckSource(id: "g-sudoku", title: "Daily Sudoku", url: "https://www.puzzle-sudoku.com/", tags: "numbers logic"),
                DeckSource(id: "g-guardian-quick", title: "Quick Crossword", url: "https://www.theguardian.com/crosswords/series/quick", tags: "crossword")
            ]
        ),
        Deck(
            id: "top-news",
            title: "Top News",
            kind: .rss,
            category: "News",
            sources: [
                DeckSource(id: "npr", title: "NPR News", url: "https://feeds.npr.org/1001/rss.xml"),
                DeckSource(id: "bbc", title: "BBC World", url: "https://feeds.bbci.co.uk/news/world/rss.xml"),
                DeckSource(id: "guardian-world", title: "The Guardian", url: "https://www.theguardian.com/world/rss"),
                DeckSource(id: "pbs", title: "PBS NewsHour", url: "https://www.pbs.org/newshour/feeds/rss/headlines")
            ]
        ),
        Deck(
            id: "tech-maker",
            title: "Tech & Maker",
            kind: .rss,
            category: "Tech",
            sources: [
                DeckSource(id: "hn", title: "Hacker News", url: "https://hnrss.org/frontpage"),
                DeckSource(id: "ars", title: "Ars Technica", url: "https://feeds.arstechnica.com/arstechnica/index"),
                DeckSource(id: "verge", title: "The Verge", url: "https://www.theverge.com/rss/index.xml"),
                DeckSource(id: "lobsters", title: "Lobsters", url: "https://lobste.rs/rss")
            ]
        ),
        Deck(
            id: "science",
            title: "Science & Curiosity",
            kind: .rss,
            category: "Science",
            sources: [
                DeckSource(id: "nasa", title: "NASA News", url: "https://www.nasa.gov/rss/dyn/breaking_news.rss"),
                DeckSource(id: "quanta", title: "Quanta Magazine", url: "https://www.quantamagazine.org/feed/"),
                DeckSource(id: "sciencedaily", title: "ScienceDaily", url: "https://www.sciencedaily.com/rss/all.xml")
            ]
        ),
        Deck(
            id: "webcomics",
            title: "Webcomics",
            kind: .rss,
            category: "Comics",
            sources: [
                DeckSource(id: "xkcd", title: "xkcd", url: "https://xkcd.com/rss.xml"),
                DeckSource(id: "smbc", title: "SMBC", url: "https://www.smbc-comics.com/comic/rss")
            ]
        )
    ]
}

struct SiteAccount: Identifiable {
    var id: String { domain }
    let name: String
    let domain: String
    let loginUrl: String
    let hasCookies: Bool
}

enum SiteAccounts {
    static func extractHost(_ urlString: String) -> String? {
        guard let host = URL(string: urlString)?.host?.lowercased() else { return nil }
        return host.hasPrefix("www.") ? String(host.dropFirst(4)) : host
    }

    static func matchesDomain(_ urlString: String, domain: String) -> Bool {
        guard let h = extractHost(urlString) else { return false }
        let t = domain.lowercased().replacingOccurrences(of: "www.", with: "")
        return h == t || h.hasSuffix(".\(t)")
    }

    @MainActor
    static func loadAccounts(decks: [Deck]) async -> [SiteAccount] {
        let cookies = await fetchAllCookies()
        var seen: Set<String> = []
        var out: [SiteAccount] = []
        for deck in decks where deck.kind != .rss {
            for src in deck.sources {
                guard let host = extractHost(src.url), seen.insert(host).inserted else { continue }
                let has = cookies.contains {
                    let cd = $0.domain.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: "."))
                    return cd == host || cd.hasSuffix(".\(host)")
                }
                out.append(SiteAccount(name: src.title, domain: host, loginUrl: src.url, hasCookies: has))
            }
        }
        return out
    }

    @MainActor
    static func clearCookies(for domain: String) async {
        let store = WKWebsiteDataStore.default().httpCookieStore
        let cookies = await fetchAllCookies()
        let target = domain.lowercased()
        for c in cookies {
            let cd = c.domain.lowercased().trimmingCharacters(in: CharacterSet(charactersIn: "."))
            if cd == target || cd.hasSuffix(".\(target)") {
                await withCheckedContinuation { cont in store.delete(c) { cont.resume() } }
            }
        }
    }

    @MainActor
    private static func fetchAllCookies() async -> [HTTPCookie] {
        await withCheckedContinuation { cont in
            WKWebsiteDataStore.default().httpCookieStore.getAllCookies { cont.resume(returning: $0) }
        }
    }
}
