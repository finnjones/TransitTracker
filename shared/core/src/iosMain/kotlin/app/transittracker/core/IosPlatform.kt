@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.transittracker.core

import app.transittracker.core.zstd.ZSTD_DStreamOutSize
import app.transittracker.core.zstd.ZSTD_createDStream
import app.transittracker.core.zstd.ZSTD_decompressStream
import app.transittracker.core.zstd.ZSTD_freeDStream
import app.transittracker.core.zstd.ZSTD_getErrorName
import app.transittracker.core.zstd.ZSTD_getFrameContentSize
import app.transittracker.core.zstd.ZSTD_inBuffer
import app.transittracker.core.zstd.ZSTD_initDStream
import app.transittracker.core.zstd.ZSTD_isError
import app.transittracker.core.zstd.ZSTD_outBuffer
import app.transittracker.model.Timetable
import app.transittracker.timetable.IosTimetables
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.BooleanVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.Network.nw_path_get_status
import platform.Network.nw_path_is_constrained
import platform.Network.nw_path_is_expensive
import platform.Network.nw_path_monitor_cancel
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_status_satisfied
import platform.darwin.dispatch_queue_create
import platform.posix.O_CREAT
import platform.posix.O_EXCL
import platform.posix.O_WRONLY
import platform.posix.close
import platform.posix.errno
import platform.posix.fsync
import platform.posix.memcpy
import platform.posix.open
import platform.posix.rename
import platform.posix.strerror
import platform.posix.write
import kotlin.concurrent.Volatile

// iOS implementations of what CoreDependencies asks for, the twins of AndroidPlatform.kt.

/**
 * zstd decompression with the official zstd C library (built and bound by this module's Gradle
 * build; decision D1). Streaming, like zstd-jni's `ZstdInputStream`, so the frame need not record
 * its content size, and concatenated frames are decompressed one after another.
 */
object IosZstdDecompressor : Decompressor {
    /** Largest content size trusted as an exact first allocation. */
    private const val MAX_PRESIZE: ULong = 1_073_741_824uL // 1 GiB

    override fun decompress(input: ByteArray): ByteArray {
        if (input.isEmpty()) return ByteArray(0)
        val stream = ZSTD_createDStream() ?: throw IllegalStateException("zstd: cannot create a decompression stream")
        try {
            checkZstd(ZSTD_initDStream(stream))
            val chunk = ZSTD_DStreamOutSize().toInt()
            return input.usePinned { src ->
                val known = ZSTD_getFrameContentSize(src.addressOf(0), input.size.convert())
                // The "unknown" and "error" markers are near ULong.MAX_VALUE, so they fall through.
                var out = ByteArray(if (known < MAX_PRESIZE) maxOf(known.toInt(), 1) else maxOf(input.size * 4, 64 * 1024))
                var written = 0
                memScoped {
                    val inBuf = alloc<ZSTD_inBuffer>()
                    inBuf.src = src.addressOf(0)
                    inBuf.size = input.size.convert()
                    inBuf.pos = 0u
                    val outBuf = alloc<ZSTD_outBuffer>()
                    while (true) {
                        // Grow only when full: a frame that records its size fits exactly, first time.
                        if (written == out.size) out = out.copyOf(maxOf(out.size * 2, written + chunk))
                        val ret = out.usePinned { dst ->
                            outBuf.dst = dst.addressOf(written)
                            outBuf.size = (out.size - written).convert()
                            outBuf.pos = 0u
                            ZSTD_decompressStream(stream, outBuf.ptr, inBuf.ptr)
                        }
                        checkZstd(ret)
                        written += outBuf.pos.toInt()
                        val inputDone = inBuf.pos == inBuf.size
                        // 0: a frame is complete and fully flushed.
                        if (ret == 0uL && inputDone) break
                        // All input used, output not full, but the frame wants more: truncated.
                        if (inputDone && outBuf.pos < outBuf.size) throw IllegalStateException("zstd: truncated input")
                    }
                }
                if (written == out.size) out else out.copyOf(written)
            }
        } finally {
            ZSTD_freeDStream(stream)
        }
    }

