package com.aken.xiachufang.webview.sites

import java.net.URI
import java.util.Locale

data class RecipePage(val id: String, val url: String)

class SiteProfile {
    val id = "xiachufang"
    val home = "https://www.xiachufang.com/"
    val origins = setOf("https://www.xiachufang.com", "https://m.xiachufang.com")
    val cleanupId = "xiachufang-cleanup"
    val cleanupAsset = "sites/xiachufang/cleanup.js"
    val cleanupVersion = "1.2.1"
    val cleanupPath = "^/(?!auth(?:/|$)|accounts?(?:/|$)|login(?:/|$)|signup(?:/|$)).*"
    val scriptPath = "^/(?:$|search/?$|recipe/[0-9]+/?$|category/[0-9]+/?$)"
    private val scriptPages = Regex(scriptPath)
    private val cleanupPages = Regex(cleanupPath)

    fun allowsScript(url: String): Boolean =
        allowsPage(url) && parse(url)?.rawPath?.ifEmpty { "/" }?.let(scriptPages::matches) == true

    fun allowsCleanup(url: String): Boolean =
        allowsPage(url) && parse(url)?.rawPath?.ifEmpty { "/" }?.let(cleanupPages::matches) == true

    private val hosts = origins.map { URI(it).host }.toSet()
    private val recipePath = Regex("/recipe/([0-9]+)/?")

    fun allowsPage(url: String): Boolean {
        val uri = parse(url) ?: return false
        return uri.scheme.equals("https", true) && uri.host?.lowercase(Locale.ROOT) in hosts &&
            (uri.port == -1 || uri.port == 443) && uri.rawUserInfo == null
    }

    fun isAppLink(url: String): Boolean {
        val uri = parse(url) ?: return url.startsWith("intent:", ignoreCase = true)
        return uri.scheme.equals("intent", true) || uri.host.equals("jumpapp.xiachufang.com", true)
    }

    fun isBrowserLink(url: String): Boolean {
        val uri = parse(url) ?: return false
        return (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
            uri.host != null && uri.rawUserInfo == null
    }

    fun recipe(url: String): RecipePage? {
        if (!allowsPage(url)) return null
        val uri = parse(url) ?: return null
        val match = recipePath.matchEntire(uri.rawPath) ?: return null
        val recipeId = match.groupValues[1]
        return RecipePage(recipeId, "https://${uri.host.lowercase(Locale.ROOT)}/recipe/$recipeId/")
    }

    fun coverUrl(url: String?): String? {
        val uri = url?.takeIf { it.length <= 4096 }?.let(::parse) ?: return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.port !in listOf(-1, 443)) return null
        if (host !in hosts && !host.endsWith(".chuimg.com") && !host.endsWith(".cdn.xiachufang.com")) return null
        return uri.toString()
    }

    private fun parse(url: String): URI? = runCatching { URI(url) }.getOrNull()
}
