# Keep the methods that JavaScript calls through the bridge.
-keepclassmembers class app.unreel.JsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
