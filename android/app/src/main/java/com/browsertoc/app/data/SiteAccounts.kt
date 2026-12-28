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
        for (deck in decks) {
            if (deck.kind == DeckKind.RSS) continue
            for (src in deck.sources) {
                val host = extractHost(src.url) ?: continue
                if (!seen.containsKey(host)) {
                    val hasCookies = runCatching {
                        !CookieManager.getInstance().getCookie(src.url).isNullOrBlank()
                    }.getOrDefault(false)
                    seen[host] = SiteAccount(
                        name = src.title,
                        domain = host,
                        loginUrl = src.url,
                        hasCookies = hasCookies
                    )
                }
            }
        }
        return seen.values.toList()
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