    private fun checkZstd(code: ULong) {
        if (ZSTD_isError(code) != 0u) throw IllegalStateException("zstd: ${ZSTD_getErrorName(code)?.toKString()}")
    }
}

/**
 * [KeyValueStore] backed by one JSON file (an object of string values), rewritten atomically
 * (Foundation writes a temporary file and renames it) on every change. Put stores that must
 * never be backed up in a directory made by [IosDirectories.noBackup].
 */
class IosFileKeyValueStore(private val path: String) : KeyValueStore {
    private val mutex = Mutex()
    private var cache: MutableMap<String, String>? = null

    override suspend fun get(key: String): String? = mutex.withLock { load()[key] }

    override suspend fun put(key: String, value: String?) {
        mutex.withLock {
            val map = load()
            if (value == null) map.remove(key) else map[key] = value
            withContext(Dispatchers.IO) {
                createDirectories(path.substringBeforeLast('/'))
                val bytes = json.encodeToString(serializer, map).encodeToByteArray()
                if (!bytes.toNSData().writeToFile(path, atomically = true)) throw IllegalStateException("Cannot write $path")
            }
        }
    }

    private suspend fun load(): MutableMap<String, String> = cache ?: withContext(Dispatchers.IO) {
        val data = NSData.create(contentsOfFile = path)
        if (data == null) mutableMapOf() else json.decodeFromString(serializer, data.toByteArray().decodeToString()).toMutableMap()
    }.also { cache = it }

    private companion object {
        val json = Json
        val serializer = MapSerializer(String.serializer(), String.serializer())
    }
}

/**
 * [FileStore] over a directory; temp files live in `<root>/tmp` so renames stay on one file
 * system. The root is excluded from iCloud and device backups (packs are downloaded again), the
 * iOS counterpart of Android's `noBackupFilesDir`.
 */
class IosFileStore(private val root: String) : FileStore {
    override suspend fun writeTemp(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        ensureRoot()
        val dir = "$root/tmp"
        createDirectories(dir)
        val tmp = "$dir/pack-${NSUUID().UUIDString}.part"
        val fd = open(tmp, O_WRONLY or O_CREAT or O_EXCL, 0x1a4) // 0644
        if (fd < 0) throw IllegalStateException("Cannot create $tmp: ${posixError()}")
        try {
            if (bytes.isNotEmpty()) {
                bytes.usePinned { pinned ->
                    var offset = 0
                    while (offset < bytes.size) {
                        val n = write(fd, pinned.addressOf(offset), (bytes.size - offset).convert())
                        if (n < 0) throw IllegalStateException("Cannot write $tmp: ${posixError()}")
                        offset += n.toInt()
                    }
                }
            }
            if (fsync(fd) != 0) throw IllegalStateException("Cannot sync $tmp: ${posixError()}")
        } catch (e: Throwable) {
            close(fd)
            NSFileManager.defaultManager.removeItemAtPath(tmp, null)
            throw e
        }
        close(fd)
        tmp
    }

    override suspend fun replace(tempPath: String, name: String): String = withContext(Dispatchers.IO) {
        ensureRoot()
        val target = resolve(name)
        // rename(2) replaces the target atomically on the same file system.
        if (rename(tempPath, target) != 0) throw IllegalStateException("Cannot move $tempPath to $target: ${posixError()}")
        target
    }

    override fun resolve(name: String): String = "$root/$name"

    override suspend fun exists(name: String): Boolean = withContext(Dispatchers.IO) {
        NSFileManager.defaultManager.fileExistsAtPath(pathFor(name))
    }

    override suspend fun delete(name: String) {
        withContext(Dispatchers.IO) {
            val path = pathFor(name)
            if (NSFileManager.defaultManager.fileExistsAtPath(path)) NSFileManager.defaultManager.removeItemAtPath(path, null)
        }
    }

