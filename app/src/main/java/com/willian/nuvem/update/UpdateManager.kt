package com.willian.nuvem.update

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.willian.nuvem.BuildConfig
import com.willian.nuvem.Nuvem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Versão publicada numa Release do GitHub. */
data class UpdateInfo(
    val versionName: String,
    val versionCode: Long,
    val publishedMs: Long,
    val notes: String,
    val url: String,
    val size: Long
)

sealed interface InstallResult {
    data object Started : InstallResult
    data object NeedPermission : InstallResult
    data class Error(val message: String) : InstallResult
}

/**
 * Busca a versão nova nas Releases do GitHub e instala por cima do app (mesma assinatura).
 * Nada é baixado nem instalado sem o usuário tocar em "Atualizar agora".
 */
object UpdateManager {
    /** Endereço fixo: repositório público onde o Actions publica as Releases. */
    private const val REPO = "willianwrr1-oss/Gestao_contas"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 24 * HOUR_MS

    private lateinit var sp: SharedPreferences
    private lateinit var appCtx: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val installedName: String get() = BuildConfig.VERSION_NAME
    val installedCode: Long get() = BuildConfig.VERSION_CODE.toLong()

    var found by mutableStateOf<UpdateInfo?>(null)
        private set
    var ignoredCode by mutableLongStateOf(0L)
        private set
    var lastCheck by mutableLongStateOf(0L)
        private set
    var checking by mutableStateOf(false)
        private set
    var downloading by mutableStateOf(false)
        private set
    var progress by mutableStateOf<Float?>(null)
        private set

    /** Mensagem do resultado da última verificação. */
    var message by mutableStateOf<String?>(null)
    /** Motivo real da falha do download interno (mostrado na tela, com botão para o navegador). */
    var downloadError by mutableStateOf<String?>(null)
    var needPermissionHint by mutableStateOf(false)

    /** 0 = só quando eu pedir, 1 = ao abrir o app, 2 = uma vez por dia, 3 = uma vez por semana. */
    var mode by mutableIntStateOf(0)
        private set
    var hour by mutableIntStateOf(9)
        private set
    var minute by mutableIntStateOf(0)
        private set

    /** Há versão mais nova e o usuário não mandou ignorar. */
    val hasNew: Boolean
        get() = found?.let { it.versionCode > installedCode && it.versionCode != ignoredCode } == true

