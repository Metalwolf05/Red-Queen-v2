package com.umbrella.redqueen

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * MainActivity — Hosts the Red Queen UI in a fullscreen WebView.
 * The WebView loads the Red Queen HTML from assets/, and the JavaScriptBridge
 * handles all communication with the Hermes desktop server.
 */
class MainActivity : ComponentActivity() {

    private lateinit var webView: WebView
    private lateinit var hermesClient: HermesClient
    private lateinit var bridge: JavaScriptBridge

    /** Voice input launcher — opens Android's built-in speech recognizer. */
    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull() ?: ""
            if (spoken.isNotBlank()) {
                val escaped = spoken
                    .replace("\\", "\\\\")
                    .replace("'", "\\'")
                    .replace("\n", "\\n")
                webView.evaluateJavascript("onVoiceResult('$escaped')", null)
                return@registerForActivityResult
            }
        }
        // Canceled, empty speech, or error — always reset the mic UI
        webView.evaluateJavascript("onVoiceResult('')", null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        hermesClient = HermesClient(this)

        webView = WebView(this).apply {
            // Configure WebView settings
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = true
                allowContentAccess = true
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                loadWithOverviewMode = true
                useWideViewPort = true
                // For local asset access
                allowFileAccessFromFileURLs = true
                allowUniversalAccessFromFileURLs = true
                mediaPlaybackRequiresUserGesture = false
            }

            // Make the WebView background transparent for the dark theme
            setBackgroundColor(0xFF050505.toInt())

            // WebViewClient to load from assets and intercept navigation
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    // Inject the bridge setup JS after page loads
                    injectBridgeScript()
                    // Initial ping to check connectivity
                    lifecycleScope.launch {
                        hermesClient.ping { success, _ ->
                            val status = if (success) "connected" else "disconnected"
                            evaluateJavascript("onConnectionStatus('$status')", null)
                        }
                    }
                }
            }

            webChromeClient = WebChromeClient()
        }

        // Set up the JavaScript bridge with an event handler
        bridge = JavaScriptBridge(
            hermesClient = hermesClient,
            context = this,
            mainScope = lifecycleScope,
            onBridgeEvent = { eventType, data ->
                handleBridgeEvent(eventType, data)
            }
        )
        webView.addJavascriptInterface(bridge, "AndroidBridge")

        // Voice input interface — separate from main bridge for clean separation
        webView.addJavascriptInterface(object {
            @JavascriptInterface
            fun startVoiceInput() {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to the Red Queen...")
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                try {
                    voiceLauncher.launch(intent)
                } catch (e: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "Speech recognition not available on this device.",
                        Toast.LENGTH_SHORT
                    ).show()
                    webView.evaluateJavascript("onVoiceResult('')", null)
                }
            }
        }, "AndroidVoice")

        setContentView(webView)

        // Start bridge monitor foreground service for persistent connection tracking
        BridgeMonitorService.start(this)

        // Load the Red Queen HTML from assets
        webView.loadUrl("file:///android_asset/redqueen.html")
    }

    /**
     * Inject a setup JS snippet after page load to notify the WebView
     * that the native bridge is ready.
     */
    private fun injectBridgeScript() {
        val script = """
            (function() {
                console.log('[Bridge] Android native bridge ready.');
                if (typeof window._nativeBridgeReady !== 'undefined') {
                    window._nativeBridgeReady = true;
                }
            })();
        """.trimIndent()
        webView.evaluateJavascript(script, null)
    }

    /**
     * Handle events from the JavaScript bridge.
     * Dispatches callbacks back to the WebView JS.
     */
    private fun handleBridgeEvent(eventType: String, data: String) {
        // Escape for JS string literal: handle \, newlines, and quotes in correct order
        val escaped = data
            .replace("\\", "\\\\")  // backslash FIRST (must be before other escapes
            .replace("\n", "\\n")  // that produce backslashes)
            .replace("\r", "\\r")
            .replace("'", "\\'")
            .replace("`", "\\`")

        when (eventType) {
            "ping_success" -> {
                webView.evaluateJavascript("onConnectionStatus('connected')", null)
                webView.evaluateJavascript(
                    "addSystemLog('Hermes bridge online: $escaped', 'ok')", null
                )
            }
            "ping_fail" -> {
                webView.evaluateJavascript("onConnectionStatus('disconnected')", null)
                webView.evaluateJavascript(
                    "addSystemLog('Bridge unreachable: $escaped', 'err')", null
                )
            }
            "query_response" -> {
                webView.evaluateJavascript(
                    "onHermesResponse('$escaped')", null
                )
                webView.evaluateJavascript(
                    "addSystemLog('Response received', 'ok')", null
                )
            }
            "query_error" -> {
                webView.evaluateJavascript(
                    "onHermesError('$escaped')", null
                )
                webView.evaluateJavascript(
                    "addSystemLog('Query failed: $escaped', 'err')", null
                )
            }
            "reset_ok" -> {
                webView.evaluateJavascript(
                    "addSystemLog('$escaped', 'ok')", null
                )
            }
            "reset_fail" -> {
                webView.evaluateJavascript(
                    "addSystemLog('$escaped', 'err')", null
                )
            }
            "switch_success" -> {
                webView.evaluateJavascript(
                    "onSwitchResult(true, '$escaped')", null
                )
            }
            "switch_error" -> {
                webView.evaluateJavascript(
                    "onSwitchResult(false, '$escaped')", null
                )
            }
            "server_info" -> {
                webView.evaluateJavascript(
                    "onServerInfo('$escaped')", null
                )
            }
            "live_metrics" -> {
                webView.evaluateJavascript(
                    "onLiveMetrics('$escaped')", null
                )
            }
            "open_settings" -> {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Re-sync sound/haptic prefs to WebView after settings may have changed
        webView.evaluateJavascript(
            "soundVolume=" + hermesClient.getSoundVolume() + ";hapticEnabled=" + hermesClient.isHapticEnabled(),
            null
        )
        // Re-ping on resume to update connection status
        lifecycleScope.launch {
            hermesClient.ping { success, _ ->
                val status = if (success) "connected" else "disconnected"
                webView.evaluateJavascript("onConnectionStatus('$status')", null)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // Handle back button in WebView
        if (keyCode == KeyEvent.KEYCODE_BACK && webView.canGoBack()) {
            webView.goBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }
}
