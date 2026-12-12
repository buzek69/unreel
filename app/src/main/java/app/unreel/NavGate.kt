package app.unreel

/**
 * Decides whether a move from one Instagram page to another is allowed.
 *
 * Reels are blocked, with one exception: a reel or post opened directly from a DM chat
 * (/direct/...) may be watched. Only that single item is allowed. Moving on from it to
 * another post or reel sends you back to the chat.
 *
 * Used by both the native WebView client and the injected JavaScript (via JsBridge),
 * so the rules are in one place. Synchronized because JavaScript calls arrive on a
 * background thread.
 */
class NavGate(private val rules: Rules) {
    private var dmItem: String? = null    // ID of the post/reel opened from a DM
    private var dmOrigin: String? = null  // the chat it was opened from

    /**
     * @param fromPath the current page path, or "" if unknown (fresh page load)
     * @return null if allowed, otherwise the path to redirect to
     */
    @Synchronized
    fun check(fromPath: String, toPath: String): String? {
        val item = rules.itemId(toPath)

        if (item == null) {
            if (rules.isReel(toPath)) return "/"       // the Reels tab, a profile's reels tab
            if (!rules.isDm(toPath)) dmItem = null      // left to a normal page: exception ends
            return null
        }

        // Opened from a DM chat: allow exactly this item.
        if (fromPath.isNotEmpty() && rules.isDm(fromPath)) {
            dmItem = item
            dmOrigin = fromPath
            return null
        }

        // Still the same item (Instagram tweaking the URL, opening its comments, ...).
        if (item == dmItem) return null

        // Moving from the DM item to a different one (e.g. swiping): back to the chat.
        if (dmItem != null && rules.itemId(fromPath) == dmItem) return dmOrigin ?: "/"

        // Anything else: reels are blocked, normal posts are fine.
        return if (rules.isReel(toPath)) "/" else null
    }

    /** DMs, and the item opened from a DM, never count towards the time limit or get locked. */
    @Synchronized
    fun isDmContext(path: String): Boolean =
        rules.isDm(path) || (dmItem != null && rules.itemId(path) == dmItem)
}
