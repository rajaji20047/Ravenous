package com.ravenous.browser

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.Formatter
import android.util.Patterns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Reconstructed from Ravenous_1.0.apk (com.ravenous.browser.MainActivity).
 *
 * Full programmatic Android Views + GeckoView browser UI with tabs, private browsing,
 * bookmarks, history, downloads, integrated torrent panel, AMO add-ons, QR/voice search,
 * theming/accents, custom wallpaper, and privacy controls.
 *
 * Exact Dalvik bytecode for all 368 classes (including custom SwipeTabCard / TabZoomOverlay
 * animations) is preserved under _analysis/disasm/MainActivity.smali.
 */
class MainActivity : ComponentActivity() {

    private class BrowserTab(
        val session: GeckoSession,
        val privateMode: Boolean,
        var title: String = "New tab",
        var url: String = "",
        var pendingUrl: String? = null,
        var atHome: Boolean = true,
        var hasPage: Boolean = false,
        var manualHome: Boolean = false,
        var loading: Boolean = false,
        var progress: Int = 0,
        var canBack: Boolean = false,
        var canForward: Boolean = false,
        var mediaFullscreen: Boolean = false,
        var pageFullscreen: Boolean = false,
        var activateWhenReady: Boolean = false,
        var scrollY: Int = 0,
        var preview: Bitmap? = null,
        var parentSession: GeckoSession? = null,
        var security: GeckoSession.ProgressDelegate.SecurityInformation? = null
    )

    private data class SettingsCategory(
        val page: String,
        val title: String,
        val subtitle: String,
        val icon: Int
    )

    private val preferences: SharedPreferences by lazy {
        getSharedPreferences("ravenous_settings", Context.MODE_PRIVATE)
    }
    private val downloads: BrowserDownloads by lazy { BrowserDownloads(this) }
    private val downloadHandler = Handler(Looper.getMainLooper())
    private val downloadWorker = Executors.newSingleThreadExecutor()
    private var downloadRefresh: Runnable? = null

    private val privateSurface = Color.rgb(25, 20, 38)
    private val privatePanel = Color.rgb(44, 35, 61)
    private val privateAccent = Color.rgb(195, 164, 255)

    private val searchEngines = linkedMapOf(
        "Google" to "https://www.google.com/search?q=",
        "DuckDuckGo" to "https://duckduckgo.com/?q=",
        "Bing" to "https://www.bing.com/search?q=",
        "Qwant" to "https://www.qwant.com/?q="
    )

    private lateinit var engine: GeckoRuntime
    private lateinit var adBlocker: AdBlockManager
    private lateinit var browserRoot: LinearLayout
    private lateinit var browser: PullToRefreshGeckoView
    private lateinit var home: FrameLayout
    private lateinit var homeBackdrop: View
    private lateinit var homeWallpaperView: ImageView
    private lateinit var pageBar: LinearLayout
    private lateinit var addressPill: LinearLayout
    private lateinit var addressDivider: View
    private lateinit var bottomDock: LinearLayout
    private lateinit var bottomDivider: View
    private lateinit var bottomToolbar: LinearLayout
    private lateinit var viewport: FrameLayout
    private lateinit var homeShortcutsContainer: LinearLayout
    private lateinit var address: EditText
    private lateinit var addressSuggestions: LinearLayout
    private lateinit var clearAddressButton: ImageButton
    private lateinit var siteInfoButton: ImageButton
    private lateinit var qrButton: ImageButton
    private lateinit var homeToolbarButton: ImageButton
    private lateinit var pinnedExtensionsContainer: LinearLayout
    private lateinit var menuToolbarButton: TextView
    private lateinit var pageSpinner: ProgressBar
    private lateinit var engineSelector: TextView
    private lateinit var back: TextView
    private lateinit var forward: TextView
    private lateinit var tabCounter: TextView
    private lateinit var addressTabCounter: TextView
    private lateinit var bookmarkButton: ImageButton
    private lateinit var pullIndicator: FrameLayout
    private lateinit var pullSpinner: ProgressBar
    private lateinit var pullIcon: ImageView
    private var bookmarkNotice: LinearLayout? = null
    private var bookmarkNoticeUrl: String = ""
    private val dismissBookmarkNotice = Runnable { hideBookmarkNotice() }

    private val openTabs = mutableListOf<BrowserTab>()
    private var activeTabIndex = 0
    private var editingAddress = false
    private var landscapeAddressHidden = false
    private var renderedPrivateMode = false
    private var restoringTabs = false
    private var scanningQr = false
    private var toolbarCollapsed = false
    private var toolbarAnimator: ValueAnimator? = null
    private var downloadsSettingsVisible = false
    private var settingsPage = "main"
    private var bottomSystemInset = 0
    private var activeExtensionTitle: String? = null
    private val activePermissionKeys = HashSet<String>()
    private var pendingFilePrompt: ((List<Uri>?) -> Unit)? = null

