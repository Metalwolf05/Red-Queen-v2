package com.umbrella.redqueen

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.webkit.JavascriptInterface
import kotlinx.coroutines.*

/**
 * JavaScriptBridge — exposes native Android methods to the Red Queen WebView UI.
 * The HTML/JS calls window.AndroidBridge.* to communicate with the Hermes server
 * and Native Android APIs.
 */
class JavaScriptBridge(
    private val hermesClient: HermesClient,
    private val context: Context,
    private val mainScope: CoroutineScope,
    private val onBridgeEvent: (String, String) -> Unit  // (eventType, data)
) {

    companion object {
        private const val TAG = "RQ-Bridge"
    }

    /**
     * Ping the Hermes server to test connectivity.
     * Called from JS: AndroidBridge.pingServer()
     */
    @JavascriptInterface
    fun pingServer() {
        Log.d(TAG, "pingServer() called from JS")
        hermesClient.ping { success, message ->
            mainScope.launch(Dispatchers.Main) {
                if (success) {
                    onBridgeEvent("ping_success", message)
                } else {
                    onBridgeEvent("ping_fail", message)
                }
            }
        }
    }

    /**
     * Send a query to the Red Queen via Hermes server.
     * Called from JS: AndroidBridge.sendQuery(message)
     */
    @JavascriptInterface
    fun sendQuery(message: String) {
        Log.d(TAG, "sendQuery: $message")
        if (message.isBlank()) return

        hermesClient.query(message) { success, reply ->
            mainScope.launch(Dispatchers.Main) {
                if (success) {
                    onBridgeEvent("query_response", reply)
                } else {
                    onBridgeEvent("query_error", reply)
                }
            }
        }
    }

    /**
     * Clear conversation history on the server.
     * Called from JS: AndroidBridge.resetConversation()
     */
    @JavascriptInterface
    fun resetConversation() {
        Log.d(TAG, "resetConversation() called from JS")
        hermesClient.resetConversation { success, message ->
            mainScope.launch(Dispatchers.Main) {
                if (success) {
                    onBridgeEvent("reset_ok", message)
                } else {
                    onBridgeEvent("reset_fail", message)
                }
            }
        }
    }

    /**
     * Get the saved server IP from SharedPreferences.
     * Called from JS: AndroidBridge.getServerIp()
     */
    @JavascriptInterface
    fun getServerIp(): String {
        return hermesClient.getSavedIp()
    }

    /**
     * Get the saved server port.
     * Called from JS: AndroidBridge.getServerPort()
     */
    @JavascriptInterface
    fun getServerPort(): String {
        return hermesClient.getSavedPort()
    }

    /**
     * Open the native Settings activity.
     * Called from JS: AndroidBridge.openSettings()
     */
    @JavascriptInterface
    fun openSettings() {
        Log.d(TAG, "openSettings() called from JS")
        mainScope.launch(Dispatchers.Main) {
            onBridgeEvent("open_settings", "")
        }
    }

    /**
     * Fetch server info (backend + model) from GET /ping.
     * Called from JS: AndroidBridge.fetchServerInfo()
     */
    @JavascriptInterface
    fun fetchServerInfo() {
        Log.d(TAG, "fetchServerInfo() called from JS")
        hermesClient.fetchServerInfo { success, jsonStr ->
            mainScope.launch(Dispatchers.Main) {
                if (success) {
                    onBridgeEvent("server_info", jsonStr)
                }
            }
        }
    }

    /**
     * Fetch live metrics from GET /status for the footer bar.
     * Called from JS: AndroidBridge.fetchLiveMetrics()
     */
    @JavascriptInterface
    fun fetchLiveMetrics() {
        hermesClient.fetchLiveMetrics { success, jsonStr ->
            mainScope.launch(Dispatchers.Main) {
                if (success) {
                    onBridgeEvent("live_metrics", jsonStr)
                }
            }
        }
    }

    /**
     * Switch the AI backend at runtime.
     * Called from JS: AndroidBridge.switchBackend(backend, model)
     * model can be null or empty to keep the current model for that backend.
     */
    @JavascriptInterface
    fun switchBackend(backend: String, model: String?) {
        Log.d(TAG, "switchBackend: $backend, model=$model")
        if (backend.isBlank()) return

        val modelParam = if (model.isNullOrBlank()) null else model
        hermesClient.switchBackend(backend, modelParam) { success, message ->
            mainScope.launch(Dispatchers.Main) {
                if (success) {
                    onBridgeEvent("switch_success", message)
                } else {
                    onBridgeEvent("switch_error", message)
                }
            }
        }
    }

    /**
     * Log a message from the WebView to Android logcat.
     * Called from JS: AndroidBridge.logMessage(tag, msg)
     */
    @JavascriptInterface
    fun logMessage(tag: String, msg: String) {
        Log.d("RQ-JS-$tag", msg)
    }

    /**
     * Get the sound volume level (0-100).
     * Called from JS: AndroidBridge.getSoundVolume()
     */
    @JavascriptInterface
    fun getSoundVolume(): Int = hermesClient.getSoundVolume()

    /**
     * Check if haptic feedback is enabled.
     * Called from JS: AndroidBridge.isHapticEnabled()
     */
    @JavascriptInterface
    fun isHapticEnabled(): Boolean = hermesClient.isHapticEnabled()

    /**
     * Trigger a short haptic vibration (30ms pulse).
     * Called from JS: AndroidBridge.vibrate()
     */
    @JavascriptInterface
    fun vibrate() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                vibrator?.vibrate(
                    VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            }
        } catch (_: Exception) {}
    }
}
