package com.ravenous.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URL
import java.util.concurrent.Executors

class AdBlockManager(
    private val activity: Activity,
    private val runtime: GeckoRuntime
) {
    class Addon(
        val name: String,
        val slug: String,
        val description: String,
        var id: String? = null
    ) {
        var extension: WebExtension? = null
        var action: WebExtension.Action? = null
        var message: String = ""

        val installed: Boolean get() = extension != null
        val enabled: Boolean get() = extension?.metaData?.enabled == true
    }

    val addons: MutableList<Addon> = mutableListOf(
        Addon("uBlock Origin", "ublock-origin", "An efficient ad and content blocker.", "uBlock0@raymondhill.net"),
        Addon("Privacy Badger", "privacy-badger17", "Blocks invisible trackers.", "jid1-MnnxcxisBPnSXQ@jetpack"),
        Addon("Dark Reader", "darkreader", "Dark mode for websites.", "addon@darkreader.org"),
        Addon("Bitwarden", "bitwarden-password-manager", "Secure password manager.", "{446900e4-71c2-419f-a6a7-df9c091e268b}"),
        Addon("Video Background Play Fix", "video-background-play-fix", "Keep supported videos playing in the background."),
        Addon("User-Agent Switcher", "user-agent-string-switcher", "Change the browser identity sent to websites.")
    )

    private val controller: WebExtensionController = runtime.webExtensionController
    private val prefs: SharedPreferences = activity.getSharedPreferences("ravenous_settings", Context.MODE_PRIVATE)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    var busy: Boolean = false
        private set
    private var closed: Boolean = false
    private var pendingAddon: Addon? = null
    private var permissionResult: GeckoResult<WebExtension.PermissionPromptResponse>? = null
    private var prompt: AlertDialog? = null

    var onChanged: (() -> Unit)? = null
    var onPopup: ((String?) -> GeckoSession?)? = null
    var onTogglePopup: ((String?) -> GeckoSession?)? = null
    var onOpenUrl: ((String) -> Unit)? = null
    var onNewTab: ((WebExtension.CreateTabDetails) -> GeckoSession?)? = null

    val installed: Boolean get() = addons[0].installed
    val enabled: Boolean get() = addons[0].enabled
    val status: String get() = state(addons[0])

    init {
        val extras = prefs.getStringSet("extra_addon_slugs", emptySet()) ?: emptySet()
        extras.sorted().forEach { slug ->
            if (addons.none { it.slug == slug }) {
                addons.add(Addon(slug, slug, "Mozilla Add-ons"))
            }
        }
        addons.forEach { addon ->
            addon.id = prefs.getString("addon_id_${addon.slug}", addon.id)
        }
        controller.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                if (closed || pendingAddon?.id != extension.id || activity.isFinishing || activity.isDestroyed) {
                    return GeckoResult.fromValue(
                        WebExtension.PermissionPromptResponse(false, false, false)
                    )
                }
                val result = GeckoResult<WebExtension.PermissionPromptResponse>()
                permissionResult = result
                val requested = (permissions.toList() + origins.toList() + dataCollectionPermissions.toList())
                    .joinToString("\n")
                val dialogTheme = if (prefs.getString("theme", "dark") == "light") {
                    android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                } else {
                    R.style.Theme_Ravenous_BraveDark_Dialog
                }
                prompt = AlertDialog.Builder(activity, dialogTheme)
                    .setTitle("Install ${pendingAddon?.name}?")
                    .setMessage("Review the requested access:\n\n$requested")
                    .setPositiveButton("Install") { _, _ -> answer(true) }
                    .setNegativeButton("Cancel") { _, _ -> answer(false) }
                    .setOnCancelListener { answer(false) }
                    .show()
                return result
            }
        })
        refresh()
    }

    fun state(addon: Addon): String {
        return addon.message.ifBlank {
            when {
                !addon.installed -> "Not installed"
                addon.enabled -> "Enabled"
                else -> "Disabled"
            }
        }
    }

    fun refresh() {
        if (busy || closed) return
        busy = true
        notifyChanged()
        controller.list().accept(
            { list ->
                if (!closed) {
                    addons.forEach { addon ->
                        addon.extension = null
                        addon.action = null
                        val match = list?.firstOrNull { it.id == addon.id }
                        if (match != null) bind(addon, match)
                        addon.message = ""
                    }
                    busy = false
                    notifyChanged()
                }
            },
            { error -> fail(null, "Could not refresh add-ons", error) }
        )
    }

    fun install() = install(addons[0])

    fun install(addon: Addon) {
        if (busy || closed || addon.installed) return
        busy = true
        pendingAddon = addon
        addon.message = "Checking Mozilla Add-ons…"
        notifyChanged()
        worker.execute {
            try {
                val conn = URL("https://addons.mozilla.org/api/v5/addons/addon/${addon.slug}/").openConnection().apply {
                    connectTimeout = 15_000
                    readTimeout = 15_000
                }
                val json = BufferedReader(InputStreamReader(conn.getInputStream(), Charsets.UTF_8)).use {
                    JSONObject(it.readText())
                }
                val guid = json.getString("guid")
                val fileUrl = json.getJSONObject("current_version").getJSONObject("file").getString("url")
                val parsed = URL(fileUrl)
                require(parsed.protocol == "https" && parsed.host == "addons.mozilla.org")
                main.post {
                    if (!closed) {
                        addon.id = guid
                        prefs.edit().putString("addon_id_${addon.slug}", guid).apply()
                        addon.message = "Downloading…"
                        notifyChanged()
                        controller.install(fileUrl).accept(
                            { ext ->
                                if (!closed) {
                                    if (ext != null) bind(addon, ext)
                                    addon.message = ""
                                    busy = false
                                    pendingAddon = null
                                    notifyChanged()
                                }
                            },
                            { err -> fail(addon, "Install failed or cancelled. Tap Add to retry.", err) }
                        )
                    }
                }
            } catch (e: Exception) {
                main.post {
                    fail(addon, "Could not download. Check your connection and retry.", e)
                }
            }
        }
    }

    fun downloadFromCatalog(input: String): String? {
        if (busy || closed) return "Please wait for the current add-on operation."
        val trimmed = input.trim()
        val slug = if (trimmed.startsWith("https://")) {
            val uri = Uri.parse(trimmed)
            val host = uri.host?.lowercase()?.removePrefix("www.")
            if (host != "addons.mozilla.org") return "Use a link from addons.mozilla.org."
            val segments = uri.pathSegments
            val idx = segments.indexOf("addon")
            if (idx >= 0) segments.getOrNull(idx + 1) else null
        } else {
            trimmed
        }
        if (slug == null || !Regex("[a-zA-Z0-9][a-zA-Z0-9_-]*").matches(slug)) {
            return "Enter a Mozilla add-on link or ID, such as ublock-origin."
        }
        var addon = addons.firstOrNull { it.slug == slug }
        if (addon == null) {
            addon = Addon(slug, slug, "Mozilla Add-ons")
            addons.add(addon)
            val extras = (prefs.getStringSet("extra_addon_slugs", emptySet()) ?: emptySet()).toMutableSet()
            extras.add(slug)
            prefs.edit().putStringSet("extra_addon_slugs", extras).apply()
        }
        if (addon.installed) return "This extension is already installed."
        install(addon)
        return null
    }

    fun toggle() = toggle(addons[0])

    fun toggle(addon: Addon) {
        val ext = addon.extension ?: return
        if (busy || closed) return
        busy = true
        addon.message = "Applying…"
        notifyChanged()
        val result = if (addon.enabled) {
            controller.disable(ext, WebExtensionController.EnableSource.USER)
        } else {
            controller.enable(ext, WebExtensionController.EnableSource.USER)
        }
        result.accept(
            { updated ->
                if (!closed) {
                    if (updated != null) bind(addon, updated)
                    addon.message = ""
                    busy = false
                    notifyChanged()
                }
            },
            { err -> fail(addon, "Could not change add-on state", err) }
        )
    }

    fun open(addon: Addon) {
        if (!addon.enabled || closed) return
        val action = addon.action
        val optionsUrl = addon.extension?.metaData?.optionsPageUrl
        when {
            !optionsUrl.isNullOrBlank() -> onOpenUrl?.invoke(optionsUrl)
            action != null -> action.click()
            else -> Toast.makeText(activity, "This add-on has no settings page", Toast.LENGTH_SHORT).show()
        }
    }

    fun openPopup(addon: Addon) {
        if (!addon.enabled || closed) return
        val action = addon.action
        if (action != null) {
            action.click()
        } else {
            open(addon)
        }
    }

    fun close() {
        closed = true
        onChanged = null
        onPopup = null
        onTogglePopup = null
        onOpenUrl = null
        onNewTab = null
        answer(false)
        prompt?.dismiss()
        controller.setPromptDelegate(null)
        addons.forEach { addon ->
            addon.extension?.setActionDelegate(null)
            addon.extension?.setTabDelegate(null)
        }
        worker.shutdownNow()
    }

    private fun bind(addon: Addon, extension: WebExtension) {
        addon.extension = extension
        extension.setActionDelegate(object : WebExtension.ActionDelegate {
            override fun onBrowserAction(
                extension: WebExtension,
                session: GeckoSession?,
                action: WebExtension.Action
            ) {
                addon.action = action
            }

            override fun onOpenPopup(
                extension: WebExtension,
                action: WebExtension.Action
            ): GeckoResult<GeckoSession>? = onPopup?.invoke(addon.name)?.let { GeckoResult.fromValue(it) }

            override fun onTogglePopup(
                extension: WebExtension,
                action: WebExtension.Action
            ): GeckoResult<GeckoSession>? {
                val handler = onTogglePopup ?: onPopup
                return handler?.invoke(addon.name)?.let { GeckoResult.fromValue(it) }
            }
        })
        extension.setTabDelegate(object : WebExtension.TabDelegate {
            override fun onNewTab(
                source: WebExtension,
                createDetails: WebExtension.CreateTabDetails
            ): GeckoResult<GeckoSession>? = onNewTab?.invoke(createDetails)?.let { GeckoResult.fromValue(it) }

            override fun onOpenOptionsPage(extension: WebExtension) {
                extension.metaData.optionsPageUrl?.let { onOpenUrl?.invoke(it) }
            }
        })
    }

    private fun answer(allow: Boolean) {
        permissionResult?.complete(WebExtension.PermissionPromptResponse(allow, false, false))
        permissionResult = null
    }

    private fun fail(addon: Addon?, message: String, error: Throwable?) {
        if (closed) return
        busy = false
        pendingAddon = null
        (addon ?: addons[0]).message = message
        Log.w("RavenousAddons", message, error)
        notifyChanged()
    }

    private fun notifyChanged() {
        if (!closed) main.post { if (!closed) onChanged?.invoke() }
    }
}
