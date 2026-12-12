package app.unreel

import android.content.Context
import android.net.Uri
import org.json.JSONObject

/**
 * The Instagram-specific rules, loaded from assets/rules.json.
 * Edit that file (not this one) when Instagram changes its website.
 */
class Rules(val json: String) {
    private val root = JSONObject(json)
    private val paths = root.getJSONObject("paths")

    val homeUrl: String = root.getString("homeUrl")
    private val internalHosts = root.getJSONArray("internalHosts").toStringList()
    private val linkShimHosts = root.getJSONArray("linkShimHosts").toStringList()
    private val blockedAppPackages = root.getJSONArray("blockedAppPackages").toStringList()

    private val reel = Regex(paths.getString("reel"))
    private val item = Regex(paths.getString("item"))
    private val dm = Regex(paths.getString("dm"))
    private val noPullToRefresh = Regex(paths.getString("noPullToRefresh"))

    fun isReel(path: String) = reel.containsMatchIn(path)
    fun isDm(path: String) = dm.containsMatchIn(path)
    fun allowsPullToRefresh(path: String) = !noPullToRefresh.containsMatchIn(path)

    /** The ID of a single post or reel (/p/ID/, /reel/ID/), or null for other pages. */
    fun itemId(path: String): String? =
        item.find(path)?.groupValues?.getOrNull(1)?.takeIf { it.isNotEmpty() }

    /** True for instagram.com and its subdomains listed in rules.json. */
    fun isInternal(uri: Uri): Boolean {
        val host = uri.host ?: return false
        return internalHosts.any { host == it || host.endsWith(".$it") } && !isLinkShim(uri)
    }

    fun isLinkShim(uri: Uri) = uri.host in linkShimHosts

    /** Apps we never launch from "Open app" links (the real Instagram app has Reels). */
    fun isBlockedApp(packageName: String?) = packageName in blockedAppPackages

    /** The script injected into every page: unreel.js with the rules filled in. */
    fun injectedScript(context: Context): String =
        context.assets.open("unreel.js").bufferedReader().use { it.readText() }
            .replace("/*RULES*/null", json)

    companion object {
        fun load(context: Context) =
            Rules(context.assets.open("rules.json").bufferedReader().use { it.readText() })

        private fun org.json.JSONArray.toStringList() = List(length()) { getString(it) }
    }
}
