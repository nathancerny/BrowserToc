package com.browsertoc.app.data

import android.net.Uri
import android.webkit.CookieManager

data class SiteAccount(
    val name: String,
    val domain: String,
    val loginUrl: String,
    val hasCookies: Boolean,
    val gameCount: Int = 1
)

object SiteAccounts {

    private data class KnownLogin(val displayName: String, val loginUrl: String, val checkUrls: List<String>)

    private val knownLogins = mapOf(
        "nytimes.com" to KnownLogin(
            displayName = "NYT Games",
            loginUrl = "https://myaccount.nytimes.com/auth/login",
            checkUrls = listOf("https://www.nytimes.com/", "https://myaccount.nytimes.com/")
        ),
        "chess.com" to KnownLogin(
            displayName = "Chess.com",
            loginUrl = "https://www.chess.com/login",
            checkUrls = listOf("https://www.chess.com/", "https://chess.com/")
        ),
        "lichess.org" to KnownLogin(
            displayName = "Lichess",
            loginUrl = "https://lichess.org/login",
            checkUrls = listOf("https://lichess.org/")
        ),
        "cluesbysam.com" to KnownLogin(
            displayName = "Clues by Sam",
            loginUrl = "https://cluesbysam.com/s/home/",
            checkUrls = listOf("https://cluesbysam.com/", "https://cluesbysam.com/s/home/")
        ),
        "theguardian.com" to KnownLogin(
            displayName = "The Guardian",
            loginUrl = "https://profile.theguardian.com/signin",
            checkUrls = listOf("https://www.theguardian.com/", "https://profile.theguardian.com/")
        )
    )

    /**
     * Lists unique login entries for every non-RSS site/app the user has selected across their decks,
     * collapsing multiple games on the same root domain (e.g., all 10 NYT games -> 1 "NYT Games" row).
     * Active/selected "My Games" deck sites are listed first.
     */
    fun listForDecks(decks: List<Deck>): List<SiteAccount> {
        val orderedDecks = decks
            .filter { it.kind != DeckKind.RSS }
            .sortedBy { if (it.id == DeckStore.MY_GAMES_DECK_ID) 0 else 1 }

        val counts = LinkedHashMap<String, Int>()
        val firstSrc = LinkedHashMap<String, DeckSource>()
        for (deck in orderedDecks) {
            for (src in deck.sources) {
                val root = rootDomain(extractHost(src.url) ?: continue)
                counts[root] = (counts[root] ?: 0) + 1
                if (!firstSrc.containsKey(root)) {
                    firstSrc[root] = src
                }
            }
        }

        return firstSrc.entries.map { (root, src) ->
            val known = knownLogins[root]
            SiteAccount(
                name = known?.displayName ?: src.title,
                domain = root,
                loginUrl = known?.loginUrl ?: src.url,
                hasCookies = isLoggedInFor(root),
                gameCount = counts[root] ?: 1
            )
        }
    }

    /**
     * Lists unique login entries specifically for the user's selected "My Games" deck
     * (falling back to all non-RSS decks if My Games hasn't been created yet).
     */
    fun listForSelectedApps(decks: List<Deck>): List<SiteAccount> {
        val myGames = decks.firstOrNull { it.id == DeckStore.MY_GAMES_DECK_ID }
        return if (myGames != null && myGames.sources.isNotEmpty()) {
            listForDecks(listOf(myGames))
        } else {
            listForDecks(decks)
        }
    }

    fun hasCookiesForDomain(domain: String): Boolean {
        val root = rootDomain(domain)
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return false
        val urls = knownLogins[root]?.checkUrls ?: listOf("https://$root/", "https://www.$root/")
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
            if (names.size >= 4) return true
        }
        return false
    }

    /**
     * Checks whether NYT Games appears signed in (shared across all nytimes.com game WebViews).
     */
    fun isNytLoggedIn(): Boolean {
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return false
        val urls = listOf("https://www.nytimes.com/", "https://myaccount.nytimes.com/")
        for (u in urls) {
            val raw = runCatching { cm.getCookie(u) }.getOrNull().orEmpty()
            if (raw.isBlank()) continue
            val names = raw.split(";").map { it.substringBefore("=").trim().lowercase() }
            if (names.any { it == "nyt-s" || it.contains("nytsess") || it.contains("nyt-auth") }) {
                return true
            }
        }
        return false
    }

    fun isLoggedInFor(domain: String): Boolean {
        val root = rootDomain(domain)
        return when (root) {
            "chess.com" -> isChessComLoggedIn()
            "nytimes.com" -> isNytLoggedIn()
            else -> hasCookiesForDomain(root)
        }
    }

    fun clearDomain(domain: String) {
        val root = rootDomain(domain)
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return
        val urls = (knownLogins[root]?.checkUrls.orEmpty() + listOf("https://$root/", "https://www.$root/")).distinct()
        for (u in urls) {
            val raw = runCatching { cm.getCookie(u) }.getOrNull() ?: continue
            val host = extractHost(u) ?: root
            raw.split(";").mapNotNull { it.substringBefore("=").trim().takeIf(String::isNotEmpty) }
                .forEach { n ->
                    cm.setCookie(u, "$n=; Max-Age=0; Path=/")
                    cm.setCookie(u, "$n=; Max-Age=0; Path=/; Domain=.$root")
                    if (host != root) {
                        cm.setCookie(u, "$n=; Max-Age=0; Path=/; Domain=.$host")
                    }
                }
        }
        runCatching { cm.flush() }
    }

    fun extractHost(url: String): String? = runCatching {
        Uri.parse(url).host?.lowercase()?.removePrefix("www.")
    }.getOrNull()

    fun rootDomain(host: String): String {
        val clean = host.lowercase().removePrefix("www.")
        val parts = clean.split(".")
        return if (parts.size >= 3) {
            // Keep second-level + TLD for common multi-domain game sites (e.g. myaccount.nytimes.com -> nytimes.com)
            parts.takeLast(2).joinToString(".")
        } else {
            clean
        }
    }

    fun matchesDomain(url: String, domain: String): Boolean {
        val h = extractHost(url) ?: return false
        val t = rootDomain(domain)
        return h == t || h.endsWith(".$t")
    }
}
