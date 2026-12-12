package app.unreel

import android.webkit.JavascriptInterface

/**
 * The only native object visible to JavaScript (as window.UnreelBridge).
 * Keep it tiny: it must never expose user data or let a page change settings.
 * Methods are called on a background thread.
 */
class JsBridge(private val gate: NavGate, private val state: AppState) {

    /** Returns "" if allowed, otherwise the path to redirect to. */
    @JavascriptInterface
    fun checkNavigation(fromPath: String, toPath: String): String =
        gate.check(fromPath, toPath) ?: ""

    /** Comma-separated names of the filters that are on, e.g. "hideHomeFeed,hideSponsored". */
    @JavascriptInterface
    fun enabledFilters(): String = state.enabledFiltersCsv
}
