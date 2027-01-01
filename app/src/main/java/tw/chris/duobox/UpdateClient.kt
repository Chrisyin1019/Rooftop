// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import kotlinx.coroutines.*
import org.json.JSONException
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.SocketTimeoutException
import javax.net.ssl.HttpsURLConnection

private const val MAX_JSON = 512 * 1024

// Requests contain no account token, file metadata or device identifiers.
private fun <T> fetch(address: String, asset: Boolean, job: Job, block: (HttpsURLConnection) -> T): T {
    var uri = URI(address)
    repeat(4) {
        job.ensureActive()
        val connection = uri.toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", "TianTai-Android")
            connection.setRequestProperty("Accept", if (asset) "application/octet-stream" else "application/vnd.github+json")
            connection.setRequestProperty("Accept-Encoding", "identity")
            when (val code = connection.responseCode) {
                200 -> return block(connection)
                301, 302, 303, 307, 308 -> {
                    val next = connection.getHeaderField("Location")?.let { uri.resolve(it) }
                    if (!asset || next == null || !allowedAssetRedirect(next)) throw UpdateError("已阻止非預期的下載轉址")
                    uri = next
                }
                403, 429 -> throw UpdateError("GitHub 限制了這次請求，請稍後再試或開啟發布頁")
                404 -> throw UpdateError("找不到 GitHub 正式版或安裝檔，請稍後再試")
                else -> throw UpdateError("GitHub 暫時無法回應（HTTP $code）")
            }
        } finally {
            connection.disconnect()
        }
    }
    throw UpdateError("下載轉址次數過多")
}

private fun PackageInfo.identity(): InstallIdentity = InstallIdentity(
    packageName, versionName, longVersionCode,
    signingInfo?.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
)

@Suppress("DEPRECATION")
private fun verifyPackage(context: Context, apk: File, release: GitHubRelease) {
    val pm = context.packageManager
    val flags = PackageManager.GET_SIGNING_CERTIFICATES
    val current = pm.getPackageInfo(context.packageName, flags)
    val candidate = pm.getPackageArchiveInfo(apk.path, flags) ?: throw UpdateError("無法驗證安裝檔簽章")
    verifyUpgrade(current.identity(), candidate.identity(), release.version)
}

internal suspend fun latestRelease(): GitHubRelease = withContext(Dispatchers.IO) {
    withTimeout(30_000) {
        val task = currentCoroutineContext().job
        fetch(LATEST_API, false, task) { conn ->
            val body = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    task.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    if (body.size() + n > MAX_JSON) throw UpdateError("GitHub 回應過大")
                    body.write(buf, 0, n)
                }
            }
            parseRelease(body.toString("UTF-8"))
        }
    }
}

internal suspend fun downloadUpdate(context: Context, release: GitHubRelease, progress: (Long) -> Unit): File =
    withContext(Dispatchers.IO) {
        withTimeout(10 * 60_000L) {
            val task = currentCoroutineContext().job
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            // A voluntary update should not evict other apps' cached files to make space.
            @Suppress("UsableSpace")
            if (dir.usableSpace < release.size + (8L shl 20)) throw UpdateError("儲存空間不足，請清出空間後再試")
            val temp = File.createTempFile("download-", ".apk", dir)
            var accepted = false
            try {
                fetch(release.apk, true, task) { conn ->
                    if (conn.contentLengthLong >= 0 && conn.contentLengthLong != release.size)
                        throw UpdateError("下載大小與 GitHub 不符")
                    conn.inputStream.use { input ->
                        temp.outputStream().use { output ->
                            copyVerifiedApk(release, input, output) {
                                task.ensureActive()
                                progress(it)
                            }
                            output.fd.sync()
                        }
                    }
                }
                task.ensureActive()
                verifyPackage(context, temp, release)
                task.ensureActive()
                accepted = true
                temp
            } finally {
                if (!accepted) temp.delete()
            }
        }
    }

internal fun updateMessage(e: Exception) = when (e) {
    is UpdateError -> e.message ?: "無法驗證更新"
    is JSONException -> "GitHub 發布資料格式不完整，請開啟發布頁確認"
    is SocketTimeoutException, is TimeoutCancellationException -> "連線逾時，請稍後再試"
    is java.net.UnknownHostException -> "無法連線至 GitHub，請檢查網路或工作空間的連線限制"
    is javax.net.ssl.SSLException -> "無法驗證 GitHub 的安全連線，請檢查時間與網路"
    else -> "無法完成更新，請檢查網路和可用空間，或開啟 GitHub 發布頁"
}