    /** Há versão mais nova (mesmo ignorada). */
    val newerAvailable: Boolean
        get() = found?.let { it.versionCode > installedCode } == true

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        sp = appCtx.getSharedPreferences("update", Context.MODE_PRIVATE)
        lastCheck = sp.getLong("last", 0L)
        ignoredCode = sp.getLong("ignored", 0L)
        mode = sp.getInt("mode", 0)
        hour = sp.getInt("hour", 9)
        minute = sp.getInt("minute", 0)
        val code = sp.getLong("f_code", 0L)
        if (code > 0) {
            found = UpdateInfo(
                sp.getString("f_name", "") ?: "", code, sp.getLong("f_date", 0L),
                sp.getString("f_notes", "") ?: "", sp.getString("f_url", "") ?: "", sp.getLong("f_size", 0L)
            )
        }
        cleanup()
    }

    /** Apaga o APK baixado (depois de instalado ou se o usuário desistiu). Chamado a cada abertura do app. */
    fun cleanup() {
        if (downloading) return
        File(appCtx.cacheDir, "update").listFiles()?.forEach { runCatching { it.deleteRecursively() } }
    }

    // ---- configuração da busca automática -------------------------------------------------------

    fun chooseMode(m: Int) {
        mode = m
        sp.edit().putInt("mode", m).apply()
    }

    fun setTime(h: Int, min: Int) {
        hour = h
        minute = min
        sp.edit().putInt("hour", h).putInt("minute", min).apply()
    }

    fun ignoreFound() {
        val f = found ?: return
        ignoredCode = f.versionCode
        sp.edit().putLong("ignored", f.versionCode).apply()
    }

    fun unignore() {
        ignoredCode = 0L
        sp.edit().putLong("ignored", 0L).apply()
    }

    private fun todayAt(now: Long): Long = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun isDue(now: Long): Boolean = when (mode) {
        1 -> now - lastCheck > 10 * 60_000L
        2 -> {
            val t = todayAt(now)
            lastCheck < (if (t <= now) t else t - DAY_MS)
        }
        3 -> now - lastCheck >= 7 * DAY_MS && now >= todayAt(now)
        else -> false
    }

    /** Chamado quando o app abre ou volta ao primeiro plano. */
    fun autoCheckIfDue() {
        if (!::sp.isInitialized || checking || downloading) return
        if (isDue(System.currentTimeMillis())) scope.launch { check() }
    }

    // ---- verificação ------------------------------------------------------------------------------

    suspend fun check() {
        if (checking) return
        checking = true
        message = null
        try {
            val result = withContext(Dispatchers.IO) { fetchLatest() }
            lastCheck = System.currentTimeMillis()
            sp.edit().putLong("last", lastCheck).apply()
            if (result != null && result.versionCode > installedCode) {
                found = result
                sp.edit()
                    .putLong("f_code", result.versionCode).putString("f_name", result.versionName)
                    .putLong("f_date", result.publishedMs).putString("f_notes", result.notes)
                    .putString("f_url", result.url).putLong("f_size", result.size).apply()
                message = "Há uma versão nova: ${result.versionName}."
            } else {
                found = null
                sp.edit().remove("f_code").apply()
                message = "Você já está na versão mais recente."
            }
        } catch (e: UpdateException) {
            message = e.message
        } catch (e: UnknownHostException) {
            message = "Sem conexão com a internet. Tente de novo mais tarde."
        } catch (e: SocketTimeoutException) {
            message = "O GitHub demorou para responder. Tente de novo mais tarde."
        } catch (e: ConnectException) {
            message = "Sem conexão com a internet. Tente de novo mais tarde."
        } catch (e: Exception) {
            message = "Não foi possível verificar: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            checking = false
        }
    }

    private class UpdateException(msg: String) : Exception(msg)

    private fun fetchLatest(): UpdateInfo? {
        val req = Request.Builder()
            .url(API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Nuvem-Android")
            .build()
        Nuvem.http.newCall(req).execute().use { r ->
            when (r.code) {
                200 -> Unit
                404 -> throw UpdateException("Nenhuma Release encontrada. O repositório precisa ser público e ter ao menos uma Release publicada.")
                403, 429 -> throw UpdateException("O GitHub limitou as consultas por agora. Tente de novo em alguns minutos.")
                else -> throw UpdateException("O GitHub respondeu com erro HTTP ${r.code}.")
            }
            val j = JSONObject(r.body?.string() ?: throw UpdateException("Resposta vazia do GitHub."))
            val tag = j.optString("tag_name")
            // tag: v<versão>-<versionCode>
            val m = Regex("^v?(.+)-(\\d+)$").matchEntire(tag)
                ?: throw UpdateException("A Release \"$tag\" não está no formato esperado (v1.0.0-12345).")
            val assets = j.optJSONArray("assets")
            var url = ""
            var size = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                        url = a.optString("browser_download_url")
                        size = a.optLong("size", 0L)
                        break
                    }
                }
            }
            if (url.isEmpty()) throw UpdateException("A Release ${m.groupValues[1]} não tem arquivo .apk anexado.")
            return UpdateInfo(
                versionName = m.groupValues[1],
                versionCode = m.groupValues[2].toLong(),
                publishedMs = parseDate(j.optString("published_at")),
                notes = j.optString("body").trim(),
                url = url,
                size = size
            )
        }
    }

    private fun parseDate(s: String): Long = try {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)?.time ?: 0L
    } catch (e: Exception) {
        0L
    }

    // ---- download e instalação ------------------------------------------------------------------

    /** Baixa o APK dentro do app e abre o instalador do Android. [ctx] deve ser a Activity. */
    suspend fun downloadAndInstall(ctx: Context): InstallResult {
        val info = found ?: return InstallResult.Error("Nenhuma versão nova para instalar.")
        if (downloading) return InstallResult.Error("O download já está em andamento.")
        downloadError = null
        needPermissionHint = false

        if (!appCtx.packageManager.canRequestPackageInstalls()) {
            needPermissionHint = true
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${appCtx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return InstallResult.NeedPermission
        }

        downloading = true
        progress = 0f
        try {
            val file = withContext(Dispatchers.IO) { download(info) }
            val uri = FileProvider.getUriForFile(appCtx, "${appCtx.packageName}.updates", file)
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return InstallResult.Started
        } catch (e: Exception) {
            val msg = e.message ?: e.javaClass.simpleName
            downloadError = msg
            return InstallResult.Error(msg)
        } finally {
            downloading = false
            progress = null
        }
    }

    private fun download(info: UpdateInfo): File {
        if (!info.url.startsWith("https://")) throw IOException("O endereço do download não é seguro (https).")
        val dir = File(appCtx.cacheDir, "update").apply { mkdirs() }
        dir.listFiles()?.forEach { it.deleteRecursively() }
        val file = File(dir, "Nuvem.apk")

        // O GitHub redireciona para outro domínio; o OkHttp segue, mas nunca aceita voltar para http.
        val client = Nuvem.http.newBuilder()
            .followSslRedirects(false)
            .followRedirects(true)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
        val req = Request.Builder().url(info.url).header("User-Agent", "Nuvem-Android").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("O download respondeu HTTP ${r.code}.")
            val body = r.body ?: throw IOException("Download vazio.")
            val total = body.contentLength().takeIf { it > 0 } ?: info.size
            var done = 0L
            var lastUi = 0L
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (total > 0 && now - lastUi > 120) {
                            progress = (done.toFloat() / total).coerceIn(0f, 1f)
                            lastUi = now
                        }
                    }
                }
            }
            if (total > 0 && done != total) throw IOException("Download incompleto ($done de $total bytes).")
        }

        if (file.length() < 1_000_000L) throw IOException("O arquivo baixado é pequeno demais para ser o app.")
        @Suppress("DEPRECATION")
        val pkg = appCtx.packageManager.getPackageArchiveInfo(file.absolutePath, 0)?.packageName
        if (pkg != appCtx.packageName) throw IOException("O arquivo baixado não é um APK deste app.")
        return file
    }

    fun openInBrowser(ctx: Context) {
        val url = found?.url ?: return
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
