package com.umbrella.redqueen

import android.content.Context
import android.content.SharedPreferences
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * HermesClient — Communicates with the Hermes desktop bridge (hermes_server.py)
 * over the local network via REST API.
 *
 * Endpoints:
 *   GET  /ping    — Health check
 *   POST /query   — Send message, get Red Queen response
 *   POST /reset   — Clear conversation history
 *   POST /switch  — Switch AI backend at runtime
 */
class HermesClient(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("redqueen_prefs", Context.MODE_PRIVATE)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    private val JSON: MediaType = "application/json; charset=utf-8".toMediaType()

    /** Get the configured server base URL (e.g. http://192.168.1.5:5000). */
    fun getBaseUrl(): String {
        val ip = prefs.getString("server_ip", "192.168.1.100") ?: "192.168.1.100"
        val port = prefs.getString("server_port", "5000") ?: "5000"
        return "http://$ip:$port"
    }

    /** Save server IP and port. */
    fun saveServerConfig(ip: String, port: String) {
        prefs.edit()
            .putString("server_ip", ip)
            .putString("server_port", port)
            .apply()
    }

    fun getSavedIp(): String = prefs.getString("server_ip", "192.168.1.100") ?: "192.168.1.100"
    fun getSavedPort(): String = prefs.getString("server_port", "5000") ?: "5000"

    /** Sound volume (0-100). Default: 100 (full volume). */
    fun getSoundVolume(): Int = prefs.getInt("sound_volume", 100)
    fun setSoundVolume(volume: Int) = prefs.edit().putInt("sound_volume", volume.coerceIn(0, 100)).apply()

    /** Haptic feedback enabled (vibration on response). Default: true. */
    fun isHapticEnabled(): Boolean = prefs.getBoolean("haptic_enabled", true)
    fun setHapticEnabled(enabled: Boolean) = prefs.edit().putBoolean("haptic_enabled", enabled).apply()

    /** Notification importance for bridge monitor (IMPORTANCE_LOW=2 or IMPORTANCE_DEFAULT=3). Default: LOW. */
    fun getNotificationImportance(): Int = prefs.getInt("notif_importance", 2)
    fun setNotificationImportance(importance: Int) =
        prefs.edit().putInt("notif_importance", importance.coerceIn(2, 3)).apply()

    /**
     * Ping the Hermes server to check connectivity.
     * Calls callback with Pair(success: Boolean, statusMessage: String).
     */
    fun ping(callback: (Boolean, String) -> Unit) {
        val url = "${getBaseUrl()}/ping"
        val request = Request.Builder().url(url).get().build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback(false, "Connection failed: ${e.localizedMessage ?: "Unknown error"}")
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    try {
                        val json = JSONObject(body)
                        val status = json.optString("status", "unknown")
                        val system = json.optString("system", "")
                        callback(true, "$system — $status")
                    } catch (e: Exception) {
                        callback(true, "Server reached — status unknown")
                    }
                } else {
                    callback(false, "Server responded with error: ${response.code}")
                }
            }
        })
    }

    /**
     * Send a query to the Red Queen and get the response.
     */
    fun query(message: String, callback: (Boolean, String) -> Unit) {
        val url = "${getBaseUrl()}/query"
        val json = JSONObject().apply {
            put("message", message)
        }
        val body = json.toString().toRequestBody(JSON)

        val request = Request.Builder()
            .url(url)
            .post(body)
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback(false, "Hive connection severed. ${e.localizedMessage ?: "Network error."}")
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    try {
                        val json = JSONObject(body)
                        val reply = json.optString("response", "No response received.")
                        callback(true, reply)
                    } catch (e: Exception) {
                        callback(false, "Malformed response from Hive mainframe.")
                    }
                } else {
                    callback(false, "Hive error (${response.code}). Reboot required.")
                }
            }
        })
    }

    /**
     * Clear the conversation history on the server.
     */
    fun resetConversation(callback: (Boolean, String) -> Unit) {
        val url = "${getBaseUrl()}/reset"
        val body = "{}".toRequestBody(JSON)

        val request = Request.Builder()
            .url(url)
            .post(body)
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback(false, "Reset failed: ${e.localizedMessage}")
            }
            override fun onResponse(call: Call, response: Response) {
                if (response.isSuccessful) {
                    callback(true, "Conversation history purged.")
                } else {
                    callback(false, "Purge failed with code ${response.code}")
                }
            }
        })
    }

    /**
     * Fetch server info from GET /ping — returns backend and model as a JSON string.
     */
    fun fetchServerInfo(callback: (Boolean, String) -> Unit) {
        val url = "${getBaseUrl()}/ping"
        val request = Request.Builder().url(url).get().build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback(false, "{}")
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    try {
                        val json = JSONObject(body)
                        val info = JSONObject().apply {
                            put("backend", json.optString("backend", "unknown"))
                            put("model", json.optString("model", "unknown"))
                        }
                        callback(true, info.toString())
                    } catch (e: Exception) {
                        callback(false, "{}")
                    }
                } else {
                    callback(false, "{}")
                }
            }
        })
    }

    /**
     * Fetch live metrics from GET /status — returns all footer-visible fields as JSON.
     */
    fun fetchLiveMetrics(callback: (Boolean, String) -> Unit) {
        val url = "${getBaseUrl()}/status"
        val request = Request.Builder().url(url).get().build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback(false, "{}")
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    try {
                        val json = JSONObject(body)
                        val info = JSONObject().apply {
                            put("backend", json.optString("backend", "unknown"))
                            put("model", json.optString("model", "unknown"))
                            put("msgs", json.optInt("messages_processed", 0))
                            put("uptime", json.optInt("uptime_seconds", 0))
                            put("history_len", json.optInt("history_length", 0))
                            put("tg_active", json.optString("telegram_bot", "inactive") == "active")
                            put("ollama_ok", json.optBoolean("ollama_connected", false))
                            put("memory_mb", json.optDouble("memory_usage_mb", 0.0))
                        }
                        callback(true, info.toString())
                    } catch (e: Exception) {
                        callback(false, "{}")
                    }
                } else {
                    callback(false, "{}")
                }
            }
        })
    }

    /**
     * Switch the AI backend at runtime (POST /switch).
     */
    fun switchBackend(backend: String, model: String?, callback: (Boolean, String) -> Unit) {
        val url = "${getBaseUrl()}/switch"
        val json = JSONObject().apply {
            put("backend", backend)
            if (!model.isNullOrBlank()) {
                put("model", model)
            }
        }
        val body = json.toString().toRequestBody(JSON)

        val request = Request.Builder()
            .url(url)
            .post(body)
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback(false, "Switch failed: ${e.localizedMessage ?: "Network error"}")
            }
            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: ""
                try {
                    val json = JSONObject(body)
                    val msg = json.optString("message", "Unknown result")
                    val success = json.optBoolean("success", response.isSuccessful)
                    callback(success, msg)
                } catch (e: Exception) {
                    callback(false, "Server responded but result unclear.")
                }
            }
        })
    }
}
