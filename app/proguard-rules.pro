# Red Queen Android App - ProGuard Rules
# Keep JavaScript interface methods
-keepclassmembers class com.umbrella.redqueen.JavaScriptBridge {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep OkHttp
-dontwarn okhttp3.**
-keep class okhttp3.** { *; }
-dontwarn okio.**

# Keep JSON
-keep class org.json.** { *; }

# Keep coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
