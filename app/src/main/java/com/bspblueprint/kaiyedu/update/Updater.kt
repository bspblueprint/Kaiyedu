package com.bspblueprint.kaiyedu.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.bspblueprint.kaiyedu.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class Release(val number: Int, val version: String, val url: String, val size: Long, val sha256: String?)

/** What the update card shows. [release] is set when a newer version is waiting. */
data class UpdateState(val text: String = "", val busy: Boolean = false, val release: Release? = null, val file: File? = null, val progress: Float? = null)

/**
 * Newer versions come from this project's releases on GitHub. Android itself asks before it installs one,
 * and only accepts it when it is signed with the same key as the installed app.
 */
object Updater {
    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state

    suspend fun check(quiet: Boolean = false) {
        if (_state.value.busy || _state.value.file != null) return
        _state.value = UpdateState(if (quiet) "" else "Checking…", busy = true)
        _state.value = try {
            val newest = withContext(Dispatchers.IO) { newest() }
            if (newest.number > BuildConfig.VERSION_CODE) UpdateState("Version ${newest.version} is ready (${newest.size / 1_000_000} MB).", release = newest)
            else UpdateState("You have the newest version.")
        } catch (e: CancellationException) {
            _state.value = UpdateState()
            throw e
        } catch (e: Exception) {
            UpdateState(if (quiet) "" else "Could not check for updates. Is the phone online?")
        }
    }

    /** Downloads the waiting version and hands it to Android, which asks the person to install it. */
    suspend fun update(context: Context) {
        val now = _state.value
        val release = now.release ?: return
        if (now.busy) return
        try {
            val file = now.file?.takeIf { it.exists() } ?: run {
                _state.value = now.copy(text = "Downloading ${release.version}…", busy = true, progress = 0f)
                withContext(Dispatchers.IO) { download(context, release) }
            }
            _state.value = UpdateState("Allow installs from Kaiyedu, then tap Install.", release = release, file = file)
            if (withContext(Dispatchers.IO) { install(context, file) }) {
                _state.value = UpdateState("Android will ask you to install ${release.version}.", release = release, file = file)
            }
        } catch (e: CancellationException) {
            _state.value = UpdateState(release = release)
            throw e
        } catch (e: Exception) {
            _state.value = UpdateState((e as? IOException)?.message ?: "The update did not work.", release = release)
        }
    }

    internal fun failed(why: String) { _state.value = _state.value.copy(text = why, busy = false) }

    private fun open(url: String, accept: String): HttpURLConnection {
        var address = url
        repeat(5) {
            val c = URL(address).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "Kaiyedu-app")
            c.setRequestProperty("Accept", accept)
            if (c.responseCode !in 301..308) return c
            val next = c.getHeaderField("Location") ?: throw IOException("GitHub sent no address")
            c.disconnect()
            if (!next.startsWith("https://")) throw IOException("Refusing an address that isn't secure")
            address = next
        }
        throw IOException("Too many redirects")
    }

    private fun newest(): Release {
        val c = open("https://api.github.com/repos/${BuildConfig.REPO}/releases/latest", "application/vnd.github+json")
        try {
            if (c.responseCode != 200) throw IOException("GitHub answered ${c.responseCode}")
            return read(c.inputStream.bufferedReader().readText())
        } finally {
            c.disconnect()
        }
    }

    internal fun read(json: String): Release {
        val o = JSONObject(json)
        val tag = o.getString("tag_name")
        val files = o.getJSONArray("assets")
        val apk = (0 until files.length()).map { files.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }
            ?: throw IOException("That release has no app file")
        return Release(
            tag.substringAfterLast('.').toIntOrNull() ?: throw IOException("Unknown version $tag"), tag.removePrefix("v"), apk.getString("url"),
            apk.optLong("size"), apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
        )
    }

    private fun download(context: Context, release: Release): File {
        val file = File(context.cacheDir, "update.apk")
        val hash = MessageDigest.getInstance("SHA-256")
        val c = open(release.url, "application/octet-stream")
        try {
            if (c.responseCode != 200) throw IOException("GitHub answered ${c.responseCode}")
            var done = 0L
            var shown = 0
            c.inputStream.use { input ->
                file.outputStream().use { out ->
                    val part = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(part)
                        if (n < 0) break
                        out.write(part, 0, n)
                        hash.update(part, 0, n)
                        done += n
                        val percent = if (release.size > 0) (done * 100 / release.size).toInt().coerceAtMost(100) else 0
                        if (percent != shown) { shown = percent; _state.value = _state.value.copy(text = "Downloading ${release.version}: $percent%", progress = percent / 100f) }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        if (release.sha256 != null && hash.digest().joinToString("") { "%02x".format(it) } != release.sha256) {
            file.delete()
            throw IOException("The download was incomplete. Please try again.")
        }
        if (context.packageManager.getPackageArchiveInfo(file.path, 0)?.packageName != context.packageName) {
            file.delete()
            throw IOException("That file isn't this app.")
        }
        return file
    }

    /** False when Android still needs the person to allow installs from this app; the right settings page is opened. */
    private fun install(context: Context, file: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(context.packageName) }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("kaiyedu", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            session.commit(PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java), flags).intentSender)
        }
        return true
    }
}

/** Android's answer about the install: it wants to ask the person, it is done, or it failed. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.failed("The update was not installed. Tap Install to try again.")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> Updater.failed("Android refused this version: it is signed with another key or made for another phone.")
            else -> Updater.failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android didn't install it.")
        }
    }
}
