package com.ocarroeletrico.uikit

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentCompat
import com.ocarroeletrico.core.common.EtagClient
import com.ocarroeletrico.core.common.UpdateSchedule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

const val VERSIONS_URL = "https://download.ocarroeletrico.com/versions.json"
const val DOWNLOAD_BASE_URL = "https://download.ocarroeletrico.com/"
private const val MAX_APK_BYTES = 100L * 1024 * 1024
private val SHA256_HEX = Regex("^[0-9a-fA-F]{64}$")
private val ALLOWED_APK_HOSTS = setOf(
    "download.ocarroeletrico.com",
    "github.com",
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
)

/** The newest version for one app, from `versions.json` (~120 bytes on the CDN, with an ETag). */
data class VersionEntry(val version: String, val url: String, val sha256: String)

/** What the updater is doing. [confirm]: Android's own installer question, to show on screen. */
data class AppUpdate(
    val version: String? = null,
    val later: Boolean = false,
    val busy: Boolean = false,
    val failed: Boolean = false,
    val confirm: Intent? = null,
    val session: Int? = null,
)

/** Whether [version] (X.Y.Z) is newer than [current]. Anything after a "-" does not count. */
fun isNewerVersion(version: String, current: String): Boolean {
    fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(version)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

/** Reads `versions.json`: requires a valid 64-hex `sha256` and an allowlisted HTTPS URL. */
fun parseVersionEntry(json: String, appId: String): VersionEntry? = runCatching {
    val root = Json.parseToJsonElement(json) as? JsonObject ?: return null
    val apps = root["apps"] as? JsonObject
    val entry = (apps?.get(appId) as? JsonObject) ?: if (apps == null) root else return null
    val version = (entry["version"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
    val rawUrl = (entry["url"] as? JsonPrimitive)?.contentOrNull ?: (entry["apk"] as? JsonPrimitive)?.contentOrNull ?: return null
    val resolvedUrl = if (rawUrl.startsWith("https://")) rawUrl else DOWNLOAD_BASE_URL + rawUrl.trimStart('/')
    if (!isAllowedApkUrl(resolvedUrl)) return null
    val sha = (entry["sha256"] as? JsonPrimitive)?.contentOrNull?.takeIf { SHA256_HEX.matches(it) } ?: return null
    VersionEntry(version, resolvedUrl, sha)
}.getOrNull()

internal fun isAllowedApkUrl(url: String): Boolean = runCatching {
    val parsed = URL(url)
    parsed.protocol.equals("https", ignoreCase = true) && parsed.host.lowercase() in ALLOWED_APK_HOSTS
}.getOrDefault(false)

/**
 * Results from Android's installer arrive here, through [InstallReceiver]. A result that arrives
 * while no screen is listening (the activity is being recreated) is kept and delivered on attach.
 */
object InstallResults {
    @Volatile
    private var listener: ((Intent) -> Unit)? = null
    @Volatile
    private var pending: Intent? = null

    @Synchronized
    fun attach(callback: (Intent) -> Unit) {
        listener = callback
        pending?.let { intent ->
            pending = null
            callback(intent)
        }
    }

    @Synchronized
    fun detach(callback: (Intent) -> Unit) {
        if (listener === callback) listener = null
    }

    @Synchronized
    fun dispatch(intent: Intent) {
        val current = listener
        if (current != null) current(intent) else pending = intent
    }
}

/**
 * Finds and installs new versions of a directly distributed APK.
 *
 * Deliberately isolated in its own file and class: the v2 `play` product flavor removes this file
 * and the `InstallReceiver` from its manifest without touching the rest of the app.
 *
 * - Checks only when the app is opened, and only when [UpdateSchedule] says it is due (8 h in the
 *   first 48 h after an update, then 24 h until day 5, then at most every 7 days).
 * - Reads `versions.json` from our own CDN with ETag; GitHub is only contacted when the person
 *   accepts downloading the APK.
 * - Downloads straight into Android's installer, which asks again and refuses a file signed with
 *   another key. [VersionEntry.sha256], when present, is checked before installing.
 *
 * All state transitions are synchronized: the install button, a manifest refresh and the
 * installer's answer can arrive on different threads.
 */
class DirectUpdater(
    private val context: Context,
    private val appId: String,
    private val appVersion: String,
    private val schedule: UpdateSchedule,
    private val client: EtagClient,
    private val manifestUrl: String = VERSIONS_URL,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val lock = Any()
    private var checking = false
    @Volatile
    var state: AppUpdate = offerFrom(prefs.getString("latest", null))
        private set

    private fun offerFrom(latest: String?): AppUpdate =
        if (latest != null && isNewerVersion(latest, appVersion)) AppUpdate(version = latest, later = prefs.getString("later", null) == latest)
        else AppUpdate()

    /** Replaces only the offer (version/later), keeping any installation in progress. */
    private fun AppUpdate.withOffer(offer: AppUpdate): AppUpdate =
        copy(version = offer.version, later = offer.later)

    /**
     * Blocking: call from a background dispatcher on app open. Does nothing when the schedule is
     * not due, or when there is no network (the next open will try again). The state lock is
     * released before any network I/O so main-thread actions never block behind a check.
     */
    fun checkOnOpen(nowMs: Long = clock()): AppUpdate {
        val etag = synchronized(lock) {
            if (checking) return state
            val last = prefs.getLong("checked", 0L).takeIf { it > 0 }
            if (!schedule.isDue(last, nowMs)) return state
            checking = true
            prefs.getString("etag", null)
        }
        try {
            val reply = try {
                client.get(manifestUrl, etag, 64 * 1024)
            } catch (_: IOException) {
                // Record the failed attempt so an offline phone respects UpdateSchedule instead of retrying every open.
                synchronized(lock) { prefs.edit().putLong("checked", nowMs).apply() }
                return state
            }
            if (reply.notModified) {
                synchronized(lock) { prefs.edit().putLong("checked", nowMs).apply() }
                return state
            }
            val entry = reply.body?.let { parseVersionEntry(String(it, Charsets.UTF_8), appId) }
            synchronized(lock) {
                if (entry == null) {
                    prefs.edit().putLong("checked", nowMs).apply()
                    return state
                }
                // Entry and ETag go in one edit, so a later 304 can never pair a new validator with an old entry.
                prefs.edit()
                    .putLong("checked", nowMs)
                    .putString("etag", reply.etag)
                    .putString("latest", entry.version)
                    .putString("url", entry.url)
                    .putString("sha256", entry.sha256)
                    .apply()
                state = state.withOffer(offerFrom(entry.version))
                return state
            }
        } finally {
            synchronized(lock) { checking = false }
        }
    }

    fun later(yes: Boolean) {
        synchronized(lock) {
            prefs.edit().putString("later", if (yes) state.version else null).apply()
            state = state.copy(later = yes, failed = false)
        }
    }

    /** The version to tell about outside the app: each one once, and none the person put off. */
    fun toAnnounce(): String? = synchronized(lock) {
        state.takeUnless { it.later }?.version?.takeIf { it != prefs.getString("announced", null) }
    }

    fun announced(version: String) {
        synchronized(lock) { prefs.edit().putString("announced", version).apply() }
    }

    /**
     * Blocking: downloads the APK and hands it to Android's installer. Call from a background
     * dispatcher. Progress of Android's own question comes back through [InstallResults].
     * Never holds the state lock during network I/O.
     */
    fun install(): Boolean {
        val installer = context.packageManager.packageInstaller
        val (url, expected) = synchronized(lock) {
            val version = state.version ?: return false
            if (state.busy || state.confirm != null) return false
            val pending = state.session
            if (pending != null) {
                if (runCatching { installer.getSessionInfo(pending) != null }.getOrDefault(true)) return false
                state = state.copy(session = null)
            }
            val resolvedUrl = prefs.getString("url", null)?.let { if (it.startsWith("https://")) it else DOWNLOAD_BASE_URL + it.trimStart('/') }
                ?: "$DOWNLOAD_BASE_URL$appId-$version.apk"
            val sha = prefs.getString("sha256", null)
            if (!isAllowedApkUrl(resolvedUrl) || sha == null || !SHA256_HEX.matches(sha)) {
                state = state.copy(failed = true)
                return false
            }
            state = state.copy(busy = true, failed = false)
            resolvedUrl to sha
        }
        try {
            installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
            val id = installer.createSession(
                PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(context.packageName)
                }
            )
            synchronized(lock) { state = state.copy(session = id) }
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                val connection = openAllowlistedApk(url)
                try {
                    val size = connection.contentLengthLong
                    if (size > MAX_APK_BYTES) throw IOException("APK too large: $size")
                    connection.inputStream.use { input ->
                        installer.openSession(id).use { session ->
                            session.openWrite("update.apk", 0, size).use { out ->
                                val buf = ByteArray(64 * 1024)
                                var copied = 0L
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    copied += n
                                    if (copied > MAX_APK_BYTES) throw IOException("APK exceeded $MAX_APK_BYTES bytes")
                                    out.write(buf, 0, n)
                                    digest.update(buf, 0, n)
                                }
                                if (size >= 0 && copied != size) throw IOException("$copied of $size bytes")
                                session.fsync(out)
                            }
                            val actual = digest.digest().joinToString("") { "%02x".format(it) }
                            if (!expected.equals(actual, ignoreCase = true)) throw IOException("APK checksum mismatch")
                            session.commit(installerIntent(context, id).intentSender)
                        }
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (e: Throwable) {
                runCatching { installer.abandonSession(id) }
                throw e
            }
            return true
        } catch (_: Exception) {
            synchronized(lock) { state = state.copy(busy = false, failed = true, session = null) }
            return false
        }
    }

    /** Follows up to 5 HTTPS redirects manually, checking the host allowlist on every hop. */
    private fun openAllowlistedApk(initialUrl: String): HttpURLConnection {
        var current = initialUrl
        repeat(6) {
            if (!isAllowedApkUrl(current)) throw IOException("Blocked APK host: $current")
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "OCarroEletrico-Android/$appVersion")
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_OK) return conn
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IOException("Empty redirect")
                current = URL(URL(current), loc).toString()
            } else {
                conn.disconnect()
                throw IOException("HTTP $code")
            }
        }
        throw IOException("Too many redirects")
    }

    private fun installerIntent(context: Context, id: Int): PendingIntent {
        val intent = Intent(context, InstallReceiver::class.java).setAction(ACTION_INSTALL_RESULT).setPackage(context.packageName)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(context, id, intent, flags)
    }

    /** Android's installer answered: either its question ([AppUpdate.confirm]) or the outcome. */
    fun answer(intent: Intent) {
        val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        val verificationFailed = intent.hasExtra(EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON)
        synchronized(lock) {
            val current = state
            state = when {
                current.session != null && current.session != session -> current
                status == PackageInstaller.STATUS_PENDING_USER_ACTION -> current.copy(busy = false, confirm = question)
                status == PackageInstaller.STATUS_SUCCESS -> current.copy(busy = false, confirm = null, session = null)
                status == PackageInstaller.STATUS_FAILURE_ABORTED && !verificationFailed -> current.copy(busy = false, confirm = null, session = null)
                else -> current.copy(busy = false, confirm = null, session = null, failed = true)
            }
        }
    }

    /** Android's own question is on the screen; anything but a yes leaves the offer as it was. */
    fun asked() {
        synchronized(lock) { state = state.copy(busy = false, confirm = null) }
    }

    /** Android's installer activity failed to launch: abandon the pending session so a retry can start fresh. */
    fun confirmFailed() {
        val staleSession = synchronized(lock) {
            val id = state.session
            state = state.copy(busy = false, confirm = null, session = null, failed = true)
            id
        }
        if (staleSession != null) {
            runCatching { context.packageManager.packageInstaller.abandonSession(staleSession) }
        }
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "com.ocarroeletrico.uikit.INSTALL_RESULT"
        private const val EXTRA_DEVELOPER_VERIFICATION_FAILURE_REASON = "android.content.pm.extra.DEVELOPER_VERIFICATION_FAILURE_REASON"
    }
}

/** Receives Android installer's answer. Exported=false; only the system delivers to it. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        InstallResults.dispatch(intent)
    }
}
