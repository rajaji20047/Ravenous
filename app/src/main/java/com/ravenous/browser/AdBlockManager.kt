package com.ravenous.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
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
        var name: String,
        val slug: String,
        var description: String,
        var id: String? = null,
        val recommended: Boolean = false
    ) {
        var extension: WebExtension? = null
        var action: WebExtension.Action? = null
        var pageAction: WebExtension.Action? = null
        var iconBitmap: Bitmap? = null
        var version: String = ""
        var creator: String = ""
        var message: String = ""

        val installed: Boolean get() = extension != null
        val enabled: Boolean get() = extension?.metaData?.enabled == true
        val allowedInPrivate: Boolean get() = extension?.metaData?.allowedInPrivateBrowsing == true
        val optionsUrl: String? get() = extension?.metaData?.optionsPageUrl
        val badgeText: String get() = action?.badgeText?.takeIf { it.isNotBlank() }
            ?: pageAction?.badgeText?.takeIf { it.isNotBlank() }
            ?: ""
        val activeAction: WebExtension.Action? get() = action ?: pageAction
    }

    val addons: MutableList<Addon> = mutableListOf(
        Addon("uBlock Origin", "ublock-origin", "An efficient ad and content blocker.", "uBlock0@raymondhill.net", recommended = true),
        Addon("Privacy Badger", "privacy-badger17", "Blocks invisible trackers.", "jid1-MnnxcxisBPnSXQ@jetpack", recommended = true),
        Addon("Dark Reader", "darkreader", "Dark mode for websites.", "addon@darkreader.org", recommended = true),
        Addon("Bitwarden", "bitwarden-password-manager", "Secure password manager.", "{446900e4-71c2-419f-a6a7-df9c091e268b}", recommended = true),
        Addon("Video Background Play Fix", "video-background-play-fix", "Keep supported videos playing in the background.", recommended = true),
        Addon("User-Agent Switcher", "user-agent-string-switcher", "Change the browser identity sent to websites.", recommended = true)
    )

    private val controller: WebExtensionController = runtime.webExtensionController
    private val prefs: SharedPreferences = activity.getSharedPreferences("ravenous_settings", Context.MODE_PRIVATE)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val attachedSessions = LinkedHashSet<GeckoSession>()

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
    var onCloseTab: ((GeckoSession) -> Unit)? = null
    var onUpdateTab: ((GeckoSession, WebExtension.UpdateTabDetails) -> Unit)? = null

    val installed: Boolean get() = addons.firstOrNull()?.installed == true
    val enabled: Boolean get() = addons.firstOrNull()?.enabled == true
    val status: String get() = addons.firstOrNull()?.let { state(it) } ?: "Not installed"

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
                if (closed || activity.isFinishing || activity.isDestroyed) {
                    return GeckoResult.fromValue(
                        WebExtension.PermissionPromptResponse(false, false, false)
                    )
                }
                val result = GeckoResult<WebExtension.PermissionPromptResponse>()
                permissionResult = result
                val extName = extension.metaData.name?.takeIf { it.isNotBlank() }
                    ?: pendingAddon?.name
                    ?: extension.id
                val version = extension.metaData.version.takeIf { it.isNotBlank() }?.let { " v$it" } ?: ""
                val requested = (permissions.toList() + origins.toList() + dataCollectionPermissions.toList())
                    .filter { it.isNotBlank() }
                    .distinct()
                val permText = if (requested.isEmpty()) {
                    "No special permissions requested."
                } else {
                    requested.joinToString("\n• ", prefix = "• ")
                }
                val privateBox = CheckBox(activity).apply {
                    text = "Allow in Private Browsing"
                    isChecked = false
                    setPadding(0, dp(12), 0, 0)
                }
                val container = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(8), dp(20), dp(4))
                    addView(TextView(activity).apply {
                        text = "Requested access:\n\n$permText"
                        textSize = 13f
                    })
                    addView(privateBox)
                }
                prompt?.dismiss()
                val dlg = AlertDialog.Builder(activity, dialogTheme())
                    .setTitle("Add $extName$version?")
                    .setView(container)
                    .setPositiveButton("Add") { _, _ ->
                        answer(true, privateBox.isChecked, false)
                    }
                    .setNegativeButton("Cancel") { _, _ ->
                        answer(false, false, false)
                    }
                    .setOnCancelListener {
                        answer(false, false, false)
                    }
                    .show()
                prompt = dlg
                return result
            }

            override fun onUpdatePrompt(
                extension: WebExtension,
                newPermissions: Array<out String>,
                newOrigins: Array<out String>,
                newDataCollectionPermissions: Array<out String>
            ): GeckoResult<AllowOrDeny> {
                if (closed || activity.isFinishing || activity.isDestroyed) {
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                val result = GeckoResult<AllowOrDeny>()
                val extName = extension.metaData.name?.takeIf { it.isNotBlank() } ?: extension.id
                val requested = (newPermissions.toList() + newOrigins.toList() + newDataCollectionPermissions.toList())
                    .filter { it.isNotBlank() }
                    .distinct()
                val msg = if (requested.isEmpty()) {
                    "$extName wants to update."
                } else {
                    "$extName needs new permissions to update:\n\n• " + requested.joinToString("\n• ")
                }
                AlertDialog.Builder(activity, dialogTheme())
                    .setTitle("Update $extName?")
                    .setMessage(msg)
                    .setPositiveButton("Update") { _, _ -> result.complete(AllowOrDeny.ALLOW) }
                    .setNegativeButton("Cancel") { _, _ -> result.complete(AllowOrDeny.DENY) }
                    .setOnCancelListener { result.complete(AllowOrDeny.DENY) }
                    .show()
                return result
            }

            override fun onOptionalPrompt(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>
            ): GeckoResult<AllowOrDeny> {
                if (closed || activity.isFinishing || activity.isDestroyed) {
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                val result = GeckoResult<AllowOrDeny>()
                val extName = extension.metaData.name?.takeIf { it.isNotBlank() } ?: extension.id
                val requested = (permissions.toList() + origins.toList() + dataCollectionPermissions.toList())
                    .filter { it.isNotBlank() }
                    .distinct()
                val msg = if (requested.isEmpty()) {
                    "$extName is requesting additional access."
                } else {
                    "$extName is requesting:\n\n• " + requested.joinToString("\n• ")
                }
                AlertDialog.Builder(activity, dialogTheme())
                    .setTitle("Allow extra access?")
                    .setMessage(msg)
                    .setPositiveButton("Allow") { _, _ -> result.complete(AllowOrDeny.ALLOW) }
                    .setNegativeButton("Deny") { _, _ -> result.complete(AllowOrDeny.DENY) }
                    .setOnCancelListener { result.complete(AllowOrDeny.DENY) }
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
                addon.enabled -> {
                    val v = addon.version.takeIf { it.isNotBlank() }?.let { " · v$it" } ?: ""
                    val priv = if (addon.allowedInPrivate) " · Private on" else ""
                    "Enabled$v$priv"
                }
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
                        addon.pageAction = null
                        addon.message = ""
                    }
                    // Bind matching extensions and auto-discover extensions installed from AMO / .xpi
                    list?.forEach { ext ->
                        if (ext.id in BUILTIN_EXTENSION_IDS) return@forEach
                        val existing = addons.firstOrNull { it.id == ext.id }
                        val target = existing ?: Addon(
                            name = ext.metaData.name?.takeIf { it.isNotBlank() } ?: ext.id,
                            slug = ext.id,
                            description = ext.metaData.description?.takeIf { it.isNotBlank() } ?: "Installed extension",
                            id = ext.id,
                            recommended = false
                        ).also { addons.add(it) }
                        bind(target, ext)
                    }
                    // Drop uninstalled non-recommended discovered items whose id isn't in extras
                    val extras = prefs.getStringSet("extra_addon_slugs", emptySet()) ?: emptySet()
                    addons.removeAll { !it.recommended && !it.installed && it.slug !in extras }
                    busy = false
                    notifyChanged()
                }
            },
            { error -> fail(null, "Could not refresh add-ons", error) }
        )
    }

    fun install() = addons.firstOrNull()?.let { install(it) }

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
                val host = parsed.host.lowercase()
                require(
                    parsed.protocol == "https" &&
                        (host == "addons.mozilla.org" || host.endsWith(".mozilla.org") || host.endsWith(".mozilla.net"))
                )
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

    fun installFromUrl(url: String) {
        if (busy || closed) {
            Toast.makeText(activity, "Please wait for the current add-on operation.", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = Uri.parse(url.trim())
        if (uri.scheme !in listOf("https", "file", "content")) {
            Toast.makeText(activity, "Only HTTPS or local .xpi extensions are supported.", Toast.LENGTH_SHORT).show()
            return
        }
        busy = true
        notifyChanged()
        controller.install(url.trim()).accept(
            { ext ->
                if (!closed) {
                    busy = false
                    pendingAddon = null
                    if (ext != null) {
                        Toast.makeText(activity, "Installed ${ext.metaData.name ?: ext.id}", Toast.LENGTH_SHORT).show()
                    }
                    refresh()
                }
            },
            { err ->
                if (!closed) {
                    busy = false
                    pendingAddon = null
                    Log.w("RavenousAddons", "Direct XPI install failed", err)
                    Toast.makeText(activity, "Extension install failed or cancelled.", Toast.LENGTH_SHORT).show()
                    notifyChanged()
                }
            }
        )
    }

    fun downloadFromCatalog(input: String): String? {
        if (busy || closed) return "Please wait for the current add-on operation."
        val trimmed = input.trim()
        if (trimmed.endsWith(".xpi", ignoreCase = true) && trimmed.startsWith("https://", ignoreCase = true)) {
            installFromUrl(trimmed)
            return null
        }
        val slug = if (trimmed.startsWith("https://", ignoreCase = true)) {
            val uri = Uri.parse(trimmed)
            val host = uri.host?.lowercase()?.removePrefix("www.")
            if (host != "addons.mozilla.org") return "Use an addons.mozilla.org link, .xpi URL, or slug."
            val segments = uri.pathSegments
            val idx = segments.indexOf("addon")
            if (idx >= 0) segments.getOrNull(idx + 1) else null
        } else {
            trimmed
        }
        if (slug == null || !Regex("[a-zA-Z0-9][a-zA-Z0-9_-]*").matches(slug)) {
            return "Enter a Mozilla add-on link, .xpi URL, or ID (e.g. ublock-origin)."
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

    fun toggle() = addons.firstOrNull()?.let { toggle(it) }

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

    fun setPrivateBrowsing(addon: Addon, allowed: Boolean) {
        val ext = addon.extension ?: return
        if (busy || closed) return
        busy = true
        addon.message = "Updating…"
        notifyChanged()
        controller.setAllowedInPrivateBrowsing(ext, allowed).accept(
            { updated ->
                if (!closed) {
                    if (updated != null) bind(addon, updated)
                    addon.message = ""
                    busy = false
                    notifyChanged()
                }
            },
            { err -> fail(addon, "Could not update Private Browsing access", err) }
        )
    }

    fun uninstall(addon: Addon) {
        val ext = addon.extension ?: return
        if (busy || closed) return
        busy = true
        addon.message = "Removing…"
        notifyChanged()
        controller.uninstall(ext).accept(
            {
                if (!closed) {
                    addon.extension = null
                    addon.action = null
                    addon.pageAction = null
                    addon.iconBitmap = null
                    addon.message = ""
                    val extras = (prefs.getStringSet("extra_addon_slugs", emptySet()) ?: emptySet()).toMutableSet()
                    if (extras.remove(addon.slug)) {
                        prefs.edit().putStringSet("extra_addon_slugs", extras).apply()
                    }
                    if (!addon.recommended) {
                        addons.remove(addon)
                    }
                    busy = false
                    notifyChanged()
                }
            },
            { err -> fail(addon, "Could not remove add-on", err) }
        )
    }

    fun open(addon: Addon) {
        if (!addon.enabled || closed) return
        val action = addon.activeAction
        val optionsUrl = addon.optionsUrl
        when {
            !optionsUrl.isNullOrBlank() -> onOpenUrl?.invoke(optionsUrl)
            action != null -> action.click()
            else -> Toast.makeText(activity, "This add-on has no settings page", Toast.LENGTH_SHORT).show()
        }
    }

    fun openPopup(addon: Addon) {
        if (!addon.enabled || closed) return
        val action = addon.activeAction
        if (action != null) {
            action.click()
        } else {
            open(addon)
        }
    }

    fun attachSession(session: GeckoSession) {
        attachedSessions.add(session)
        addons.forEach { addon ->
            addon.extension?.let { attachExtensionToSession(addon, it, session) }
        }
    }

    fun detachSession(session: GeckoSession) {
        attachedSessions.remove(session)
    }

    fun setTabActive(session: GeckoSession, active: Boolean) {
        if (!closed) {
            runCatching { controller.setTabActive(session, active) }
        }
    }

    fun close() {
        closed = true
        onChanged = null
        onPopup = null
        onTogglePopup = null
        onOpenUrl = null
        onNewTab = null
        onCloseTab = null
        onUpdateTab = null
        answer(false, false, false)
        prompt?.dismiss()
        controller.setPromptDelegate(null)
        addons.forEach { addon ->
            addon.extension?.setActionDelegate(null)
            addon.extension?.setTabDelegate(null)
        }
        attachedSessions.clear()
        worker.shutdownNow()
    }

    private fun attachExtensionToSession(addon: Addon, extension: WebExtension, session: GeckoSession) {
        runCatching {
            session.webExtensionController.setTabDelegate(
                extension,
                object : WebExtension.SessionTabDelegate {
                    override fun onCloseTab(source: WebExtension?, s: GeckoSession): GeckoResult<AllowOrDeny> {
                        main.post { onCloseTab?.invoke(s) }
                        return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                    }

                    override fun onUpdateTab(
                        ext: WebExtension,
                        s: GeckoSession,
                        details: WebExtension.UpdateTabDetails
                    ): GeckoResult<AllowOrDeny> {
                        main.post { onUpdateTab?.invoke(s, details) }
                        return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                    }
                }
            )
            session.webExtensionController.setActionDelegate(
                extension,
                object : WebExtension.ActionDelegate {
                    override fun onBrowserAction(
                        ext: WebExtension,
                        s: GeckoSession?,
                        action: WebExtension.Action
                    ) {
                        addon.action = action
                        notifyChanged()
                    }

                    override fun onPageAction(
                        ext: WebExtension,
                        s: GeckoSession?,
                        action: WebExtension.Action
                    ) {
                        addon.pageAction = action
                        notifyChanged()
                    }
                }
            )
        }
    }

    private fun bind(addon: Addon, extension: WebExtension) {
        addon.extension = extension
        addon.id = extension.id
        extension.metaData.name?.takeIf { it.isNotBlank() }?.let { addon.name = it }
        extension.metaData.description?.takeIf { it.isNotBlank() }?.let { addon.description = it }
        addon.version = extension.metaData.version
        addon.creator = extension.metaData.creatorName ?: ""
        runCatching {
            extension.metaData.icon?.getBitmap(96)?.accept(
                { bmp ->
                    if (!closed && bmp != null) {
                        addon.iconBitmap = bmp
                        notifyChanged()
                    }
                },
                { }
            )
        }
        extension.setActionDelegate(object : WebExtension.ActionDelegate {
            override fun onBrowserAction(
                extension: WebExtension,
                session: GeckoSession?,
                action: WebExtension.Action
            ) {
                addon.action = action
                notifyChanged()
            }

            override fun onPageAction(
                extension: WebExtension,
                session: GeckoSession?,
                action: WebExtension.Action
            ) {
                addon.pageAction = action
                notifyChanged()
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
        attachedSessions.toList().forEach { s ->
            attachExtensionToSession(addon, extension, s)
        }
    }

    private fun answer(allow: Boolean, allowPrivate: Boolean, allowData: Boolean) {
        permissionResult?.complete(
            WebExtension.PermissionPromptResponse(allow, allowPrivate, allowData)
        )
        permissionResult = null
    }

    private fun fail(addon: Addon?, message: String, error: Throwable?) {
        if (closed) return
        busy = false
        pendingAddon = null
        (addon ?: addons.firstOrNull())?.message = message
        Log.w("RavenousAddons", message, error)
        notifyChanged()
    }

    private fun dialogTheme(): Int =
        if (prefs.getString("theme", "dark") == "light") {
            android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        } else {
            R.style.Theme_Ravenous_BraveDark_Dialog
        }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).toInt()

    private fun notifyChanged() {
        if (!closed) main.post { if (!closed) onChanged?.invoke() }
    }

    companion object {
        const val AMO_STORE_URL = "https://addons.mozilla.org/android/"
        private val BUILTIN_EXTENSION_IDS = setOf(
            "torrent-grabber@ravenous.browser",
            AmoledThemeManager.EXTENSION_ID
        )
    }
}