    private val singleFilePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val cb = pendingFilePrompt
        pendingFilePrompt = null
        cb?.invoke(if (uri != null) listOf(uri) else null)
    }

    private val multiFilePicker = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        val cb = pendingFilePrompt
        pendingFilePrompt = null
        cb?.invoke(if (uris.isNotEmpty()) uris else null)
    }

    private var settingsDialog: Dialog? = null
    private var tabsDialog: Dialog? = null
    private var downloadsDialog: ComponentDialog? = null
    private var extensionsDialog: Dialog? = null
    private var torrentsDialog: ComponentDialog? = null
    private var linkContextDialog: Dialog? = null
    private var extensionDialog: Dialog? = null
    private var extensionSession: GeckoSession? = null
    private var lastActiveSession: GeckoSession? = null
    private var magnetGrabber: MagnetGrabber? = null
    private var amoledTheme: AmoledThemeManager? = null

    private val downloadCompleteReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == DownloadManager.ACTION_DOWNLOAD_COMPLETE && !downloadWorker.isShutdown) {
                runCatching { downloadWorker.execute { downloads.startQueued() } }
            }
        }
    }

    private val homeVoiceSearch = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                loadInput(spoken)
            }
        }
    }

    private val torrentPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@registerForActivityResult
        runCatching {
            val temp = File.createTempFile("torrent-import-", ".torrent", cacheDir)
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output -> input.copyTo(output) }
            } ?: error("Could not open selected file")
            TorrentService.command(this, "file", value = temp.absolutePath)
        }.onFailure {
            toast(it.message ?: "Could not import torrent file")
        }
    }

    private val wallpaperPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri ?: return@registerForActivityResult
        WallpaperStore.importImage(this, uri) { ok ->
            if (ok) {
                applyWallpaper()
                toast("Wallpaper updated")
            } else {
                toast("Could not load wallpaper image")
            }
        }
    }

    private val currentTab: BrowserTab
        get() = openTabs.getOrNull(activeTabIndex) ?: createTab(false).also { openTabs.add(it) }

    private val isPrivateActive: Boolean
        get() = openTabs.getOrNull(activeTabIndex)?.privateMode == true

    private val isLightTheme: Boolean
        get() = !isPrivateActive && preferences.getString("theme", "dark") == "light"

    private val accentColor: Int
        get() = if (isPrivateActive) {
            privateAccent
        } else {
            runCatching {
                Color.parseColor(preferences.getString("accent", "#FF1841") ?: "#FF1841")
            }.getOrDefault(Color.parseColor("#FF1841"))
        }

    private val surfaceColor: Int
        get() = GlassUi.surface(isLightTheme, isPrivateActive)

    private val panelColor: Int
        get() = GlassUi.panelFill(isLightTheme, isPrivateActive)

    private val inkColor: Int
        get() = GlassUi.ink(isLightTheme)

    private val mutedColor: Int
        get() = GlassUi.muted(isLightTheme)

    private val dividerColor: Int
        get() = GlassUi.divider(isLightTheme, isPrivateActive)

    private fun glassCard(radiusDp: Int = 18): GradientDrawable =
        GlassUi.glassCard(resources.displayMetrics.density, isLightTheme, isPrivateActive, radiusDp)

    private fun glassPill(radiusDp: Int = 24): GradientDrawable =
        GlassUi.glassPill(resources.displayMetrics.density, isLightTheme, isPrivateActive, radiusDp)

    private fun glassSheet(radiusDp: Int = 22): GradientDrawable =
        GlassUi.glassSheet(resources.displayMetrics.density, isLightTheme, isPrivateActive, radiusDp)

    private fun glassAccentBtn(bg: Int = accentColor, radiusDp: Int = 14): GradientDrawable =
        GlassUi.glassAccentButton(resources.displayMetrics.density, bg, radiusDp)

    private fun onAccentColor(bg: Int = accentColor): Int = GlassUi.onAccent(bg)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        ContextCompat.registerReceiver(
            this,
            downloadCompleteReceiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }

        engine = runtime ?: GeckoRuntime.create(applicationContext).also { runtime = it }
        magnetGrabber = MagnetGrabber(engine)
        amoledTheme = AmoledThemeManager(this, engine)

        openTabs.clear()
        buildBrowserUi()
        restoringTabs = true
        restoreTabs()
        restoringTabs = false

        adBlocker = AdBlockManager(this, engine).apply {
            onChanged = { updateExtensionPinIcon() }
            onPopup = { title -> openExtensionPopup(title) }
            onTogglePopup = { title ->
                val current = extensionDialog
                if (current != null && current.isShowing && activeExtensionTitle == title) {
                    current.dismiss()
                    null
                } else {
                    openExtensionPopup(title)
                }
            }
            onNewTab = { details ->
                dismissAllOverlays()
                val tab = createTab(currentTab.privateMode, openSession = false)
                val targetUrl = details.url
                tab.url = targetUrl.orEmpty()
                tab.atHome = false
                tab.hasPage = true
                openTabs.add(tab)
                selectTab(openTabs.lastIndex)
                // TabDelegate.onNewTab requires an UNOPENED GeckoSession; GeckoView opens and loads details.url
                tab.session
            }
            onOpenUrl = { url ->
                dismissAllOverlays()
                val tab = createTab(currentTab.privateMode, openSession = true).apply {
                    this.url = url
                    atHome = false
                    hasPage = true
                }
                openTabs.add(tab)
                selectTab(openTabs.lastIndex)
                tab.session.loadUri(url)
            }
            onCloseTab = { s ->
                val idx = openTabs.indexOfFirst { it.session === s }
                if (idx >= 0) closeTabAt(idx)
            }
            onUpdateTab = { s, details ->
                val idx = openTabs.indexOfFirst { it.session === s }
                if (idx >= 0) {
                    val t = openTabs[idx]
                    val newUrl = details.url
                    if (!newUrl.isNullOrBlank()) {
                        t.url = newUrl
                        t.atHome = false
                        t.hasPage = true
                        t.manualHome = false
                        s.loadUri(newUrl)
                    }
                    if (details.active == true) {
                        dismissAllOverlays()
                        selectTab(idx)
                    }
                }
            }
        }
        openTabs.forEach { adBlocker.attachSession(it.session) }

        PrivacyOptions.apply(engine, preferences, openTabs.map { it.session })
        selectTab(activeTabIndex.coerceIn(0, openTabs.lastIndex))
        updateTabCounter()
        updateBookmarkButton()

        if (savedInstanceState == null) {
            openIncomingAddress(intent)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                navigateBack(fromSystemGesture = true)
            }
        })
    }

    private fun navigateBack(fromSystemGesture: Boolean) {
        val tab = currentTab
        when {
            tab.mediaFullscreen || tab.pageFullscreen -> {
                tab.session.exitFullScreen()
                tab.mediaFullscreen = false
                tab.pageFullscreen = false
                updateFullscreenUi()
            }
            editingAddress -> {
                editingAddress = false
                address.clearFocus()
                hideKeyboard()
                addressSuggestions.visibility = View.GONE
                updateButtons()
            }
            !tab.atHome && tab.canBack -> {
                tab.session.goBack()
            }
            !tab.atHome -> {
                val parent = tab.parentSession
                val parentIdx = if (parent != null) openTabs.indexOfFirst { it.session === parent } else -1
                if (parentIdx >= 0 && openTabs.size > 1) {
                    val childIdx = openTabs.indexOf(tab)
                    if (childIdx >= 0) closeTabAt(childIdx, preferredNextSession = parent)
                } else {
                    showHome(true, stopLoad = true)
                }
            }
            fromSystemGesture -> {
                finish()
            }
            tab.hasPage && tab.url.isNotBlank() -> {
                showHome(false)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openIncomingAddress(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val landscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (!landscape) landscapeAddressHidden = false
        animateBottomToolbar(landscapeAddressHidden)
    }

    override fun onDestroy() {
        torrentsDialog?.dismiss()
        hideBookmarkNotice()
        runCatching { unregisterReceiver(downloadCompleteReceiver) }
        downloadsDialog?.dismiss()
        linkContextDialog?.dismiss()
        downloadRefresh?.let { downloadHandler.removeCallbacks(it) }
        downloadWorker.shutdown()
        toolbarAnimator?.cancel()
        extensionDialog?.dismiss()
        extensionSession?.close()
        settingsDialog?.dismiss()
        extensionsDialog?.dismiss()
        tabsDialog?.dismiss()
        magnetGrabber?.close()
        amoledTheme?.close()
        if (::adBlocker.isInitialized) {
            adBlocker.onChanged = null
            adBlocker.close()
        }
        pendingFilePrompt?.invoke(null)
        pendingFilePrompt = null
        if (::browser.isInitialized) browser.releaseSession()
        openTabs.forEach { it.session.close() }
        super.onDestroy()
    }

    private fun dismissAllOverlays() {
        runCatching { extensionDialog?.dismiss() }
        runCatching { settingsDialog?.dismiss() }
        runCatching { extensionsDialog?.dismiss() }
        runCatching { tabsDialog?.dismiss() }
        runCatching { downloadsDialog?.dismiss() }
        runCatching { torrentsDialog?.dismiss() }
        runCatching { linkContextDialog?.dismiss() }
    }

    private fun openIncomingAddress(intent: Intent?) {
        intent ?: return
        if (intent.getBooleanExtra("open_torrents", false)) {
            dismissAllOverlays()
            showTorrents()
            return
        }
        val data = intent.dataString ?: return
        when {
            data.startsWith("magnet:?", ignoreCase = true) -> {
                dismissAllOverlays()
                TorrentService.command(this, "magnet", value = data)
                showTorrents()
            }
            data.startsWith("http://", ignoreCase = true) ||
                data.startsWith("https://", ignoreCase = true) -> {
                dismissAllOverlays()
                val tab = createTab(false)
                openTabs.add(tab)
                selectTab(openTabs.lastIndex)
                loadInput(data)
            }
        }
    }

    private fun buildBrowserUi() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        browserRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
        }

        // Address bar
        pageBar = buildAddressBar()
        addressSuggestions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(panelColor)
        }

        // Main viewport: GeckoView + Pull indicator + Home overlay
        viewport = FrameLayout(this)
        browser = PullToRefreshGeckoView(this).apply {
            canRefresh = { !currentTab.atHome && preferences.getBoolean("pull_to_reload", true) }
            onPull = { fraction, refreshing -> updatePullIndicator(fraction, refreshing) }
            onRefresh = { currentTab.session.reload() }
        }
        viewport.addView(browser, matchParent())

        home = createHome().apply { visibility = View.GONE }
        viewport.addView(home, matchParent())

        // Pull-to-refresh indicator
        pullIndicator = FrameLayout(this).apply {
            visibility = View.GONE
            background = glassPill(24)
            elevation = dp(10).toFloat()
        }
        pullSpinner = ProgressBar(this).apply {
            indeterminateTintList = ColorStateList.valueOf(accentColor)
            visibility = View.GONE
        }
        pullIcon = ImageView(this).apply {
            setImageResource(R.drawable.toolbar_reload)
            imageTintList = ColorStateList.valueOf(inkColor)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        pullIndicator.addView(pullSpinner, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
        pullIndicator.addView(pullIcon, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
        viewport.addView(
            pullIndicator,
            FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(12)
            }
        )

        addressDivider = View(this).apply { setBackgroundColor(dividerColor) }
        bottomDivider = View(this).apply { setBackgroundColor(dividerColor) }

        // Bottom toolbar & dock
        bottomToolbar = buildBottomToolbar()
        bottomDock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
        }

        arrangeBrowserBars()
        setContentView(browserRoot)

        ViewCompat.setOnApplyWindowInsetsListener(browserRoot) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            bottomSystemInset = maxOf(bars.bottom, ime.bottom)
            view.setPadding(bars.left, bars.top, bars.right, bottomSystemInset)
            insets
        }
        applyTheme()
    }

    private fun arrangeBrowserBars() {
        (pageBar.parent as? ViewGroup)?.removeView(pageBar)
        (addressDivider.parent as? ViewGroup)?.removeView(addressDivider)
        (addressSuggestions.parent as? ViewGroup)?.removeView(addressSuggestions)
        (viewport.parent as? ViewGroup)?.removeView(viewport)
        (bottomDivider.parent as? ViewGroup)?.removeView(bottomDivider)
        (bottomToolbar.parent as? ViewGroup)?.removeView(bottomToolbar)
        (bottomDock.parent as? ViewGroup)?.removeView(bottomDock)
        bottomDock.removeAllViews()
        browserRoot.removeAllViews()

        val addressAtBottom = preferences.getString("address_position", "top") == "bottom"
        if (!addressAtBottom) {
            browserRoot.addView(pageBar)
            browserRoot.addView(addressDivider, LinearLayout.LayoutParams(MATCH, 1))
            browserRoot.addView(addressSuggestions)
            browserRoot.addView(viewport, LinearLayout.LayoutParams(MATCH, 0, 1f))
            bottomDock.addView(bottomDivider, LinearLayout.LayoutParams(MATCH, 1))
            bottomDock.addView(bottomToolbar)
            browserRoot.addView(bottomDock)
        } else {
            browserRoot.addView(viewport, LinearLayout.LayoutParams(MATCH, 0, 1f))
            bottomDock.addView(addressSuggestions)
            bottomDock.addView(addressDivider, LinearLayout.LayoutParams(MATCH, 1))
            bottomDock.addView(pageBar)
            bottomDock.addView(bottomDivider, LinearLayout.LayoutParams(MATCH, 1))
            bottomDock.addView(bottomToolbar)
            browserRoot.addView(bottomDock)
        }
    }

    private fun buildAddressBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(0, 0, 0, 0)
        }
        addressPill = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = glassPill(0)
            elevation = 0f
            setPadding(dp(4), 0, dp(4), 0)
        }

        siteInfoButton = toolbarIcon(R.drawable.panel_globe, "Site info") { showSiteInfo() }
        addressPill.addView(siteInfoButton, LinearLayout.LayoutParams(dp(40), dp(40)))

        address = EditText(this).apply {
            hint = "Search or enter address"
            setTextColor(inkColor)
            setHintTextColor(mutedColor)
            textSize = 14f
            isSingleLine = true
            background = null
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(4), 0)
            includeFontPadding = false
            imeOptions = EditorInfo.IME_ACTION_GO
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                    val value = text.toString().trim()
                    if (value.isNotEmpty()) loadInput(value)
                    editingAddress = false
                    clearFocus()
                    hideKeyboard()
                    addressSuggestions.visibility = View.GONE
                    true
                } else false
            }
            setOnFocusChangeListener { _, focused ->
                editingAddress = focused
                if (focused) {
                    setText(currentTab.url)
                    selectAll()
                }
                clearAddressButton.visibility = if (focused && !text.isNullOrEmpty()) View.VISIBLE else View.GONE
                updateAddressSuggestions()
                updateBrowserControlsVisibility()
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    clearAddressButton.visibility = if (editingAddress && !s.isNullOrEmpty()) View.VISIBLE else View.GONE
                    updateAddressSuggestions()
                }
            })
        }
        addressPill.addView(address, LinearLayout.LayoutParams(0, MATCH, 1f))

        clearAddressButton = toolbarIcon(R.drawable.panel_close, "Clear") {
            address.setText("")
        }.apply { visibility = View.GONE }
        addressPill.addView(clearAddressButton, LinearLayout.LayoutParams(dp(40), dp(40)))

        qrButton = toolbarIcon(R.drawable.toolbar_qr, "Scan QR code") { scanQrCode() }
        addressPill.addView(qrButton, LinearLayout.LayoutParams(dp(40), dp(40)))

        addressTabCounter = tabCountControl("Tabs") { showTabs() }
        addressPill.addView(addressTabCounter, LinearLayout.LayoutParams(dp(40), dp(40)))

        pageSpinner = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            progressTintList = ColorStateList.valueOf(accentColor)
            visibility = View.GONE
        }

        bar.addView(addressPill, LinearLayout.LayoutParams(MATCH, dp(48)))
        bar.addView(pageSpinner, LinearLayout.LayoutParams(MATCH, dp(2)))
        return bar
    }

    private fun buildBottomToolbar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(0, 0, 0, 0)
        }
        back = TextView(this).apply {
            text = "‹"
            textSize = 26f
            gravity = Gravity.CENTER
            includeFontPadding = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(0, 0, 0, dp(2))
            setTextColor(inkColor)
            contentDescription = "Back"
            setOnClickListener {
                navigateBack(fromSystemGesture = false)
            }
        }
        forward = TextView(this).apply {
            text = "›"
            textSize = 26f
            gravity = Gravity.CENTER
            includeFontPadding = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(0, 0, 0, dp(2))
            setTextColor(inkColor)
            contentDescription = "Forward"
            setOnClickListener {
                if (!currentTab.atHome && currentTab.canForward) currentTab.session.goForward()
            }
        }
        bookmarkButton = ImageButton(this).apply {
            background = null
            setImageResource(R.drawable.toolbar_bookmark)
            imageTintList = ColorStateList.valueOf(inkColor)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(13), dp(13), dp(13), dp(13))
            contentDescription = "Bookmark"
            setOnClickListener { toggleBookmark() }
        }
        homeToolbarButton = toolbarIcon(R.drawable.toolbar_home, "Home") { showHome(true) }.apply {
            setPadding(dp(13), dp(13), dp(13), dp(13))
        }
        pinnedExtensionsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
        }
        tabCounter = tabCountControl("Open tabs") { showTabs() }
        menuToolbarButton = TextView(this).apply {
            text = "⋮"
            textSize = 22f
            gravity = Gravity.CENTER
            includeFontPadding = false
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(0, 0, 0, 0)
            setTextColor(inkColor)
            contentDescription = "Menu"
            setOnClickListener { showBrowserMenu(it) }
        }

        bar.addView(back, LinearLayout.LayoutParams(0, dp(48), 1f))
        bar.addView(forward, LinearLayout.LayoutParams(0, dp(48), 1f))
        bar.addView(homeToolbarButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        bar.addView(bookmarkButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        bar.addView(pinnedExtensionsContainer, LinearLayout.LayoutParams(WRAP, dp(48)))
        bar.addView(tabCounter, LinearLayout.LayoutParams(0, dp(48), 1f))
        bar.addView(menuToolbarButton, LinearLayout.LayoutParams(0, dp(48), 1f))
        return bar
    }

    private fun pinnedExtensionSlugs(): MutableSet<String> =
        (preferences.getStringSet("pinned_extensions", emptySet()) ?: emptySet()).toMutableSet()

    private fun isExtensionPinned(slug: String): Boolean =
        pinnedExtensionSlugs().contains(slug)

    private fun toggleExtensionPinned(slug: String): Boolean {
        val set = pinnedExtensionSlugs()
        val added = if (set.remove(slug)) {
            false
        } else {
            if (set.size >= MAX_PINNED_EXTENSIONS) {
                toast("Up to $MAX_PINNED_EXTENSIONS extensions can be pinned")
                return false
            }
            set.add(slug)
            true
        }
        preferences.edit().putStringSet("pinned_extensions", set).apply()
        updateExtensionPinIcon()
        return added
    }

    private fun updateExtensionPinIcon() {
        if (!::pinnedExtensionsContainer.isInitialized) return
        pinnedExtensionsContainer.removeAllViews()
        if (!::adBlocker.isInitialized) {
            pinnedExtensionsContainer.visibility = View.GONE
            return
        }
        val slugs = pinnedExtensionSlugs()
        val pinnedAddons = adBlocker.addons.filter { it.slug in slugs && it.installed && it.enabled }
        if (pinnedAddons.isEmpty()) {
            // Show NO extension/puzzle button in the nav bar when nothing is pinned
            pinnedExtensionsContainer.visibility = View.GONE
            return
        }
        pinnedAddons.take(MAX_PINNED_EXTENSIONS).forEach { addon ->
            val slot = FrameLayout(this).apply {
                contentDescription = addon.name
                isClickable = true
                isFocusable = true
                setOnClickListener { adBlocker.openPopup(addon) }
                setOnLongClickListener {
                    showExtensionsSheet()
                    true
                }
            }
            val icon = ImageView(this).apply {
                val bmp = addon.iconBitmap
                if (bmp != null) {
                    setImageBitmap(bmp)
                    imageTintList = null
                } else {
                    setImageResource(R.drawable.settings_addons)
                    imageTintList = ColorStateList.valueOf(inkColor)
                }
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            slot.addView(icon, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))

            val badge = addon.badgeText
            if (badge.isNotEmpty()) {
                val badgeView = TextView(this).apply {
                    text = if (badge.length > 3) "99+" else badge
                    textSize = 8f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(onAccentColor(accentColor))
                    background = rounded(accentColor, 6)
                    setPadding(dp(3), 0, dp(3), 0)
                    includeFontPadding = false
                    gravity = Gravity.CENTER
                }
                slot.addView(
                    badgeView,
                    FrameLayout.LayoutParams(WRAP, dp(12), Gravity.TOP or Gravity.END).apply {
                        topMargin = dp(6)
                        rightMargin = dp(3)
                    }
                )
            }
            pinnedExtensionsContainer.addView(slot, LinearLayout.LayoutParams(dp(44), dp(48)))
        }
        pinnedExtensionsContainer.visibility = View.VISIBLE
    }

    private fun createHome(): FrameLayout {
        val frame = FrameLayout(this)
        homeWallpaperView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.raven_wallpaper)
            GlassUi.applyWallpaperBlur(this, GlassUi.WALLPAPER_BLUR_RADIUS)
        }
        frame.addView(homeWallpaperView, matchParent())

        homeBackdrop = View(this).apply {
            background = GlassUi.homeBackdrop(isLightTheme, isPrivateActive)
        }
        frame.addView(homeBackdrop, matchParent())

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(52), dp(20), dp(36))
        }

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.raven_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            elevation = dp(8).toFloat()
        }
        content.addView(logo, LinearLayout.LayoutParams(dp(76), dp(76)).apply { bottomMargin = dp(12) })

        val brand = TextView(this).apply {
            text = "Ravenous"
            textSize = 30f
            letterSpacing = 0.02f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setShadowLayer(dp(10).toFloat(), 0f, dp(2).toFloat(), Color.argb(140, 0, 0, 0))
        }
        content.addView(brand, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = dp(26) })

        // Home search bar (sharp frosted glass bar)
        val searchBox = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GlassUi.glassHomeSearch(resources.displayMetrics.density)
            elevation = 0f
            setPadding(dp(6), 0, dp(6), 0)
        }
        engineSelector = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener { showEngineSelector(it) }
        }
        updateEngineSelector()
        searchBox.addView(engineSelector, LinearLayout.LayoutParams(WRAP, MATCH))

        val homeInput = EditText(this).apply {
            hint = "Search or enter address"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(190, 190, 200))
            textSize = 15f
            background = null
            isSingleLine = true
            includeFontPadding = false
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(4), 0)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_GO) {
                    val q = text.toString().trim()
                    if (q.isNotEmpty()) {
                        setText("")
                        loadInput(q, useHomeEngine = true)
                    }
                    true
                } else false
            }
        }
        searchBox.addView(homeInput, LinearLayout.LayoutParams(0, MATCH, 1f))

        val voiceBtn = toolbarIcon(R.drawable.home_voice_search, "Voice search") {
            startHomeVoiceSearch()
        }.apply {
            // Home search bar always uses a dark translucent background over the wallpaper
            imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
        searchBox.addView(voiceBtn, LinearLayout.LayoutParams(dp(40), dp(40)))
        content.addView(searchBox, LinearLayout.LayoutParams(MATCH, dp(48)).apply { bottomMargin = dp(24) })

        // Home shortcuts grid
        homeShortcutsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        refreshHomeShortcuts()
        content.addView(homeShortcutsContainer, LinearLayout.LayoutParams(MATCH, WRAP))

        scroll.addView(content)
        frame.addView(scroll, matchParent())
        applyWallpaper()
        return frame
    }

    private fun refreshHomeShortcuts() {
        if (!::homeShortcutsContainer.isInitialized) return
        homeShortcutsContainer.removeAllViews()
        if (preferences.getBoolean("show_home_shortcuts", true)) {
            homeShortcutsContainer.addView(buildHomeShortcutsGrid())
            homeShortcutsContainer.visibility = View.VISIBLE
        } else {
            homeShortcutsContainer.visibility = View.GONE
        }
    }

    private fun buildHomeShortcutsGrid(): LinearLayout {
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val items = loadHomeBookmarks()
        var row: LinearLayout? = null
        items.forEachIndexed { idx, (label, url) ->
            if (idx % 4 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                grid.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(14) })
            }
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(4), dp(4), dp(4))
                setOnClickListener { loadInput(url) }
            }
            tile.addView(siteBadge(label, url, dp(48)))
            tile.addView(
                TextView(this).apply {
                    text = label
                    textSize = 11.5f
                    letterSpacing = 0.01f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(Color.WHITE)
                    setShadowLayer(dp(6).toFloat(), 0f, dp(1).toFloat(), Color.argb(165, 0, 0, 0))
                    gravity = Gravity.CENTER
                },
                LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(7) }
            )
            row?.addView(tile, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        return grid
    }

    private fun defaultHomeBookmarks(): List<Pair<String, String>> = listOf(
        "YouTube" to "https://www.youtube.com",
        "Reddit" to "https://www.reddit.com",
        "GitHub" to "https://github.com",
        "Wikipedia" to "https://www.wikipedia.org",
        "X" to "https://x.com",
        "Amazon" to "https://www.amazon.com"
    )

    private fun loadHomeBookmarks(): List<Pair<String, String>> {
        val raw = preferences.getString("home_bookmarks", null) ?: return defaultHomeBookmarks()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                obj.getString("title") to obj.getString("url")
            }
        }.getOrElse { defaultHomeBookmarks() }
    }

    private fun applyWallpaper() {
        val file = preferences.getString("wallpaper_file", null)
        if (file.isNullOrBlank()) {
            homeWallpaperView.setImageResource(R.drawable.raven_wallpaper)
            return
        }
        WallpaperStore.load(this, file) { bitmap ->
            if (bitmap != null) {
                homeWallpaperView.setImageBitmap(bitmap)
            } else {
                homeWallpaperView.setImageResource(R.drawable.raven_wallpaper)
            }
        }
    }

    private fun createTab(privateMode: Boolean, openSession: Boolean = true): BrowserTab {
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(privateMode)
            .useTrackingProtection(preferences.getBoolean("privacy_etp", true))
            .userAgentMode(
                if (preferences.getBoolean("desktop_default", false)) {
                    GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                } else {
                    GeckoSessionSettings.USER_AGENT_MODE_MOBILE
                }
            )
            .build()
        val session = GeckoSession(settings)
        val tab = BrowserTab(session, privateMode)

        session.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
                BackgroundPlaybackService.geckoMediaSession = mediaSession
            }

            override fun onMetadata(
                session: GeckoSession,
                mediaSession: MediaSession,
                meta: MediaSession.Metadata
            ) {
                BackgroundPlaybackService.mediaTitle = meta.title ?: tab.title.ifBlank { "Ravenous" }
                BackgroundPlaybackService.mediaArtist = meta.artist ?: ""
            }

            override fun onPositionState(
                session: GeckoSession,
                mediaSession: MediaSession,
                state: MediaSession.PositionState
            ) {
                BackgroundPlaybackService.mediaDurationMs = (state.duration * 1000.0).toLong()
                BackgroundPlaybackService.mediaPositionMs = (state.position * 1000.0).toLong()
                BackgroundPlaybackService.mediaPlaybackRate = state.playbackRate.toFloat()
            }

            override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
                ContextCompat.startForegroundService(
                    this@MainActivity,
                    Intent(this@MainActivity, BackgroundPlaybackService::class.java)
                        .putExtra(BackgroundPlaybackService.EXTRA_PLAYBACK_STATE, BackgroundPlaybackService.STATE_PLAYING)
                )
            }

            override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
                startService(
                    Intent(this@MainActivity, BackgroundPlaybackService::class.java)
                        .putExtra(BackgroundPlaybackService.EXTRA_PLAYBACK_STATE, BackgroundPlaybackService.STATE_PAUSED)
                )
            }

            override fun onStop(session: GeckoSession, mediaSession: MediaSession) {
                stopService(Intent(this@MainActivity, BackgroundPlaybackService::class.java))
            }

            override fun onFullscreen(
                session: GeckoSession,
                mediaSession: MediaSession,
                enabled: Boolean,
                meta: MediaSession.ElementMetadata?
            ) {
                tab.mediaFullscreen = enabled
                updateFullscreenUi()
            }
        }

        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                tab.canBack = canGoBack
                if (tab === currentTab) updateButtons()
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                tab.canForward = canGoForward
                if (tab === currentTab) updateButtons()
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                if (request.uri.startsWith("magnet:?", ignoreCase = true)) {
                    TorrentService.command(this@MainActivity, "magnet", value = request.uri)
                    showTorrents()
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }

            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (!url.isNullOrBlank() && url != "about:blank") {
                    val wasHome = tab.atHome
                    val changedUrl = tab.url != url
                    tab.url = url
                    tab.hasPage = true
                    if (!restoringTabs && !tab.privateMode) {
                        recordHistory(if (changedUrl) "" else tab.title, url)
                    }
                    if (!tab.manualHome) {
                        tab.atHome = false
                        if (tab === currentTab && wasHome) showHome(false)
                    }
                }
                if (tab === currentTab) {
                    if (!editingAddress && !tab.atHome) address.setText(tab.url)
                    updateButtons()
                    updateBookmarkButton()
                    updateSiteControls()
                    saveTabs()
                }
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession> {
                dismissAllOverlays()
                // NavigationDelegate.onNewSession MUST return an UNOPENED GeckoSession
                val created = createTab(tab.privateMode, openSession = false).apply {
                    url = uri
                    atHome = false
                    hasPage = true
                    parentSession = session
                }
                openTabs.add(created)
                selectTab(openTabs.lastIndex)
                return GeckoResult.fromValue(created.session)
            }

            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: WebRequestError
            ): GeckoResult<String>? {
                val safeUrl = (uri ?: tab.url).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                val amoled = preferences.getBoolean(AmoledThemeManager.PREF_KEY, false)
                val bg = when {
                    amoled -> "#000000"
                    isLightTheme -> "#F4F6FA"
                    else -> "#0D0F16"
                }
                val fg = if (amoled || !isLightTheme) "#F6F8FC" else "#10151E"
                val muted = if (amoled || !isLightTheme) "#AEB5C4" else "#565F70"
                val accent = String.format("#%06X", 0xFFFFFF and accentColor)
                val html = """
                    <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
                    <style>body{margin:0;padding:32px 24px;font-family:sans-serif;background:$bg;color:$fg;}
                    h1{font-size:20px;margin:0 0 8px}p{font-size:14px;color:$muted;line-height:1.5;word-break:break-word}
                    a{display:inline-block;margin-top:16px;padding:10px 18px;border-radius:10px;background:$accent;color:#fff;text-decoration:none;font-weight:600}</style>
                    </head><body><h1>Couldn’t load this page</h1>
                    <p>$safeUrl</p>
                    <p>Check your connection or the address and try again. (Error ${error.code})</p>
                    <a href="$safeUrl">Try again</a></body></html>
                """.trimIndent()
                val encoded = Uri.encode(html)
                return GeckoResult.fromValue("data:text/html;charset=utf-8,$encoded")
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                tab.loading = true
                tab.progress = 10
                if (tab === currentTab) updateLoadingIndicator()
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tab.loading = false
                tab.progress = 100
                if (tab === currentTab) {
                    browser.pageStopped()
                    updateLoadingIndicator()
                }
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                tab.progress = progress
                if (tab === currentTab) pageSpinner.progress = progress
            }

            override fun onSecurityChange(
                session: GeckoSession,
                securityInfo: GeckoSession.ProgressDelegate.SecurityInformation
            ) {
                tab.security = securityInfo
                if (tab === currentTab) updateSiteControls()
            }
        }

        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (!title.isNullOrBlank()) {
                    tab.title = title
                    if (!restoringTabs && !tab.privateMode && tab.url.isNotBlank()) {
                        updateHistoryTitle(tab.url, title)
                    }
                    saveTabs()
                }
            }

            override fun onCrash(session: GeckoSession) {
                if (isFinishing || isDestroyed) return
                toast("Tab crashed — reloading")
                runCatching {
                    session.open(engine)
                    if (tab.url.isNotBlank() && !tab.atHome) session.loadUri(tab.url)
                }
            }

            override fun onKill(session: GeckoSession) {
                if (isFinishing || isDestroyed) return
                if (tab === currentTab && tab.url.isNotBlank() && !tab.atHome) {
                    runCatching {
                        session.open(engine)
                        session.loadUri(tab.url)
                    }
                }
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                tab.pageFullscreen = fullScreen
                updateFullscreenUi()
            }

            override fun onCloseRequest(session: GeckoSession) {
                val idx = openTabs.indexOf(tab)
                if (idx >= 0) closeTabAt(idx)
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                val respUrl = response.uri
                val mime = response.headers["content-type"]?.lowercase(Locale.ROOT).orEmpty()
                if (mime.contains("x-xpinstall") || respUrl.substringBefore('?').endsWith(".xpi", ignoreCase = true)) {
                    downloadHandler.post {
                        if (!isFinishing && !isDestroyed && ::adBlocker.isInitialized) {
                            val dlg = AlertDialog.Builder(this@MainActivity, dialogTheme())
                                .setTitle("Install extension?")
                                .setMessage("Install add-on from:\n$respUrl")
                                .setPositiveButton("Install") { _, _ -> adBlocker.installFromUrl(respUrl) }
                                .setNegativeButton("Cancel", null)
                                .show()
                            tintAlertDialog(dlg)
                        }
                    }
                    return
                }
                if (downloadWorker.isShutdown) return
                downloadWorker.execute {
                    runCatching {
                        downloads.enqueue(
                            url = respUrl,
                            disposition = response.headers["content-disposition"],
                            mime = response.headers["content-type"]
                        )
                        downloadHandler.post { toast("Download started") }
                    }.onFailure {
                        downloadHandler.post { toast(it.message ?: "Download failed") }
                    }
                }
            }

            override fun onContextMenu(
                session: GeckoSession,
                screenX: Int,
                screenY: Int,
                element: GeckoSession.ContentDelegate.ContextElement
            ) {
                val link = element.linkUri ?: element.srcUri ?: return
                showLinkContextMenu(link, element.title ?: "", element.srcUri ?: "", element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE)
            }
        }

        session.permissionDelegate = createPermissionDelegate()
        session.promptDelegate = createPromptDelegate()

        if (openSession) {
            session.open(engine)
        }
        magnetGrabber?.attach(session)
        if (::adBlocker.isInitialized) adBlocker.attachSession(session)
        return tab
    }

    private fun closeTabAt(idx: Int, preferredNextSession: GeckoSession? = null) {
        if (idx !in openTabs.indices) return
        if (openTabs.size == 1) {
            val tab = openTabs[0]
            tab.url = ""
            tab.title = "New tab"
            tab.atHome = true
            tab.hasPage = false
            tab.manualHome = true
            tab.session.stop()
            tab.session.loadUri("about:blank")
            showHome(true)
        } else {
            val removed = openTabs.removeAt(idx)
            if (::adBlocker.isInitialized) adBlocker.detachSession(removed.session)
            if (lastActiveSession === removed.session) lastActiveSession = null
            removed.session.close()
            val preferredIdx = if (preferredNextSession != null) {
                openTabs.indexOfFirst { it.session === preferredNextSession }
            } else -1
            if (preferredIdx >= 0) {
                activeTabIndex = preferredIdx
            } else {
                when {
                    idx < activeTabIndex -> activeTabIndex--
                    activeTabIndex >= openTabs.size -> activeTabIndex = openTabs.lastIndex
                }
            }
            selectTab(activeTabIndex)
        }
        saveTabs()
    }

    private fun selectTab(index: Int) {
        if (openTabs.isEmpty()) openTabs.add(createTab(false))
        activeTabIndex = index.coerceIn(0, openTabs.lastIndex)
        val tab = openTabs[activeTabIndex]
        val prev = lastActiveSession
        if (prev !== tab.session && ::adBlocker.isInitialized) {
            if (prev != null) adBlocker.setTabActive(prev, false)
            adBlocker.setTabActive(tab.session, true)
        }
        lastActiveSession = tab.session
        val amoled = preferences.getBoolean(AmoledThemeManager.PREF_KEY, false)
        val webBackdrop = if (amoled) Color.BLACK else surfaceColor
        if (browser.session !== tab.session) {
            browser.releaseSession()
            browser.coverUntilFirstPaint(webBackdrop)
            browser.setSession(tab.session)
        }
        showHome(tab.atHome)
        updateFullscreenUi()
        updateLoadingIndicator()
        applyTheme()
        updateButtons()
        updateBookmarkButton()
        updateTabCounter()
        updateSiteControls()
        saveTabs()
    }

    private fun showHome(show: Boolean, stopLoad: Boolean = false) {
        currentTab.atHome = show
        currentTab.manualHome = show
        if (show) {
            if (stopLoad) currentTab.session.stop()
            currentTab.mediaFullscreen = false
            currentTab.pageFullscreen = false
            updateFullscreenUi()
        }
        val homeVis = if (show) View.VISIBLE else View.GONE
        val browserVis = if (show) View.GONE else View.VISIBLE
        if (home.visibility != homeVis) home.visibility = homeVis
        if (browser.visibility != browserVis) browser.visibility = browserVis
        if (!editingAddress) {
            address.setText(if (show) "" else currentTab.url)
        }
        updateButtons()
    }

    private fun loadInput(input: String, useHomeEngine: Boolean = false) {
        dismissAllOverlays()
        val trimmed = input.trim()
        if (trimmed.startsWith("magnet:?", ignoreCase = true)) {
            TorrentService.command(this, "magnet", value = trimmed)
            showTorrents()
            return
        }
        val target = when {
            trimmed.startsWith("http://", true) ||
                trimmed.startsWith("https://", true) ||
                trimmed.startsWith("moz-extension://", true) -> trimmed
            Patterns.WEB_URL.matcher(trimmed).matches() && !trimmed.contains(' ') -> "https://$trimmed"
            else -> {
                val key = if (useHomeEngine) "home_search_engine" else "search_engine"
                val engineName = preferences.getString(key, "Google") ?: "Google"
                val base = searchEngines[engineName] ?: searchEngines.getValue("Google")
                base + URLEncoder.encode(trimmed, "UTF-8")
            }
        }
        currentTab.atHome = false
        currentTab.hasPage = true
        currentTab.manualHome = false
        currentTab.url = target
        showHome(false)
        currentTab.session.loadUri(target)
    }

    private fun showBrowserMenu(anchor: View) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassSheet(0)
            setPadding(0, 0, 0, 0)
            elevation = dp(16).toFloat()
        }
        val menuScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(container)
        }
        val maxMenuHeight = (resources.displayMetrics.heightPixels * 0.74f).toInt()
        val popup = PopupWindow(menuScroll, dp(256), WRAP, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            elevation = dp(16).toFloat()
        }

        fun entry(label: String, iconRes: Int, active: Boolean = false, action: () -> Unit) {
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(11), dp(14), dp(11))
                if (active) {
                    background = rounded(ColorUtils.setAlphaComponent(accentColor, 34), 14)
                }
                setOnClickListener {
                    popup.dismiss()
                    action()
                }
            }
            val tint = if (active) accentColor else inkColor
            row.addView(ImageView(this).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(tint)
            }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(12) })
            row.addView(TextView(this).apply {
                text = if (active) "✓ $label" else label
                textSize = 15f
                letterSpacing = 0.005f
                setTypeface(typeface, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(tint)
            })
            container.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        val isDesktop = currentTab.session.settings.userAgentMode == GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
        entry("New tab", R.drawable.menu_new) {
            openTabs.add(createTab(false))
            selectTab(openTabs.lastIndex)
        }
        entry("New private tab", R.drawable.menu_private) {
            openTabs.add(createTab(true))
            selectTab(openTabs.lastIndex)
        }
        entry("History", R.drawable.menu_history) { showSavedPages("History", "browser_history", allowClear = true) }
        entry("Downloads", R.drawable.settings_downloads) { showDownloads(false) }
        entry("Bookmarks", R.drawable.toolbar_bookmark) { showBookmarks() }
        entry("Torrents", R.drawable.settings_torrents) { showTorrents() }
        entry("Open tabs (${openTabs.size})", R.drawable.menu_recent) { showTabs() }
        entry("Desktop site", R.drawable.menu_desktop, active = isDesktop) {
            val s = currentTab.session.settings
            val desktop = s.userAgentMode == GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            s.userAgentMode = if (desktop) GeckoSessionSettings.USER_AGENT_MODE_MOBILE else GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            if (!currentTab.atHome) currentTab.session.reload()
            toast(if (desktop) "Mobile site enabled" else "Desktop site enabled")
        }
        entry("Share page", R.drawable.menu_share) {
            if (currentTab.atHome || currentTab.url.isBlank()) toast("Open a page to share")
            else shareUrl(currentTab.url, currentTab.title)
        }
        entry("Reload", R.drawable.menu_reload) {
            if (currentTab.atHome) refreshHomeShortcuts() else currentTab.session.reload()
        }
        val enabledExtCount = if (::adBlocker.isInitialized) adBlocker.addons.count { it.enabled } else 0
        entry(
            if (enabledExtCount > 0) "Extensions ($enabledExtCount)" else "Extensions",
            R.drawable.settings_addons,
            active = enabledExtCount > 0
        ) { showExtensionsSheet() }
        entry("Settings", R.drawable.settings_general) { openSettings("main") }
        entry("Make default browser", R.drawable.menu_default) {
            runCatching { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
                .onFailure { toast("Open Android Settings → Default apps") }
        }
        entry("Exit Ravenous", R.drawable.menu_exit) { finishAffinity() }

        menuScroll.measure(
            View.MeasureSpec.makeMeasureSpec(dp(256), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxMenuHeight, View.MeasureSpec.AT_MOST)
        )
        val measuredH = menuScroll.measuredHeight.coerceAtMost(maxMenuHeight)
        popup.height = measuredH
        val dockH = bottomDock.height.takeIf { it > 0 } ?: dp(56)
        popup.showAtLocation(
            browserRoot,
            Gravity.BOTTOM or Gravity.END,
            dp(10),
            dockH + bottomSystemInset + dp(8)
        )
    }

    private fun showExtensionsSheet() {
        if (!::adBlocker.isInitialized || isFinishing || isDestroyed) return
        extensionsDialog?.dismiss()
        val dlg = ComponentDialog(
            this,
            if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else R.style.Theme_Ravenous_BraveDark
        )
        extensionsDialog = dlg
        dlg.onBackPressedDispatcher.addCallback(dlg, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                dlg.dismiss()
            }
        })
        val prevOnChanged = adBlocker.onChanged
        dlg.setOnDismissListener {
            if (extensionsDialog === dlg) extensionsDialog = null
            adBlocker.onChanged = prevOnChanged
            updateExtensionPinIcon()
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        header.addView(TextView(this).apply {
            text = "Extensions"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(inkColor)
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { gravity = Gravity.CENTER_VERTICAL })
        header.addView(iconHeaderButton("✕", 18f, "Close") {
            dlg.dismiss()
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        root.addView(header)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(24))
        }
        val scroll = ScrollView(this).apply {
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            addView(body)
        }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        fun renderList() {
            body.removeAllViews()
            val installed = adBlocker.addons.filter { it.installed }
            if (installed.isEmpty()) {
                body.addView(TextView(this).apply {
                    text = "No extensions installed yet.\nBrowse Mozilla Add-ons or pick from recommended extensions."
                    textSize = 14f
                    setTextColor(mutedColor)
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(28), dp(12), dp(20))
                })
                body.addView(
                    styledButton("Browse Mozilla Add-ons", primary = true) {
                        dlg.dismiss()
                        loadInput(AdBlockManager.AMO_STORE_URL)
                    },
                    LinearLayout.LayoutParams(MATCH, dp(46)).apply { bottomMargin = dp(8) }
                )
                body.addView(
                    styledButton("Manage recommended add-ons", primary = false) {
                        dlg.dismiss()
                        openSettings("addons")
                    },
                    LinearLayout.LayoutParams(MATCH, dp(46))
                )
                return
            }

            installed.forEach { addon ->
                body.addView(
                    buildAddonCard(addon, dlg, onRefresh = { renderList() }, compact = true),
                    LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) }
                )
            }

            body.addView(
                styledButton("Browse Mozilla Add-ons", primary = true) {
                    dlg.dismiss()
                    loadInput(AdBlockManager.AMO_STORE_URL)
                },
                LinearLayout.LayoutParams(MATCH, dp(46)).apply { topMargin = dp(4); bottomMargin = dp(8) }
            )
            body.addView(
                styledButton("Manage all add-ons", primary = false) {
                    dlg.dismiss()
                    openSettings("addons")
                },
                LinearLayout.LayoutParams(MATCH, dp(46))
            )
            body.addView(TextView(this).apply {
                text = "Tip: Pin up to $MAX_PINNED_EXTENSIONS extensions here to show only their icons in the nav bar. Long-press any pinned icon to manage it."
                textSize = 12f
                setTextColor(mutedColor)
                setPadding(dp(4), dp(12), dp(4), 0)
            })
        }

        adBlocker.onChanged = {
            updateExtensionPinIcon()
            if (!isFinishing && !isDestroyed && extensionsDialog === dlg && dlg.isShowing) {
                renderList()
            }
        }
        renderList()
        dlg.setContentView(root)
        applyDialogEdgeToEdge(dlg.window, root)
        dlg.show()
        ViewCompat.requestApplyInsets(root)
    }

    private fun buildAddonCard(
        addon: AdBlockManager.Addon,
        parentDialog: Dialog,
        onRefresh: () -> Unit,
        compact: Boolean
    ): LinearLayout {
        val pinned = isExtensionPinned(addon.slug)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassCard(18)
            setPadding(dp(14), dp(13), dp(14), dp(13))
        }
        val topRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val iconView = ImageView(this).apply {
            val bmp = addon.iconBitmap
            if (bmp != null) {
                setImageBitmap(bmp)
            } else {
                setImageResource(R.drawable.settings_addons)
                imageTintList = ColorStateList.valueOf(if (addon.enabled) accentColor else mutedColor)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        topRow.addView(iconView, LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(12) })

        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val titleRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(TextView(this).apply {
            text = addon.name
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(inkColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        val badge = addon.badgeText
        if (badge.isNotEmpty() && addon.enabled) {
            titleRow.addView(TextView(this).apply {
                text = badge
                textSize = 11f
                setTextColor(onAccentColor(accentColor))
                background = rounded(accentColor, 8)
                setPadding(dp(6), dp(2), dp(6), dp(2))
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(6) })
        }
        if (pinned && addon.enabled) {
            titleRow.addView(TextView(this).apply {
                text = "Pinned"
                textSize = 11f
                setTextColor(accentColor)
                setTypeface(typeface, Typeface.BOLD)
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(6) })
        }
        textCol.addView(titleRow)
        val sub = buildString {
            if (!compact && addon.description.isNotBlank()) {
                append(addon.description)
                append('\n')
            }
            append(adBlocker.state(addon))
            if (!compact && addon.creator.isNotBlank()) {
                append(" · ")
                append(addon.creator)
            }
        }
        textCol.addView(TextView(this).apply {
            text = sub
            textSize = 12f
            setTextColor(mutedColor)
        })
        topRow.addView(textCol, LinearLayout.LayoutParams(0, WRAP, 1f))
        card.addView(topRow)

        val btns = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        if (!addon.installed) {
            btns.addView(
                styledButton("Add", primary = true) { adBlocker.install(addon) },
                LinearLayout.LayoutParams(WRAP, dp(36))
            )
        } else {
            if (addon.enabled && addon.activeAction != null) {
                btns.addView(
                    styledButton("Popup", primary = true) {
                        parentDialog.dismiss()
                        adBlocker.openPopup(addon)
                    },
                    LinearLayout.LayoutParams(WRAP, dp(36)).apply { rightMargin = dp(6) }
                )
            }
            if (addon.enabled) {
                btns.addView(
                    styledButton("Settings", primary = false) {
                        adBlocker.open(addon)
                    },
                    LinearLayout.LayoutParams(WRAP, dp(36)).apply { rightMargin = dp(6) }
                )
                btns.addView(
                    styledButton(if (pinned) "Unpin" else "Pin", primary = pinned) {
                        val before = isExtensionPinned(addon.slug)
                        val after = toggleExtensionPinned(addon.slug)
                        if (before != after) {
                            toast(if (after) "${addon.name} pinned to nav bar" else "${addon.name} unpinned")
                        }
                        onRefresh()
                    },
                    LinearLayout.LayoutParams(WRAP, dp(36)).apply { rightMargin = dp(6) }
                )
            }
            btns.addView(
                styledButton(if (addon.allowedInPrivate) "Private ✓" else "Private", primary = addon.allowedInPrivate) {
                    adBlocker.setPrivateBrowsing(addon, !addon.allowedInPrivate)
                },
                LinearLayout.LayoutParams(WRAP, dp(36)).apply { rightMargin = dp(6) }
            )
            btns.addView(
                styledButton(if (addon.enabled) "Off" else "On", primary = !addon.enabled) {
                    adBlocker.toggle(addon)
                },
                LinearLayout.LayoutParams(WRAP, dp(36)).apply { rightMargin = dp(6) }
            )
            btns.addView(
                styledButton("Remove", primary = false) {
                    val confirm = AlertDialog.Builder(this, dialogTheme())
                        .setTitle("Remove ${addon.name}?")
                        .setMessage("This will uninstall the extension and clear its local settings.")
                        .setPositiveButton("Remove") { _, _ ->
                            if (isExtensionPinned(addon.slug)) toggleExtensionPinned(addon.slug)
                            adBlocker.uninstall(addon)
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                    tintAlertDialog(confirm)
                },
                LinearLayout.LayoutParams(WRAP, dp(36))
            )
        }
        card.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(btns)
        })
        return card
    }

    private fun openSettings(page: String) {
        settingsPage = page
        val titles = mapOf(
            "main" to "Settings",
            "general" to "General",
            "privacy" to "Privacy & Security",
            "appearance" to "Appearance",
            "search" to "Search",
            "addons" to "Add-ons",
            "about" to "About"
        )
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        val dlg = ComponentDialog(this, if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else R.style.Theme_Ravenous_BraveDark)
        settingsDialog = dlg
        val prevOnChanged = if (::adBlocker.isInitialized) adBlocker.onChanged else null
        dlg.setOnDismissListener {
            if (settingsDialog === dlg) settingsDialog = null
            if (page == "addons" && ::adBlocker.isInitialized) {
                adBlocker.onChanged = prevOnChanged
                updateExtensionPinIcon()
            }
        }
        dlg.onBackPressedDispatcher.addCallback(dlg, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (page != "main") {
                    dlg.dismiss()
                    openSettings("main")
                } else {
                    dlg.dismiss()
                }
            }
        })

        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        if (page != "main") {
            header.addView(iconHeaderButton("←", 22f, "Back") {
                dlg.dismiss()
                openSettings("main")
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(4) })
        }
        header.addView(TextView(this).apply {
            text = titles[page] ?: page.replaceFirstChar { it.uppercase() }
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(inkColor)
        }, LinearLayout.LayoutParams(0, dp(44), 1f).apply { gravity = Gravity.CENTER_VERTICAL })
        header.addView(iconHeaderButton("✕", 18f, "Close") {
            dlg.dismiss()
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        root.addView(header)

        val scroll = ScrollView(this).apply {
            clipToPadding = false
            isVerticalScrollBarEnabled = false
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(24))
        }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        fun renderAddons() {
            body.removeAllViews()
            adBlocker.addons.forEach { addon ->
                body.addView(
                    buildAddonCard(addon, dlg, onRefresh = { renderAddons() }, compact = false),
                    LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) }
                )
            }
            body.addView(
                styledButton("Browse Mozilla Add-ons", primary = true) {
                    dlg.dismiss()
                    loadInput(AdBlockManager.AMO_STORE_URL)
                },
                LinearLayout.LayoutParams(MATCH, dp(46)).apply { topMargin = dp(4); bottomMargin = dp(8) }
            )
            body.addView(
                styledButton("Install from link, .xpi URL, or ID", primary = false) { showExtensionDownload() },
                LinearLayout.LayoutParams(MATCH, dp(46)).apply { bottomMargin = dp(8) }
            )
            body.addView(
                styledButton("Refresh installed add-ons", primary = false) { adBlocker.refresh() },
                LinearLayout.LayoutParams(MATCH, dp(46))
            )
        }

        when (page) {
            "main" -> {
                val categories = listOf(
                    SettingsCategory("general", "General", "Startup, homepage and browsing", R.drawable.settings_general),
                    SettingsCategory("privacy", "Privacy & Security", "Ad blocking and tracking protection", R.drawable.settings_privacy),
                    SettingsCategory("appearance", "Appearance", "Themes, accent and navigation bar", R.drawable.settings_appearance),
                    SettingsCategory("search", "Search", "Default search engine · ${preferences.getString("search_engine", "Google")}", R.drawable.settings_search),
                    SettingsCategory("addons", "Add-ons", "Manage extensions", R.drawable.settings_addons),
                    SettingsCategory("downloads", "Downloads", "Files, progress and download preferences", R.drawable.settings_downloads),
                    SettingsCategory("torrents", "Torrents", "Magnet links and torrent files", R.drawable.settings_torrents),
                    SettingsCategory("about", "About", "Version and credits", R.drawable.settings_about)
                )
                categories.forEach { cat ->
                    val row = LinearLayout(this).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        background = glassCard(18)
                        setPadding(dp(14), dp(13), dp(14), dp(13))
                        setOnClickListener {
                            dlg.dismiss()
                            when (cat.page) {
                                "downloads" -> showDownloads(true)
                                "torrents" -> showTorrents()
                                else -> openSettings(cat.page)
                            }
                        }
                    }
                    row.addView(ImageView(this).apply {
                        setImageResource(cat.icon)
                        imageTintList = ColorStateList.valueOf(accentColor)
                    }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(14) })
                    val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    texts.addView(TextView(this).apply {
                        text = cat.title; textSize = 16f; setTextColor(inkColor)
                        setTypeface(typeface, Typeface.BOLD)
                    })
                    texts.addView(TextView(this).apply {
                        text = cat.subtitle; textSize = 12f; setTextColor(mutedColor)
                    })
                    row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f))
                    row.addView(TextView(this).apply {
                        text = "›"; textSize = 20f; setTextColor(mutedColor)
                    })
                    body.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
                }
            }
            "general" -> {
                addSettingsSwitch(body, "Restore open tabs", "restore_tabs", true)
                addSettingsSwitch(body, "Show home shortcuts", "show_home_shortcuts", true) {
                    refreshHomeShortcuts()
                }
                addSettingsSwitch(body, "Pull down to reload", "pull_to_reload", true)
                addSettingsSwitch(body, "Desktop site by default", "desktop_default", false) {
                    val desktop = preferences.getBoolean("desktop_default", false)
                    val mode = if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
                    currentTab.session.settings.userAgentMode = mode
                    if (!currentTab.atHome) currentTab.session.reload()
                    toast(if (desktop) "Desktop user agent enabled" else "Mobile user agent enabled")
                }
            }
            "privacy" -> {
                addSettingsSwitch(body, "Enhanced Tracking Protection", "privacy_etp", true) { applyPrivacy() }
                addSettingsSwitch(body, "Block tracking scripts", "privacy_scripts", true) { applyPrivacy() }
                addSettingsSwitch(body, "Block social media trackers", "privacy_social", true) { applyPrivacy() }
                addSettingsSwitch(body, "Block fingerprinting", "privacy_fingerprint", true) { applyPrivacy() }
                addSettingsSwitch(body, "Use secure DNS (DoH)", "privacy_doh", false) { applyPrivacy() }
                addSettingsSwitch(body, "HTTPS-Only Mode", "privacy_https", false) { applyPrivacy() }
                body.addView(buildAutoplaySettingCard(), LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
                body.addView(
                    styledButton("Clear saved site permissions", primary = false) {
                        val editor = preferences.edit()
                        preferences.all.keys.filter { it.startsWith("site_perm_") }.forEach { editor.remove(it) }
                        editor.apply()
                        toast("Site permissions cleared")
                    },
                    LinearLayout.LayoutParams(MATCH, dp(44)).apply { topMargin = dp(4) }
                )
                body.addView(TextView(this).apply {
                    text = "Reload open pages after changing protection."
                    textSize = 12f; setTextColor(mutedColor)
                    setPadding(0, dp(8), 0, 0)
                })
            }
            "appearance" -> {
                body.addView(TextView(this).apply {
                    text = "Accent color"
                    textSize = 13f; setTextColor(mutedColor)
                    setPadding(0, dp(4), 0, dp(6))
                })
                val currentHex = (preferences.getString("accent", "#FF1841") ?: "#FF1841").uppercase(Locale.ROOT)
                val accents = listOf(
                    "Red" to "#FF1841",
                    "Purple" to "#7545FF",
                    "Blue" to "#009EEB",
                    "Green" to "#00B95C",
                    "Orange" to "#FF8700",
                    "Pink" to "#FF5C87"
                )
                val rowScroll = HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                }
                val row = LinearLayout(this).apply { setPadding(0, dp(4), 0, dp(16)) }
                accents.forEach { (name, hex) ->
                    val swatch = View(this).apply {
                        background = rounded(Color.parseColor(hex), 22).apply {
                            if (hex.uppercase(Locale.ROOT) == currentHex) {
                                setStroke(dp(3), inkColor)
                            }
                        }
                        contentDescription = name
                        setOnClickListener {
                            preferences.edit().putString("accent", hex).apply()
                            applyTheme()
                            dlg.dismiss()
                            openSettings("appearance")
                        }
                    }
                    row.addView(swatch, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(10) })
                }
                rowScroll.addView(row)
                body.addView(rowScroll, LinearLayout.LayoutParams(MATCH, WRAP))
                addSettingsSwitch(body, "Show tab count", "show_tab_count", true) { updateTabCounter() }
                addSettingsSwitch(body, "AMOLED webpages", AmoledThemeManager.PREF_KEY, false) {
                    val enabled = preferences.getBoolean(AmoledThemeManager.PREF_KEY, false)
                    amoledTheme?.setEnabled(enabled)
                    applyTheme()
                    toast(if (enabled) "AMOLED webpages enabled" else "AMOLED webpages disabled")
                }
                body.addView(TextView(this).apply {
                    text = "Pure #000000 black for webpages with zero flash or invert glitches."
                    textSize = 12f
                    setTextColor(mutedColor)
                    setPadding(dp(4), 0, dp(4), dp(10))
                })
                val addressAtBottom = preferences.getString("address_position", "top") == "bottom"
                body.addView(
                    styledButton(
                        if (addressAtBottom) "Address bar: Bottom (tap for Top)" else "Address bar: Top (tap for Bottom)",
                        primary = false
                    ) {
                        preferences.edit().putString("address_position", if (addressAtBottom) "top" else "bottom").apply()
                        arrangeBrowserBars()
                        applyTheme()
                        dlg.dismiss()
                        openSettings("appearance")
                    },
                    LinearLayout.LayoutParams(MATCH, dp(46)).apply { topMargin = dp(8); bottomMargin = dp(8) }
                )
                body.addView(
                    styledButton("Choose home wallpaper", primary = false) {
                        wallpaperPicker.launch(arrayOf("image/*"))
                    },
                    LinearLayout.LayoutParams(MATCH, dp(46)).apply { bottomMargin = dp(8) }
                )
                val hasCustomWallpaper = !preferences.getString("wallpaper_file", null).isNullOrBlank()
                if (hasCustomWallpaper) {
                    body.addView(
                        styledButton("Reset default wallpaper", primary = false) {
                            preferences.edit().remove("wallpaper_file").apply()
                            applyWallpaper()
                            toast("Default wallpaper restored")
                            dlg.dismiss()
                            openSettings("appearance")
                        },
                        LinearLayout.LayoutParams(MATCH, dp(46)).apply { bottomMargin = dp(8) }
                    )
                }
                val isDark = preferences.getString("theme", "dark") != "light"
                body.addView(
                    styledButton(
                        if (isDark) "Switch to Light theme" else "Switch to Dark theme",
                        primary = true
                    ) {
                        preferences.edit().putString("theme", if (isDark) "light" else "dark").apply()
                        applyTheme()
                        dlg.dismiss()
                        openSettings("appearance")
                    },
                    LinearLayout.LayoutParams(MATCH, dp(46)).apply { topMargin = dp(4) }
                )
            }
            "search" -> {
                val current = preferences.getString("search_engine", "Google")
                searchEngines.keys.forEach { name ->
                    val selected = name == current
                    val row = LinearLayout(this).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        background = if (selected) glassAccentBtn(accentColor, 16) else glassCard(16)
                        setPadding(dp(16), dp(14), dp(16), dp(14))
                        setOnClickListener {
                            preferences.edit()
                                .putString("search_engine", name)
                                .putString("home_search_engine", name)
                                .apply()
                            updateEngineSelector()
                            dlg.dismiss()
                            openSettings("search")
                        }
                    }
                    val fg = if (selected) onAccentColor(accentColor) else inkColor
                    row.addView(TextView(this).apply {
                        text = name
                        textSize = 15f
                        setTextColor(fg)
                        setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
                    }, LinearLayout.LayoutParams(0, WRAP, 1f))
                    if (selected) {
                        row.addView(TextView(this).apply {
                            text = "✓"
                            textSize = 16f
                            setTextColor(fg)
                            setTypeface(typeface, Typeface.BOLD)
                        })
                    }
                    body.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
                }
            }
            "addons" -> {
                adBlocker.onChanged = {
                    updateExtensionPinIcon()
                    if (!isFinishing && !isDestroyed && settingsDialog === dlg && dlg.isShowing) {
                        renderAddons()
                    }
                }
                renderAddons()
            }
            "about" -> {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = glassCard(20)
                    setPadding(dp(18), dp(18), dp(18), dp(18))
                }
                card.addView(TextView(this).apply {
                    text = "Ravenous Browser"
                    textSize = 20f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(inkColor)
                })
                card.addView(TextView(this).apply {
                    text = "Version 1.0"
                    textSize = 13f
                    setTextColor(accentColor)
                    setPadding(0, dp(2), 0, dp(12))
                })
                card.addView(TextView(this).apply {
                    text = "Browse without limits.\n\nPowered by Mozilla GeckoView.\nBitTorrent engine by libtorrent4j.\nAd blocking powered by uBlock Origin."
                    textSize = 14f
                    setTextColor(mutedColor)
                })
                body.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
            }
        }

        dlg.setContentView(root)
        applyDialogEdgeToEdge(dlg.window, root)
        dlg.show()
        ViewCompat.requestApplyInsets(root)
    }

    private fun iconHeaderButton(label: String, sizeSp: Float, desc: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = sizeSp
        setTextColor(inkColor)
        background = GlassUi.glassIconCircle(resources.displayMetrics.density, isLightTheme, isPrivateActive)
        stateListAnimator = null
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        includeFontPadding = false
        setPadding(0, 0, 0, 0)
        gravity = Gravity.CENTER
        contentDescription = desc
        setOnClickListener { onClick() }
    }

    private fun styledButton(label: String, primary: Boolean, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 14f
        letterSpacing = 0.01f
        isAllCaps = false
        val bg = if (primary) accentColor else panelColor
        setTextColor(if (primary) onAccentColor(bg) else inkColor)
        background = if (primary) glassAccentBtn(accentColor, 14) else glassPill(14)
        stateListAnimator = null
        setPadding(dp(14), 0, dp(14), 0)
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        includeFontPadding = false
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun applyDialogEdgeToEdge(
        window: Window?,
        root: View,
        padHorizontalDp: Int = 12,
        padTopDp: Int = 6,
        padBottomDp: Int = 12
    ) {
        window ?: return
        window.setLayout(MATCH, MATCH)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(ColorDrawable(surfaceColor))
        GlassUi.applyWindowBlur(window, GlassUi.WINDOW_BLUR_RADIUS)
        GlassUi.applyTransparentSystemBars(window)
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = isLightTheme
            isAppearanceLightNavigationBars = isLightTheme
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(
                dp(padHorizontalDp) + bars.left,
                dp(padTopDp) + bars.top,
                dp(padHorizontalDp) + bars.right,
                dp(padBottomDp) + bars.bottom
            )
            insets
        }
        ViewCompat.getRootWindowInsets(this.window.decorView)?.let {
            ViewCompat.dispatchApplyWindowInsets(root, it)
        }
    }

    private fun addSettingsSwitch(
        parent: LinearLayout,
        label: String,
        key: String,
        default: Boolean,
        wrapCard: Boolean = true,
        onChange: (() -> Unit)? = null
    ) {
        val toggle = Switch(this).apply {
            text = label
            textSize = 15f
            setTextColor(inkColor)
            switchPadding = dp(12)
            setPadding(dp(4), 0, dp(4), 0)
            isChecked = preferences.getBoolean(key, default)
            SlimToggleStyle.apply(this, !isLightTheme, accentColor)
            setOnCheckedChangeListener { _, checked ->
                preferences.edit().putBoolean(key, checked).apply()
                onChange?.invoke()
            }
        }
        if (wrapCard) {
            val card = LinearLayout(this).apply {
                background = glassCard(18)
                setPadding(dp(14), dp(3), dp(14), dp(3))
                gravity = Gravity.CENTER_VERTICAL
                addView(toggle, LinearLayout.LayoutParams(MATCH, dp(54)))
            }
            parent.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(9) })
        } else {
            parent.addView(toggle, LinearLayout.LayoutParams(MATCH, dp(50)))
        }
    }

    private fun applyPrivacy() {
        PrivacyOptions.apply(engine, preferences, openTabs.map { it.session })
    }

    private fun showTorrents() {
        torrentsDialog?.dismiss()
        torrentsDialog = TorrentPanel(this, isLightTheme, accentColor) {
            torrentPicker.launch(arrayOf("application/x-bittorrent", "*/*"))
        }.show()
    }

    private fun showDownloads(showSettings: Boolean) {
        downloadsSettingsVisible = showSettings
        val dlg = ComponentDialog(this, if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else R.style.Theme_Ravenous_BraveDark)
        downloadsDialog = dlg
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        header.addView(TextView(this).apply {
            text = "Downloads"; textSize = 22f; setTextColor(inkColor)
            setTypeface(typeface, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        val settingsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassCard(18)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            visibility = if (showSettings) View.VISIBLE else View.GONE
        }
        addSettingsSwitch(settingsPanel, "Parallel downloads", "download_parallel", true, wrapCard = false)
        addSettingsSwitch(settingsPanel, "Download over Wi-Fi only", "download_wifi_only", false, wrapCard = false)
        addSettingsSwitch(settingsPanel, "Download notifications", "download_progress_notifications", true, wrapCard = false)
        header.addView(iconHeaderButton("⚙", 18f, "Download preferences") {
            downloadsSettingsVisible = !downloadsSettingsVisible
            settingsPanel.visibility = if (downloadsSettingsVisible) View.VISIBLE else View.GONE
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        header.addView(iconHeaderButton("✕", 18f, "Close") {
            dlg.dismiss()
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        root.addView(header)
        root.addView(settingsPanel, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(10) })

        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(24))
        }
        val scroll = ScrollView(this).apply {
            clipToPadding = false
            addView(rows)
        }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        fun statusLabel(status: Int): String = when (status) {
            DownloadManager.STATUS_RUNNING -> "Downloading"
            DownloadManager.STATUS_PENDING -> "Queued"
            DownloadManager.STATUS_PAUSED -> "Paused"
            DownloadManager.STATUS_SUCCESSFUL -> "Complete"
            DownloadManager.STATUS_FAILED -> "Failed"
            else -> "Pending"
        }

        fun render() {
            if (downloadWorker.isShutdown || !dlg.isShowing) return
            runCatching {
                downloadWorker.execute {
                    val items = downloads.list()
                    downloadHandler.post {
                        if (downloadsDialog !== dlg || !dlg.isShowing) return@post
                        rows.removeAllViews()
                        if (items.isEmpty()) {
                            rows.addView(TextView(this).apply {
                                text = "No downloads yet"
                                setTextColor(mutedColor)
                                gravity = Gravity.CENTER
                                setPadding(0, dp(48), 0, dp(48))
                            })
                        }
                        items.forEach { item ->
                            val card = LinearLayout(this).apply {
                                orientation = LinearLayout.VERTICAL
                                background = glassCard(18)
                                setPadding(dp(14), dp(12), dp(14), dp(12))
                                setOnClickListener {
                                    if (item.status == DownloadManager.STATUS_SUCCESSFUL) {
                                        runCatching { startActivity(downloads.openIntent(item.id)) }
                                            .onFailure { toast(it.message ?: "Cannot open file") }
                                    }
                                }
                            }
                            card.addView(TextView(this).apply {
                                text = item.title; textSize = 15f; setTextColor(inkColor)
                                setTypeface(typeface, Typeface.BOLD)
                                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                            })
                            val sizeText = if (item.total > 0) {
                                "${Formatter.formatShortFileSize(this, item.bytes)} / ${Formatter.formatShortFileSize(this, item.total)}"
                            } else Formatter.formatShortFileSize(this, item.bytes.coerceAtLeast(0L))
                            card.addView(TextView(this).apply {
                                text = "${statusLabel(item.status)} · $sizeText"
                                textSize = 12f; setTextColor(mutedColor)
                                setPadding(0, dp(2), 0, dp(6))
                            })
                            val actions = LinearLayout(this).apply { gravity = Gravity.END }
                            if (item.status == DownloadManager.STATUS_SUCCESSFUL) {
                                actions.addView(
                                    styledButton("Open", primary = true) {
                                        runCatching { startActivity(downloads.openIntent(item.id)) }
                                            .onFailure { toast(it.message ?: "Cannot open file") }
                                    },
                                    LinearLayout.LayoutParams(WRAP, dp(34)).apply { rightMargin = dp(8) }
                                )
                                actions.addView(
                                    styledButton("Share", primary = false) {
                                        runCatching { startActivity(Intent.createChooser(downloads.shareIntent(item.id), "Share file")) }
                                            .onFailure { toast(it.message ?: "Cannot share file") }
                                    },
                                    LinearLayout.LayoutParams(WRAP, dp(34)).apply { rightMargin = dp(8) }
                                )
                            }
                            actions.addView(
                                styledButton(if (item.status == DownloadManager.STATUS_SUCCESSFUL) "Delete" else "Cancel", primary = false) {
                                    if (!downloadWorker.isShutdown) {
                                        downloadWorker.execute {
                                            runCatching { downloads.cancel(item.id) }
                                                .onFailure { err -> downloadHandler.post { toast(err.message ?: "Failed") } }
                                            downloadHandler.post { render() }
                                        }
                                    }
                                },
                                LinearLayout.LayoutParams(WRAP, dp(34))
                            )
                            card.addView(actions)
                            rows.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
                        }
                    }
                }
            }
        }

        val ticker = object : Runnable {
            override fun run() {
                if (downloadsDialog !== dlg || !dlg.isShowing) return
                render()
                downloadHandler.postDelayed(this, 1_500L)
            }
        }
        downloadRefresh?.let { downloadHandler.removeCallbacks(it) }
        downloadRefresh = ticker
        dlg.setOnDismissListener {
            downloadHandler.removeCallbacks(ticker)
            if (downloadRefresh === ticker) downloadRefresh = null
            if (downloadsDialog === dlg) downloadsDialog = null
        }

        dlg.setContentView(root)
        applyDialogEdgeToEdge(dlg.window, root)
        dlg.show()
        ViewCompat.requestApplyInsets(root)
        downloadHandler.post(ticker)
    }

    private fun showTabs() {
        val dlg = ComponentDialog(this, if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else R.style.Theme_Ravenous_BraveDark)
        tabsDialog = dlg
        dlg.setOnDismissListener { if (tabsDialog === dlg) tabsDialog = null }
        dlg.onBackPressedDispatcher.addCallback(dlg, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                dlg.dismiss()
            }
        })
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        val headerText = TextView(this).apply {
            textSize = 22f; setTextColor(inkColor)
            setTypeface(typeface, Typeface.BOLD)
        }
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }
        header.addView(headerText, LinearLayout.LayoutParams(0, dp(44), 1f))
        header.addView(styledButton("+ New", primary = true) {
            openTabs.add(createTab(currentTab.privateMode))
            selectTab(openTabs.lastIndex)
            dlg.dismiss()
        }, LinearLayout.LayoutParams(WRAP, dp(38)).apply { rightMargin = dp(4) })
        header.addView(iconHeaderButton("✕", 18f, "Close") {
            dlg.dismiss()
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        root.addView(header)

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(24))
        }
        root.addView(ScrollView(this).apply {
            clipToPadding = false
            addView(list)
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))

        fun renderTabs() {
            headerText.text = "Tabs (${openTabs.size})"
            list.removeAllViews()
            openTabs.forEachIndexed { idx, tab ->
                val isActive = idx == activeTabIndex
                val cardBg = if (isActive) accentColor else panelColor
                val cardFg = if (isActive) onAccentColor(cardBg) else inkColor
                val card = LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = if (isActive) glassAccentBtn(accentColor, 18) else glassCard(18)
                    setPadding(dp(14), dp(11), dp(8), dp(11))
                    setOnClickListener {
                        selectTab(idx)
                        dlg.dismiss()
                    }
                }
                val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                textCol.addView(TextView(this).apply {
                    text = if (tab.privateMode) "Private · ${tab.title}" else tab.title
                    setTextColor(cardFg)
                    textSize = 15f
                    setTypeface(typeface, if (isActive) Typeface.BOLD else Typeface.NORMAL)
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                })
                if (tab.url.isNotBlank() && !tab.atHome) {
                    textCol.addView(TextView(this).apply {
                        text = tab.url
                        setTextColor(ColorUtils.setAlphaComponent(cardFg, 185))
                        textSize = 11f
                        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    })
                }
                card.addView(textCol, LinearLayout.LayoutParams(0, WRAP, 1f))
                card.addView(Button(this).apply {
                    text = "✕"
                    textSize = 16f
                    setTextColor(cardFg)
                    background = null
                    includeFontPadding = false
                    gravity = Gravity.CENTER
                    minWidth = 0
                    minimumWidth = 0
                    minHeight = 0
                    minimumHeight = 0
                    setPadding(0, 0, 0, 0)
                    setOnClickListener {
                        if (openTabs.size == 1) {
                            closeTabAt(0)
                            dlg.dismiss()
                        } else {
                            closeTabAt(idx)
                            renderTabs()
                        }
                    }
                }, LinearLayout.LayoutParams(dp(40), dp(40)))
                list.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
            }
        }
        renderTabs()
        dlg.setContentView(root)
        applyDialogEdgeToEdge(dlg.window, root)
        dlg.show()
        ViewCompat.requestApplyInsets(root)
    }

    private fun showBookmarks() = showSavedPages("Bookmarks", "home_bookmarks", allowClear = false)

    private fun showSavedPages(title: String, prefKey: String, allowClear: Boolean = false) {
        val raw = preferences.getString(prefKey, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
        val labels = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val t = o.optString("title").ifBlank { o.optString("url") }
            val u = o.optString("url")
            if (t == u) t else "$t\n$u"
        }.toTypedArray()
        val dlg = AlertDialog.Builder(this, dialogTheme())
            .setTitle(title)
            .apply {
                if (labels.isEmpty()) setMessage("No $title yet.")
                else setItems(labels) { _, idx ->
                    val url = arr.getJSONObject(idx).optString("url")
                    if (url.isNotBlank()) loadInput(url)
                }
                if (allowClear && labels.isNotEmpty()) {
                    setPositiveButton("Clear") { _, _ ->
                        preferences.edit().putString(prefKey, "[]").apply()
                        toast("$title cleared")
                    }
                }
            }
            .setNegativeButton("Close", null)
            .show()
        tintAlertDialog(dlg)
    }

    private fun isBookmarked(url: String): Boolean {
        if (url.isBlank()) return false
        val arr = runCatching { JSONArray(preferences.getString("home_bookmarks", "[]")) }.getOrElse { JSONArray() }
        return (0 until arr.length()).any { arr.getJSONObject(it).optString("url") == url }
    }

    private fun toggleBookmark() {
        val url = currentTab.url
        if (url.isBlank() || currentTab.atHome) {
            toast("Open a page to bookmark")
            return
        }
        val arr = runCatching { JSONArray(preferences.getString("home_bookmarks", "[]")) }.getOrElse { JSONArray() }
        val next = JSONArray()
        var removed = false
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.optString("url") == url) {
                removed = true
            } else {
                next.put(obj)
            }
        }
        if (!removed) {
            next.put(JSONObject().put("title", currentTab.title.ifBlank { url }).put("url", url))
            toast("Saved to bookmarks")
        } else {
            toast("Removed from bookmarks")
        }
        preferences.edit().putString("home_bookmarks", next.toString()).apply()
        updateBookmarkButton()
        refreshHomeShortcuts()
    }

    private fun recordHistory(title: String, url: String) {
        if (url.isBlank() || url == "about:blank" || url.startsWith("data:")) return
        val arr = runCatching { JSONArray(preferences.getString("browser_history", "[]")) }.getOrElse { JSONArray() }
        val next = JSONArray()
        next.put(JSONObject().put("title", title.ifBlank { url }).put("url", url).put("time", System.currentTimeMillis()))
        for (i in 0 until arr.length()) {
            if (next.length() >= 200) break
            val obj = arr.getJSONObject(i)
            if (obj.optString("url") != url) next.put(obj)
        }
        preferences.edit().putString("browser_history", next.toString()).apply()
    }

    private fun updateHistoryTitle(url: String, title: String) {
        val arr = runCatching { JSONArray(preferences.getString("browser_history", "[]")) }.getOrElse { return }
        for (i in 0 until minOf(arr.length(), 10)) {
            val obj = arr.getJSONObject(i)
            if (obj.optString("url") == url && obj.optString("title") != title) {
                obj.put("title", title)
                preferences.edit().putString("browser_history", arr.toString()).apply()
                return
            }
        }
    }

    private fun showEngineSelector(anchor: View) {
        val names = searchEngines.keys.toTypedArray()
        val dlg = AlertDialog.Builder(this, dialogTheme())
            .setTitle("Search engine")
            .setItems(names) { _, idx ->
                preferences.edit().putString("home_search_engine", names[idx]).apply()
                updateEngineSelector()
            }
            .show()
        tintAlertDialog(dlg)
    }

    private fun showExtensionDownload() {
        val input = EditText(this).apply {
            hint = "addons.mozilla.org link, .xpi URL, or slug"
            setTextColor(inkColor)
            setHintTextColor(mutedColor)
            isSingleLine = true
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(12), dp(20), dp(4))
            addView(input, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        val dlg = AlertDialog.Builder(this, dialogTheme())
            .setTitle("Install add-on")
            .setView(box)
            .setPositiveButton("Install") { _, _ ->
                adBlocker.downloadFromCatalog(input.text.toString())?.let { toast(it) }
            }
            .setNegativeButton("Cancel", null)
            .show()
        tintAlertDialog(dlg)
    }

    private fun tintAlertDialog(dlg: AlertDialog) {
        dlg.window?.let { win ->
            win.setBackgroundDrawable(glassSheet(24))
            GlassUi.applyWindowBlur(win, GlassUi.WINDOW_BLUR_RADIUS)
        }
        dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(accentColor)
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(mutedColor)
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(accentColor)
    }

    private fun openExtensionPopup(title: String? = null): GeckoSession? {
        if (isFinishing || isDestroyed) return null
        val prevDialog = extensionDialog
        extensionDialog = null
        activeExtensionTitle = null
        runCatching { prevDialog?.dismiss() }

        val session = GeckoSession(
            GeckoSessionSettings.Builder()
                .usePrivateMode(currentTab.privateMode)
                .build()
        )
        var currentUrl = ""
        var popupCanBack = false
        val popupTitle = TextView(this).apply {
            text = title?.ifBlank { "Extension" } ?: "Extension"
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(inkColor)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val popupProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(accentColor)
            visibility = View.GONE
        }
        val view = GeckoView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
        }
        val dlg = ComponentDialog(
            this,
            if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else R.style.Theme_Ravenous_BraveDark
        )
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(14), dp(4), dp(6), dp(4))
        }
        header.addView(popupTitle, LinearLayout.LayoutParams(0, dp(44), 1f).apply { gravity = Gravity.CENTER_VERTICAL })
        header.addView(styledButton("Open in tab", primary = false) {
            val url = currentUrl
            dlg.dismiss()
            if (url.isNotBlank()) {
                val tab = createTab(currentTab.privateMode, openSession = true).apply {
                    this.url = url
                    atHome = false
                    hasPage = true
                }
                openTabs.add(tab)
                selectTab(openTabs.lastIndex)
                tab.session.loadUri(url)
            }
        }, LinearLayout.LayoutParams(WRAP, dp(34)).apply { rightMargin = dp(6) })
        header.addView(iconHeaderButton("✕", 18f, "Close extension") {
            dlg.dismiss()
        }, LinearLayout.LayoutParams(dp(42), dp(42)))

        root.addView(header)
        root.addView(popupProgress, LinearLayout.LayoutParams(MATCH, dp(2)))
        root.addView(View(this).apply { setBackgroundColor(dividerColor) }, LinearLayout.LayoutParams(MATCH, 1))
        root.addView(view, LinearLayout.LayoutParams(MATCH, 0, 1f))

        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(s: GeckoSession, canGoBack: Boolean) {
                popupCanBack = canGoBack
            }

            override fun onLoadRequest(
                s: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                if (request.uri.startsWith("magnet:?", ignoreCase = true)) {
                    dlg.dismiss()
                    TorrentService.command(this@MainActivity, "magnet", value = request.uri)
                    showTorrents()
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }

            override fun onLocationChange(
                s: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (!url.isNullOrBlank() && url != "about:blank") {
                    currentUrl = url
                }
            }

            override fun onNewSession(s: GeckoSession, uri: String): GeckoResult<GeckoSession> {
                dlg.dismiss()
                dismissAllOverlays()
                // MUST return an UNOPENED GeckoSession for GeckoView onNewSession
                val created = createTab(currentTab.privateMode, openSession = false).apply {
                    url = uri
                    atHome = false
                    hasPage = true
                }
                openTabs.add(created)
                selectTab(openTabs.lastIndex)
                return GeckoResult.fromValue(created.session)
            }
        }
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(s: GeckoSession, url: String) {
                popupProgress.visibility = View.VISIBLE
            }
            override fun onPageStop(s: GeckoSession, success: Boolean) {
                popupProgress.visibility = View.GONE
            }
            override fun onProgressChange(s: GeckoSession, progress: Int) {
                popupProgress.progress = progress
            }
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(s: GeckoSession, newTitle: String?) {
                if (!newTitle.isNullOrBlank()) popupTitle.text = newTitle
            }
            override fun onCloseRequest(s: GeckoSession) {
                dlg.dismiss()
            }
            override fun onExternalResponse(s: GeckoSession, response: WebResponse) {
                if (!downloadWorker.isShutdown) {
                    downloadWorker.execute {
                        runCatching {
                            downloads.enqueue(
                                url = response.uri,
                                disposition = response.headers["content-disposition"],
                                mime = response.headers["content-type"]
                            )
                            downloadHandler.post { toast("Download started") }
                        }.onFailure {
                            downloadHandler.post { toast(it.message ?: "Download failed") }
                        }
                    }
                }
            }
        }

        // ActionDelegate.onOpenPopup REQUIRES an OPEN GeckoSession
        session.permissionDelegate = createPermissionDelegate()
        session.promptDelegate = createPromptDelegate()
        session.open(engine)
        view.setSession(session)
        extensionSession = session
        extensionDialog = dlg
        activeExtensionTitle = title

        dlg.onBackPressedDispatcher.addCallback(dlg, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (popupCanBack) session.goBack() else dlg.dismiss()
            }
        })
        dlg.setOnDismissListener {
            runCatching { view.releaseSession() }
            runCatching { session.close() }
            if (extensionSession === session) extensionSession = null
            if (extensionDialog === dlg) {
                extensionDialog = null
                activeExtensionTitle = null
            }
        }
        dlg.setContentView(root)
        applyDialogEdgeToEdge(dlg.window, root, padHorizontalDp = 0, padTopDp = 0, padBottomDp = 0)
        dlg.show()
        ViewCompat.requestApplyInsets(root)
        return session
    }

    private fun scanQrCode() {
        if (scanningQr) return
        scanningQr = true
        val options = GmsBarcodeScannerOptions.Builder().build()
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { barcode ->
                scanningQr = false
                barcode.rawValue?.let { loadInput(it) }
            }
            .addOnFailureListener {
                scanningQr = false
                toast("QR scan unavailable")
            }
            .addOnCanceledListener { scanningQr = false }
    }

    private fun startHomeVoiceSearch() {
        runCatching {
            homeVoiceSearch.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            )
        }.onFailure { toast("Voice search unavailable") }
    }

    private fun showSiteInfo() {
        val url = currentTab.url
        val sec = currentTab.security
        val msg = when {
            currentTab.atHome || url.isBlank() -> "New tab home page"
            url.startsWith("moz-extension://", ignoreCase = true) -> "Browser extension page"
            url.startsWith("data:", ignoreCase = true) -> "Local error page"
            sec?.isSecure == true -> "Secure connection (HTTPS)"
            else -> "Connection is not encrypted (HTTP)"
        }
        val dlg = AlertDialog.Builder(this, dialogTheme())
            .setTitle(url.ifBlank { "Ravenous" })
            .setMessage(msg)
            .setNegativeButton("Close", null)
            .show()
        tintAlertDialog(dlg)
    }

    private fun showLinkContextMenu(url: String, title: String, src: String, isImage: Boolean) {
        val actions = mutableListOf("Open link", "Open in new tab", "Copy link", "Share link", "Download link")
        if (isImage) actions.add("Download image")
        val dlg = AlertDialog.Builder(this, dialogTheme())
            .setTitle(title.ifBlank { url })
            .setItems(actions.toTypedArray()) { _, idx ->
                when (actions[idx]) {
                    "Open link" -> loadInput(url)
                    "Open in new tab" -> {
                        dismissAllOverlays()
                        val t = createTab(currentTab.privateMode).apply {
                            this.url = url
                            atHome = false
                            hasPage = true
                            parentSession = currentTab.session
                        }
                        openTabs.add(t)
                        t.session.loadUri(url)
                        selectTab(openTabs.lastIndex)
                    }
                    "Copy link" -> {
                        getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("URL", url))
                        toast("Copied")
                    }
                    "Share link" -> shareUrl(url, title)
                    "Download link", "Download image" -> {
                        if (!downloadWorker.isShutdown) {
                            downloadWorker.execute {
                                runCatching { downloads.enqueue(if (isImage && src.isNotBlank()) src else url) }
                                    .onSuccess { downloadHandler.post { toast("Download started") } }
                                    .onFailure { downloadHandler.post { toast(it.message ?: "Download failed") } }
                            }
                        }
                    }
                }
            }
            .show()
        linkContextDialog = dlg
        dlg.setOnDismissListener { if (linkContextDialog === dlg) linkContextDialog = null }
        tintAlertDialog(dlg)
    }

    private fun shareUrl(url: String, title: String) {
        if (url.isBlank()) return
        runCatching {
            startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, title)
                        .putExtra(Intent.EXTRA_TEXT, url),
                    "Share"
                )
            )
        }.onFailure { toast("No app available to share") }
    }

    private fun restoreTabs() {
        val raw = preferences.getString("open_tabs", null)
        if (preferences.getBoolean("restore_tabs", true) && !raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val tab = createTab(false)
                    val url = o.optString("url")
                    tab.title = o.optString("title", "New tab")
                    if (url.isNotBlank()) {
                        tab.url = url
                        tab.atHome = false
                        tab.hasPage = true
                        tab.manualHome = false
                        tab.session.loadUri(url)
                    }
                    openTabs.add(tab)
                }
                activeTabIndex = preferences.getInt("active_tab", 0)
            }
        }
        if (openTabs.isEmpty()) openTabs.add(createTab(false))
    }

    private fun saveTabs() {
        if (restoringTabs) return
        val arr = JSONArray()
        openTabs.filter { !it.privateMode }.forEach { tab ->
            arr.put(JSONObject().put("title", tab.title).put("url", tab.url))
        }
        preferences.edit()
            .putString("open_tabs", arr.toString())
            .putInt("active_tab", activeTabIndex)
            .apply()
    }

    private fun applyTheme() {
        val surf = surfaceColor
        val panel = panelColor
        val ink = inkColor
        val muted = mutedColor
        val accent = accentColor
        val div = dividerColor

        val barBg = GlassUi.bar(isLightTheme, isPrivateActive)
        val amoled = preferences.getBoolean(AmoledThemeManager.PREF_KEY, false)
        val webBackdrop = if (amoled) Color.BLACK else surf
        browserRoot.setBackgroundColor(surf)
        viewport.setBackgroundColor(webBackdrop)
        browser.coverUntilFirstPaint(webBackdrop)
        pageBar.setBackgroundColor(barBg)
        addressPill.background = glassPill(26)
        addressDivider.setBackgroundColor(div)
        addressSuggestions.background = glassSheet(18)
        bottomDock.setBackgroundColor(barBg)
        bottomDivider.setBackgroundColor(div)
        bottomToolbar.setBackgroundColor(Color.TRANSPARENT)
        address.setTextColor(ink)
        address.setHintTextColor(muted)
        siteInfoButton.imageTintList = ColorStateList.valueOf(ink)
        clearAddressButton.imageTintList = ColorStateList.valueOf(ink)
        qrButton.imageTintList = ColorStateList.valueOf(ink)
        homeToolbarButton.imageTintList = ColorStateList.valueOf(ink)
        menuToolbarButton.setTextColor(ink)
        back.setTextColor(ink)
        forward.setTextColor(ink)
        val tabBorderColor = if (isPrivateActive) privateAccent else ink
        tabCounter.setTextColor(tabBorderColor)
        tabCounter.background = tabBadgeBackground(tabBorderColor)
        addressTabCounter.setTextColor(tabBorderColor)
        addressTabCounter.background = tabBadgeBackground(tabBorderColor)
        pullIndicator.background = glassPill(24)
        pullSpinner.indeterminateTintList = ColorStateList.valueOf(accent)
        pullIcon.imageTintList = ColorStateList.valueOf(ink)
        pageSpinner.progressTintList = ColorStateList.valueOf(accent)
        homeBackdrop.background = GlassUi.homeBackdrop(isLightTheme, isPrivateActive)
        GlassUi.applyWallpaperBlur(homeWallpaperView, GlassUi.WALLPAPER_BLUR_RADIUS)
        updateBookmarkButton()
        updateExtensionPinIcon()

        GlassUi.applyTransparentSystemBars(window)
        WindowCompat.getInsetsController(window, browserRoot).apply {
            isAppearanceLightStatusBars = isLightTheme
            isAppearanceLightNavigationBars = isLightTheme
        }
    }

    private fun tabBadgeBackground(strokeColor: Int): LayerDrawable {
        val box = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.TRANSPARENT)
            cornerRadius = 0f
            setStroke(dp(1).coerceAtLeast(2), strokeColor)
            setSize(dp(22), dp(22))
        }
        return LayerDrawable(arrayOf(box)).apply {
            setLayerSize(0, dp(22), dp(22))
            setLayerGravity(0, Gravity.CENTER)
        }
    }

    private fun updateButtons() {
        val canToolbarBack = !currentTab.atHome || (currentTab.hasPage && currentTab.url.isNotBlank())
        back.alpha = if (canToolbarBack) 1f else 0.35f
        forward.alpha = if (currentTab.canForward && !currentTab.atHome) 1f else 0.35f
    }

    private fun updateBookmarkButton() {
        val saved = !currentTab.atHome && isBookmarked(currentTab.url)
        bookmarkButton.setImageResource(
            if (saved) R.drawable.toolbar_bookmark_filled else R.drawable.toolbar_bookmark
        )
        bookmarkButton.imageTintList = ColorStateList.valueOf(if (saved) accentColor else inkColor)
    }

    private fun updateTabCounter() {
        val visible = preferences.getBoolean("show_tab_count", true)
        val label = if (visible) openTabs.size.toString() else " "
        tabCounter.text = label
        addressTabCounter.text = label
        tabCounter.visibility = View.VISIBLE
    }

    private fun updateEngineSelector() {
        val name = preferences.getString("home_search_engine", "Google") ?: "Google"
        engineSelector.text = "$name ▾"
    }

    private fun updateLoadingIndicator() {
        pageSpinner.progress = currentTab.progress
        pageSpinner.visibility = if (currentTab.loading) View.VISIBLE else View.GONE
    }

    private fun updateSiteControls() {
        val url = currentTab.url
        val tint = when {
            currentTab.atHome -> inkColor
            url.startsWith("moz-extension://", ignoreCase = true) -> accentColor
            currentTab.security?.isSecure == true -> Color.rgb(0, 185, 92)
            else -> inkColor
        }
        siteInfoButton.imageTintList = ColorStateList.valueOf(tint)
        siteInfoButton.alpha = if (currentTab.atHome) 0.5f else 1f
    }

    private fun updateBrowserControlsVisibility() {
        val editing = editingAddress
        qrButton.visibility = if (editing) View.GONE else View.VISIBLE
        addressTabCounter.visibility = if (editing) View.GONE else View.VISIBLE
    }

    private fun updateAddressSuggestions() {
        addressSuggestions.removeAllViews()
        val query = address.text?.toString()?.trim().orEmpty()
        if (!editingAddress || query.isEmpty()) {
            addressSuggestions.visibility = View.GONE
            return
        }
        val lower = query.lowercase(Locale.ROOT)
        val results = LinkedHashMap<String, String>()
        listOf("home_bookmarks", "browser_history").forEach { key ->
            val arr = runCatching { JSONArray(preferences.getString(key, "[]")) }.getOrElse { JSONArray() }
            for (i in 0 until arr.length()) {
                if (results.size >= 5) break
                val o = arr.getJSONObject(i)
                val u = o.optString("url")
                val t = o.optString("title").ifBlank { u }
                if (u.isNotBlank() && !results.containsKey(u) &&
                    (u.lowercase(Locale.ROOT).contains(lower) || t.lowercase(Locale.ROOT).contains(lower))
                ) {
                    results[u] = t
                }
            }
        }
        if (results.isEmpty()) {
            addressSuggestions.visibility = View.GONE
            return
        }
        results.entries.forEachIndexed { idx, (url, title) ->
            if (idx > 0) {
                addressSuggestions.addView(
                    View(this).apply { setBackgroundColor(dividerColor) },
                    LinearLayout.LayoutParams(MATCH, 1)
                )
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(10), dp(16), dp(10))
                setOnClickListener {
                    editingAddress = false
                    address.clearFocus()
                    hideKeyboard()
                    addressSuggestions.visibility = View.GONE
                    loadInput(url)
                }
            }
            row.addView(TextView(this).apply {
                text = title; textSize = 14f; setTextColor(inkColor)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(TextView(this).apply {
                text = url; textSize = 12f; setTextColor(mutedColor)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            })
            addressSuggestions.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        addressSuggestions.visibility = View.VISIBLE
    }

    private fun updateFullscreenUi() {
        val fs = currentTab.mediaFullscreen || currentTab.pageFullscreen
        pageBar.visibility = if (fs) View.GONE else View.VISIBLE
        addressDivider.visibility = if (fs) View.GONE else View.VISIBLE
        bottomDock.visibility = if (fs) View.GONE else View.VISIBLE
        val controller = WindowCompat.getInsetsController(window, browserRoot)
        if (fs) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun updatePullIndicator(fraction: Float, refreshing: Boolean) {
        if (fraction <= 0f && !refreshing) {
            pullIndicator.visibility = View.GONE
            return
        }
        pullIndicator.visibility = View.VISIBLE
        pullIndicator.translationY = fraction * dp(48)
        pullSpinner.visibility = if (refreshing) View.VISIBLE else View.GONE
        pullIcon.visibility = if (refreshing) View.GONE else View.VISIBLE
        pullIcon.rotation = fraction * 180f
    }

    private fun animateBottomToolbar(hide: Boolean) {
        if (toolbarCollapsed == hide) return
        toolbarCollapsed = hide
        toolbarAnimator?.cancel()
        bottomToolbar.visibility = if (hide) View.GONE else View.VISIBLE
        bottomDivider.visibility = if (hide) View.GONE else View.VISIBLE
        bottomToolbar.translationY = 0f
    }

    private fun hideBookmarkNotice() {
        bookmarkNotice?.visibility = View.GONE
    }

    private fun autoplayMode(): String {
        val saved = preferences.getString("autoplay_mode", null)
        if (saved == "on" || saved == "off" || saved == "ask") return saved
        return if (preferences.getBoolean("allow_autoplay", true)) "on" else "off"
    }

    private fun buildAutoplaySettingCard(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassCard(18)
            setPadding(dp(14), dp(13), dp(14), dp(13))
        }
        val title = TextView(this).apply {
            text = "Autoplay media"
            textSize = 15f
            setTextColor(inkColor)
            setTypeface(typeface, Typeface.BOLD)
        }
        val subtitle = TextView(this).apply {
            textSize = 12f
            setTextColor(mutedColor)
            setPadding(0, dp(2), 0, dp(10))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val options = listOf("on" to "On", "off" to "Off", "ask" to "Always ask")

        fun render() {
            val mode = autoplayMode()
            subtitle.text = when (mode) {
                "on" -> "Allow audio and video autoplay automatically."
                "off" -> "Block audible autoplay; keep muted previews."
                else -> "Ask every time a site requests audible autoplay."
            }
            row.removeAllViews()
            options.forEachIndexed { idx, (value, label) ->
                val selected = value == mode
                val btnBg = if (selected) accentColor else surfaceColor
                val btn = Button(this).apply {
                    text = label
                    textSize = 13f
                    isAllCaps = false
                    setTextColor(if (selected) onAccentColor(btnBg) else inkColor)
                    background = if (selected) glassAccentBtn(accentColor, 12) else glassPill(12)
                    stateListAnimator = null
                    minWidth = 0
                    minimumWidth = 0
                    minHeight = 0
                    minimumHeight = 0
                    includeFontPadding = false
                    setPadding(dp(8), 0, dp(8), 0)
                    setOnClickListener {
                        preferences.edit()
                            .putString("autoplay_mode", value)
                            .putBoolean("allow_autoplay", value == "on")
                            .apply()
                        render()
                        toast("Autoplay: $label")
                    }
                }
                row.addView(
                    btn,
                    LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                        if (idx < options.lastIndex) rightMargin = dp(8)
                    }
                )
            }
        }

        card.addView(title)
        card.addView(subtitle)
        card.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        render()
        return card
    }

    private fun createPermissionDelegate(): GeckoSession.PermissionDelegate =
        object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission
            ): GeckoResult<Int> {
                val allowVal = GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                val denyVal = GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                val isAudibleAutoplay = perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE
                when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS,
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE ->
                        return GeckoResult.fromValue(allowVal)
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE -> when (autoplayMode()) {
                        "on" -> return GeckoResult.fromValue(allowVal)
                        "off" -> return GeckoResult.fromValue(denyVal)
                        // "ask": fall through to prompt without saving permanently
                    }
                }
                if (isFinishing || isDestroyed) {
                    return GeckoResult.fromValue(denyVal)
                }
                val host = runCatching { Uri.parse(perm.uri).host }.getOrNull().orEmpty().ifBlank { perm.uri }
                val prefKey = "site_perm_${perm.permission}_$host"
                // Reuse saved decision for non-autoplay permissions (or when autoplay isn't set to Always ask)
                if (!isAudibleAutoplay) {
                    when (preferences.getString(prefKey, null)) {
                        "allow" -> return GeckoResult.fromValue(allowVal)
                        "deny" -> return GeckoResult.fromValue(denyVal)
                    }
                }
                if (!activePermissionKeys.add(prefKey)) {
                    return GeckoResult.fromValue(denyVal)
                }
                val result = GeckoResult<Int>()
                val label = when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> "location"
                    GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> "notifications"
                    GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> "persistent storage"
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE -> "autoplay media"
                    else -> "site permission"
                }
                val shouldRemember = !isAudibleAutoplay
                fun finish(granted: Boolean, remember: Boolean) {
                    activePermissionKeys.remove(prefKey)
                    if (remember && shouldRemember && !session.settings.usePrivateMode) {
                        preferences.edit().putString(prefKey, if (granted) "allow" else "deny").apply()
                    }
                    result.complete(if (granted) allowVal else denyVal)
                }
                val dlg = AlertDialog.Builder(this@MainActivity, dialogTheme())
                    .setTitle("Allow $label?")
                    .setMessage("$host is asking to use $label.")
                    .setPositiveButton("Allow") { _, _ -> finish(true, remember = true) }
                    .setNegativeButton("Block") { _, _ -> finish(false, remember = true) }
                    .setOnCancelListener { finish(false, remember = false) }
                    .show()
                tintAlertDialog(dlg)
                return result
            }
        }

    private fun createPromptDelegate(): GeckoSession.PromptDelegate =
        object : GeckoSession.PromptDelegate {
            override fun onAlertPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.AlertPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                if (isFinishing || isDestroyed) return GeckoResult.fromValue(prompt.dismiss())
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val dlg = AlertDialog.Builder(this@MainActivity, dialogTheme())
                    .setTitle(prompt.title?.ifBlank { null } ?: "Alert")
                    .setMessage(prompt.message ?: "")
                    .setPositiveButton("OK") { _, _ -> result.complete(prompt.dismiss()) }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
                tintAlertDialog(dlg)
                return result
            }

            override fun onButtonPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ButtonPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                if (isFinishing || isDestroyed) return GeckoResult.fromValue(prompt.dismiss())
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val dlg = AlertDialog.Builder(this@MainActivity, dialogTheme())
                    .setTitle(prompt.title?.ifBlank { null } ?: "Confirm")
                    .setMessage(prompt.message ?: "")
                    .setPositiveButton("OK") { _, _ ->
                        result.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE))
                    }
                    .setNegativeButton("Cancel") { _, _ ->
                        result.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE))
                    }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
                tintAlertDialog(dlg)
                return result
            }

            override fun onTextPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.TextPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                if (isFinishing || isDestroyed) return GeckoResult.fromValue(prompt.dismiss())
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val input = EditText(this@MainActivity).apply {
                    setText(prompt.defaultValue ?: "")
                    setTextColor(inkColor)
                    setHintTextColor(mutedColor)
                }
                val box = FrameLayout(this@MainActivity).apply {
                    setPadding(dp(20), dp(12), dp(20), dp(4))
                    addView(input, FrameLayout.LayoutParams(MATCH, WRAP))
                }
                val dlg = AlertDialog.Builder(this@MainActivity, dialogTheme())
                    .setTitle(prompt.title?.ifBlank { null } ?: "Input")
                    .setMessage(prompt.message)
                    .setView(box)
                    .setPositiveButton("OK") { _, _ -> result.complete(prompt.confirm(input.text.toString())) }
                    .setNegativeButton("Cancel") { _, _ -> result.complete(prompt.dismiss()) }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
                tintAlertDialog(dlg)
                return result
            }

            override fun onChoicePrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ChoicePrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                if (isFinishing || isDestroyed) return GeckoResult.fromValue(prompt.dismiss())
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val items = prompt.choices
                val labels = items.map { it.label }.toTypedArray()
                val builder = AlertDialog.Builder(this@MainActivity, dialogTheme())
                    .setTitle(prompt.title?.ifBlank { null } ?: "Choose")
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                val dlg = if (prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE) {
                    val checked = BooleanArray(items.size) { items[it].selected }
                    builder.setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                        checked[which] = isChecked
                    }
                        .setPositiveButton("OK") { _, _ ->
                            val picked = items.filterIndexed { idx, _ -> checked[idx] }.toTypedArray()
                            result.complete(prompt.confirm(picked))
                        }
                        .setNegativeButton("Cancel") { _, _ -> result.complete(prompt.dismiss()) }
                        .show()
                } else {
                    val selectedIdx = items.indexOfFirst { it.selected }
                    builder.setSingleChoiceItems(labels, selectedIdx) { d, which ->
                        d.dismiss()
                        result.complete(prompt.confirm(items[which]))
                    }
                        .setNegativeButton("Cancel") { _, _ -> result.complete(prompt.dismiss()) }
                        .show()
                }
                tintAlertDialog(dlg)
                return result
            }

            override fun onAuthPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.AuthPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                if (isFinishing || isDestroyed) return GeckoResult.fromValue(prompt.dismiss())
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val layout = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(12), dp(20), dp(4))
                }
                val user = EditText(this@MainActivity).apply {
                    hint = "Username"
                    setText(prompt.authOptions.username ?: "")
                    setTextColor(inkColor)
                    setHintTextColor(mutedColor)
                    isSingleLine = true
                }
                val pass = EditText(this@MainActivity).apply {
                    hint = "Password"
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    setText(prompt.authOptions.password ?: "")
                    setTextColor(inkColor)
                    setHintTextColor(mutedColor)
                    isSingleLine = true
                }
                val onlyPass = (prompt.authOptions.flags and GeckoSession.PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD) != 0
                if (!onlyPass) layout.addView(user)
                layout.addView(pass)
                val dlg = AlertDialog.Builder(this@MainActivity, dialogTheme())
                    .setTitle(prompt.title?.ifBlank { null } ?: "Sign in")
                    .setMessage(prompt.message)
                    .setView(layout)
                    .setPositiveButton("Sign in") { _, _ ->
                        val resp = if (onlyPass) {
                            prompt.confirm(pass.text.toString())
                        } else {
                            prompt.confirm(user.text.toString(), pass.text.toString())
                        }
                        result.complete(resp)
                    }
                    .setNegativeButton("Cancel") { _, _ -> result.complete(prompt.dismiss()) }
                    .setOnCancelListener { result.complete(prompt.dismiss()) }
                    .show()
                tintAlertDialog(dlg)
                return result
            }

            override fun onFilePrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.FilePrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                if (isFinishing || isDestroyed) return GeckoResult.fromValue(prompt.dismiss())
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                pendingFilePrompt?.invoke(null)
                pendingFilePrompt = { uris ->
                    if (uris.isNullOrEmpty()) {
                        result.complete(prompt.dismiss())
                    } else {
                        val resp = runCatching {
                            if (uris.size == 1) prompt.confirm(this@MainActivity, uris[0])
                            else prompt.confirm(this@MainActivity, uris.toTypedArray())
                        }.getOrElse { prompt.dismiss() }
                        result.complete(resp)
                    }
                }
                val mimes = prompt.mimeTypes?.filter { it.isNotBlank() }?.toTypedArray()
                    ?.takeIf { it.isNotEmpty() } ?: arrayOf("*/*")
                runCatching {
                    if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE) {
                        multiFilePicker.launch(mimes)
                    } else {
                        singleFilePicker.launch(mimes)
                    }
                }.onFailure {
                    pendingFilePrompt = null
                    result.complete(prompt.dismiss())
                }
                return result
            }

            override fun onBeforeUnloadPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.BeforeUnloadPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                if (isFinishing || isDestroyed) return GeckoResult.fromValue(prompt.dismiss())
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val dlg = AlertDialog.Builder(this@MainActivity, dialogTheme())
                    .setTitle("Leave page?")
                    .setMessage("Changes you made may not be saved.")
                    .setPositiveButton("Leave") { _, _ -> result.complete(prompt.confirm(AllowOrDeny.ALLOW)) }
                    .setNegativeButton("Stay") { _, _ -> result.complete(prompt.confirm(AllowOrDeny.DENY)) }
                    .setOnCancelListener { result.complete(prompt.confirm(AllowOrDeny.DENY)) }
                    .show()
                tintAlertDialog(dlg)
                return result
            }
        }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)
            .hideSoftInputFromWindow(browserRoot.windowToken, 0)
    }

    private fun siteBadge(label: String, url: String, sizePx: Int): View {
        val res = when {
            url.contains("youtube") -> R.drawable.site_youtube
            url.contains("reddit") -> R.drawable.site_reddit
            url.contains("github") -> R.drawable.site_github
            url.contains("wikipedia") -> R.drawable.site_wikipedia
            url.contains("x.com") -> R.drawable.site_x
            url.contains("amazon") -> R.drawable.site_amazon
            else -> 0
        }
        return if (res != 0) {
            ImageView(this).apply {
                setImageResource(res)
                background = GlassUi.glassHomeTile(resources.displayMetrics.density)
                elevation = dp(4).toFloat()
                setPadding(dp(11), dp(11), dp(11), dp(11))
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
            }
        } else {
            TextView(this).apply {
                text = label.take(1).uppercase()
                textSize = 18f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(onAccentColor(accentColor))
                background = glassAccentBtn(accentColor, 18)
                elevation = dp(4).toFloat()
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
            }
        }
    }

    private fun tabCountControl(desc: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = openTabs.size.toString()
        textSize = 12f
        gravity = Gravity.CENTER
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(inkColor)
        contentDescription = desc
        setOnClickListener { onClick() }
    }

    private fun toolbarIcon(res: Int, desc: String, onClick: () -> Unit): ImageButton = ImageButton(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(inkColor)
        background = null
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = desc
        setPadding(dp(9), dp(9), dp(9), dp(9))
        setOnClickListener { onClick() }
    }

    private fun dialogTheme(): Int =
        if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        else R.style.Theme_Ravenous_BraveDark_Dialog

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = 0f
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun matchParent() = FrameLayout.LayoutParams(MATCH, MATCH)

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val MAX_PINNED_EXTENSIONS = 3
        private var runtime: GeckoRuntime? = null
    }
}
