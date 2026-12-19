package com.ravenous.browser

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

class MagnetGrabber(runtime: GeckoRuntime) {
    private val sessions = LinkedHashSet<GeckoSession>()
    private val ports = LinkedHashMap<GeckoSession, WebExtension.Port>()
    private val callbacks = LinkedHashMap<GeckoSession, (List<Pair<String, String>>?) -> Unit>()
    private val handler = Handler(Looper.getMainLooper())
    private var extension: WebExtension? = null

    init {
        runtime.webExtensionController
            .ensureBuiltIn(
                "resource://android/assets/torrent-grabber/",
                "torrent-grabber@ravenous.browser"
            )
            .accept(
                { ext ->
                    extension = ext
                    sessions.toList().forEach { attach(it) }
                },
                { /* Ignore initialization errors */ }
            )
    }

    fun attach(session: GeckoSession) {
        sessions.add(session)
        val ext = extension ?: return
        session.webExtensionController.setMessageDelegate(
            ext,
            object : WebExtension.MessageDelegate {
                override fun onConnect(port: WebExtension.Port) {
                    ports[session] = port
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onDisconnect(port: WebExtension.Port) {
                            if (ports[session] === port) {
                                ports.remove(session)
                            }
                        }

                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            val json = message as? JSONObject ?: return
                            val arr = json.optJSONArray("links") ?: return
                            val links = (0 until arr.length()).mapNotNull { i ->
                                val item = arr.optJSONObject(i) ?: return@mapNotNull null
                                val url = item.optString("url")
                                if (!url.startsWith("magnet:?", ignoreCase = true)) {
                                    return@mapNotNull null
                                }
                                val title = item.optString("title", "Magnet link")
                                title to url
                            }
                            callbacks.remove(session)?.invoke(links)
                        }
                    })
                }
            },
            "ravenousTorrent"
        )
    }

    fun scan(session: GeckoSession, callback: (List<Pair<String, String>>?) -> Unit) {
        val port = ports[session]
        if (port == null) {
            callback(null)
            return
        }
        callbacks[session] = callback
        port.postMessage(JSONObject().put("action", "scan"))
        handler.postDelayed(
            {
                if (callbacks[session] === callback) {
                    callbacks.remove(session)?.invoke(null)
                }
            },
            4000L
        )
    }

    fun close() {
        callbacks.clear()
        ports.clear()
        sessions.clear()
        handler.removeCallbacksAndMessages(null)
    }
}
