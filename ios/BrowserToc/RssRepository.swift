import Foundation

actor RssRepository {
    private let cacheDir: URL

    init() {
        let base = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first!
        cacheDir = base.appendingPathComponent("rss_decks", isDirectory: true)
        try? FileManager.default.createDirectory(at: cacheDir, withIntermediateDirectories: true)
    }

    func loadCached(deckId: String) -> [FeedArticle] {
        let url = cacheDir.appendingPathComponent("\(deckId).json")
        guard let data = try? Data(contentsOf: url),
              let items = try? JSONDecoder().decode([FeedArticle].self, from: data) else {
            return []
        }
        return items
    }

    func fetchDeck(_ deck: Deck) async -> [FeedArticle] {
        var collected: [FeedArticle] = []
        var seen: Set<String> = []

        await withTaskGroup(of: [FeedArticle].self) { group in
            for src in deck.sources {
                group.addTask {
                    await self.fetchSingleSource(src)
                }
            }
            for await batch in group {
                for item in batch {
                    let key = item.link.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
                    if !key.isEmpty && seen.insert(key).inserted {
                        collected.append(item)
                    }
                }
            }
        }

        let sorted = collected.sorted { $0.publishedAtMs > $1.publishedAtMs }
        let final = Array(sorted.prefix(80))
        if !final.isEmpty {
            saveCache(deckId: deck.id, items: final)
            return final
        }
        return loadCached(deckId: deck.id)
    }

    private func fetchSingleSource(_ src: DeckSource) async -> [FeedArticle] {
        guard let url = URL(string: src.url) else { return [] }
        var req = URLRequest(url: url, timeoutInterval: 9)
        req.setValue("BrowserToc/1.0 (iOS RSS Reader)", forHTTPHeaderField: "User-Agent")
        guard let (data, resp) = try? await URLSession.shared.data(for: req),
              let http = resp as? HTTPURLResponse,
              (200...299).contains(http.statusCode) else {
            return []
        }
        if let str = String(data: data, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines),
           str.hasPrefix("{") {
            return parseJsonFeed(sourceTitle: src.title, data: data)
        }
        let parser = FeedXMLParser(sourceTitle: src.title)
        return parser.parse(data: data)
    }

    private func saveCache(deckId: String, items: [FeedArticle]) {
        let url = cacheDir.appendingPathComponent("\(deckId).json")
        if let data = try? JSONEncoder().encode(items) {
            try? data.write(to: url)
        }
    }

    private func parseJsonFeed(sourceTitle: String, data: Data) -> [FeedArticle] {
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let items = root["items"] as? [[String: Any]] else { return [] }
        var out: [FeedArticle] = []
        for obj in items.prefix(20) {
            let title = (obj["title"] as? String) ?? ""
            let link = (obj["url"] as? String) ?? (obj["external_url"] as? String) ?? ""
            guard !title.isEmpty, !link.isEmpty else { continue }
            let raw = (obj["content_html"] as? String) ?? (obj["content_text"] as? String) ?? (obj["summary"] as? String) ?? ""
            let plain = FeedXMLParser.stripHtml(raw)
            let img = (obj["image"] as? String) ?? FeedXMLParser.extractFirstImg(raw)
            let dateStr = (obj["date_published"] as? String) ?? (obj["date_modified"] as? String) ?? ""
            out.append(FeedArticle(
                id: link,
                sourceTitle: sourceTitle,
                title: FeedXMLParser.stripHtml(title),
                link: link,
                summary: String(plain.prefix(3400)),
                imageUrl: img.isEmpty ? nil : img,
                publishedAtMs: FeedXMLParser.parseDateMs(dateStr),
                readMinutes: FeedXMLParser.readMinutes(plain)
            ))
        }
        return out
    }
}

final class FeedXMLParser: NSObject, XMLParserDelegate {
    private let sourceTitle: String
    private var results: [FeedArticle] = []
    private var inItem = false
    private var currentTag = ""
    private var title = ""
    private var link = ""
    private var desc = ""
    private var content = ""
    private var dateStr = ""
    private var imageUrl = ""

    init(sourceTitle: String) { self.sourceTitle = sourceTitle }

    func parse(data: Data) -> [FeedArticle] {
        let p = XMLParser(data: data)
        p.delegate = self
        p.parse()
        return results
    }

