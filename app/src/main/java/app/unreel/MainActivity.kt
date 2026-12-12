package app.unreel

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The single screen of the app: Instagram's website in a WebView, with our rules applied. */
class MainActivity : ComponentActivity() {

    private lateinit var rules: Rules
    private lateinit var gate: NavGate
    private lateinit var state: AppState
    private lateinit var timeIndicator: ComposeView
    private lateinit var overlay: ComposeView
    private lateinit var webView: WebView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var client: UnreelWebViewClient

    // Fullscreen video (DMs)
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    // Native screens on top of the page
    private var settingsOpen by mutableStateOf(false)
    private var locked by mutableStateOf(false)

    // Photo/video upload
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        filePathCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        filePathCallback = null
    }

    // Camera / microphone requested by the website (voice messages, calls)
    private var pendingPermission: PermissionRequest? = null
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        pendingPermission?.let(::grantWhatAndroidAllows)
        pendingPermission = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webView = findViewById(R.id.webView)
        swipeRefresh = findViewById(R.id.swipeRefresh)
        fullscreenContainer = findViewById(R.id.fullscreenContainer)
        timeIndicator = findViewById(R.id.timeIndicator)
        overlay = findViewById(R.id.overlay)
        applyWindowInsets()

        rules = Rules.load(this)
        gate = NavGate(rules)
        state = AppState(this).apply { load() }
        setUpWebView()
        setUpOverlays()

        swipeRefresh.setOnRefreshListener { webView.reload() }
        // Only allow pull-to-refresh at the very top of pages where it makes sense.
        swipeRefresh.setOnChildScrollUpCallback { _, _ ->
            webView.scrollY > 0 || !rules.allowsPullToRefresh(client.currentPath)
        }

        onBackPressedDispatcher.addCallback(this) {
            when {
                settingsOpen -> { settingsOpen = false; updateOverlays() }
                customView != null -> exitFullscreen()
                webView.canGoBack() -> webView.goBack()
                else -> moveTaskToBack(true)  // like the home button: keeps the page loaded
            }
        }

        if (savedInstanceState == null || webView.restoreState(savedInstanceState) == null) {
            webView.loadUrl(rules.homeUrl)
        }

        // The clock: once a second while the app is on screen.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    state.tick(counting = !gate.isDmContext(client.currentPath))
                    updateOverlays()
                    delay(1_000)
                }
            }
        }
    }

    // ------------------------------------------------------------ native screens

    private fun setUpOverlays() {
        timeIndicator.setContent {
            UnreelTheme { TimeIndicator(state, onClick = { settingsOpen = true; updateOverlays() }) }
        }
        overlay.setContent {
            UnreelTheme {
                if (settingsOpen) {
                    SettingsScreen(state, onClose = { settingsOpen = false; updateOverlays() })
                } else if (locked) {
                    LockScreen(
                        state,
                        onOpenMessages = { webView.loadUrl(rules.homeUrl + "direct/inbox/") },
                        onOpenSettings = { settingsOpen = true; updateOverlays() },
                    )
                }
            }
        }
    }

    /** Shows/hides the lock screen, settings and time pill for the current page. */
    private fun updateOverlays() {
        val inDm = gate.isDmContext(client.currentPath)
        val nowLocked = state.isTimeUp && !inDm
        if (nowLocked && !locked) pauseMedia()
        locked = nowLocked
        overlay.visibility = if (settingsOpen || locked) View.VISIBLE else View.GONE
        val showPill = !settingsOpen && !locked && !inDm && customView == null
        timeIndicator.visibility = if (showPill) View.VISIBLE else View.GONE
    }

    /** Stops any playing video/audio when the lock screen covers the page. */
    private fun pauseMedia() {
        webView.evaluateJavascript("document.querySelectorAll('video,audio').forEach(function(m){m.pause()})", null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setUpWebView() {
        // Lets you inspect the page from a PC (chrome://inspect) in debug builds only.
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(false)  // target=_blank opens in the same view
            allowFileAccess = false
            allowContentAccess = false
            userAgentString = chromeUserAgent(userAgentString)
        }
        // Don't tell websites which app is showing them (the X-Requested-With header).
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(webView.settings, emptySet())
        }

        // Keep the login: cookies are stored on the phone and survive restarts.
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(webView, true)
        }

        webView.addJavascriptInterface(JsBridge(gate, state), "UnreelBridge")

        // Inject our script before Instagram's code runs, so it can't grab the original
        // history.pushState first. Older WebViews fall back to injecting after load.
        val script = rules.injectedScript(this)
        val atDocumentStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (atDocumentStart) {
            WebViewCompat.addDocumentStartJavaScript(
                webView, script, setOf("https://www.instagram.com", "https://instagram.com")
            )
        }

        client = UnreelWebViewClient(this, rules, gate, fallbackScript = if (atDocumentStart) null else script)
        webView.webViewClient = client
        webView.webChromeClient = ChromeClient()
    }

    /** Browser features: file upload, camera/mic, fullscreen video. */
    private inner class ChromeClient : WebChromeClient() {

        override fun onShowFileChooser(
            view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams
        ): Boolean {
            filePathCallback?.onReceiveValue(null)  // cancel any previous, unfinished request
            filePathCallback = callback
            return try {
                fileChooser.launch(params.createIntent()); true
            } catch (e: ActivityNotFoundException) {
                filePathCallback = null; false
            }
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            if (!rules.isInternal(request.origin)) { request.deny(); return }
            val missing = androidPermissionsFor(request).filter {
                ContextCompat.checkSelfPermission(this@MainActivity, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isEmpty()) {
                grantWhatAndroidAllows(request)
            } else {
                pendingPermission?.deny()
                pendingPermission = request
                permissionLauncher.launch(missing.toTypedArray())
            }
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            if (pendingPermission == request) pendingPermission = null
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (customView != null) { callback.onCustomViewHidden(); return }
            customView = view
            customViewCallback = callback
            fullscreenContainer.addView(view)
            fullscreenContainer.visibility = View.VISIBLE
            systemBars().apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }

        override fun onHideCustomView() = exitFullscreen()
    }

    private fun exitFullscreen() {
        val view = customView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        systemBars().show(WindowInsetsCompat.Type.systemBars())
    }

    private fun systemBars() = WindowCompat.getInsetsController(window, window.decorView)

    /** The Android permission behind a web permission (camera, mic), or null if unsupported. */
    private fun androidPermissionFor(resource: String) = when (resource) {
        PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
        PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
        else -> null
    }

    private fun androidPermissionsFor(request: PermissionRequest) =
        request.resources.mapNotNull(::androidPermissionFor)

    /** Grants only the web permissions whose Android permission the user allowed. */
    private fun grantWhatAndroidAllows(request: PermissionRequest) {
        val granted = request.resources.filter { resource ->
            val permission = androidPermissionFor(resource) ?: return@filter false
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        }
        if (granted.isEmpty()) request.deny() else request.grant(granted.toTypedArray())
    }

    /** Opens a link outside the app (the user's default browser, mail app, ...). */
    fun openExternal(uri: Uri) {
        val intent = if (uri.scheme == "intent") {
            // intent:// links: only allow opening them like a normal browser would.
            val parsed = runCatching { Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME) }.getOrNull()
            if (parsed == null || rules.isBlockedApp(parsed.`package`)) return
            parsed.apply {
                component = null
                selector = null
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
        } else {
            Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_browser, Toast.LENGTH_SHORT).show()
        }
    }

    /** Called by the WebView client on every URL change. */
    fun onPathChanged(@Suppress("UNUSED_PARAMETER") path: String) = updateOverlays()

    fun onPageFinished() {
        swipeRefresh.isRefreshing = false
        CookieManager.getInstance().flush()
    }

    /** Keeps content out from under the status bar, navigation bar and keyboard. */
    private fun applyWindowInsets() {
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, keyboard.bottom))
            WindowInsetsCompat.CONSUMED
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onPause() {
        state.pause()  // save usage; time in the background never counts
        webView.onPause()
        CookieManager.getInstance().flush()  // save the login to disk
        super.onPause()
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    companion object {
        /**
         * Turns the WebView user agent into a normal mobile Chrome one, because some
         * sites treat "wv" (WebView) browsers differently. Keeps the real Chrome version.
         */
        fun chromeUserAgent(webViewUa: String): String =
            webViewUa.replace("; wv)", ")").replace(Regex("""Version/\d+\.\d+ """), "")
    }
}
