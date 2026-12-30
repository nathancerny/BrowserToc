package com.browsertoc.app.data

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Fetches active multi-day ("daily") games via Chess.com's official read-only Published-Data API.
 * Prioritizes games where it is currently the user's turn to move (/games/to-move),
 * then includes any remaining active daily games (/games).
 * Zero third-party JS injection or credential handling.
 */
class ChessComRepository {

    @Volatile
    private var cachedUsername: String = ""

    @Volatile
    private var lastFetchMs: Long = 0L

    @Volatile
    private var cachedGames: List<ChessDailyGame> = emptyList()

    private val seenUrls = LinkedHashSet<String>()

    fun clearCache() {
        cachedGames = emptyList()
        lastFetchMs = 0L
        synchronized(seenUrls) { seenUrls.clear() }
    }

    fun peekCached(): List<ChessDailyGame> = cachedGames

    /**
     * Fetches the player's active multi-day Chess.com games.
     * Returns an empty list if username is blank, not found, or offline.
     */
    fun fetchDailyGames(rawUsername: String, force: Boolean = false): Result<List<ChessDailyGame>> {
        val user = rawUsername.trim().removePrefix("@").lowercase(Locale.US)
        if (user.isBlank()) {
            return Result.success(emptyList())
        }
        val now = System.currentTimeMillis()
        if (!force && user == cachedUsername && now - lastFetchMs < CACHE_TTL_MS && cachedGames.isNotEmpty()) {
            return Result.success(cachedGames)
        }

        return runCatching {
            val encoded = URLEncoder.encode(user, "UTF-8")
            val toMoveJson = httpGetJson("https://api.chess.com/pub/player/$encoded/games/to-move")
            val allJson = httpGetJson("https://api.chess.com/pub/player/$encoded/games")

            val toMoveUrls = LinkedHashSet<String>()
            val merged = LinkedHashMap<String, ChessDailyGame>()

            val toMoveArr = toMoveJson.optJSONArray("games")
            if (toMoveArr != null) {
                for (i in 0 until toMoveArr.length()) {
                    val obj = toMoveArr.optJSONObject(i) ?: continue
                    val game = parseGame(obj, user, isYourTurn = true) ?: continue
                    toMoveUrls.add(game.url)
                    merged[game.url] = game
                }
            }

            val allArr = allJson.optJSONArray("games")
            if (allArr != null) {
                for (i in 0 until allArr.length()) {
                    val obj = allArr.optJSONObject(i) ?: continue
                    val url = obj.optString("url")
                    if (url.isBlank() || merged.containsKey(url)) continue
                    val game = parseGame(obj, user, isYourTurn = toMoveUrls.contains(url)) ?: continue
                    merged[game.url] = game
                }
            }

            val sorted = merged.values.sortedWith(
                compareByDescending<ChessDailyGame> { it.isYourTurn }
                    .thenBy { if (it.moveByEpochSec > 0L) it.moveByEpochSec else Long.MAX_VALUE }
            )

            cachedUsername = user
            lastFetchMs = now
            cachedGames = sorted
            sorted
        }
    }

    /**
     * Picks the next multi-day game to inject when the user scrolls forward.
     * Avoids repeating [currentUrl] and cycles cleanly through all active daily games,
     * preferring games where it is the user's turn.
     */
    fun nextGameToInject(currentUrl: String?): ChessDailyGame? {
        val games = cachedGames
        if (games.isEmpty()) return null

        val preferred = games.filter { it.isYourTurn }.ifEmpty { games }
        synchronized(seenUrls) {
            val candidate = preferred.firstOrNull { !seenUrls.contains(it.url) && it.url != currentUrl }
                ?: games.firstOrNull { !seenUrls.contains(it.url) && it.url != currentUrl }
                ?: run {
                    // Everyone seen once — start a fresh cycle
                    seenUrls.clear()
                    preferred.firstOrNull { it.url != currentUrl } ?: games.firstOrNull { it.url != currentUrl }
                }
            if (candidate != null) {
                seenUrls.add(candidate.url)
            }
            return candidate
        }
    }

    private fun parseGame(obj: JSONObject, playerLower: String, isYourTurn: Boolean): ChessDailyGame? {
        val url = obj.optString("url").trim()
        if (!url.startsWith("http")) return null
        val id = url.substringAfterLast("/").ifBlank { url.hashCode().toString() }
        val moveBy = obj.optLong("move_by", 0L)
        val pgn = obj.optString("pgn", "")

        var white = extractPgnHeader(pgn, "White")
        var black = extractPgnHeader(pgn, "Black")
        if (white.isBlank()) white = obj.optString("white").substringAfterLast("/").removePrefix("/")
        if (black.isBlank()) black = obj.optString("black").substringAfterLast("/").removePrefix("/")

        val opponent = when {
            white.equals(playerLower, ignoreCase = true) && black.isNotBlank() -> black
            black.equals(playerLower, ignoreCase = true) && white.isNotBlank() -> white
            white.isNotBlank() -> white
            black.isNotBlank() -> black
            else -> ""
        }

        // Check whose turn it is from PGN CurrentPosition or obj.optString("turn") if not already true
        var yourTurn = isYourTurn
        if (!yourTurn) {
            val turn = obj.optString("turn", "").lowercase(Locale.US)
            if (turn == "white" && white.equals(playerLower, ignoreCase = true)) yourTurn = true
            if (turn == "black" && black.equals(playerLower, ignoreCase = true)) yourTurn = true
        }

        return ChessDailyGame(
            id = id,
            url = url,
            opponent = opponent,
            moveByEpochSec = moveBy,
            isYourTurn = yourTurn
        )
    }

    private fun extractPgnHeader(pgn: String, header: String): String {
        if (pgn.isBlank()) return ""
        val regex = Regex("""\[$header\s+"([^"]*)"\]""")
        return regex.find(pgn)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    private fun httpGetJson(urlString: String): JSONObject {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 7000
            setRequestProperty("User-Agent", "BrowserToc/1.1 (Android; Chess.com Daily Queue)")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            val code = conn.responseCode
            if (code == 404) {
                throw IllegalArgumentException("Chess.com user not found")
            }
            if (code !in 200..299) {
                throw IllegalStateException("Chess.com returned HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            if (body.isBlank()) JSONObject() else JSONObject(body)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 60_000L
    }
}
