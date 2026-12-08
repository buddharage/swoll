package com.swoll.app.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

data class Release(val version: String, val apkUrl: String)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** Checks this repo's latest GitHub release and installs its APK over the running app. */
class AppUpdater(private val context: Context) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    val currentVersion: String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"

    /** [quiet] skips the error state, so an offline launch doesn't leave a failure on the Settings card. */
    suspend fun check(quiet: Boolean = false) {
        _state.value = UpdateState.Checking
        _state.value = try {
            val r = withContext(Dispatchers.IO) { fetchLatest(LATEST_URL) }
            if (r != null && isNewer(r.version, currentVersion)) UpdateState.Available(r) else UpdateState.UpToDate
        } catch (e: Exception) {
            if (quiet) UpdateState.Idle else UpdateState.Failed("Couldn't check for updates: ${e.message}")
        }
    }

    /** Android requires the user to allow "install unknown apps" for Swoll once before it can install updates. */
    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission() {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    suspend fun install(release: Release) {
        if (!canInstall()) {
            openInstallPermission()
            return
        }
        _state.value = UpdateState.Downloading(release)
        try {
            withContext(Dispatchers.IO) { writeAndCommit(release) }
        } catch (e: Exception) {
            _state.value = UpdateState.Failed("Download failed: ${e.message}")
        }
    }

    fun reportFailure(message: String) { _state.value = UpdateState.Failed(message) }

    private fun writeAndCommit(release: Release) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply { setAppPackageName(context.packageName) }
        val id = installer.createSession(params)
        try {
            commitSession(installer, id, release)
        } catch (e: Exception) {
            installer.abandonSession(id)
            throw e
        }
    }

    private fun commitSession(installer: PackageInstaller, id: Int, release: Release) {
        installer.openSession(id).use { session ->
            open(release.apkUrl).inputStream.use { input ->
                session.openWrite("swoll.apk", 0, -1).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            // Mutable so the installer can attach its status extras; the intent is explicit to our own receiver.
            val callback = PendingIntent.getBroadcast(
                context, id, Intent(context, UpdateReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            session.commit(callback.intentSender)
        }
    }

    companion object {
        const val LATEST_URL = "https://api.github.com/repos/buddharage/swoll/releases/latest"

        fun fetchLatest(url: String): Release? =
            open(url, "application/vnd.github+json").inputStream.bufferedReader().use { parseLatest(it.readText()) }

        fun parseLatest(body: String): Release? {
            val json = Json.parseToJsonElement(body).jsonObject
            val tag = json["tag_name"]?.jsonPrimitive?.content ?: return null
            val apk = json["assets"]?.jsonArray?.map { it.jsonObject }
                ?.firstOrNull { it["name"]?.jsonPrimitive?.content?.endsWith(".apk") == true }
                ?.get("browser_download_url")?.jsonPrimitive?.content ?: return null
            return Release(tag.removePrefix("v"), apk)
        }

        /** Headers must be set before reading responseCode, which opens the connection. */
        private fun open(url: String, accept: String? = null): HttpURLConnection =
            (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                if (accept != null) setRequestProperty("Accept", accept)
                if (responseCode !in 200..299) throw IllegalStateException("HTTP $responseCode")
            }

        /** Compares dotted versions numerically, so 0.10.0 is newer than 0.9.0. */
        fun isNewer(candidate: String, current: String): Boolean {
            val a = candidate.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
            val b = current.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
