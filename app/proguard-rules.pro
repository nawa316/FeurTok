# Keep JS bridge methods invoked from WebView JavaScript
-keepclassmembers class com.feurtok.app.web.FeurTokJsBridge {
    @android.webkit.JavascriptInterface <methods>;
}
