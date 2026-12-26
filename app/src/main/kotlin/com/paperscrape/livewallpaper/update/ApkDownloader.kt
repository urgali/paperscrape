package com.paperscrape.livewallpaper.update

import com.paperscrape.livewallpaper.MAX_HTTP_BODY_CHARS
import com.paperscrape.livewallpaper.readAtMost
import com.paperscrape.livewallpaper.ui.MissingApp
import com.paperscrape.livewallpaper.ui.startActivityOrSay
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PackageInfo
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * Which part of the update the flow is in right now.
 *
 * Downloading and verifying are two different waits and the second is not instant: after the last
 * byte arrives there is still a digest to compare and a ~3 MB package to parse before anything can
 * be offered to the installer. Reporting both means the UI can stop claiming to be downloading
 * something it has already finished downloading.
 */
sealed interface DownloadPhase {

    /** Bytes are arriving. [percent] is 0..100, or -1 while the total size is unknown. */
    data class Downloading(val percent: Int) : DownloadPhase

    /** Every byte has arrived; the digest and the package itself are being checked. */
    data object Verifying : DownloadPhase
}

/** How a download ended. */
sealed interface UpdateDownloadResult {

    /** Downloaded, hashed, and the hash matched the release's own checksum file. */
    data class Verified(val apk: File) : UpdateDownloadResult

    /** The release has no APK named the way the workflow names them. */
    data object NoApkAsset : UpdateDownloadResult

    /**
     * The APK is there but its checksum file is not, or holds no readable hash.
     *
     * A hard stop, not a warning. The alternative is installing a file whose integrity nothing
     * established, which is the one thing this whole path exists to avoid.
     */
    data object NoChecksumAsset : UpdateDownloadResult

    /** The bytes that arrived are not the bytes the release published. */
    data object ChecksumMismatch : UpdateDownloadResult

    /** Offline, timed out, an error response, a truncated transfer. */
    data object Failed : UpdateDownloadResult
}

/**
 * Downloads a release's APK and proves it is the file the release published, before anything is
 * offered to the system installer.
 *
 * Uses `HttpURLConnection` and no new library, the same as [UpdateChecker] and
 * [com.paperscrape.livewallpaper.weather.WeatherHttp]: the app has no HTTP client
 * dependency. The download goes to the app's own cache directory, which means the system can
 * reclaim it and a failed or abandoned attempt costs nothing permanent.
 */
object ApkDownloader {

    private const val CONNECT_TIMEOUT_MS = 15000
    private const val READ_TIMEOUT_MS = 30000
    private const val BUFFER_BYTES = 64 * 1024

    /** Where downloads live. One file, replaced each time, so old attempts cannot accumulate. */
    private fun apkFileFor(context: Context, tagName: String): File =
        File(updateCacheDir(context), ReleaseAssets.apkNameFor(tagName))

    private fun updateCacheDir(context: Context): File =
        File(context.cacheDir, "updates").apply { mkdirs() }

    /**
     * Clears any previously downloaded APK. Called before a download and when a downloaded file is
     * rejected; the file handed to the installer stays until it is installed ([pruneInstalled]) or
     * the next download.
     */
    private fun clearCache(context: Context) {
        updateCacheDir(context).listFiles()?.forEach { it.delete() }
    }

    /**
     * Deletes every downloaded APK whose release is not newer than the one running, and anything
     * else in the downloads folder that is not a release's APK. Run off the main thread when the app
     * starts.
     *
     * The file handed to the installer has to outlive the handover -- the installer reads it through
     * the `FileProvider` while its own screen is open -- so nothing deletes it then, and once installed
     * it would stay in the cache until the next download, about 2.9 MB for a file with no
     * further use. When the running version is at least the file's, the install has happened (or a
     * newer one has): the file goes. One newer than the running version is an install that may still
     * be pending, and it stays.
     */
    fun pruneInstalled(context: Context, installedVersionName: String): Int =
        pruneInstalledIn(updateCacheDir(context), installedVersionName)

    /** [pruneInstalled] on a directory, with no `Context`, for the JVM tests. Returns how many files it deleted. */
    internal fun pruneInstalledIn(dir: File, installedVersionName: String): Int {
        val installed = AppVersion.parse(installedVersionName) ?: return 0
        var deleted = 0
        for (file in dir.listFiles() ?: return 0) {
            val version = ReleaseAssets.tagOfApkName(file.name)?.let { AppVersion.parse(it) }
            if ((version == null || version <= installed) && file.delete()) deleted++
        }
        return deleted
    }

