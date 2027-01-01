package com.ravenous.browser

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension

/**
 * Native bridge for the built-in zero-flicker AMOLED Webpages WebExtension.
 * Uses GeckoView's contentScripts.register(runAt = "document_start") + live insertCSS/removeCSS
 * so pages paint pure #000000 black immediately with zero white flash or blind invert glitches.
 */
class AmoledThemeManager(context: Context, runtime: GeckoRuntime) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("ravenous_settings", Context.MODE_PRIVATE)
    private var port: WebExtension.Port? = null
    private var extension: WebExtension? = null
    private var currentEnabled: Boolean = prefs.getBoolean(PREF_KEY, false)

    init {
        runtime.webExtensionController
            .ensureBuiltIn(
                "resource://android/assets/amoled-theme/",
                EXTENSION_ID
            )
            .accept(
                { ext ->
                    if (ext == null) return@accept
                    extension = ext
                    ext.setMessageDelegate(
                        object : WebExtension.MessageDelegate {
                            override fun onMessage(
                                nativeApp: String,
                                message: Any,
                                sender: WebExtension.MessageSender
                            ): GeckoResult<Any>? {
                                val json = message as? JSONObject
                                return if (json?.optString("action") == "getState") {
                                    GeckoResult.fromValue(JSONObject().put("enabled", currentEnabled))
                                } else {
                                    null
                                }
                            }

                            override fun onConnect(connectedPort: WebExtension.Port) {
                                port = connectedPort
                                connectedPort.setDelegate(object : WebExtension.PortDelegate {
                                    override fun onDisconnect(p: WebExtension.Port) {
                                        if (port === p) port = null
                                    }

                                    override fun onPortMessage(message: Any, p: WebExtension.Port) = Unit
                                })
                                pushState()
                            }
                        },
                        NATIVE_APP
                    )
                },
                { /* Ignore initialization errors */ }
            )
    }

    fun isEnabled(): Boolean = currentEnabled

    fun setEnabled(enabled: Boolean) {
        currentEnabled = enabled
        prefs.edit().putBoolean(PREF_KEY, enabled).apply()
        pushState()
    }

    private fun pushState() {
        runCatching {
            port?.postMessage(JSONObject().put("enabled", currentEnabled))
        }
    }

    fun close() {
        extension?.setMessageDelegate(null, NATIVE_APP)
        port = null
        extension = null
    }

    companion object {
        const val PREF_KEY = "amoled_webpages"
        const val EXTENSION_ID = "amoled-theme@ravenous.browser"
        private const val NATIVE_APP = "ravenousAmoled"
    }
}
