package com.nearmount

import com.nearmount.language.AppLanguage
import com.nearmount.language.Keys

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** GitHub repository that publishes NearMount releases. */
const val UPDATE_REPOSITORY = "NearMount/nearmount-android"
const val APP_FULL_NAME = "NearMount"
const val REPOSITORY_URL = "https://github.com/NearMount/nearmount-android"
const val WINDOWS_DOWNLOAD_URL = "https://github.com/NearMount/nearmount-windows/releases/latest"
private const val USER_AGENT = "NearMount"
private const val MAX_JSON_CHARS = 2 * 1024 * 1024
private val LINK_REGEX = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")

data class UpdateInfo(
    val latestVersion: String,
    val releaseUrl: String,
    val downloadUrl: String,
    val fileName: String,
    val fileSize: Long,
    val releaseNotes: String,
)

enum class UpdateTone { Info, Success, Error }

data class UpdateStatus(val message: String, val tone: UpdateTone)

sealed class InstallOutcome {
    data object Started : InstallOutcome()
    data object NeedsPermission : InstallOutcome()
    data class Failed(val message: String) : InstallOutcome()
}

class UpdatePreferences(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("nearmount_update", Context.MODE_PRIVATE)

    var skipStartupPrompt: Boolean
        get() = prefs.getBoolean("skip_startup_prompt", false)
        set(value) {
            prefs.edit().putBoolean("skip_startup_prompt", value).apply()
        }
}

fun appVersionName(context: Context): String =
    runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "0.1.1"

fun stripVersionPrefix(value: String): String = value.trim().trimStart('v', 'V')

private fun versionParts(value: String): List<Long>? {
    val core = stripVersionPrefix(value).split('-', '+').firstOrNull().orEmpty()
    if (core.isEmpty()) return null
    val parts = mutableListOf<Long>()
    for (part in core.split('.')) {
        parts.add(part.toLongOrNull() ?: return null)
    }
    while (parts.size < 3) parts.add(0L)
    return parts
}

fun isNewerVersion(latest: String, current: String): Boolean {
    val l = versionParts(latest) ?: return false
    val c = versionParts(current) ?: return false
    val count = maxOf(l.size, c.size)
    for (index in 0 until count) {
        val a = l.getOrElse(index) { 0L }
        val b = c.getOrElse(index) { 0L }
        if (a != b) return a > b
    }
    return false
}

fun formatReleaseNotes(markdown: String, version: String): String {
    if (markdown.isBlank()) return ""
    val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val start = skipReleaseTitle(lines, version)
    val kept = mutableListOf<String>()
    var fenced = false
    for (line in lines.drop(start)) {
        if (line.trimStart().startsWith("```")) {
            fenced = !fenced
            continue
        }
        kept.add(if (fenced) line.trimEnd() else formatProse(line))
    }
    return joinNotes(kept)
}

private fun skipReleaseTitle(lines: List<String>, version: String): Int {
    val bare = stripVersionPrefix(version)
    if (bare.isEmpty()) return 0
    for ((index, line) in lines.withIndex()) {
        if (line.trim().isEmpty()) continue
        val heading = headingText(line)
        val isTitle = heading != null && heading.contains(bare, ignoreCase = true)
        return if (isTitle) index + 1 else 0
    }
    return 0
}

private fun headingText(line: String): String? {
    val trimmed = line.trimStart()
    var hashes = 0
    while (hashes < trimmed.length && trimmed[hashes] == '#') hashes++
    if (hashes !in 1..6) return null
    if (hashes >= trimmed.length || trimmed[hashes] != ' ') return null
    return trimmed.substring(hashes + 1).trimEnd()
}

private fun stripBullet(line: String): String {
    val trimmed = line.trimStart()
    return when {
        trimmed.startsWith("- ") -> "• " + trimmed.substring(2)
        trimmed.startsWith("* ") -> "• " + trimmed.substring(2)
        else -> line
    }
}

private fun stripInline(line: String): String =
    LINK_REGEX.replace(line, "$1")
        .replace("**", "")
        .replace("__", "")
        .replace("`", "")
        .trimEnd()

private fun formatProse(line: String): String =
    headingText(line) ?: stripInline(stripBullet(line))

private fun joinNotes(lines: List<String>): String {
    val builder = StringBuilder()
    var previousBlank = true
    for (line in lines) {
        val blank = line.isEmpty()
        if (blank && previousBlank) continue
        if (builder.isNotEmpty()) builder.append('\n')
        builder.append(line)
        previousBlank = blank
    }
    return builder.toString().trimEnd()
}

