package com.browsertoc.app.data

import android.content.Context
import android.text.Html
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

/**
 * Lightweight native RSS 2.0 / Atom / JSON Feed fetcher + offline cache.
 * Zero third-party libraries required.
 */
class RssRepository(private val context: Context) {

    private val cacheDir = File(context.cacheDir, "rss_decks").apply { mkdirs() }

    fun loadCached(deckId: String): List<FeedArticle> {
        val f = File(cacheDir, "$deckId.json")
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        FeedArticle(
                            id = o.optString("id"),
                            sourceTitle = o.optString("sourceTitle"),
                            title = o.optString("title"),
                            link = o.optString("link"),
                            summary = o.optString("summary"),
                            contentHtml = o.optString("contentHtml"),
                            imageUrl = o.optString("imageUrl").ifBlank { null },
                            publishedAtMs = o.optLong("publishedAtMs", 0L),
                            readMinutes = o.optInt("readMinutes", 1)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun fetchDeck(deck: Deck): List<FeedArticle> {
        val all = mutableListOf<FeedArticle>()
        val seenLinks = HashSet<String>()

        for (src in deck.sources) {
            val parsed = try {
                val body = httpGet(src.url)
                if (body != null) parseFeed(src.title, body) else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            for (item in parsed) {
                val normKey = item.link.trim().lowercase()
                if (normKey.isNotEmpty() && seenLinks.add(normKey)) {
                    all.add(item)
                }
            }
        }

        val sorted = all
            .sortedByDescending { it.publishedAtMs }
            .take(80)

        if (sorted.isNotEmpty()) {
            saveCache(deck.id, sorted)
            return sorted
        }
        return loadCached(deck.id)
    }

    private fun saveCache(deckId: String, items: List<FeedArticle>) {
        try {
            val arr = JSONArray()
            items.forEach { a ->
                arr.put(
                    JSONObject().apply {
                        put("id", a.id)
                        put("sourceTitle", a.sourceTitle)
                        put("title", a.title)
                        put("link", a.link)
                        put("summary", a.summary)
                        put("contentHtml", a.contentHtml)
                        put("imageUrl", a.imageUrl ?: "")
                        put("publishedAtMs", a.publishedAtMs)
                        put("readMinutes", a.readMinutes)
                    }
                )
            }
            File(cacheDir, "$deckId.json").writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    private fun httpGet(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = true
            connectTimeout = 8000
            readTimeout = 9000
            setRequestProperty("User-Agent", "BrowserToc/1.0 (Android RSS Reader)")
            setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/json, text/xml;q=0.9, */*;q=0.8")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else null
        } finally {
            conn.disconnect()
        }
    }

    private fun parseFeed(sourceTitle: String, raw: String): List<FeedArticle> {
        val trimmed = raw.trimStart()
        if (trimmed.startsWith("{")) {
            return parseJsonFeed(sourceTitle, trimmed)
        }
        return parseXmlFeed(sourceTitle, trimmed)
    }

    private fun parseJsonFeed(sourceTitle: String, raw: String): List<FeedArticle> {
        return try {
            val root = JSONObject(raw)
            val items = root.optJSONArray("items") ?: return emptyList()
            buildList {
                for (i in 0 until minOf(items.length(), 20)) {
                    val o = items.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    val link = o.optString("url").ifBlank { o.optString("external_url") }.trim()
                    if (title.isEmpty() || link.isEmpty()) continue
                    val html = o.optString("content_html").ifBlank { o.optString("content_text") }.ifBlank { o.optString("summary") }
                    val plain = htmlToPlain(html)
                    val img = o.optString("image").ifBlank { extractFirstImg(html) }
                    val dateMs = parseDateMs(o.optString("date_published").ifBlank { o.optString("date_modified") })
                    add(
                        FeedArticle(
                            id = link,
                            sourceTitle = sourceTitle,
                            title = htmlToPlain(title),
                            link = link,
                            summary = plain.take(2800),
                            contentHtml = html,
                            imageUrl = img.ifBlank { null },
                            publishedAtMs = dateMs,
                            readMinutes = estimateReadMinutes(plain)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseXmlFeed(sourceTitle: String, xml: String): List<FeedArticle> {
        val results = mutableListOf<FeedArticle>()
        try {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xml))

            var inItem = false
            var title = ""
            var link = ""
            var desc = ""
            var content = ""
            var dateStr = ""
            var imageUrl = ""
            var currentTag = ""

            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && results.size < 20) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name.lowercase()
                        currentTag = name
                        if (name == "item" || name == "entry") {
                            inItem = true
                            title = ""; link = ""; desc = ""; content = ""; dateStr = ""; imageUrl = ""
                        } else if (inItem) {
                            if (name == "link") {
                                val href = parser.getAttributeValue(null, "href")
                                val rel = parser.getAttributeValue(null, "rel")
                                if (!href.isNullOrBlank() && (rel.isNullOrBlank() || rel == "alternate")) {
                                    link = href
                                }
                            } else if (name == "enclosure" || name == "media:content" || name == "media:thumbnail") {
                                val type = parser.getAttributeValue(null, "type") ?: ""
                                val u = parser.getAttributeValue(null, "url") ?: ""
                                if (u.startsWith("http") && (name != "enclosure" || type.startsWith("image") || type.isEmpty())) {
                                    if (imageUrl.isEmpty()) imageUrl = u
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inItem) {
                            val t = parser.text ?: ""
                            when (currentTag) {
                                "title" -> title += t
                                "link" -> if (link.isBlank()) link += t
                                "description", "summary" -> desc += t
                                "content:encoded", "content" -> content += t
                                "pubdate", "published", "updated", "dc:date" -> dateStr += t
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val name = parser.name.lowercase()
                        if ((name == "item" || name == "entry") && inItem) {
                            val cleanLink = link.trim()
                            val cleanTitle = htmlToPlain(title).trim()
                            val rawHtml = content.ifBlank { desc }
                            val plain = htmlToPlain(rawHtml)
                            if (cleanTitle.isNotEmpty() && cleanLink.startsWith("http")) {
                                val finalImg = imageUrl.ifBlank { extractFirstImg(rawHtml) }
                                results.add(
                                    FeedArticle(
                                        id = cleanLink,
                                        sourceTitle = sourceTitle,
                                        title = cleanTitle,
                                        link = cleanLink,
                                        summary = plain.take(3600),
                                        contentHtml = rawHtml,
                                        imageUrl = finalImg.ifBlank { null },
                                        publishedAtMs = parseDateMs(dateStr.trim()),
                                        readMinutes = estimateReadMinutes(plain)
                                    )
                                )
                            }
                            inItem = false
                        }
                        currentTag = ""
                    }
                }
                event = parser.next()
            }
        } catch (_: Exception) {
        }
        return results
    }

    private fun htmlToPlain(html: String): String {
        if (html.isBlank()) return ""
        val noScripts = html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
        val decoded = Html.fromHtml(noScripts, Html.FROM_HTML_MODE_COMPACT).toString()
        return decoded
            .replace("\uFFFC", "")
            .replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun extractFirstImg(html: String): String {
        val m = Regex("(?i)<img[^>]+src=[\"']([^\"']+)[\"']").find(html) ?: return ""
        val url = m.groupValues.getOrNull(1).orEmpty()
        return if (url.startsWith("https://") || url.startsWith("http://")) url else ""
    }

    private fun estimateReadMinutes(text: String): Int {
        val words = text.split(Regex("\\s+")).count { it.isNotBlank() }
        return max(1, (words / 210))
    }

    private fun parseDateMs(raw: String): Long {
        if (raw.isBlank()) return 0L
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (p in patterns) {
            try {
                val fmt = SimpleDateFormat(p, Locale.US)
                if (p.endsWith("'Z'")) fmt.timeZone = TimeZone.getTimeZone("UTC")
                val d = fmt.parse(raw)
                if (d != null) return d.time
            } catch (_: Exception) {
            }
        }
        return 0L
    }
}