    /**
     * Fetches the checksum first, then the APK, then compares.
     *
     * The checksum comes first deliberately: if it is missing there is no point spending a user's
     * data on an APK that could not be installed anyway.
     *
     * **Nothing here touches the disk on the caller's thread**, which is the settings screen's main
     * thread: clearing the folder and finding where the file goes are on the IO dispatcher with the
     * download.
     *
     * [onPhase] is called from a background dispatcher, so it must be safe to call from there; the
     * Advanced screen writes Compose snapshot state, which is.
     */
    suspend fun downloadAndVerify(
        context: Context,
        info: UpdateInfo,
        onPhase: (DownloadPhase) -> Unit,
    ): UpdateDownloadResult {
        val apkAsset = info.apkAsset ?: return UpdateDownloadResult.NoApkAsset
        val checksumAsset = info.checksumAsset ?: return UpdateDownloadResult.NoChecksumAsset
        return withContext(Dispatchers.IO) {
            clearCache(context)
            downloadAndVerifyTo(
                apkUrl = apkAsset.downloadUrl,
                checksumUrl = checksumAsset.downloadUrl,
                target = apkFileFor(context, info.tagName),
                onPhase = onPhase,
            )
        }
    }

    /** [clearCache] on the IO dispatcher, for a caller on the main thread: the settings screen turning a download away. */
    suspend fun discard(context: Context) = withContext(Dispatchers.IO) { clearCache(context) }

    /**
     * The whole download, with no `Context` anywhere in it, so the parts that actually go wrong can
     * be tested on the JVM against a local HTTP server: an error response, a truncated body, a
     * checksum that does not match, a server that sends no `Content-Length`, and cancellation.
     *
     * [downloadAndVerify], with the `Context`, picks the release's two files ([UpdateDownloadResult.NoApkAsset],
     * [UpdateDownloadResult.NoChecksumAsset]), clears the folder and decides where the file goes; the network and
     * the comparison are here.
     */
    internal suspend fun downloadAndVerifyTo(
        apkUrl: String,
        checksumUrl: String,
        target: File,
        onPhase: (DownloadPhase) -> Unit,
    ): UpdateDownloadResult = withContext(Dispatchers.IO) {
        val checksumText = fetchText(checksumUrl) ?: return@withContext UpdateDownloadResult.Failed
        val expected = ChecksumFile.parse(checksumText) ?: return@withContext UpdateDownloadResult.NoChecksumAsset

        val actual = downloadHashing(apkUrl, target, onPhase)
            ?: return@withContext UpdateDownloadResult.Failed

        // Every byte has arrived. Say so before the comparison rather than after: on a slow device
        // the digest comparison and the caller's package parse are a visible pause, and a UI still
        // reading "Downloading..." through it is the reason a stall is indistinguishable from
        // progress.
        onPhase(DownloadPhase.Verifying)

        if (!ChecksumFile.matches(expected, actual)) {
            // A file that failed verification is deleted rather than left on disk: nothing should
            // be able to reach the installer by pointing at a leftover.
            target.delete()
            return@withContext UpdateDownloadResult.ChecksumMismatch
        }
        UpdateDownloadResult.Verified(target)
    }

