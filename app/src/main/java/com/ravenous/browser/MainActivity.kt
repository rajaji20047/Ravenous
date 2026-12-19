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
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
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
        var loading: Boolean = false,
        var canBack: Boolean = false,
        var canForward: Boolean = false,
        var mediaFullscreen: Boolean = false,
        var pageFullscreen: Boolean = false,
        var activateWhenReady: Boolean = false,
        var scrollY: Int = 0,
        var preview: Bitmap? = null,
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
    private lateinit var bottomDock: LinearLayout
    private lateinit var bottomToolbar: LinearLayout
    private lateinit var address: EditText
    private lateinit var addressSuggestions: LinearLayout
    private lateinit var clearAddressButton: View
    private lateinit var siteInfoButton: View
    private lateinit var qrButton: View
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

    private var settingsDialog: Dialog? = null
    private var tabsDialog: Dialog? = null
    private var downloadsDialog: ComponentDialog? = null
    private var torrentsDialog: ComponentDialog? = null
    private var linkContextDialog: Dialog? = null
    private var extensionDialog: Dialog? = null
    private var extensionSession: GeckoSession? = null
    private var magnetGrabber: MagnetGrabber? = null

    private val downloadCompleteReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == DownloadManager.ACTION_DOWNLOAD_COMPLETE) {
                downloadWorker.execute { downloads.startQueued() }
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

    private val isLightTheme: Boolean
        get() = !currentTab.privateMode && preferences.getString("theme", "dark") == "light"

    private val accentColor: Int
        get() = if (currentTab.privateMode) {
            privateAccent
        } else {
            runCatching {
                Color.parseColor(preferences.getString("accent", "#FF1841") ?: "#FF1841")
            }.getOrDefault(Color.parseColor("#FF1841"))
        }

    private val surfaceColor: Int
        get() = when {
            currentTab.privateMode -> privateSurface
            isLightTheme -> Color.rgb(250, 251, 253)
            else -> Color.rgb(18, 18, 23)
        }

    private val panelColor: Int
        get() = when {
            currentTab.privateMode -> privatePanel
            isLightTheme -> Color.rgb(234, 237, 243)
            else -> Color.rgb(32, 32, 38)
        }

    private val inkColor: Int
        get() = if (isLightTheme) Color.rgb(22, 27, 35) else Color.WHITE

    private val mutedColor: Int
        get() = if (isLightTheme) Color.rgb(82, 89, 102) else Color.rgb(184, 184, 194)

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

        openTabs.clear()
        restoreTabs()
        buildBrowserUi()

        adBlocker = AdBlockManager(this, engine).apply {
            onPopup = { openExtensionPopup() }
            onNewTab = { details ->
                val tab = createTab(currentTab.privateMode)
                openTabs.add(tab)
                details.uri?.let { tab.session.loadUri(it) }
                selectTab(openTabs.lastIndex)
                tab.session
            }
            onOpenUrl = { url -> loadInput(url) }
        }

        PrivacyOptions.apply(engine, preferences, openTabs.map { it.session })
        selectTab(activeTabIndex.coerceIn(0, openTabs.lastIndex))

        if (savedInstanceState == null) {
            openIncomingAddress(intent)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    editingAddress -> {
                        editingAddress = false
                        address.clearFocus()
                        hideKeyboard()
                        addressSuggestions.visibility = View.GONE
                        updateButtons()
                    }
                    currentTab.canBack && !currentTab.atHome -> currentTab.session.goBack()
                    !currentTab.atHome -> showHome(true)
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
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
        tabsDialog?.dismiss()
        magnetGrabber?.close()
        if (::adBlocker.isInitialized) adBlocker.close()
        if (::browser.isInitialized) browser.releaseSession()
        openTabs.forEach { it.session.close() }
        super.onDestroy()
    }

    private fun openIncomingAddress(intent: Intent?) {
        intent ?: return
        if (intent.getBooleanExtra("open_torrents", false)) {
            showTorrents()
            return
        }
        val data = intent.dataString ?: return
        when {
            data.startsWith("magnet:?", ignoreCase = true) -> {
                TorrentService.command(this, "magnet", value = data)
                showTorrents()
            }
            data.startsWith("http://", ignoreCase = true) ||
                data.startsWith("https://", ignoreCase = true) -> {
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
        val viewport = FrameLayout(this)
        browser = PullToRefreshGeckoView(this).apply {
            canRefresh = { !currentTab.atHome && preferences.getBoolean("pull_to_reload", true) }
            onPull = { fraction, refreshing -> updatePullIndicator(fraction, refreshing) }
            onRefresh = { currentTab.session.reload() }
        }
        viewport.addView(browser, matchParent())

        home = createHome()
        viewport.addView(home, matchParent())

        // Pull-to-refresh indicator
        pullIndicator = FrameLayout(this).apply {
            visibility = View.GONE
            background = rounded(panelColor, 24)
            elevation = dp(6).toFloat()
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

        // Bottom toolbar & dock
        bottomToolbar = buildBottomToolbar()
        bottomDock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
        }

        val addressAtBottom = preferences.getString("address_position", "top") == "bottom"
        if (!addressAtBottom) {
            browserRoot.addView(pageBar)
            browserRoot.addView(addressSuggestions)
            browserRoot.addView(viewport, LinearLayout.LayoutParams(MATCH, 0, 1f))
            bottomDock.addView(bottomToolbar)
            browserRoot.addView(bottomDock)
        } else {
            browserRoot.addView(viewport, LinearLayout.LayoutParams(MATCH, 0, 1f))
            bottomDock.addView(addressSuggestions)
            bottomDock.addView(pageBar)
            bottomDock.addView(bottomToolbar)
            browserRoot.addView(bottomDock)
        }

        setContentView(browserRoot)

        ViewCompat.setOnApplyWindowInsetsListener(browserRoot) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        applyTheme()
    }

    private fun buildAddressBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(panelColor, 24)
            setPadding(dp(8), 0, dp(8), 0)
        }

        siteInfoButton = toolbarIcon(R.drawable.panel_globe, "Site info") { showSiteInfo() }
        row.addView(siteInfoButton, LinearLayout.LayoutParams(dp(34), dp(34)))

        address = EditText(this).apply {
            hint = "Search or enter address"
            setTextColor(inkColor)
            setHintTextColor(mutedColor)
            textSize = 14f
            isSingleLine = true
            background = null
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
        row.addView(address, LinearLayout.LayoutParams(0, dp(42), 1f))

        clearAddressButton = toolbarIcon(R.drawable.panel_close, "Clear") {
            address.setText("")
        }.apply { visibility = View.GONE }
        row.addView(clearAddressButton, LinearLayout.LayoutParams(dp(32), dp(32)))

        qrButton = toolbarIcon(R.drawable.toolbar_qr, "Scan QR code") { scanQrCode() }
        row.addView(qrButton, LinearLayout.LayoutParams(dp(34), dp(34)))

        addressTabCounter = tabCountControl("Tabs") { showTabs() }
        row.addView(addressTabCounter, LinearLayout.LayoutParams(dp(34), dp(34)))

        pageSpinner = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            progressTintList = ColorStateList.valueOf(accentColor)
            visibility = View.GONE
        }

        bar.addView(row, LinearLayout.LayoutParams(MATCH, dp(44)))
        bar.addView(pageSpinner, LinearLayout.LayoutParams(MATCH, dp(2)).apply { topMargin = dp(2) })
        return bar
    }

    private fun buildBottomToolbar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        back = TextView(this).apply {
            text = "‹"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(inkColor)
            setOnClickListener {
                if (currentTab.canBack) currentTab.session.goBack() else showHome(true)
            }
        }
        forward = TextView(this).apply {
            text = "›"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(inkColor)
            setOnClickListener { if (currentTab.canForward) currentTab.session.goForward() }
        }
        bookmarkButton = ImageButton(this).apply {
            background = null
            setImageResource(R.drawable.toolbar_bookmark)
            imageTintList = ColorStateList.valueOf(inkColor)
            contentDescription = "Bookmark"
            setOnClickListener { toggleBookmark() }
        }
        val homeBtn = toolbarIcon(R.drawable.toolbar_home, "Home") { showHome(true) }
        tabCounter = tabCountControl("Open tabs") { showTabs() }
        val menuBtn = TextView(this).apply {
            text = "⋮"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(inkColor)
            contentDescription = "Menu"
            setOnClickListener { showBrowserMenu(it) }
        }

        bar.addView(back, LinearLayout.LayoutParams(0, dp(44), 1f))
        bar.addView(forward, LinearLayout.LayoutParams(0, dp(44), 1f))
        bar.addView(homeBtn, LinearLayout.LayoutParams(0, dp(44), 1f))
        bar.addView(bookmarkButton, LinearLayout.LayoutParams(0, dp(44), 1f))
        bar.addView(tabCounter, LinearLayout.LayoutParams(0, dp(44), 1f))
        bar.addView(menuBtn, LinearLayout.LayoutParams(0, dp(44), 1f))
        return bar
    }

    private fun createHome(): FrameLayout {
        val frame = FrameLayout(this)
        homeWallpaperView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.raven_wallpaper)
        }
        frame.addView(homeWallpaperView, matchParent())

        homeBackdrop = View(this).apply {
            setBackgroundColor(Color.argb(120, 12, 12, 18))
        }
        frame.addView(homeBackdrop, matchParent())

        val scroll = ScrollView(this).apply { isFillViewport = true }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(48), dp(20), dp(32))
        }

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.raven_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        content.addView(logo, LinearLayout.LayoutParams(dp(72), dp(72)).apply { bottomMargin = dp(12) })

        val brand = TextView(this).apply {
            text = "Ravenous"
            textSize = 28f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        }
        content.addView(brand, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = dp(24) })

        // Home search bar
        val searchBox = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Color.argb(215, 28, 28, 36), 28)
            setPadding(dp(12), dp(4), dp(8), dp(4))
        }
        engineSelector = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener { showEngineSelector(it) }
        }
        updateEngineSelector()
        searchBox.addView(engineSelector)

        val homeInput = EditText(this).apply {
            hint = "Search or enter address"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(190, 190, 200))
            textSize = 15f
            background = null
            isSingleLine = true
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
        searchBox.addView(homeInput, LinearLayout.LayoutParams(0, dp(44), 1f))

        val voiceBtn = toolbarIcon(R.drawable.home_voice_search, "Voice search") {
            startHomeVoiceSearch()
        }
        searchBox.addView(voiceBtn, LinearLayout.LayoutParams(dp(38), dp(38)))
        content.addView(searchBox, LinearLayout.LayoutParams(MATCH, dp(52)).apply { bottomMargin = dp(24) })

        // Home shortcuts grid
        if (preferences.getBoolean("show_home_shortcuts", true)) {
            content.addView(buildHomeShortcutsGrid())
        }

        scroll.addView(content)
        frame.addView(scroll, matchParent())
        applyWallpaper()
        return frame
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
                    textSize = 11f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                },
                LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) }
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

    private fun createTab(privateMode: Boolean): BrowserTab {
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
                    tab.url = url
                    tab.atHome = false
                    tab.hasPage = true
                    if (!tab.privateMode) recordHistory(tab.title, url)
                }
                if (tab === currentTab) {
                    updateButtons()
                    updateBookmarkButton()
                    updateSiteControls()
                    saveTabs()
                }
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession> {
                val created = createTab(tab.privateMode)
                openTabs.add(created)
                selectTab(openTabs.lastIndex)
                return GeckoResult.fromValue(created.session)
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                tab.loading = true
                if (tab === currentTab) updateLoadingIndicator()
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tab.loading = false
                if (tab === currentTab) {
                    browser.pageStopped()
                    updateLoadingIndicator()
                }
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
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
                if (!title.isNullOrBlank()) tab.title = title
                saveTabs()
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                tab.pageFullscreen = fullScreen
                updateFullscreenUi()
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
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

        session.open(engine)
        magnetGrabber?.attach(session)
        return tab
    }

    private fun selectTab(index: Int) {
        if (openTabs.isEmpty()) openTabs.add(createTab(false))
        activeTabIndex = index.coerceIn(0, openTabs.lastIndex)
        val tab = openTabs[activeTabIndex]
        browser.releaseSession()
        browser.setSession(tab.session)
        showHome(tab.atHome)
        applyTheme()
        updateButtons()
        updateBookmarkButton()
        updateTabCounter()
        updateSiteControls()
        saveTabs()
    }

    private fun showHome(show: Boolean) {
        currentTab.atHome = show
        home.visibility = if (show) View.VISIBLE else View.GONE
        browser.visibility = if (show) View.GONE else View.VISIBLE
        if (!editingAddress) {
            address.setText(if (show) "" else currentTab.url)
        }
        updateButtons()
    }

    private fun loadInput(input: String, useHomeEngine: Boolean = false) {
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
        currentTab.url = target
        showHome(false)
        currentTab.session.loadUri(target)
    }

    private fun showBrowserMenu(anchor: View) {
        val bg = panelColor
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(bg, 16)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            elevation = dp(8).toFloat()
        }
        val popup = PopupWindow(container, dp(240), WRAP, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
        }

        fun entry(label: String, iconRes: Int, action: () -> Unit) {
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                setOnClickListener {
                    popup.dismiss()
                    action()
                }
            }
            row.addView(ImageView(this).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(inkColor)
            }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { rightMargin = dp(12) })
            row.addView(TextView(this).apply {
                text = label
                textSize = 15f
                setTextColor(inkColor)
            })
            container.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        entry("New tab", R.drawable.menu_new) {
            openTabs.add(createTab(false))
            selectTab(openTabs.lastIndex)
        }
        entry("New private tab", R.drawable.menu_private) {
            openTabs.add(createTab(true))
            selectTab(openTabs.lastIndex)
        }
        entry("History", R.drawable.menu_history) { showSavedPages("History", "browser_history") }
        entry("Downloads", R.drawable.settings_downloads) { showDownloads(false) }
        entry("Bookmarks", R.drawable.toolbar_bookmark) { showBookmarks() }
        entry("Torrents", R.drawable.settings_torrents) { showTorrents() }
        entry("Open tabs (${openTabs.size})", R.drawable.menu_recent) { showTabs() }
        entry("Desktop site", R.drawable.menu_desktop) {
            val s = currentTab.session.settings
            val desktop = s.userAgentMode == GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            s.userAgentMode = if (desktop) GeckoSessionSettings.USER_AGENT_MODE_MOBILE else GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            currentTab.session.reload()
        }
        entry("Share page", R.drawable.menu_share) { shareUrl(currentTab.url, currentTab.title) }
        entry("Reload", R.drawable.menu_reload) { currentTab.session.reload() }
        entry("Settings", R.drawable.settings_general) { openSettings("main") }
        entry("Make default browser", R.drawable.menu_default) {
            startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        }
        entry("Exit Ravenous", R.drawable.menu_exit) { finishAffinity() }

        popup.showAsDropDown(anchor, 0, dp(4))
    }

    private fun openSettings(page: String) {
        settingsPage = page
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        val dlg = Dialog(this, if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else R.style.Theme_Ravenous_BraveDark)
        settingsDialog = dlg

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = if (page == "main") "Settings" else page.replaceFirstChar { it.uppercase() }
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(inkColor)
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(Button(this).apply {
            text = "✕"
            setTextColor(inkColor)
            background = null
            setOnClickListener {
                if (page != "main") {
                    dlg.dismiss()
                    openSettings("main")
                } else dlg.dismiss()
            }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        root.addView(header)

        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        when (page) {
            "main" -> {
                val categories = listOf(
                    SettingsCategory("general", "General", "Startup, homepage and browsing", R.drawable.settings_general),
                    SettingsCategory("privacy", "Privacy & Security", "Ad blocking and tracking protection", R.drawable.settings_privacy),
                    SettingsCategory("appearance", "Appearance", "Themes and appearance", R.drawable.settings_appearance),
                    SettingsCategory("search", "Search", "Default search engine · ${preferences.getString("search_engine", "Google")}", R.drawable.settings_search),
                    SettingsCategory("addons", "Add-ons", "Manage extensions", R.drawable.settings_addons),
                    SettingsCategory("downloads", "Downloads", "Files, progress and download preferences", R.drawable.settings_downloads),
                    SettingsCategory("torrents", "Torrents", "Magnet links and torrent files", R.drawable.settings_torrents),
                    SettingsCategory("about", "About", "Version and credits", R.drawable.settings_about)
                )
                categories.forEach { cat ->
                    val row = LinearLayout(this).apply {
                        gravity = Gravity.CENTER_VERTICAL
                        background = rounded(panelColor, 14)
                        setPadding(dp(14), dp(12), dp(14), dp(12))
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
                    body.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
                }
            }
            "general" -> {
                addSettingsSwitch(body, "Restore open tabs", "restore_tabs", true)
                addSettingsSwitch(body, "Show home shortcuts", "show_home_shortcuts", true)
                addSettingsSwitch(body, "Pull down to reload", "pull_to_reload", true)
                addSettingsSwitch(body, "Desktop site by default", "desktop_default", false)
            }
            "privacy" -> {
                addSettingsSwitch(body, "Enhanced Tracking Protection", "privacy_etp", true) { applyPrivacy() }
                addSettingsSwitch(body, "Block tracking scripts", "privacy_scripts", true) { applyPrivacy() }
                addSettingsSwitch(body, "Block social media trackers", "privacy_social", true) { applyPrivacy() }
                addSettingsSwitch(body, "Block fingerprinting", "privacy_fingerprint", true) { applyPrivacy() }
                addSettingsSwitch(body, "Use secure DNS (DoH)", "privacy_doh", false) { applyPrivacy() }
                addSettingsSwitch(body, "HTTPS-Only Mode", "privacy_https", false) { applyPrivacy() }
                body.addView(TextView(this).apply {
                    text = "Reload open pages after changing protection."
                    textSize = 12f; setTextColor(mutedColor)
                    setPadding(0, dp(8), 0, 0)
                })
            }
            "appearance" -> {
                val accents = listOf(
                    "Red" to "#FF1841",
                    "Purple" to "#7545FF",
                    "Blue" to "#009EEB",
                    "Green" to "#00B95C",
                    "Orange" to "#FF8700",
                    "Pink" to "#FF5C87"
                )
                val row = LinearLayout(this).apply { setPadding(0, dp(8), 0, dp(16)) }
                accents.forEach { (name, hex) ->
                    val swatch = View(this).apply {
                        background = rounded(Color.parseColor(hex), 22)
                        contentDescription = name
                        setOnClickListener {
                            preferences.edit().putString("accent", hex).apply()
                            applyTheme()
                        }
                    }
                    row.addView(swatch, LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(10) })
                }
                body.addView(row)
                addSettingsSwitch(body, "Show tab count", "show_tab_count", true) { updateTabCounter() }
                body.addView(Button(this).apply {
                    text = "Choose home wallpaper"
                    setOnClickListener { wallpaperPicker.launch(arrayOf("image/*")) }
                })
                body.addView(Button(this).apply {
                    val isDark = preferences.getString("theme", "dark") != "light"
                    text = if (isDark) "Switch to Light theme" else "Switch to Dark theme"
                    setOnClickListener {
                        preferences.edit().putString("theme", if (isDark) "light" else "dark").apply()
                        applyTheme()
                        dlg.dismiss()
                        openSettings("appearance")
                    }
                })
            }
            "search" -> {
                val current = preferences.getString("search_engine", "Google")
                searchEngines.keys.forEach { name ->
                    body.addView(Button(this).apply {
                        text = if (name == current) "● $name" else name
                        setTextColor(inkColor)
                        background = rounded(panelColor, 12)
                        setOnClickListener {
                            preferences.edit().putString("search_engine", name).apply()
                            updateEngineSelector()
                            dlg.dismiss()
                            openSettings("search")
                        }
                    }, LinearLayout.LayoutParams(MATCH, dp(48)).apply { bottomMargin = dp(8) })
                }
            }
            "addons" -> {
                adBlocker.onChanged = {
                    dlg.dismiss()
                    openSettings("addons")
                }
                adBlocker.addons.forEach { addon ->
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        background = rounded(panelColor, 14)
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                    }
                    card.addView(TextView(this).apply {
                        text = addon.name; textSize = 15f; setTextColor(inkColor)
                        setTypeface(typeface, Typeface.BOLD)
                    })
                    card.addView(TextView(this).apply {
                        text = "${addon.description}\n${adBlocker.state(addon)}"
                        textSize = 12f; setTextColor(mutedColor)
                    })
                    val btns = LinearLayout(this)
                    if (!addon.installed) {
                        btns.addView(Button(this).apply {
                            text = "Add"; setOnClickListener { adBlocker.install(addon) }
                        })
                    } else {
                        btns.addView(Button(this).apply {
                            text = if (addon.enabled) "Disable" else "Enable"
                            setOnClickListener { adBlocker.toggle(addon) }
                        })
                        btns.addView(Button(this).apply {
                            text = "Settings"; setOnClickListener { adBlocker.open(addon) }
                        })
                    }
                    card.addView(btns)
                    body.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
                }
                body.addView(Button(this).apply {
                    text = "Install from Mozilla Add-ons"
                    setOnClickListener { showExtensionDownload() }
                })
            }
            "about" -> {
                body.addView(TextView(this).apply {
                    text = "Ravenous\nVersion 1.0\n\nBrowse without limits.\n\nPowered by Mozilla GeckoView. Ad blocking by uBlock Origin."
                    textSize = 15f; setTextColor(inkColor)
                    setPadding(0, dp(16), 0, 0)
                })
            }
        }

        dlg.setContentView(root)
        dlg.show()
    }

    private fun addSettingsSwitch(
        parent: LinearLayout,
        label: String,
        key: String,
        default: Boolean,
        onChange: (() -> Unit)? = null
    ) {
        val toggle = Switch(this).apply {
            text = label
            textSize = 15f
            setTextColor(inkColor)
            isChecked = preferences.getBoolean(key, default)
            SlimToggleStyle.apply(this, isLightTheme, accentColor)
            setOnCheckedChangeListener { _, checked ->
                preferences.edit().putBoolean(key, checked).apply()
                onChange?.invoke()
            }
        }
        parent.addView(toggle, LinearLayout.LayoutParams(MATCH, dp(52)))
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
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = "Downloads"; textSize = 22f; setTextColor(inkColor)
            setTypeface(typeface, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(Button(this).apply {
            text = "✕"; setTextColor(inkColor); background = null
            setOnClickListener { dlg.dismiss() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        root.addView(header)

        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply { addView(rows) }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        fun render() {
            downloadWorker.execute {
                val items = downloads.list()
                downloadHandler.post {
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
                            background = rounded(panelColor, 14)
                            setPadding(dp(12), dp(10), dp(12), dp(10))
                            setOnClickListener {
                                if (item.status == DownloadManager.STATUS_SUCCESSFUL) {
                                    runCatching { startActivity(downloads.openIntent(item.id)) }
                                        .onFailure { toast(it.message ?: "Cannot open file") }
                                }
                            }
                        }
                        card.addView(TextView(this).apply {
                            text = item.title; textSize = 15f; setTextColor(inkColor)
                            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                        })
                        val sizeText = if (item.total > 0) {
                            "${Formatter.formatShortFileSize(this, item.bytes)} / ${Formatter.formatShortFileSize(this, item.total)}"
                        } else Formatter.formatShortFileSize(this, item.bytes)
                        card.addView(TextView(this).apply {
                            text = sizeText; textSize = 12f; setTextColor(mutedColor)
                        })
                        rows.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
                    }
                }
            }
        }
        render()
        dlg.setContentView(root)
        dlg.show()
    }

    private fun showTabs() {
        val dlg = Dialog(this, if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_NoActionBar else R.style.Theme_Ravenous_BraveDark)
        tabsDialog = dlg
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surfaceColor)
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = "Tabs (${openTabs.size})"; textSize = 22f; setTextColor(inkColor)
            setTypeface(typeface, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        header.addView(Button(this).apply {
            text = "+ New"; setTextColor(inkColor); background = null
            setOnClickListener {
                openTabs.add(createTab(currentTab.privateMode))
                selectTab(openTabs.lastIndex)
                dlg.dismiss()
            }
        })
        root.addView(header)

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        openTabs.forEachIndexed { idx, tab ->
            val card = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(if (idx == activeTabIndex) accentColor else panelColor, 14)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener {
                    selectTab(idx)
                    dlg.dismiss()
                }
            }
            card.addView(TextView(this).apply {
                text = if (tab.privateMode) "Private · ${tab.title}" else tab.title
                setTextColor(if (idx == activeTabIndex) Color.WHITE else inkColor)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            card.addView(Button(this).apply {
                text = "✕"; setTextColor(inkColor); background = null
                setOnClickListener {
                    if (openTabs.size == 1) {
                        showHome(true)
                    } else {
                        val removed = openTabs.removeAt(idx)
                        removed.session.close()
                        if (activeTabIndex >= openTabs.size) activeTabIndex = openTabs.lastIndex
                        selectTab(activeTabIndex)
                    }
                    dlg.dismiss()
                }
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            list.addView(card, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
        }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        dlg.setContentView(root)
        dlg.show()
    }

    private fun showBookmarks() = showSavedPages("Bookmarks", "home_bookmarks")

    private fun showSavedPages(title: String, prefKey: String) {
        val raw = preferences.getString(prefKey, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
        val labels = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            o.optString("title", o.optString("url"))
        }.toTypedArray()
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(title)
            .apply {
                if (labels.isEmpty()) setMessage("No $title yet.")
                else setItems(labels) { _, idx ->
                    val url = arr.getJSONObject(idx).optString("url")
                    if (url.isNotBlank()) loadInput(url)
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun toggleBookmark() {
        val url = currentTab.url
        if (url.isBlank() || currentTab.atHome) return
        val arr = runCatching { JSONArray(preferences.getString("home_bookmarks", "[]")) }.getOrElse { JSONArray() }
        arr.put(JSONObject().put("title", currentTab.title).put("url", url))
        preferences.edit().putString("home_bookmarks", arr.toString()).apply()
        toast("Saved to bookmarks")
        updateBookmarkButton()
    }

    private fun recordHistory(title: String, url: String) {
        val arr = runCatching { JSONArray(preferences.getString("browser_history", "[]")) }.getOrElse { JSONArray() }
        arr.put(JSONObject().put("title", title).put("url", url).put("time", System.currentTimeMillis()))
        preferences.edit().putString("browser_history", arr.toString()).apply()
    }

    private fun showEngineSelector(anchor: View) {
        val names = searchEngines.keys.toTypedArray()
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Search engine")
            .setItems(names) { _, idx ->
                preferences.edit().putString("home_search_engine", names[idx]).apply()
                updateEngineSelector()
            }
            .show()
    }

    private fun showExtensionDownload() {
        val input = EditText(this).apply { hint = "addons.mozilla.org link or slug" }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Install add-on")
            .setView(input)
            .setPositiveButton("Install") { _, _ ->
                adBlocker.downloadFromCatalog(input.text.toString())?.let { toast(it) }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openExtensionPopup(): GeckoSession? {
        extensionSession?.close()
        val session = GeckoSession().also { it.open(engine) }
        extensionSession = session
        val view = GeckoView(this).apply { setSession(session) }
        extensionDialog = Dialog(this, dialogTheme()).apply {
            setContentView(view)
            setOnDismissListener {
                view.releaseSession()
                session.close()
                extensionSession = null
            }
            show()
        }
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
        val sec = currentTab.security
        val msg = if (sec?.isSecure == true) "Secure connection (HTTPS)" else "Connection is not encrypted"
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(currentTab.url.ifBlank { "Ravenous" })
            .setMessage(msg)
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showLinkContextMenu(url: String, title: String, src: String, isImage: Boolean) {
        val actions = mutableListOf("Open link", "Open in new tab", "Copy link", "Share link", "Download link")
        if (isImage) actions.add("Download image")
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(title.ifBlank { url })
            .setItems(actions.toTypedArray()) { _, idx ->
                when (actions[idx]) {
                    "Open link" -> loadInput(url)
                    "Open in new tab" -> {
                        val t = createTab(currentTab.privateMode)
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
                        downloadWorker.execute {
                            runCatching { downloads.enqueue(if (isImage && src.isNotBlank()) src else url) }
                        }
                    }
                }
            }
            .show()
    }

    private fun shareUrl(url: String, title: String) {
        if (url.isBlank()) return
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, title)
                    .putExtra(Intent.EXTRA_TEXT, url),
                "Share"
            )
        )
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
        browserRoot.setBackgroundColor(surfaceColor)
        pageBar.setBackgroundColor(surfaceColor)
        bottomDock.setBackgroundColor(surfaceColor)
        bottomToolbar.setBackgroundColor(surfaceColor)
        address.setTextColor(inkColor)
        address.setHintTextColor(mutedColor)
        back.setTextColor(inkColor)
        forward.setTextColor(inkColor)
        tabCounter.setTextColor(inkColor)
        addressTabCounter.setTextColor(inkColor)
        bookmarkButton.imageTintList = ColorStateList.valueOf(inkColor)
        pageSpinner.progressTintList = ColorStateList.valueOf(accentColor)
        WindowCompat.getInsetsController(window, browserRoot).apply {
            isAppearanceLightStatusBars = isLightTheme
            isAppearanceLightNavigationBars = isLightTheme
        }
    }

    private fun updateButtons() {
        back.alpha = if (currentTab.canBack || !currentTab.atHome) 1f else 0.35f
        forward.alpha = if (currentTab.canForward) 1f else 0.35f
    }

    private fun updateBookmarkButton() {
        bookmarkButton.setImageResource(R.drawable.toolbar_bookmark)
    }

    private fun updateTabCounter() {
        val visible = preferences.getBoolean("show_tab_count", true)
        tabCounter.text = openTabs.size.toString()
        addressTabCounter.text = openTabs.size.toString()
        tabCounter.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun updateEngineSelector() {
        val name = preferences.getString("home_search_engine", "Google") ?: "Google"
        engineSelector.text = "$name ▾"
    }

    private fun updateLoadingIndicator() {
        pageSpinner.visibility = if (currentTab.loading) View.VISIBLE else View.GONE
    }

    private fun updateSiteControls() {
        siteInfoButton.alpha = if (currentTab.atHome) 0.5f else 1f
    }

    private fun updateBrowserControlsVisibility() {
        val editing = editingAddress
        qrButton.visibility = if (editing) View.GONE else View.VISIBLE
        addressTabCounter.visibility = if (editing) View.GONE else View.VISIBLE
    }

    private fun updateAddressSuggestions() {
        addressSuggestions.visibility = View.GONE
    }

    private fun updateFullscreenUi() {
        val fs = currentTab.mediaFullscreen || currentTab.pageFullscreen
        pageBar.visibility = if (fs) View.GONE else View.VISIBLE
        bottomDock.visibility = if (fs) View.GONE else View.VISIBLE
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
        val target = if (hide) bottomToolbar.height.toFloat() else 0f
        toolbarAnimator = ValueAnimator.ofFloat(bottomToolbar.translationY, target).apply {
            duration = 180L
            addUpdateListener { bottomToolbar.translationY = it.animatedValue as Float }
            start()
        }
    }

    private fun hideBookmarkNotice() {
        bookmarkNotice?.visibility = View.GONE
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
                background = rounded(Color.argb(200, 32, 32, 42), 16)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
            }
        } else {
            TextView(this).apply {
                text = label.take(1).uppercase()
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = rounded(accentColor, 16)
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

    private fun toolbarIcon(res: Int, desc: String, onClick: () -> Unit): View = ImageButton(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(inkColor)
        background = null
        contentDescription = desc
        setPadding(dp(6), dp(6), dp(6), dp(6))
        setOnClickListener { onClick() }
    }

    private fun dialogTheme(): Int =
        if (isLightTheme) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
        else R.style.Theme_Ravenous_BraveDark_Dialog

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun matchParent() = FrameLayout.LayoutParams(MATCH, MATCH)

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private var runtime: GeckoRuntime? = null
    }
}
