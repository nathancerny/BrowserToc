package com.browsertoc.app.data

import android.net.Uri
import android.webkit.CookieManager

data class SiteAccount(
    val name: String,
    val domain: String,
    val loginUrl: String,
    val hasCookies: Boolean
)

object SiteAccounts {
    fun listForDecks(decks: List<Deck>): List<SiteAccount> {
        val seen = LinkedHashMap<String, SiteAccount>()
        // Always include chess.com if not already in a deck so users can manage their Chess.com session
        val allSources = decks
            .filter { it.kind != DeckKind.RSS }
            .flatMap { it.sources } +
            listOf(DeckSource("g-chesscom", "Chess.com", "https://www.chess.com/login"))

        for (src in allSources) {
            val host = extractHost(src.url) ?: continue
            if (!seen.containsKey(host)) {
                seen[host] = SiteAccount(
                    name = src.title,
                    domain = host,
                    loginUrl = src.url,
                    hasCookies = hasCookiesForDomain(host)
                )
            }
        }
        return seen.values.toList()
    }

    fun hasCookiesForDomain(domain: String): Boolean {
        val clean = domain.lowercase().removePrefix("www.")
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return false
        val urls = listOf("https://$clean/", "https://www.$clean/")
        return urls.any { u -> !runCatching { cm.getCookie(u) }.getOrNull().isNullOrBlank() }
    }

    /**
     * Checks whether the WebView holds an authenticated Chess.com session cookie.
     * Does not expose or log any cookie values.
     */
    fun isChessComLoggedIn(): Boolean {
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return false
        val urls = listOf("https://www.chess.com/", "https://chess.com/")
        for (u in urls) {
            val raw = runCatching { cm.getCookie(u) }.getOrNull().orEmpty()
            if (raw.isBlank()) continue
            val names = raw.split(";")
                .map { it.substringBefore("=").trim().lowercase() }
            if (names.any {
                    it.contains("phpsessid") ||
                        it.contains("chess_session") ||
                        it.contains("remember") ||
                        it.contains("access_token") ||
                        it == "me" ||
                        it.contains("user")
                }
            ) {
                return true
            }
            // Fallback: if cookies exist beyond just anonymous tracking, treat as active session
            if (names.size >= 4) return true
        }
        return false
    }

    fun clearDomain(domain: String) {
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        val urls = listOf("https://$domain/", "https://www.$domain/")
        for (u in urls) {
            val raw = runCatching { cm.getCookie(u) }.getOrNull() ?: continue
            raw.split(";").mapNotNull { it.substringBefore("=").trim().takeIf(String::isNotEmpty) }
                .forEach { n ->
                    cm.setCookie(u, "$n=; Max-Age=0; Path=/")
                    cm.setCookie(u, "$n=; Max-Age=0; Path=/; Domain=.$domain")
                }
        }
        runCatching { cm.flush() }
    }

    fun extractHost(url: String): String? = runCatching {
        Uri.parse(url).host?.lowercase()?.removePrefix("www.")
    }.getOrNull()

    fun matchesDomain(url: String, domain: String): Boolean {
        val h = extractHost(url) ?: return false
        val t = domain.lowercase().removePrefix("www.")
        return h == t || h.endsWith(".$t")
    }
}