    func parser(_ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?, qualifiedName qName: String?, attributes: [String: String] = [:]) {
        guard results.count < 20 else { return }
        let name = elementName.lowercased()
        currentTag = name
        if name == "item" || name == "entry" {
            inItem = true
            title = ""; link = ""; desc = ""; content = ""; dateStr = ""; imageUrl = ""
        } else if inItem {
            if name == "link", let href = attributes["href"], !href.isEmpty {
                let rel = attributes["rel"] ?? "alternate"
                if rel == "alternate" { link = href }
            } else if name == "enclosure" || name == "media:content" || name == "media:thumbnail" {
                let type = attributes["type"] ?? ""
                let u = attributes["url"] ?? ""
                if u.hasPrefix("http") && (name != "enclosure" || type.hasPrefix("image") || type.isEmpty) && imageUrl.isEmpty {
                    imageUrl = u
                }
            }
        }
    }

    func parser(_ parser: XMLParser, foundCharacters string: String) {
        guard inItem else { return }
        switch currentTag {
        case "title": title += string
        case "link": if link.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { link += string }
        case "description", "summary": desc += string
        case "content:encoded", "content": content += string
        case "pubdate", "published", "updated", "dc:date": dateStr += string
        default: break
        }
    }

    func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName qName: String?) {
        let name = elementName.lowercased()
        if (name == "item" || name == "entry") && inItem {
            let cleanLink = link.trimmingCharacters(in: .whitespacesAndNewlines)
            let cleanTitle = Self.stripHtml(title)
            let raw = content.isEmpty ? desc : content
            let plain = Self.stripHtml(raw)
            if !cleanTitle.isEmpty && cleanLink.hasPrefix("http") {
                let img = imageUrl.isEmpty ? Self.extractFirstImg(raw) : imageUrl
                results.append(FeedArticle(
                    id: cleanLink,
                    sourceTitle: sourceTitle,
                    title: cleanTitle,
                    link: cleanLink,
                    summary: String(plain.prefix(3400)),
                    imageUrl: img.isEmpty ? nil : img,
                    publishedAtMs: Self.parseDateMs(dateStr.trimmingCharacters(in: .whitespacesAndNewlines)),
                    readMinutes: Self.readMinutes(plain)
                ))
            }
            inItem = false
        }
        currentTag = ""
    }

    static func stripHtml(_ raw: String) -> String {
        guard !raw.isEmpty else { return "" }
        var s = raw
        s = s.replacingOccurrences(of: "(?is)<(script|style)[^>]*>.*?</\\1>", with: " ", options: .regularExpression)
        s = s.replacingOccurrences(of: "(?i)<br\\s*/?>", with: "\n", options: .regularExpression)
        s = s.replacingOccurrences(of: "(?i)</p>", with: "\n\n", options: .regularExpression)
        s = s.replacingOccurrences(of: "<[^>]+>", with: " ", options: .regularExpression)
        let entities = [
            "&amp;": "&", "&lt;": "<", "&gt;": ">", "&quot;": "\"",
            "&#39;": "'", "&apos;": "'", "&nbsp;": " ", "&mdash;": "—", "&ndash;": "–"
        ]
        for (k, v) in entities { s = s.replacingOccurrences(of: k, with: v) }
        s = s.replacingOccurrences(of: "[ \\t]+", with: " ", options: .regularExpression)
        s = s.replacingOccurrences(of: "\\n{3,}", with: "\n\n", options: .regularExpression)
        return s.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    static func extractFirstImg(_ html: String) -> String {
        guard let re = try? NSRegularExpression(pattern: "(?i)<img[^>]+src=[\"']([^\"']+)[\"']"),
              let m = re.firstMatch(in: html, range: NSRange(html.startIndex..., in: html)),
              let r = Range(m.range(at: 1), in: html) else { return "" }
        let u = String(html[r])
        return u.hasPrefix("http") ? u : ""
    }

    static func readMinutes(_ text: String) -> Int {
        let count = text.split(whereSeparator: { $0.isWhitespace }).count
        return max(1, count / 210)
    }

    static func parseDateMs(_ raw: String) -> Double {
        guard !raw.isEmpty else { return 0 }
        let iso = ISO8601DateFormatter()
        if let d = iso.date(from: raw) { return d.timeIntervalSince1970 * 1000 }
        let fmts = ["EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "yyyy-MM-dd HH:mm:ss"]
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        for f in fmts {
            df.dateFormat = f
            if let d = df.date(from: raw) { return d.timeIntervalSince1970 * 1000 }
        }
        return 0
    }
}