    private fun fetchText(url: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = open(url)
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            // Bounded like every other body this app reads: a checksum file is one line, and an
            // uncapped read here would be the one HTTP body this app reads with no cap at all.
            connection.inputStream.bufferedReader().use { it.readAtMost(MAX_HTTP_BODY_CHARS) }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Streams the download to [target] while hashing it in the same pass, and returns the digest.
     *
     * Hashing as the bytes arrive rather than re-reading the finished file keeps a ~3 MB APK from
     * being read twice, and means the digest describes exactly what was written.
     */
    private suspend fun downloadHashing(url: String, target: File, onPhase: (DownloadPhase) -> Unit): String? {
        var connection: HttpURLConnection? = null
        return try {
            target.parentFile?.mkdirs()
            connection = open(url)
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val total = connection.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastReported = Int.MIN_VALUE

            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    while (true) {
                        // Cancelling the screen cancels the transfer; the partial file is
                        // deleted on the way out (below), and the next attempt clears the
                        // cache first anyway.
                        coroutineContext.ensureActive()
                        // `< 0` rather than `<= 0`: `InputStream.read` returns 0 only for a
                        // zero-length buffer, and treating 0 as end-of-stream would turn a
                        // stream that returned it into a silently truncated download whenever the
                        // server sent no Content-Length for the size check to catch.
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        downloaded += read
                        val percent = if (total > 0) ((downloaded * 100) / total).toInt() else -1
                        if (percent != lastReported) {
                            lastReported = percent
                            onPhase(DownloadPhase.Downloading(percent))
                        }
                    }
                }
            }
            // A transfer that ended early still produces a digest, and it will not match -- but
            // catching it here says "download failed" rather than "the release is corrupt".
            if (total > 0 && downloaded != total) {
                target.delete()
                return null
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (cancellation: CancellationException) {
            // Deliberate, and deliberately **not** claimed to fix anything: removing this
            // branch changes no observable behaviour, because `withContext` re-throws on a
            // cancelled job whatever this function returns, and the suite passes without it
            // (a mutation shows it). It is here because the generic `catch (Exception)`
            // below would otherwise swallow a `CancellationException`, and the first edit that
            // adds work after that catch would turn a cancelled download into a silent success.
            target.delete()
            throw cancellation
        } catch (_: Exception) {
            target.delete()
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PaperScrape-Updater")
            setRequestProperty("Accept", "application/octet-stream")
        }
}

/**
 * Hands a verified APK to Android's own installer.
 *
 * **Nothing here installs anything.** Android shows its own confirmation, the user accepts or
 * declines it, and declining is a normal outcome that leaves the app exactly as it was. There is
 * no silent-install path and no attempt to find one: an app that sideloads its own updates without
 * the user seeing the system prompt is malware behaviour regardless of intent.
 */
object ApkInstaller {

    /**
     * Whether this app is currently allowed to ask the system to install a package.
     *
     * Since API 26 the "unknown sources" decision is per-app rather than global, so it is a
     * question with an answer here rather than a device-wide setting to send the user hunting for.
     */
    fun canRequestInstalls(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /** The settings page where the user grants that permission, scoped to this app. */
    fun installPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).setData("package:${context.packageName}".toUri())

    /**
     * **The last safety check on a downloaded file** ([ApkSafety.verdict]: its package, its version and its
     * signature against the installed copy's), **on the IO dispatcher**. It parses the whole package twice and
     * checks its signature over every byte -- a few hundred milliseconds on a slow phone -- and the settings
     * screen asks it from its main thread, where that long a wait freezes "Verifying..." and can make Android
     * say the app is not responding.
     */
    suspend fun verdict(context: Context, apk: File): InstallVerdict = withContext(Dispatchers.IO) {
        ApkSafety.verdict(
            expectedPackage = context.packageName,
            installedVersionCode = installedVersionCode(context),
            downloaded = identify(context, apk),
            signedByThisApp = signedByThisApp(context, apk),
        )
    }

    /** What the downloaded file claims to be, read without installing it. */
    private fun identify(context: Context, apk: File): ApkIdentity? {
        val info = context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0) ?: return null
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        return ApkIdentity(info.packageName, versionCode)
    }

    /**
     * Whether [apk] carries the same signing certificate as the copy of this app already installed.
     *
     * `null` when either side cannot be read, which the verdict treats as "not verified" rather than
     * as permission: an unreadable signature is exactly the case not to wave through.
     *
     * **The file is read with `GET_SIGNATURES` beside `GET_SIGNING_CERTIFICATES` on Android 9 and 10**:
     * there `getPackageArchiveInfo` collects a file's certificates only for the old flag, and with the new
     * one alone `signingInfo` comes back empty: the verdict would be "not signed by whoever built the copy on
     * this phone" for every release. From Android 11 either flag collects them. Measured on the BV6600
     * (Android 10): `signingInfo` null with the new flag alone, present with both.
     */
    fun signedByThisApp(context: Context, apk: File): Boolean? {
        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archiveFlag = if (Build.VERSION.SDK_INT in Build.VERSION_CODES.P until Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION")
            flag or PackageManager.GET_SIGNATURES
        } else {
            flag
        }
        val downloaded = context.packageManager.getPackageArchiveInfo(apk.absolutePath, archiveFlag) ?: return null
        val installed = runCatching {
            context.packageManager.getPackageInfo(context.packageName, flag)
        }.getOrNull() ?: return null
        val downloadedCerts = certificatesOf(downloaded) ?: return null
        val installedCerts = certificatesOf(installed) ?: return null
        if (downloadedCerts.isEmpty() || installedCerts.isEmpty()) return null
        return downloadedCerts == installedCerts
    }

    /** A package's signing certificates as a comparable set, or `null` if it has none readable. */
    private fun certificatesOf(info: PackageInfo): Set<String>? {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return null
            if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return null
        return signatures.map { it.toCharsString() }.toSet()
    }

    /** This app's own installed version code, to compare a download against. */
    private fun installedVersionCode(context: Context): Long {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    /**
     * Opens the system installer for [apk].
     *
     * The file lives in the app's cache, which no other process can read by path, so it is shared
     * through a `FileProvider` content URI with a read grant attached to the intent -- the only
     * way to pass a file to the installer since `file://` URIs were banned in API 24.
     *
     * On a phone with no app that installs packages -- a work profile, a kiosk -- the start throws
     * `ActivityNotFoundException`, which would close the settings: it says so instead
     * ([MissingApp.INSTALLER]), and the settings stay as they were.
     */
    fun launchInstall(context: Context, apk: File) {
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivityOrSay(intent, MissingApp.INSTALLER)
    }
}
