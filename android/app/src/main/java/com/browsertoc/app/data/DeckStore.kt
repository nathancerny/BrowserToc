package com.browsertoc.app.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DeckStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var decks: MutableList<Deck> = mutableListOf()
        private set

    var activeDeckId: String = ""
        private set

    var doneIds: MutableSet<String> = mutableSetOf()
        private set

    var bookmarks: MutableList<SavedEntry> = mutableListOf()
        private set

    var history: MutableList<SavedEntry> = mutableListOf()
        private set

    var streak: Int = 0
        private set

    var settings: BrowserSettings = BrowserSettings()
        private set

    init {
        load()
    }

    fun reload() {
        load()
    }

    val activeDeck: Deck
        get() = decks.firstOrNull { it.id == activeDeckId }
            ?: decks.firstOrNull()
            ?: StarterDecks.defaultDecks().first()

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun load() {
        val rawDecks = prefs.getString(KEY_DECKS, null)
        decks = if (rawDecks.isNullOrBlank()) {
            StarterDecks.defaultDecks()
        } else {
            parseDecks(rawDecks).ifEmpty { StarterDecks.defaultDecks() }
        }

        // Auto-migrate any saved single NYT Games hub link into individual swipeable NYT game cards
        var migrated = false
        for (i in decks.indices) {
            val d = decks[i]
            if (d.sources.any { it.url.trimEnd('/').equals("https://www.nytimes.com/games", ignoreCase = true) }) {
                val expanded = d.sources
                    .flatMap { StarterDecks.expandOnboardingSource(it) }
                    .distinctBy { it.url.lowercase() }
                    .toMutableList()
                decks[i] = d.copy(sources = expanded)
                migrated = true
            }
        }
        if (migrated) {
            saveDecks()
        }

        activeDeckId = prefs.getString(KEY_ACTIVE_DECK, decks.firstOrNull()?.id ?: "") ?: ""
        if (decks.none { it.id == activeDeckId }) {
            activeDeckId = decks.firstOrNull()?.id ?: ""
        }

        streak = prefs.getInt(KEY_STREAK, 0).coerceAtLeast(0)
        doneIds = prefs.getStringSet(KEY_DONE_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        bookmarks = parseSaved(prefs.getString(KEY_BOOKMARKS, null))
        history = parseSaved(prefs.getString(KEY_HISTORY, null))

        settings = BrowserSettings(
            controlsMode = runCatching {
                ControlsMode.valueOf(prefs.getString(KEY_CONTROLS_MODE, ControlsMode.BUBBLE.name)!!)
            }.getOrDefault(ControlsMode.BUBBLE),
            controlsSide = runCatching {
                ControlsSide.valueOf(prefs.getString(KEY_CONTROLS_SIDE, ControlsSide.RIGHT.name)!!)
            }.getOrDefault(ControlsSide.RIGHT),
            autoCollapseControls = prefs.getBoolean(KEY_AUTO_COLLAPSE, true),
            swipeDownForNext = prefs.getBoolean(KEY_SWIPE_DOWN_NEXT, true),
            twoFingerSwipe = prefs.getBoolean(KEY_TWO_FINGER, true),
            readerTheme = runCatching {
                ReaderTheme.valueOf(prefs.getString(KEY_READER_THEME, ReaderTheme.DARK.name)!!)
            }.getOrDefault(ReaderTheme.DARK),
            readerFontSize = runCatching {
                ReaderFontSize.valueOf(prefs.getString(KEY_READER_FONT, ReaderFontSize.MEDIUM.name)!!)
            }.getOrDefault(ReaderFontSize.MEDIUM),
            skipReadItems = prefs.getBoolean(KEY_SKIP_READ, false),
            hapticsEnabled = prefs.getBoolean(KEY_HAPTICS, true),
            preloadNext = prefs.getBoolean(KEY_PRELOAD, true),
            desktopUserAgent = prefs.getBoolean(KEY_DESKTOP_UA, false),
            bubbleRightEdge = prefs.getBoolean(KEY_BUBBLE_RIGHT, true),
            bubbleYFraction = prefs.getFloat(KEY_BUBBLE_Y, 0.24f).coerceIn(0.05f, 0.88f),
            showHintSeen = prefs.getBoolean(KEY_HINT_SEEN, false),
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_DONE, false),
            endlessScrolling = prefs.getBoolean(KEY_ENDLESS_SCROLL, true),
            selectedGameIds = prefs.getStringSet(KEY_SELECTED_GAMES, emptySet())?.toSet() ?: emptySet(),
            chessComUsername = prefs.getString(KEY_CHESS_USER, "") ?: "",
            chessComAutoInject = prefs.getBoolean(KEY_CHESS_AUTO, true)
        )

        val today = todayKey()
        val lastDate = prefs.getString(KEY_LAST_DATE, null)
        if (lastDate != null && lastDate != today) {
            doneIds.clear()
            prefs.edit()
                .putStringSet(KEY_DONE_IDS, emptySet())
                .putString(KEY_LAST_DATE, today)
                .apply()
        } else if (lastDate == null) {
            prefs.edit().putString(KEY_LAST_DATE, today).apply()
        }
    }

    fun saveDecks() {
        prefs.edit()
            .putString(KEY_DECKS, serializeDecks(decks))
            .putString(KEY_ACTIVE_DECK, activeDeckId)
            .apply()
    }

    fun setActiveDeck(deckId: String) {
        if (decks.any { it.id == deckId }) {
            activeDeckId = deckId
            prefs.edit().putString(KEY_ACTIVE_DECK, activeDeckId).apply()
        }
    }

    fun isDone(itemId: String): Boolean = doneIds.contains(itemId)

    fun toggleDone(itemId: String): Boolean {
        val nowDone = if (doneIds.contains(itemId)) {
            doneIds.remove(itemId)
            if (streak > 0) streak -= 1
            false
        } else {
            doneIds.add(itemId)
            streak += 1
            true
        }
        prefs.edit()
            .putStringSet(KEY_DONE_IDS, HashSet(doneIds))
            .putInt(KEY_STREAK, streak)
            .putString(KEY_LAST_DATE, todayKey())
            .apply()
        return nowDone
    }

    fun resetToday() {
        doneIds.clear()
        prefs.edit().putStringSet(KEY_DONE_IDS, emptySet()).apply()
    }

    fun isBookmarked(url: String): Boolean = bookmarks.any { it.url == url }

    fun toggleBookmark(title: String, url: String, source: String): Boolean {
        val existing = bookmarks.indexOfFirst { it.url == url }
        val added = if (existing >= 0) {
            bookmarks.removeAt(existing)
            false
        } else {
            bookmarks.add(0, SavedEntry(title, url, source, System.currentTimeMillis()))
            if (bookmarks.size > 150) bookmarks = bookmarks.take(150).toMutableList()
            true
        }
        prefs.edit().putString(KEY_BOOKMARKS, serializeSaved(bookmarks)).apply()
        return added
    }

    fun recordHistory(title: String, url: String, source: String) {
        if (url.isBlank()) return
        history.removeAll { it.url == url }
        history.add(0, SavedEntry(title.ifBlank { url }, url, source, System.currentTimeMillis()))
        if (history.size > 100) history = history.take(100).toMutableList()
        prefs.edit().putString(KEY_HISTORY, serializeSaved(history)).apply()
    }

    fun addSourceToDeck(deckId: String, title: String, rawUrl: String): DeckSource? {
        val deck = decks.firstOrNull { it.id == deckId } ?: return null
        val url = normalizeUrl(rawUrl) ?: return null
        val src = DeckSource(
            id = "src-${System.currentTimeMillis()}",
            title = title.trim().ifBlank { Uri.parse(url).host?.removePrefix("www.") ?: "Source" },
            url = url
        )
        deck.sources.add(src)
        saveDecks()
        return src
    }

    fun removeSource(deckId: String, sourceId: String) {
        val deck = decks.firstOrNull { it.id == deckId } ?: return
        deck.sources.removeAll { it.id == sourceId }
        saveDecks()
    }

    fun createDeck(title: String, kind: DeckKind, category: String = "Custom"): Deck {
        val d = Deck(
            id = "deck-${System.currentTimeMillis()}",
            title = title.trim().ifBlank { "My Deck" },
            kind = kind,
            category = category,
            sources = mutableListOf()
        )
        decks.add(d)
        activeDeckId = d.id
        saveDecks()
        return d
    }

    fun removeDeck(deckId: String): Boolean {
        if (decks.size <= 1) return false
        val removed = decks.removeAll { it.id == deckId }
        if (removed && activeDeckId == deckId) {
            activeDeckId = decks.first().id
        }
        saveDecks()
        return removed
    }

    fun exportDeckJson(deck: Deck): String {
        return JSONObject().apply {
            put("schema", "browsertoc-deck-v1")
            put("id", deck.id)
            put("title", deck.title)
            put("kind", deck.kind.name.lowercase())
            put("category", deck.category)
            put("items", JSONArray().apply {
                deck.sources.forEach { s ->
                    put(
                        JSONObject().apply {
                            put("title", s.title)
                            put("url", s.url)
                            if (s.tags.isNotBlank()) put("tags", s.tags)
                        }
                    )
                }
            })
        }.toString(2)
    }

    fun importDeckJson(rawJson: String): Deck? {
        return try {
            val obj = JSONObject(rawJson.trim())
            val title = obj.optString("title").ifBlank { return null }
            val kindStr = obj.optString("kind", "web").lowercase()
            val kind = when (kindStr) {
                "rss" -> DeckKind.RSS
                "games" -> DeckKind.GAMES
                else -> DeckKind.WEB
            }
            val category = obj.optString("category", "Imported")
            val items = obj.optJSONArray("items") ?: JSONArray()
            val sources = mutableListOf<DeckSource>()
            for (i in 0 until items.length()) {
                val it = items.optJSONObject(i) ?: continue
                val url = normalizeUrl(it.optString("url")) ?: continue
                val sTitle = it.optString("title").ifBlank { url }
                sources.add(DeckSource("imp-$i-${System.currentTimeMillis()}", sTitle, url, it.optString("tags", "")))
            }
            if (sources.isEmpty()) return null
            val deck = Deck("deck-${System.currentTimeMillis()}", title, kind, category, sources)
            decks.add(deck)
            activeDeckId = deck.id
            saveDecks()
            deck
        } catch (_: Exception) {
            null
        }
    }

    fun importOpml(opmlXml: String): Deck? {
        return try {
            val parser = Xml.newPullParser()
            parser.setInput(StringReader(opmlXml))
            val sources = mutableListOf<DeckSource>()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name.equals("outline", ignoreCase = true)) {
                    val xmlUrl = parser.getAttributeValue(null, "xmlUrl")
                    if (!xmlUrl.isNullOrBlank()) {
                        val clean = normalizeUrl(xmlUrl)
                        if (clean != null) {
                            val title = parser.getAttributeValue(null, "title")
                                ?: parser.getAttributeValue(null, "text")
                                ?: clean
                            sources.add(DeckSource("opml-${sources.size}-${System.currentTimeMillis()}", title, clean))
                        }
                    }
                }
                event = parser.next()
            }
            if (sources.isEmpty()) return null
            val deck = Deck("opml-${System.currentTimeMillis()}", "Imported OPML", DeckKind.RSS, "RSS", sources)
            decks.add(deck)
            activeDeckId = deck.id
            saveDecks()
            deck
        } catch (_: Exception) {
            null
        }
    }

    fun restoreDefaults() {
        decks = StarterDecks.defaultDecks()
        activeDeckId = decks.first().id
        saveDecks()
    }

    /**
     * Saves the user's onboarding choices, creating or updating their "My Games" deck
     * with strictly the selected sites and setting it as active.
     */
    fun applyOnboardingSelection(
        selectedSources: List<DeckSource>,
        endlessScrolling: Boolean,
        chessComUsername: String
    ) {
        val selectedIds = selectedSources.map { it.id }.toSet()
        val expanded = selectedSources
            .flatMap { StarterDecks.expandOnboardingSource(it) }
            .distinctBy { it.url.lowercase() }
            .toMutableList()

        val myGamesIdx = decks.indexOfFirst { it.id == MY_GAMES_DECK_ID }
        if (myGamesIdx >= 0) {
            decks[myGamesIdx] = decks[myGamesIdx].copy(
                title = "My Games",
                kind = DeckKind.GAMES,
                category = "Play",
                sources = expanded
            )
        } else {
            decks.add(
                0,
                Deck(
                    id = MY_GAMES_DECK_ID,
                    title = "My Games",
                    kind = DeckKind.GAMES,
                    category = "Play",
                    sources = expanded
                )
            )
        }
        activeDeckId = MY_GAMES_DECK_ID
        saveDecks()

        updateSettings {
            it.copy(
                onboardingCompleted = true,
                endlessScrolling = endlessScrolling,
                selectedGameIds = selectedIds,
                chessComUsername = chessComUsername.trim().removePrefix("@")
            )
        }
    }

    fun updateSettings(transform: (BrowserSettings) -> BrowserSettings) {
        settings = transform(settings)
        prefs.edit()
            .putString(KEY_CONTROLS_MODE, settings.controlsMode.name)
            .putString(KEY_CONTROLS_SIDE, settings.controlsSide.name)
            .putBoolean(KEY_AUTO_COLLAPSE, settings.autoCollapseControls)
            .putBoolean(KEY_SWIPE_DOWN_NEXT, settings.swipeDownForNext)
            .putBoolean(KEY_TWO_FINGER, settings.twoFingerSwipe)
            .putString(KEY_READER_THEME, settings.readerTheme.name)
            .putString(KEY_READER_FONT, settings.readerFontSize.name)
            .putBoolean(KEY_SKIP_READ, settings.skipReadItems)
            .putBoolean(KEY_HAPTICS, settings.hapticsEnabled)
            .putBoolean(KEY_PRELOAD, settings.preloadNext)
            .putBoolean(KEY_DESKTOP_UA, settings.desktopUserAgent)
            .putBoolean(KEY_BUBBLE_RIGHT, settings.bubbleRightEdge)
            .putFloat(KEY_BUBBLE_Y, settings.bubbleYFraction)
            .putBoolean(KEY_HINT_SEEN, settings.showHintSeen)
            .putBoolean(KEY_ONBOARDING_DONE, settings.onboardingCompleted)
            .putBoolean(KEY_ENDLESS_SCROLL, settings.endlessScrolling)
            .putStringSet(KEY_SELECTED_GAMES, HashSet(settings.selectedGameIds))
            .putString(KEY_CHESS_USER, settings.chessComUsername)
            .putBoolean(KEY_CHESS_AUTO, settings.chessComAutoInject)
            .apply()
    }

    private fun serializeDecks(list: List<Deck>): String {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(JSONObject().apply {
                put("id", d.id)
                put("title", d.title)
                put("kind", d.kind.name)
                put("category", d.category)
                put("sources", JSONArray().apply {
                    d.sources.forEach { s ->
                        put(JSONObject().apply {
                            put("id", s.id)
                            put("title", s.title)
                            put("url", s.url)
                            put("tags", s.tags)
                        })
                    }
                })
            })
        }
        return arr.toString()
    }

    private fun parseDecks(raw: String): MutableList<Deck> {
        val out = mutableListOf<Deck>()
        return try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").ifBlank { "d-$i" }
                val title = o.optString("title")
                if (title.isBlank()) continue
                val kind = runCatching { DeckKind.valueOf(o.optString("kind", "RSS")) }.getOrDefault(DeckKind.RSS)
                val category = o.optString("category", "General")
                val sArr = o.optJSONArray("sources") ?: JSONArray()
                val sources = mutableListOf<DeckSource>()
                for (j in 0 until sArr.length()) {
                    val so = sArr.optJSONObject(j) ?: continue
                    val u = so.optString("url")
                    if (u.isBlank()) continue
                    sources.add(
                        DeckSource(
                            so.optString("id").ifBlank { "s-$i-$j" },
                            so.optString("title").ifBlank { u },
                            u,
                            so.optString("tags", "")
                        )
                    )
                }
                out.add(Deck(id, title, kind, category, sources))
            }
            out
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun serializeSaved(list: List<SavedEntry>): String {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().apply {
                put("title", e.title)
                put("url", e.url)
                put("source", e.source)
                put("savedAtMs", e.savedAtMs)
            })
        }
        return arr.toString()
    }

    private fun parseSaved(raw: String?): MutableList<SavedEntry> {
        if (raw.isNullOrBlank()) return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<SavedEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val u = o.optString("url")
                if (u.isBlank()) continue
                list.add(SavedEntry(o.optString("title").ifBlank { u }, u, o.optString("source"), o.optLong("savedAtMs", 0L)))
            }
            list
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    companion object {
        private const val PREFS_NAME = "browsertoc_prefs"
        private const val KEY_DECKS = "decks"
        private const val KEY_ACTIVE_DECK = "active_deck"
        private const val KEY_DONE_IDS = "done_ids"
        private const val KEY_BOOKMARKS = "bookmarks"
        private const val KEY_HISTORY = "history"
        private const val KEY_STREAK = "streak"
        private const val KEY_LAST_DATE = "last_date"
        private const val KEY_CONTROLS_MODE = "controls_mode"
        private const val KEY_CONTROLS_SIDE = "controls_side"
        private const val KEY_AUTO_COLLAPSE = "auto_collapse"
        private const val KEY_SWIPE_DOWN_NEXT = "swipe_down_next"
        private const val KEY_TWO_FINGER = "two_finger"
        private const val KEY_READER_THEME = "reader_theme"
        private const val KEY_READER_FONT = "reader_font"
        private const val KEY_SKIP_READ = "skip_read"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_PRELOAD = "preload"
        private const val KEY_DESKTOP_UA = "desktop_ua"
        private const val KEY_BUBBLE_RIGHT = "bubble_right"
        private const val KEY_BUBBLE_Y = "bubble_y"
        private const val KEY_HINT_SEEN = "hint_seen"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_ENDLESS_SCROLL = "endless_scroll"
        private const val KEY_SELECTED_GAMES = "selected_games"
        private const val KEY_CHESS_USER = "chess_com_username"
        private const val KEY_CHESS_AUTO = "chess_com_auto_inject"
        const val MY_GAMES_DECK_ID = "my-games"

        fun normalizeUrl(raw: String): String? {
            var c = raw.trim()
            if (c.isEmpty()) return null
            if (!c.startsWith("http://", true) && !c.startsWith("https://", true)) {
                c = "https://$c"
            }
            if (c.startsWith("http://", true)) {
                c = "https://" + c.substring(7)
            }
            return try {
                val uri = Uri.parse(c)
                if (uri.host.isNullOrBlank() || !uri.host!!.contains('.')) null else uri.toString()
            } catch (_: Exception) {
                null
            }
        }
    }
}