    /** A name inside [root], or an absolute path (a temp path from [writeTemp]). */
    private fun pathFor(name: String): String = if (name.startsWith("/")) name else resolve(name)

    private fun ensureRoot() {
        createDirectories(root)
        excludeFromBackup(root)
    }
}

/**
 * Unmetered or not, from `NWPathMonitor`: a satisfied path that is neither expensive (cellular,
 * a personal hotspot) nor constrained (Low Data Mode). Until the monitor's first update arrives
 * the answer is "metered", so a pack update waits rather than spending mobile data.
 */
class IosNetworkStatus : NetworkStatus {
    @Volatile
    private var unmetered = false

    private val monitor = nw_path_monitor_create()

    init {
        nw_path_monitor_set_update_handler(monitor) { path ->
            unmetered = isUnmetered(
                satisfied = nw_path_get_status(path) == nw_path_status_satisfied,
                expensive = nw_path_is_expensive(path),
                constrained = nw_path_is_constrained(path),
            )
        }
        nw_path_monitor_set_queue(monitor, dispatch_queue_create("app.transittracker.network", null))
        nw_path_monitor_start(monitor)
    }

    override fun isUnmetered(): Boolean = unmetered

    /** Stops the monitor; [isUnmetered] keeps its last answer. */
    fun stop() {
        nw_path_monitor_cancel(monitor)
    }

    companion object {
        fun isUnmetered(satisfied: Boolean, expensive: Boolean, constrained: Boolean): Boolean =
            satisfied && !expensive && !constrained
    }
}

/** Default iOS HTTP client (Darwin engine, over `NSURLSession`). */
fun iosHttpClient(): HttpClient = HttpClient(Darwin)

/** Opens downloaded packs with the `:shared:timetable` read-only system-SQLite driver. */
object IosTimetableOpener : TimetableOpener {
    override fun open(path: String): Timetable = IosTimetables.open(path)
}

/** Where the app keeps its files. */
object IosDirectories {
    /** The app's Application Support directory (created if missing); included in backups. */
    fun applicationSupport(): String {
        val dir = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
        createDirectories(dir)
        return dir
    }

    /**
     * A directory under Application Support that is excluded from iCloud and device backups,
     * for the device token, push token, caches and packs (Android's `noBackupFilesDir`).
     */
    fun noBackup(name: String = "no_backup"): String {
        val dir = "${applicationSupport()}/$name"
        createDirectories(dir)
        excludeFromBackup(dir)
        return dir
    }
}

/** Sets `NSURLIsExcludedFromBackupKey` on [path] (a directory's flag covers its contents). */
fun excludeFromBackup(path: String) {
    val ok = NSURL.fileURLWithPath(path).setResourceValue(true, NSURLIsExcludedFromBackupKey, null)
    if (!ok) throw IllegalStateException("Cannot exclude $path from backup")
}

/** True when [path] is marked `NSURLIsExcludedFromBackupKey`. */
fun isExcludedFromBackup(path: String): Boolean {
    val values = NSURL.fileURLWithPath(path).resourceValuesForKeys(listOf(NSURLIsExcludedFromBackupKey), null)
    return values?.get(NSURLIsExcludedFromBackupKey) == true
}

private fun createDirectories(path: String) {
    val isDirectory = memScoped {
        val flag = alloc<BooleanVar>()
        if (NSFileManager.defaultManager.fileExistsAtPath(path, flag.ptr)) flag.value else null
    }
    when (isDirectory) {
        true -> return
        false -> throw IllegalStateException("$path is a file, not a directory")
        null -> if (!NSFileManager.defaultManager.createDirectoryAtPath(path, true, null, null)) {
            throw IllegalStateException("Cannot create $path")
        }
    }
}

private fun posixError(): String = strerror(errno)?.toKString() ?: "errno $errno"

private fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }

private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val out = ByteArray(size)
    if (size > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}
