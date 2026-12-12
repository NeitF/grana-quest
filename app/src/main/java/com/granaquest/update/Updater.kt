package com.granaquest.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.granaquest.BuildConfig
import com.granaquest.data.Repository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Busca a versão mais recente nas Releases do GitHub, baixa o APK e abre o instalador. */
object Updater {
    @Serializable
    data class GhAsset(val name: String, val browser_download_url: String, val size: Long = 0)

    @Serializable
    data class GhRelease(val tag_name: String, val name: String? = null, val body: String? = null, val assets: List<GhAsset> = emptyList())

    data class Release(val tag: String, val versionCode: Int, val notes: String, val apkUrl: String, val size: Long) {
        val isNewer: Boolean get() = versionCode > BuildConfig.VERSION_CODE
    }

    private val json = Json { ignoreUnknownKeys = true }
    private const val CHECK_EVERY_MS = 6 * 3600_000L

    fun repo(context: Context): String =
        Repository.get(context).data.value.settings.githubRepo.ifBlank { BuildConfig.GITHUB_REPO }

    fun parseCode(tag: String): Int = Regex("(\\d+)\\D*$").find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private fun open(url: URL): HttpURLConnection = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "GranaQuest-Updater")
    }

    suspend fun fetchLatest(repo: String): Release = withContext(Dispatchers.IO) {
        if (!repo.matches(Regex("[\\w.-]+/[\\w.-]+")) || repo.startsWith("OWNER/")) {
            throw IOException("Repositório do GitHub não configurado")
        }
        val conn = open(URL("https://api.github.com/repos/$repo/releases/latest"))
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            when (val code = conn.responseCode) {
                200 -> Unit
                404 -> throw IOException("Nenhuma versão publicada ainda em $repo")
                else -> throw IOException("GitHub respondeu $code")
            }
            val r = json.decodeFromString(GhRelease.serializer(), conn.inputStream.bufferedReader().use { it.readText() })
            val apk = r.assets.firstOrNull { it.name.endsWith(".apk") } ?: throw IOException("A versão ${r.tag_name} não tem APK")
            Release(r.tag_name, parseCode(r.tag_name), r.body.orEmpty(), apk.browser_download_url, apk.size)
        } finally {
            conn.disconnect()
        }
    }

    /** Checagem automática ao abrir o app (no máximo a cada 6h). Nunca lança erro. */
    suspend fun checkIfDue(context: Context): Release? {
        val repo = Repository.get(context)
        val now = System.currentTimeMillis()
        if (now - repo.data.value.settings.lastUpdateCheck < CHECK_EVERY_MS) return null
        return runCatching { fetchLatest(repo(context)) }.getOrNull()?.also {
            repo.update { d -> d.copy(settings = d.settings.copy(lastUpdateCheck = now)) }
        }?.takeIf { it.isNewer }
    }

    suspend fun download(context: Context, r: Release, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "granaquest-${r.versionCode}.apk")
        var url = URL(r.apkUrl)
        var conn = open(url)
        var hops = 0
        while (conn.responseCode in 300..399) {
            val loc = conn.getHeaderField("Location") ?: break
            conn.disconnect()
            url = URL(url, loc)
            conn = open(url)
            if (++hops > 5) throw IOException("Redirecionamentos demais")
        }
        if (conn.responseCode != 200) throw IOException("Download falhou (${conn.responseCode})")
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: r.size
        conn.inputStream.use { input ->
            out.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                var read = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    read += n
                    if (total > 0) onProgress((read.toFloat() / total).coerceAtMost(1f))
                }
            }
        }
        conn.disconnect()
        out
    }

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
