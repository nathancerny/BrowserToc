import Foundation
import SwiftUI

@MainActor
final class DeckStore: ObservableObject {
    @Published var decks: [Deck] = []
    @Published var activeDeckId: String = ""
    @Published var doneIds: Set<String> = []
    @Published var bookmarks: [SavedEntry] = []
    @Published var history: [SavedEntry] = []
    @Published var streak: Int = 0
    @Published var settings: BrowserSettings = BrowserSettings()

    private let defaults = UserDefaults.standard
    private let kDecks = "bt_decks_v1"
    private let kActive = "bt_active_deck"
    private let kDone = "bt_done_ids"
    private let kBookmarks = "bt_bookmarks"
    private let kHistory = "bt_history"
    private let kStreak = "bt_streak"
    private let kSettings = "bt_settings_v1"
    private let kDate = "bt_last_date"

    init() { load() }

    var activeDeck: Deck {
        decks.first(where: { $0.id == activeDeckId }) ?? decks.first ?? StarterDecks.defaults[0]
    }

    private func todayKey() -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: Date())
    }

    private func load() {
        if let d = defaults.data(forKey: kDecks),
           let dec = try? JSONDecoder().decode([Deck].self, from: d), !dec.isEmpty {
            decks = dec
        } else {
            decks = StarterDecks.defaults
        }
        activeDeckId = defaults.string(forKey: kActive) ?? decks.first?.id ?? ""
        if !decks.contains(where: { $0.id == activeDeckId }) { activeDeckId = decks.first?.id ?? "" }
        streak = max(0, defaults.integer(forKey: kStreak))
        doneIds = Set(defaults.stringArray(forKey: kDone) ?? [])
        if let d = defaults.data(forKey: kBookmarks), let dec = try? JSONDecoder().decode([SavedEntry].self, from: d) { bookmarks = dec }
        if let d = defaults.data(forKey: kHistory), let dec = try? JSONDecoder().decode([SavedEntry].self, from: d) { history = dec }
        if let d = defaults.data(forKey: kSettings), let dec = try? JSONDecoder().decode(BrowserSettings.self, from: d) { settings = dec }

        let today = todayKey()
        if let last = defaults.string(forKey: kDate), last != today {
            doneIds.removeAll()
            defaults.set([], forKey: kDone)
            defaults.set(today, forKey: kDate)
        } else if defaults.string(forKey: kDate) == nil {
            defaults.set(today, forKey: kDate)
        }
    }

    func saveDecks() {
        if let d = try? JSONEncoder().encode(decks) { defaults.set(d, forKey: kDecks) }
        defaults.set(activeDeckId, forKey: kActive)
    }

    func saveSettings() {
        if let d = try? JSONEncoder().encode(settings) { defaults.set(d, forKey: kSettings) }
    }

    func setActiveDeck(_ id: String) {
        if decks.contains(where: { $0.id == id }) {
            activeDeckId = id
            defaults.set(id, forKey: kActive)
        }
    }

    func isDone(_ id: String) -> Bool { doneIds.contains(id) }

    @discardableResult
    func toggleDone(_ id: String) -> Bool {
        let nowDone: Bool
        if doneIds.contains(id) {
            doneIds.remove(id)
            if streak > 0 { streak -= 1 }
            nowDone = false
        } else {
            doneIds.insert(id)
            streak += 1
            nowDone = true
        }
        defaults.set(Array(doneIds), forKey: kDone)
        defaults.set(streak, forKey: kStreak)
        defaults.set(todayKey(), forKey: kDate)
        return nowDone
    }

    func isBookmarked(_ url: String) -> Bool { bookmarks.contains(where: { $0.url == url }) }

    @discardableResult
    func toggleBookmark(title: String, url: String, source: String) -> Bool {
        let added: Bool
        if let idx = bookmarks.firstIndex(where: { $0.url == url }) {
            bookmarks.remove(at: idx)
            added = false
        } else {
            bookmarks.insert(SavedEntry(title: title, url: url, source: source, savedAtMs: Date().timeIntervalSince1970 * 1000), at: 0)
            if bookmarks.count > 150 { bookmarks = Array(bookmarks.prefix(150)) }
            added = true
        }
        if let d = try? JSONEncoder().encode(bookmarks) { defaults.set(d, forKey: kBookmarks) }
        return added
    }

    func recordHistory(title: String, url: String, source: String) {
        guard !url.isEmpty else { return }
        history.removeAll { $0.url == url }
        history.insert(SavedEntry(title: title.isEmpty ? url : title, url: url, source: source, savedAtMs: Date().timeIntervalSince1970 * 1000), at: 0)
        if history.count > 100 { history = Array(history.prefix(100)) }
        if let d = try? JSONEncoder().encode(history) { defaults.set(d, forKey: kHistory) }
    }

    @discardableResult
    func addSource(deckId: String, title: String, rawUrl: String) -> DeckSource? {
        guard let idx = decks.firstIndex(where: { $0.id == deckId }),
              let clean = Self.normalizeUrl(rawUrl) else { return nil }
        let sTitle = title.trimmingCharacters(in: .whitespacesAndNewlines)
        let src = DeckSource(
            id: "src-\(Int(Date().timeIntervalSince1970 * 1000))",
            title: sTitle.isEmpty ? (SiteAccounts.extractHost(clean) ?? "Source") : sTitle,
            url: clean
        )
        decks[idx].sources.append(src)
        saveDecks()
        return src
    }

    func removeSource(deckId: String, sourceId: String) {
        guard let idx = decks.firstIndex(where: { $0.id == deckId }) else { return }
        decks[idx].sources.removeAll { $0.id == sourceId }
        saveDecks()
    }

    func createDeck(title: String, kind: DeckKind) -> Deck {
        let d = Deck(
            id: "deck-\(Int(Date().timeIntervalSince1970 * 1000))",
            title: title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "My Deck" : title.trimmingCharacters(in: .whitespacesAndNewlines),
            kind: kind,
            category: "Custom",
            sources: []
        )
        decks.append(d)
        activeDeckId = d.id
        saveDecks()
        return d
    }

    func removeDeck(_ id: String) -> Bool {
        guard decks.count > 1 else { return false }
        decks.removeAll { $0.id == id }
        if activeDeckId == id { activeDeckId = decks.first?.id ?? "" }
        saveDecks()
        return true
    }

    func exportDeckJson(_ deck: Deck) -> String {
        let dict: [String: Any] = [
            "schema": "browsertoc-deck-v1",
            "id": deck.id,
            "title": deck.title,
            "kind": deck.kind.rawValue,
            "category": deck.category,
            "items": deck.sources.map { ["title": $0.title, "url": $0.url, "tags": $0.tags] }
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: dict, options: [.prettyPrinted]),
              let str = String(data: data, encoding: .utf8) else { return "{}" }
        return str
    }

    func importDeckJson(_ raw: String) -> Deck? {
        guard let data = raw.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let title = obj["title"] as? String, !title.isEmpty,
              let items = obj["items"] as? [[String: Any]] else { return nil }
        let kind = DeckKind(rawValue: (obj["kind"] as? String ?? "web").lowercased()) ?? .web
        var sources: [DeckSource] = []
        for (i, it) in items.enumerated() {
            if let uRaw = it["url"] as? String, let u = Self.normalizeUrl(uRaw) {
                let t = (it["title"] as? String) ?? u
                let tags = (it["tags"] as? String) ?? ""
                sources.append(DeckSource(id: "imp-\(i)-\(Int(Date().timeIntervalSince1970))", title: t, url: u, tags: tags))
            }
        }
        guard !sources.isEmpty else { return nil }
        let d = Deck(id: "deck-\(Int(Date().timeIntervalSince1970 * 1000))", title: title, kind: kind, category: (obj["category"] as? String) ?? "Imported", sources: sources)
        decks.append(d)
        activeDeckId = d.id
        saveDecks()
        return d
    }

    func importOpml(_ xml: String) -> Deck? {
        guard let data = xml.data(using: .utf8) else { return nil }
        let parser = OPMLParser()
        let sources = parser.parse(data: data)
        guard !sources.isEmpty else { return nil }
        let d = Deck(id: "opml-\(Int(Date().timeIntervalSince1970 * 1000))", title: "Imported OPML", kind: .rss, category: "RSS", sources: sources)
        decks.append(d)
        activeDeckId = d.id
        saveDecks()
        return d
    }

    func restoreDefaults() {
        decks = StarterDecks.defaults
        activeDeckId = decks.first?.id ?? ""
        saveDecks()
    }

    nonisolated static func normalizeUrl(_ raw: String) -> String? {
        var c = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !c.isEmpty else { return nil }
        if !c.lowercased().hasPrefix("http://") && !c.lowercased().hasPrefix("https://") { c = "https://\(c)" }
        if c.lowercased().hasPrefix("http://") { c = "https://" + String(c.dropFirst(7)) }
        guard let u = URL(string: c), let h = u.host, h.contains(".") else { return nil }
        return u.absoluteString
    }
}

private final class OPMLParser: NSObject, XMLParserDelegate {
    var sources: [DeckSource] = []
    func parse(data: Data) -> [DeckSource] {
        let p = XMLParser(data: data); p.delegate = self; p.parse()
        return sources
    }
    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?, attributes: [String: String] = [:]) {
        if elementName.lowercased() == "outline", let xmlUrl = attributes["xmlUrl"], let clean = DeckStore.normalizeUrl(xmlUrl) {
            let title = attributes["title"] ?? attributes["text"] ?? clean
            sources.append(DeckSource(id: "opml-\(sources.count)-\(Int(Date().timeIntervalSince1970))", title: title, url: clean))
        }
    }
}
