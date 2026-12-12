package app.unreel

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Handles page navigation:
 *  - outside links open in the user's browser,
 *  - full page loads are checked with [NavGate],
 *  - single-page-app URL changes are checked again as a backup (the injected JS checks first).
 */
class UnreelWebViewClient(
    private val activity: MainActivity,
    private val rules: Rules,
    private val gate: NavGate,
    private val fallbackScript: String?,  // only set if the WebView can't inject at document start
) : WebViewClient() {

    /** Path of the page currently shown, e.g. "/direct/t/123/". */
    var currentPath: String = "/"
        private set

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (!request.isForMainFrame) return false
        val uri = request.url

        // Non-web links (mailto:, intent:, ...) and other websites: hand to Android.
        if (uri.scheme != "https" && uri.scheme != "http") {
            activity.openExternal(uri); return true
        }
        if (rules.isLinkShim(uri)) {
            // l.instagram.com/?u=https://example.com -> open example.com directly
            activity.openExternal(uri.getQueryParameter("u")?.let(Uri::parse) ?: uri); return true
        }
        if (!rules.isInternal(uri)) {
            activity.openExternal(uri); return true
        }

        val redirect = gate.check(currentPath, uri.path ?: "/")
        if (redirect != null) {
            view.loadUrl(absolute(redirect)); return true
        }
        return false
    }

    /** Called for every URL change, including pushState. Backup check + bookkeeping. */
    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
        val uri = Uri.parse(url)
        if (!rules.isInternal(uri)) return
        val path = uri.path ?: "/"
        val redirect = gate.check(currentPath, path)
        currentPath = path
        if (redirect != null) {
            // location.replace: the blocked page is dropped from back-history.
            view.evaluateJavascript("location.replace(${jsString(redirect)})", null)
        }
        activity.onPathChanged(path)
    }

    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
        currentPath = Uri.parse(url).path ?: "/"
    }

    override fun onPageCommitVisible(view: WebView, url: String) {
        fallbackScript?.let { view.evaluateJavascript(it, null) }
    }

    override fun onPageFinished(view: WebView, url: String) {
        fallbackScript?.let { view.evaluateJavascript(it, null) }
        activity.onPageFinished()
    }

    /** The web renderer crashed (e.g. out of memory). Restart cleanly instead of crashing the app. */
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        activity.recreate()
        return true
    }

    private fun absolute(path: String) = Uri.parse(rules.homeUrl).buildUpon().encodedPath(path).build().toString()

    private fun jsString(s: String) = "'" + s.replace("\\", "\\\\").replace("'", "\\'") + "'"
}
