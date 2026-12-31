package com.ravenous.browser

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TcpEndpoint
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.Vectors
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.FileErrorAlert
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.alerts.SaveResumeDataFailedAlert
import org.libtorrent4j.alerts.TorrentAlert
import org.libtorrent4j.swig.add_torrent_params
import org.libtorrent4j.swig.error_code
import org.libtorrent4j.swig.libtorrent
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TorrentEngine private constructor(context: Context) {
    data class Item(
        val id: String,
        val hash: String,
        val name: String,
        val state: String,
        val done: Long,
        val total: Long,
        val rate: Int,
        val peers: Int,
        val error: String = "",
        val directory: String = "",
        val magnet: String = ""
    ) {
        val active: Boolean
            get() = state == TorrentNetworkPolicy.WAITING ||
                state == "Downloading" ||
                state == "Finding peers" ||
                state == "Checking" ||
                state == "Getting metadata"

        val percent: Int
            get() = if (total > 0L) ((done * 100L) / total).coerceIn(0L, 100L).toInt() else 0
    }

    private val app: Context = context.applicationContext
    private val metadata: File = File(app.filesDir, "torrents").apply { mkdirs() }
    private val journal = AtomicFile(File(metadata, "queue.json"))
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val session = SessionManager()
    private val records = LinkedHashMap<String, Item>()
    private val handles = LinkedHashMap<String, TorrentHandle>()

    private val discoveryOptions = intArrayOf(
        settings_pack.bool_types.enable_dht.swigValue(),
        settings_pack.bool_types.enable_lsd.swigValue(),
        settings_pack.bool_types.enable_upnp.swigValue(),
        settings_pack.bool_types.enable_natpmp.swigValue()
    )
    private var discoveryBeforePause = BooleanArray(0)
    private var networkAllowed: Boolean? = null
    private var ticks = 0

    @Volatile
    var items: List<Item> = emptyList()
        private set

    @Volatile
    var lastError: String = ""
        private set

    @Volatile
    var ready: Boolean = false
        private set

    private val migrations = AtomicInteger()
    val migrating: Boolean get() = migrations.get() > 0

    init {
        worker.execute {
            runCatching {
                val json = String(journal.readFully(), Charsets.UTF_8)
                val array = JSONArray(json)
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val id = obj.getString("id")
                    val rawState = obj.getString("state")
                    val state = if (rawState in listOf("Stopped", "Complete")) rawState else "Paused"
                    val dir = TorrentStorage.savedFolder(app, id, obj.optString("directory")).absolutePath
                    records[id] = Item(
                        id = id,
                        hash = obj.getString("hash"),
                        name = obj.getString("name"),
                        state = state,
                        done = obj.optLong("done"),
                        total = obj.optLong("total"),
                        rate = 0,
                        peers = 0,
                        directory = dir,
                        magnet = obj.optString("magnet")
                    )
                }
            }
            publish()
            ready = true
        }

        session.addListener(object : AlertListener {
            override fun types(): IntArray? = null

            override fun alert(alert: Alert<*>) {
                if (alert is FileErrorAlert || alert is SaveResumeDataFailedAlert) {
                    Log.w("TorrentDiagnostic", (alert as TorrentAlert<*>).message())
                }
                if (alert is SaveResumeDataAlert) {
                    val hash = alert.handle().infoHash().toHex()
                    val data = AddTorrentParams.writeResumeDataBuf(alert.params())
                    worker.execute {
                        val item = records.values.firstOrNull { it.hash == hash } ?: return@execute
                        writeAtomic(resumeFile(item.id), data)
                    }
                }
                if (alert is AddTorrentAlert && alert.error().value != 0) {
                    val hash = alert.params().infoHashes.best.toHex()
                    val msg = alert.error().message
                    worker.execute {
                        val item = records.values.firstOrNull { it.hash == hash } ?: return@execute
                        records[item.id] = item.copy(state = "Error", error = msg)
                        publish()
                    }
                }
            }
        })

        worker.scheduleWithFixedDelay(
            {
                runCatching { refresh() }.onFailure { err ->
                    lastError = err.message ?: ""
                }
            },
            1L,
            1L,
            TimeUnit.SECONDS
        )
    }

    fun addFile(bytes: ByteArray, callback: (String?) -> Unit = {}) {
        worker.execute {
            val result = runCatching {
                require(bytes.size <= 16 * 1024 * 1024) {
                    "Torrent file is too large (maximum 16 MB)."
                }
                val info = TorrentInfo(bytes)
                require(info.isValid) { "Choose a valid .torrent file." }
                add(info.infoHashes().best.toHex(), info.name(), "", bytes)
            }
            val err = result.exceptionOrNull()
            if (err == null) {
                callback(null)
            } else {
                lastError = err.message ?: "Invalid torrent file"
                callback(lastError)
            }
        }
    }

    fun addMagnet(value: String, callback: (String?) -> Unit = {}) {
        worker.execute {
            val result = runCatching {
                require(value.startsWith("magnet:?", ignoreCase = true)) {
                    "Enter a valid magnet link."
                }
                val trimmed = value.trim()
                val params = AddTorrentParams.parseMagnetUri(trimmed)
                val hashes = params.infoHashes
                require(hashes.hasV1() || hashes.hasV2()) {
                    "This magnet has no torrent hash."
                }
                val name = params.name.ifBlank { "Magnet download" }
                add(hashes.best.toHex(), name, trimmed, null)
            }
            val err = result.exceptionOrNull()
            if (err == null) {
                callback(null)
            } else {
                lastError = err.message ?: "Invalid magnet"
                callback(lastError)
            }
        }
    }

    fun resume(id: String) {
        worker.execute {
            runCatching {
                start(id)
                publish()
            }.onFailure { fail(id, it) }
        }
    }

    fun pause(id: String) {
        worker.execute { suspendItem(id, "Paused") }
    }

    fun pauseAll() {
        worker.execute {
            records.keys.toList().forEach { id -> suspendItem(id, "Paused") }
        }
    }

    fun stop(id: String) {
        worker.execute {
            suspendItem(id, "Stopped")
            worker.schedule(
                {
                    if (records[id]?.state == "Stopped") {
                        handles.remove(id)?.let { session.remove(it) }
                    }
                },
                2L,
                TimeUnit.SECONDS
            )
        }
    }

    fun delete(id: String, deleteFiles: Boolean) {
        worker.execute {
            val dir = folder(id)
            handles.remove(id)?.takeIf { it.isValid }?.let { handle ->
                handle.pause()
                if (deleteFiles) {
                    session.remove(handle, SessionHandle.DELETE_FILES)
                } else {
                    session.remove(handle)
                }
            }
            records.remove(id)
            torrentFile(id).delete()
            resumeFile(id).delete()
            publish()
            if (deleteFiles) {
                worker.schedule({ dir.deleteRecursively() }, 3L, TimeUnit.SECONDS)
            }
        }
    }

    fun refreshNetworkPolicy() {
        worker.execute {
            runCatching { refresh() }.onFailure { err ->
                lastError = err.message ?: ""
            }
        }
    }

    fun migrateDownloads(callback: (String?) -> Unit = {}) {
        migrations.incrementAndGet()
        worker.execute {
            try {
                val result = runCatching {
                    require(TorrentStorage.hasAccess(app)) {
                        "Allow file access to save torrents in Download/ravenous/torrents."
                    }
                    records.keys.toList().forEach { migrateFolder(it) }
                }
                val err = result.exceptionOrNull()
                if (err == null) {
                    callback(null)
                } else {
                    lastError = err.message ?: "Could not move torrent files"
                    callback(lastError)
                }
            } finally {
                migrations.decrementAndGet()
            }
        }
    }

    fun shutdownIfIdle() {
        worker.execute {
            if (records.values.any { it.active }) return@execute
            if (session.isRunning) {
                session.stop()
                handles.clear()
            }
        }
    }

    internal fun connectPeer(id: String, host: String, port: Int) {
        worker.execute {
            val pack = SettingsPack().setBoolean(
                settings_pack.bool_types.enable_outgoing_utp.swigValue(),
                false
            )
            session.applySettings(pack)
            val handle = handles[id]?.swig() ?: return@execute
            handle.connect_peer(TcpEndpoint(host, port).swig())
        }
    }

    fun files(id: String): List<File> {
        val dirPath = items.firstOrNull { it.id == id }?.directory
            ?: TorrentStorage.folder(id).absolutePath
        val root = File(dirPath).canonicalFile
        return root.walkTopDown()
            .onEnter { file ->
                file.canonicalPath.startsWith(root.path + File.separator) || file.canonicalFile == root
            }
            .filter { file ->
                file.isFile &&
                    !file.name.endsWith(".parts") &&
                    file.canonicalPath.startsWith(root.path + File.separator)
            }
            .toList()
    }

    private fun add(hash: String, name: String, magnet: String, torrentBytes: ByteArray?) {
        require(records.values.none { it.hash == hash }) {
            "This torrent is already in your list."
        }
        require(TorrentStorage.hasAccess(app)) {
            "Allow file access to save torrents in Download/ravenous/torrents."
        }
        val id = UUID.randomUUID().toString()
        val dir = folder(id)
        require(dir.mkdirs() || dir.isDirectory) {
            "Could not create the torrent download folder."
        }
        if (torrentBytes != null) {
            writeAtomic(torrentFile(id), torrentBytes)
        }
        records[id] = Item(
            id = id,
            hash = hash,
            name = name,
            state = "Getting metadata",
            done = 0L,
            total = 0L,
            rate = 0,
            peers = 0,
            directory = dir.absolutePath,
            magnet = magnet
        )
        start(id)
        publish()
    }

    private fun start(id: String) {
        require(TorrentStorage.hasAccess(app)) {
            "Allow file access to save torrents in Download/ravenous/torrents."
        }
        migrateFolder(id)
        val item = records[id] ?: return
        if (!session.isRunning) {
            val params = SessionParams(SettingsPack().connectionsLimit(120))
            params.setPosixDiskIO()
            session.start(params)
            networkAllowed = null
        }
        applyNetworkPolicy()

        val existing = handles[id]?.takeIf { it.isValid }
        if (existing != null) {
            existing.unsetFlags(TorrentFlags.AUTO_MANAGED)
            existing.resume()
        } else {
            var params = runCatching {
                val ec = error_code()
                val raw = libtorrent.read_resume_data_ex(
                    Vectors.bytes2byte_vector(resumeFile(id).readBytes()),
                    ec
                )
                require(ec.value() == 0)
                AddTorrentParams(raw)
            }.getOrNull()

            if (item.magnet.isEmpty()) {
                params = fileParams(torrentFile(id), params)
            } else if (params == null) {
                params = AddTorrentParams.parseMagnetUri(item.magnet)
            }

            if (item.magnet.isNotEmpty() && torrentFile(id).exists()) {
                params.setTorrentInfo(TorrentInfo(torrentFile(id)))
            }

            params.setSavePath(folder(id).absolutePath)
            params.setFlags(
                params.flags
                    .and_(TorrentFlags.AUTO_MANAGED.inv())
                    .and_(TorrentFlags.PAUSED.inv())
            )
            session.swig().async_add_torrent(params.swig())
        }

        val nextState = if (networkAllowed == false) TorrentNetworkPolicy.WAITING else "Getting metadata"
        records[id] = item.copy(state = nextState, error = "")
    }

    private fun suspendItem(id: String, nextState: String) {
        val item = records[id] ?: return
        if (item.state == "Complete") return
        handles[id]?.takeIf { it.isValid }?.let { handle ->
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.pause()
            checkpoint(handle)
        }
        records[id] = item.copy(state = nextState)
        publish()
    }

    private fun applyNetworkPolicy() {
        if (!session.isRunning) return
        val allowed = TorrentNetworkPolicy.isAllowed(app)
        if (networkAllowed == allowed) return
        networkAllowed = allowed
        if (!allowed) {
            val current = session.settings()
            discoveryBeforePause = BooleanArray(discoveryOptions.size) { i ->
                current.getBoolean(discoveryOptions[i])
            }
            session.pause()
            val pack = SettingsPack()
            for (opt in discoveryOptions) {
                pack.setBoolean(opt, false)
            }
            session.applySettings(pack)
        } else {
            if (discoveryBeforePause.size == discoveryOptions.size) {
                val pack = SettingsPack()
                discoveryOptions.forEachIndexed { idx, opt ->
                    pack.setBoolean(opt, discoveryBeforePause[idx])
                }
                session.applySettings(pack)
                discoveryBeforePause = BooleanArray(0)
            }
            session.resume()
        }
    }

    private fun refresh() {
        if (!session.isRunning) return
        applyNetworkPolicy()
        for (item in records.values.toList()) {
            var handle = handles[item.id]?.takeIf { it.isValid }
            if (handle == null && item.hash.length == 40) {
                handle = runCatching { session.find(Sha1Hash.parseHex(item.hash)) }
                    .getOrNull()
                    ?.takeIf { it.isValid }
                if (handle != null) {
                    handles[item.id] = handle
                }
            }
            handle ?: continue

            if (!item.active) {
                if (item.state in listOf("Paused", "Stopped", "Complete", "Error")) {
                    handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
                    handle.pause()
                }
                continue
            }

            val status = handle.status(true)
            val ec = status.errorCode()
            val nextState = when {
                ec.value != 0 -> "Error"
                status.isFinished -> "Complete"
                networkAllowed == false -> TorrentNetworkPolicy.WAITING
                !status.hasMetadata() -> "Getting metadata"
                status.state().name.contains("CHECKING") -> "Checking"
                status.downloadPayloadRate() == 0 -> "Finding peers"
                else -> "Downloading"
            }

            val updated = item.copy(
                name = status.name().ifBlank { item.name },
                state = nextState,
                done = status.totalWantedDone(),
                total = status.totalWanted(),
                rate = if (networkAllowed == false) 0 else status.downloadPayloadRate(),
                peers = status.numPeers(),
                error = if (ec.value == 0) "" else ec.message
            )
            records[item.id] = updated

            if (nextState in listOf("Complete", "Error")) {
                handle.pause()
                checkpoint(handle)
            } else if (ticks % 15 == 0) {
                checkpoint(handle)
            }
        }
        ticks++
        publish()
    }

    private fun migrateFolder(id: String) {
        val item = records[id] ?: return
        val destination = TorrentStorage.folder(id)
        val source = File(item.directory)
        if (source.canonicalFile == destination.canonicalFile) return
        require(TorrentStorage.hasAccess(app)) {
            "Allow file access to save torrents in Download/ravenous/torrents."
        }
        require(handles[id]?.isValid != true) {
            "Pause and restart the browser before moving an active torrent."
        }
        val shouldDeleteSource = TorrentStorage.moveDirectory(source, destination)
        try {
            records[id] = item.copy(directory = destination.absolutePath)
            publish()
            if (shouldDeleteSource) source.deleteRecursively()
        } catch (t: Throwable) {
            records[id] = item
            throw t
        }
    }

    private fun checkpoint(handle: TorrentHandle): Result<Unit> = runCatching {
        handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT.or_(TorrentHandle.FLUSH_DISK_CACHE))
    }

    private fun fail(id: String, error: Throwable) {
        records[id]?.let { item ->
            records[id] = item.copy(
                state = "Error",
                error = error.message ?: "Could not start torrent"
            )
        }
        publish()
    }

    private fun publish() {
        items = records.values.toList().reversed()
        val array = JSONArray()
        for (item in records.values) {
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("hash", item.hash)
                    .put("name", item.name)
                    .put("state", item.state)
                    .put("done", item.done)
                    .put("total", item.total)
                    .put("magnet", item.magnet)
                    .put("directory", item.directory)
            )
        }
        writeAtomic(journal.baseFile, array.toString().toByteArray(Charsets.UTF_8))
    }

    private fun folder(id: String): File =
        records[id]?.let { File(it.directory) } ?: TorrentStorage.folder(id)

    private fun torrentFile(id: String): File = File(metadata, "$id.torrent")
    private fun resumeFile(id: String): File = File(metadata, "$id.resume")

    private fun writeAtomic(file: File, bytes: ByteArray) {
        val atomic = AtomicFile(file)
        val out = atomic.startWrite()
        try {
            out.write(bytes)
            atomic.finishWrite(out)
        } catch (t: Throwable) {
            atomic.failWrite(out)
            throw t
        }
    }

    companion object {
        @Volatile
        private var instance: TorrentEngine? = null

        fun get(context: Context): TorrentEngine =
            instance ?: synchronized(this) {
                instance ?: TorrentEngine(context.applicationContext).also { instance = it }
            }

        internal fun fileParams(file: File, resume: AddTorrentParams? = null): AddTorrentParams {
            val ec = error_code()
            val loaded = AddTorrentParams(add_torrent_params.load_torrent_file(file.absolutePath, ec))
            require(ec.value() == 0) { "Could not load torrent file: ${ec.message()}" }
            val info = loaded.torrentInfo
            require(info != null && info.isValid) { "Choose a valid .torrent file." }
            if (resume == null) return loaded
            resume.torrentInfo = info
            resume.trackers = loaded.trackers
            resume.trackerTiers = loaded.trackerTiers
            resume.urlSeeds = loaded.urlSeeds
            resume.setDhtNodes(loaded.dhtNodes)
            return resume
        }
    }
}
