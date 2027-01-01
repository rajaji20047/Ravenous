package com.ravenous.browser

import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.libtorrent4j.AddTorrentParams
import java.io.File
import java.util.Locale

class TorrentPanel(
    private val activity: ComponentActivity,
    private val light: Boolean,
    private val accent: Int,
    private val chooseFile: () -> Unit
) {
    private data class Row(
        val title: TextView,
        val details: TextView,
        val progress: ProgressBar,
        val actions: LinearLayout,
        var state: String = ""
    )

    private val engine = TorrentEngine.get(activity)
    private val handler = Handler(Looper.getMainLooper())
    private val density = activity.resources.displayMetrics.density
    private val ink = GlassUi.ink(light)
    private val muted = GlassUi.muted(light)
    private val surface = GlassUi.surface(light, privateMode = false)
    private val card = GlassUi.panelFill(light, privateMode = false)
    private val dialog = ComponentDialog(
        activity,
        if (light) android.R.style.Theme_DeviceDefault_Light_NoActionBar else R.style.Theme_Ravenous_BraveDark
    )
    private val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private val holders = LinkedHashMap<String, Row>()
    private var ids: List<String> = emptyList()

    fun show(): ComponentDialog {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surface)
            setPadding(dp(16), dp(8), dp(16), 0)
        }

        val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(
                text("Torrents", 23f).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setTypeface(typeface, Typeface.BOLD)
                },
                LinearLayout.LayoutParams(0, dp(56), 1f)
            )
            addView(
                button("✕") { dialog.dismiss() }.apply {
                    contentDescription = "Close torrents"
                    background = GlassUi.glassIconCircle(density, light, privateMode = false)
                },
                LinearLayout.LayoutParams(dp(44), dp(44))
            )
        }
        root.addView(header)

        val magnetInput = EditText(activity).apply {
            hint = "Paste magnet link"
            textSize = 14f
            setTextColor(ink)
            setHintTextColor(muted)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(14), 0, dp(14), 0)
            background = GlassUi.glassPill(density, light, privateMode = false, radiusDp = 22)
        }
        val magnetRow = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(magnetInput, LinearLayout.LayoutParams(0, dp(44), 1f))
            addView(
                button("＋") {
                    val value = magnetInput.text.toString().trim()
                    val parsed = runCatching {
                        require(value.startsWith("magnet:?", ignoreCase = true))
                        AddTorrentParams.parseMagnetUri(value)
                    }
                    parsed.onSuccess {
                        command("magnet", value = value)
                        magnetInput.setText("")
                    }.onFailure {
                        message("Paste a valid magnet link first.")
                    }
                }.apply {
                    contentDescription = "Add magnet"
                },
                LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(8) }
            )
        }
        root.addView(magnetRow)

        val toolRow = LinearLayout(activity).apply {
            val settingsBtn = button("Torrent settings") { showNetworkSettings() }.apply {
                val icon = activity.getDrawable(R.drawable.settings_general)?.mutate()?.apply {
                    setTint(ink)
                    setBounds(0, 0, dp(18), dp(18))
                }
                setCompoundDrawables(icon, null, null, null)
                compoundDrawablePadding = dp(6)
            }
            addView(
                settingsBtn,
                LinearLayout.LayoutParams(0, dp(40), 1f).apply { rightMargin = dp(8) }
            )
            addView(
                button("＋ Torrent file", chooseFile),
                LinearLayout.LayoutParams(0, dp(40), 1f)
            )
        }
        root.addView(
            toolRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)).apply {
                topMargin = dp(10)
                bottomMargin = dp(16)
            }
        )

        val scroll = ScrollView(activity).apply {
            isFillViewport = true
            addView(rows)
        }
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        val footer = text(
            "Files saved in ${TorrentStorage.root().absolutePath}\nTransfers continue when you leave this screen.",
            12f,
            muted
        ).apply {
            setPadding(0, dp(12), 0, dp(12))
        }
        root.addView(footer)

        render()
        dialog.setContentView(root)
        dialog.setOnDismissListener { handler.removeCallbacksAndMessages(null) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(dp(16) + bars.left, dp(8) + bars.top, dp(16) + bars.right, bars.bottom + dp(4))
            insets
        }

        dialog.window?.let { window ->
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            window.setWindowAnimations(R.style.TransferPanelAnimation)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.setBackgroundDrawable(ColorDrawable(surface))
            GlassUi.applyWindowBlur(window, GlassUi.WINDOW_BLUR_RADIUS)
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isStatusBarContrastEnforced = false
                window.isNavigationBarContrastEnforced = false
            }
            WindowCompat.getInsetsController(window, root).apply {
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
        }

        ViewCompat.getRootWindowInsets(activity.window.decorView)?.let {
            ViewCompat.dispatchApplyWindowInsets(root, it)
        }
        dialog.show()
        ViewCompat.requestApplyInsets(root)

        val refresh = object : Runnable {
            override fun run() {
                render()
                handler.postDelayed(this, 800L)
            }
        }
        handler.post(refresh)
        if (engine.items.isNotEmpty() && TorrentStorage.hasAccess(activity)) {
            command("storage")
        }
        return dialog
    }

    private fun render() {
        val current = engine.items
        val nextIds = current.map { it.id }
        if (nextIds != ids || rows.childCount == 0) {
            rows.removeAllViews()
            holders.clear()
            ids = nextIds
            if (current.isEmpty() && engine.ready) {
                rows.addView(
                    text(
                        "No torrents yet\nAdd a magnet link or choose a .torrent file.",
                        15f,
                        muted
                    ).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(64), 0, dp(64))
                    }
                )
            }
            for (item in current) {
                val container = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    background = GlassUi.glassCard(density, light, privateMode = false, radiusDp = 18)
                    setPadding(dp(14), dp(13), dp(14), dp(10))
                }
                val titleView = text(item.name, 15f).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setTypeface(typeface, Typeface.BOLD)
                }
                val detailsView = text("", 12f, muted).apply { maxLines = 2 }
                val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progressTintList = ColorStateList.valueOf(accent)
                    progressBackgroundTintList = ColorStateList.valueOf(
                        if (light) Color.LTGRAY else Color.rgb(58, 58, 66)
                    )
                }
                val actionsView = LinearLayout(activity).apply {
                    gravity = Gravity.END
                }
                container.addView(titleView)
                container.addView(
                    detailsView,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(5)
                        bottomMargin = dp(7)
                    }
                )
                container.addView(
                    progressBar,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4))
                )
                container.addView(
                    actionsView,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)).apply {
                        topMargin = dp(6)
                    }
                )
                rows.addView(
                    container,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(10)
                    }
                )
                holders[item.id] = Row(titleView, detailsView, progressBar, actionsView)
            }
        }

        for (item in current) {
            val row = holders[item.id] ?: continue
            row.title.text = item.name
            val base = if (item.total > 0L) {
                "${size(item.done)} / ${size(item.total)} · ${item.percent}%"
            } else {
                "Waiting for torrent information"
            }
            row.details.text = if (item.error.isNotBlank()) {
                "Error · ${item.error}"
            } else {
                val stats = if (item.active) " · ${size(item.rate.toLong())}/s · ${item.peers} peers" else ""
                "$base\n${item.state}$stats"
            }
            row.progress.isIndeterminate = item.state == "Getting metadata"
            row.progress.progress = item.percent

            val actionKey = if (item.active) "active" else item.state
            if (row.state != actionKey) {
                row.state = actionKey
                row.actions.removeAllViews()
                row.actions.addView(
                    ImageButton(activity).apply {
                        setImageResource(R.drawable.torrent_folder)
                        imageTintList = ColorStateList.valueOf(ink)
                        background = background(card, 10)
                        setPadding(dp(8), dp(8), dp(8), dp(8))
                        contentDescription = "Open containing folder"
                        setOnClickListener {
                            engine.items.firstOrNull { it.id == item.id }?.let { openFolder(it) }
                        }
                    },
                    LinearLayout.LayoutParams(dp(40), dp(40))
                )
                row.actions.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f))
                if (item.state == "Complete") {
                    row.actions.addView(
                        button("Open") { openFiles(item.id) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { rightMargin = dp(8) }
                    )
                } else {
                    val label = if (item.active) "Pause" else "Resume"
                    row.actions.addView(
                        button(label) {
                            command(if (item.active) "pause" else "resume", item.id)
                        },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { rightMargin = dp(8) }
                    )
                    if (item.state != "Stopped") {
                        row.actions.addView(
                            button("Stop") { command("stop", item.id) },
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply { rightMargin = dp(8) }
                        )
                    }
                }
                row.actions.addView(
                    button("Delete") {
                        val check = CheckBox(activity).apply {
                            text = "Also delete downloaded files"
                            setTextColor(ink)
                            setPadding(dp(16), 0, dp(16), 0)
                        }
                        val dlg = alert()
                            .setTitle("Remove torrent?")
                            .setMessage(item.name)
                            .setView(check)
                            .setPositiveButton("Delete") { _, _ ->
                                command("delete", item.id, if (check.isChecked) "files" else "keep")
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                        dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(accent)
                        dlg.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(muted)
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36))
                )
            }
        }
    }

    private fun openFiles(id: String) {
        val list = engine.files(id)
        if (list.isEmpty()) {
            message("No downloaded files found.")
            return
        }
        if (list.size == 1) {
            open(list[0])
            return
        }
        alert()
            .setTitle("Downloaded files")
            .setItems(list.map { it.name }.toTypedArray()) { _, idx -> open(list[idx]) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun openFolder(item: TorrentEngine.Item) {
        runCatching {
            val root = File(item.directory).canonicalFile
            if (!root.isDirectory) {
                message("Torrent folder is no longer available.")
                return
            }
            var currentDir = root
            val pathView = text("", 12f, muted).apply {
                setPadding(dp(20), dp(12), dp(20), dp(8))
            }
            val listView = ListView(activity)
            val content = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(pathView)
                addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(280)))
            }

            fun renderFolder() {
                pathView.text = currentDir.absolutePath
                val entries = currentDir.listFiles()
                    ?.filter { !it.name.endsWith(".parts") && it.canonicalPath.startsWith(root.path + File.separator) }
                    ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase(Locale.ROOT) })
                if (entries == null) {
                    message("Could not read this folder.")
                    return
                }
                val hasParent = currentDir != root
                val labels = buildList {
                    if (hasParent) add("↑ Parent folder")
                    entries.forEach { f -> add(if (f.isDirectory) "▸ ${f.name}/" else f.name) }
                    if (isEmpty()) add("No downloaded files yet")
                }
                listView.adapter = object : ArrayAdapter<String>(
                    activity,
                    android.R.layout.simple_list_item_1,
                    labels
                ) {
                    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                        super.getView(position, convertView, parent).apply {
                            (this as? TextView)?.setTextColor(ink)
                        }
                }
                listView.setOnItemClickListener { _, _, position, _ ->
                    if (hasParent && position == 0) {
                        currentDir = currentDir.parentFile ?: root
                        renderFolder()
                        return@setOnItemClickListener
                    }
                    val target = entries.getOrNull(position - if (hasParent) 1 else 0) ?: return@setOnItemClickListener
                    if (target.isDirectory) {
                        currentDir = target.canonicalFile
                        renderFolder()
                    } else {
                        open(target)
                    }
                }
            }

            val dlg = alert()
                .setTitle("Containing folder")
                .setView(content)
                .setNegativeButton("Close", null)
                .create()
            renderFolder()
            dlg.show()
        }.onFailure {
            message("Could not open the torrent folder.")
        }
    }

    private fun open(file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.downloadfiles", file)
            val mime = MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT))
                ?: "application/octet-stream"
            activity.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        }.onFailure {
            message("No app is available to open this file.")
        }
    }

    private fun showNetworkSettings() {
        val prefs = TorrentNetworkPolicy.preferences(activity)
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val summary = text("", 12f, muted)

        fun updateSummary() {
            val wifi = prefs.getBoolean(TorrentNetworkPolicy.WIFI, true)
            val mobile = prefs.getBoolean(TorrentNetworkPolicy.MOBILE, true)
            summary.text = when {
                wifi && mobile -> "Torrents can use Wi-Fi and mobile data."
                wifi -> "Torrents can use Wi-Fi only."
                mobile -> "Torrents can use mobile data only."
                else -> "Torrents pause until a network is allowed."
            }
        }

        fun addSwitch(label: String, key: String) {
            val toggle = Switch(activity).apply {
                text = label
                textSize = 15f
                setTextColor(ink)
                setPadding(0, dp(12), 0, dp(12))
                isChecked = prefs.getBoolean(key, true)
                SlimToggleStyle.apply(this, !light, accent)
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean(key, checked).apply()
                    updateSummary()
                    command("network")
                }
            }
            content.addView(toggle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        }

        addSwitch("Allow over Wi-Fi", TorrentNetworkPolicy.WIFI)
        addSwitch("Allow over mobile data", TorrentNetworkPolicy.MOBILE)
        updateSummary()
        content.addView(summary)

        val dlg = alert()
            .setTitle("Torrent settings")
            .setView(content)
            .setNegativeButton("Done", null)
            .create()
        dlg.show()
        dlg.window?.let { window ->
            window.setGravity(Gravity.BOTTOM)
            window.setBackgroundDrawable(GlassUi.glassSheet(density, light, privateMode = false, radiusDp = 24))
            GlassUi.applyWindowBlur(window, GlassUi.WINDOW_BLUR_RADIUS)
        }
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(accent)
        dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(accent)
    }

    private fun command(action: String, id: String = "", value: String = "") {
        runCatching { TorrentService.command(activity, action, id, value) }
            .onFailure { message(it.message ?: "Could not start transfer") }
    }

    private fun alert(): AlertDialog.Builder = AlertDialog.Builder(
        activity,
        if (light) android.R.style.Theme_DeviceDefault_Light_Dialog_Alert else R.style.Theme_Ravenous_BraveDark_Dialog
    )

    private fun background(color: Int, radiusDp: Int = 16): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun button(label: String, onClick: () -> Unit): Button = Button(activity).apply {
        text = label
        textSize = 13f
        isAllCaps = false
        setTextColor(ink)
        stateListAnimator = null
        includeFontPadding = false
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(12), 0, dp(12), 0)
        background = GlassUi.glassPill(density, light, privateMode = false, radiusDp = 14)
        setOnClickListener { onClick() }
        contentDescription = label
    }

    private fun text(value: String, sizeSp: Float = 14f, color: Int = ink): TextView = TextView(activity).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
    }

    private fun message(value: String) {
        Toast.makeText(activity, value, Toast.LENGTH_LONG).show()
    }

    private fun size(bytes: Long): String = Formatter.formatShortFileSize(activity, bytes)

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).toInt()
}
