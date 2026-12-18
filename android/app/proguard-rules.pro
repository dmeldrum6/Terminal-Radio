# Methods the web page calls through window.GridFMNative
-keepclassmembers class fm.grid.radio.WebBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface
