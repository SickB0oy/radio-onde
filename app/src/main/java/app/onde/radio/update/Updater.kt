package app.onde.radio.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import app.onde.radio.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Où en est la mise à jour. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val version: String, val url: String, val size: Long, val notes: String) : UpdateState
    data class Downloading(val version: String, val progress: Float) : UpdateState
    data class Installing(val version: String) : UpdateState
    /** Android demande d'abord l'autorisation « Installer des applis inconnues » pour Radio Onde. */
    data class NeedsPermission(val update: Available) : UpdateState
    data class Failed(val message: String, val retry: Available?) : UpdateState
}

@Serializable
private data class GhAsset(val name: String, val browser_download_url: String, val size: Long = 0)

@Serializable
private data class GhRelease(
    val tag_name: String,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GhAsset> = emptyList(),
)

/**
 * Mises à jour directement depuis l'appli, à partir des versions publiées sur GitHub.
 *
 * Uniquement dans la version GitHub (BuildConfig.SELF_UPDATE) : sur Google Play,
 * c'est le Store qui met à jour l'appli, et l'autorisation d'installer des applis y est interdite.
 */
class Updater(private val context: Context, private val http: OkHttpClient, private val scope: CoroutineScope) {

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** La version proposée a été écartée par l'utilisateur pour cette ouverture de l'appli. */
    private val _dismissed = MutableStateFlow<String?>(null)
    val dismissed: StateFlow<String?> = _dismissed.asStateFlow()

    private var job: Job? = null
    private val json = Json { ignoreUnknownKeys = true }
    private val dir get() = File(context.cacheDir, "updates")

    val enabled: Boolean get() = BuildConfig.SELF_UPDATE

    fun dismiss(version: String) {
        _dismissed.value = version
    }

    /** [manual] : demandé depuis les réglages (on affiche aussi « à jour » et les erreurs). */
    fun check(manual: Boolean = false) {
        if (!enabled) return
        val s = _state.value
        if (s is UpdateState.Checking || s is UpdateState.Downloading || s is UpdateState.Installing) return
        job = scope.launch {
            _state.value = UpdateState.Checking
            val result = runCatching { fetchLatest() }
            _state.value = result.fold(
                onSuccess = { it ?: if (manual) UpdateState.UpToDate else UpdateState.Idle },
                onFailure = {
                    if (manual) UpdateState.Failed("Impossible de vérifier les mises à jour. Vérifie ta connexion.", null)
                    else UpdateState.Idle
                },
            )
            // Anciens fichiers téléchargés : inutiles une fois la mise à jour faite.
            if (result.getOrNull() == null) withContext(Dispatchers.IO) { dir.deleteRecursively() }
        }
    }

    private suspend fun fetchLatest(): UpdateState.Available? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        val body = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body?.string() ?: throw IOException("Réponse vide")
        }
        val release = json.decodeFromString(GhRelease.serializer(), body)
        if (release.draft || release.prerelease) return@withContext null
        val version = release.tag_name.removePrefix("v").trim()
        if (!isNewer(version, BuildConfig.VERSION_NAME)) return@withContext null
        // Sécurité : on n'accepte qu'un fichier publié dans les versions officielles du dépôt.
        val apk = release.assets.firstOrNull {
            it.name == APK_NAME && it.browser_download_url.startsWith("https://github.com/$REPO/releases/download/")
        } ?: return@withContext null
        UpdateState.Available(version, apk.browser_download_url, apk.size, cleanNotes(release.body))
    }

    /** Télécharge puis installe. */
    fun install(update: UpdateState.Available) {
        if (!enabled) return
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsPermission(update)
            return
        }
        job?.cancel()
        job = scope.launch {
            _state.value = UpdateState.Downloading(update.version, 0f)
            try {
                val file = download(update)
                if (!isGenuine(file)) {
                    file.delete()
                    _state.value = UpdateState.Failed(
                        "Le fichier téléchargé n'est pas signé par Radio Onde : installation annulée.",
                        null,
                    )
                    return@launch
                }
                _state.value = UpdateState.Installing(update.version)
                withContext(Dispatchers.IO) { commit(file) }
            } catch (e: Exception) {
                if (!isActive) return@launch
                _state.value = UpdateState.Failed(
                    "Le téléchargement a échoué. Vérifie ta connexion et réessaie.",
                    update,
                )
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _state.value = UpdateState.Idle
    }

    /** Ouvre le réglage Android « Installer des applis inconnues » pour Radio Onde. */
    fun openPermissionSettings() {
        if (Build.VERSION.SDK_INT < 26) return
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** À l'arrivée dans l'appli : si l'autorisation vient d'être donnée, on reprend la mise à jour. */
    fun onResume() {
        val s = _state.value
        if (s is UpdateState.NeedsPermission &&
            (Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls())
        ) {
            install(s.update)
        }
    }

    private suspend fun download(update: UpdateState.Available): File = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val target = File(dir, "RadioOnde-${update.version}.apk")
        if (update.size > 0 && target.length() == update.size) return@withContext target
        val part = File(dir, target.name + ".part")
        part.delete()
        http.newCall(Request.Builder().url(update.url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("Réponse vide")
            val total = body.contentLength().takeIf { it > 0 } ?: update.size
            body.byteStream().use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var lastShown = -1
                    while (true) {
                        if (!isActive) throw IOException("Annulé")
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (total > 0) {
                            val percent = (done * 100 / total).toInt()
                            if (percent != lastShown) {
                                lastShown = percent
                                _state.value = UpdateState.Downloading(update.version, done.toFloat() / total)
                            }
                        }
                    }
                }
            }
            if (update.size > 0 && part.length() != update.size) throw IOException("Fichier incomplet")
        }
        if (!part.renameTo(target)) throw IOException("Écriture impossible")
        target
    }

    /**
     * Le fichier est bien Radio Onde, signé avec la même clé que l'appli installée.
     * (Android le vérifie aussi à l'installation ; on refuse plus tôt, avec un message clair.)
     */
    private suspend fun isGenuine(file: File): Boolean = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES else 0
        val archive = pm.getPackageArchiveInfo(file.path, flags) ?: return@withContext false
        if (archive.packageName != context.packageName) return@withContext false
        if (Build.VERSION.SDK_INT < 28) return@withContext true
        fun signers(info: android.content.pm.PackageInfo?): Set<String>? =
            info?.signingInfo?.apkContentsSigners?.map { sig ->
                sig.toByteArray().joinToString("") { "%02x".format(it) }
            }?.toSet()?.takeIf { it.isNotEmpty() }
        val theirs = signers(archive)
        val ours = signers(pm.getPackageInfo(context.packageName, flags))
        // Certificat illisible sur ce téléphone : Android fera de toute façon la vérification.
        theirs == null || ours == null || theirs == ours
    }

    /** Confie l'APK à l'installateur d'Android, qui demande confirmation à l'utilisateur. */
    private fun commit(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("base.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(context, sessionId, intent, flags)
            session.commit(pending.intentSender)
        }
    }

    internal fun onInstallResult(status: Int, message: String?) {
        val current = _state.value
        val version = (current as? UpdateState.Installing)?.version
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> Unit // la confirmation d'Android est affichée
            PackageInstaller.STATUS_SUCCESS -> _state.value = UpdateState.Idle // l'appli redémarre
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = UpdateState.Idle // « Annuler » touché
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> _state.value = UpdateState.Failed(
                "Android refuse cette mise à jour (signature différente). " +
                    "Télécharge la nouvelle version depuis GitHub.",
                null,
            )
            PackageInstaller.STATUS_FAILURE_STORAGE -> _state.value = UpdateState.Failed(
                "Pas assez de place sur le téléphone pour installer la mise à jour.",
                null,
            )
            else -> _state.value = UpdateState.Failed(
                "L'installation a échoué" + (version?.let { " (version $it)" } ?: "") + ".",
                null,
            )
        }
    }

    companion object {
        const val REPO = "SickB0oy/radio-onde"
        const val APK_NAME = "RadioOnde.apk"

        /** « 0.10.0 » est plus récent que « 0.9.6 » : on compare nombre par nombre. */
        fun isNewer(candidate: String, current: String): Boolean {
            fun parts(v: String) = v.split('.', '-', '+').map { p -> p.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
            val a = parts(candidate)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }

        /** Notes de version GitHub sans le jargon technique (liens de comparaison, « Full Changelog »). */
        private fun cleanNotes(body: String?): String =
            body.orEmpty().lines()
                .filterNot { it.contains("Full Changelog", true) || it.startsWith("## What's Changed") || it.startsWith("**") }
                .joinToString("\n").trim()
    }
}

/** Reçoit le résultat de l'installation (confirmation demandée, réussite ou échec). */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            confirm?.let {
                runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
        val app = context.applicationContext as? app.onde.radio.OndeApp ?: return
        app.updater.onInstallResult(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }
}