fun parseRelease(jsonText: String, currentVersion: String): UpdateInfo? {
    val root = JSONObject(jsonText)
    val tag = root.optString("tag_name", "").trim()
    require(tag.isNotEmpty()) { "Sürüm etiketi bulunamadı." }
    val latest = stripVersionPrefix(tag)
    if (!isNewerVersion(latest, currentVersion)) return null
    val releaseUrl = root.optString("html_url", "")
    val releaseNotes = formatReleaseNotes(root.optString("body", ""), latest)
    var downloadUrl = ""
    var fileName = ""
    var fileSize = 0L
    val assets = root.optJSONArray("assets")
    if (assets != null) {
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name", "").trim()
            val url = asset.optString("browser_download_url", "")
            if (url.isEmpty()) continue
            if (name.endsWith(".apk", ignoreCase = true)) {
                downloadUrl = url
                fileName = name
                fileSize = asset.optLong("size", 0L)
                break
            }
        }
    }
    return UpdateInfo(
        latestVersion = latest,
        releaseUrl = releaseUrl,
        downloadUrl = downloadUrl,
        fileName = fileName,
        fileSize = fileSize,
        releaseNotes = releaseNotes,
    )
}

fun releasesApiUrl(context: Context): String {
    if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
        val custom = runCatching {
            Settings.Global.getString(context.contentResolver, "nearmount_update_api")
        }.getOrNull()?.trim()
        if (!custom.isNullOrEmpty()) return custom
    }
    return "https://api.github.com/repos/$UPDATE_REPOSITORY/releases/latest"
}

suspend fun checkForUpdate(context: Context, currentVersion: String): Result<UpdateInfo?> =
    withContext(Dispatchers.IO) {
        runCatching {
            val url = releasesApiUrl(context)
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException(AppLanguage.tr(Keys.K107_SUNUCU_YANITI_HTTP, code))
                }
                val reader = connection.inputStream.bufferedReader(Charsets.UTF_8)
                val builder = StringBuilder()
                val buffer = CharArray(8192)
                var total = 0
                reader.use {
                    while (true) {
                        val count = it.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_JSON_CHARS) break
                        builder.append(buffer, 0, count)
                    }
                }
                parseRelease(builder.toString(), currentVersion)
            } finally {
                connection.disconnect()
            }
        }
    }

suspend fun downloadApk(
    context: Context,
    info: UpdateInfo,
    onProgress: (Float) -> Unit,
): Result<File> = runCatching {
    if (info.downloadUrl.isEmpty()) {
        throw IllegalStateException("Bu sürümde APK dosyası bulunmamaktadır.")
    }
    withContext(Dispatchers.IO) {
        val safeName = File(info.fileName).name.ifBlank {
            "NearMount-${info.latestVersion}.apk"
        }
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(directory, safeName)
        val connection = (URL(info.downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException(AppLanguage.tr(Keys.K107_SUNUCU_YANITI_HTTP, code))
            }
            val headerSize = connection.contentLengthLong
            val total = when {
                info.fileSize > 0 -> info.fileSize
                headerSize > 0 -> headerSize
                else -> 0L
            }
            var downloaded = 0L
            var lastReported = -1f
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count.toLong()
                        if (total > 0) {
                            val fraction = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            if (fraction - lastReported >= 0.01f || fraction >= 1f) {
                                lastReported = fraction
                                withContext(Dispatchers.Main) { onProgress(fraction) }
                            }
                        }
                    }
                    output.flush()
                }
            }
            if (info.fileSize > 0 && downloaded != info.fileSize) {
                target.delete()
                throw IllegalStateException(
                    AppLanguage.tr(Keys.K108_INDIRILEN_BOYUT_FARKLI, downloaded, info.fileSize)
                )
            }
            withContext(Dispatchers.Main) { onProgress(1f) }
            target
        } finally {
            connection.disconnect()
        }
    }
}

fun installApk(context: Context, file: File): InstallOutcome {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !context.packageManager.canRequestPackageInstalls()
    ) {
        openUnknownSourcesSettings(context)
        return InstallOutcome.NeedsPermission
    }
    return try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        InstallOutcome.Started
    } catch (error: Exception) {
        InstallOutcome.Failed(error.message ?: "Yükleyici başlatılamadı.")
    }
}

private fun openUnknownSourcesSettings(context: Context) {
    val direct = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(direct)
    } catch (_: Exception) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
