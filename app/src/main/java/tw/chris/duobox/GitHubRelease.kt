// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest

private const val PROJECT = "Chrisyin1019/Rooftop"
internal const val LATEST_API = "https://api.github.com/repos/$PROJECT/releases/latest"
internal const val RELEASES = "https://github.com/$PROJECT/releases"
internal const val MAX_APK_BYTES = 128L * 1024 * 1024
private val versionPattern = Regex("""(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})\.(0|[1-9]\d{0,5})""")

internal class UpdateError(message: String) : IOException(message)

internal fun versionNumber(name: String): Long {
    val match = versionPattern.matchEntire(name) ?: throw UpdateError("無法辨識正式版版本號")
    return match.groupValues.drop(1).fold(0L) { number, part -> number * 1_000_000 + part.toLong() }
}

internal data class GitHubRelease(
    val version: String, val notes: String, val size: Long, val sha256: String
) {
    val page get() = "$RELEASES/tag/v$version"
    val apk get() = "$RELEASES/download/v$version/TianTai-$version.apk"
    fun newerThan(installed: String) = versionNumber(version) > versionNumber(installed)
}

// Never interpret links, HTML or executable markup in remote release notes.
private fun plainNotes(body: String): String = body.take(12_000).lineSequence()
    .map { it.trim().trimStart('#').trim().replace("**", "").replace("`", "") }
    .filterNot { it.startsWith("[") || it.startsWith("APK SHA-256") }
    .joinToString("\n").replace(Regex("""\n{3,}"""), "\n\n").trim().take(2400)

internal fun parseRelease(json: String): GitHubRelease {
    val r = JSONObject(json)
    if (r.getBoolean("draft") || r.getBoolean("prerelease")) throw UpdateError("找不到 GitHub 正式版")
    val tag = r.getString("tag_name")
    val version = tag.removePrefix("v")
    versionNumber(version)
    if (tag != "v$version" || r.getString("html_url") != "$RELEASES/tag/$tag") {
        throw UpdateError("GitHub 發布來源不符")
    }
    val assets = r.getJSONArray("assets")
    val name = "TianTai-$version.apk"
    val asset = (0 until assets.length()).map { assets.getJSONObject(it) }
        .singleOrNull { it.optString("name") == name && it.optString("state") == "uploaded" }
        ?: throw UpdateError("GitHub 尚未提供可用的正式安裝檔，請稍後再試")
    val digest = asset.optString("digest")
    val size = asset.getLong("size")
    if (size !in 1..MAX_APK_BYTES || !digest.matches(Regex("sha256:[0-9a-f]{64}"))) {
        throw UpdateError("GitHub 安裝檔大小或 SHA-256 資訊不完整")
    }
    val release = GitHubRelease(version, plainNotes(r.optString("body", "")), size, digest.substringAfter(':'))
    if (asset.getString("browser_download_url") != release.apk) throw UpdateError("安裝檔連結不符")
    return release
}

internal fun allowedAssetRedirect(uri: URI): Boolean =
    uri.scheme == "https" && uri.port in setOf(-1, 443) && uri.rawUserInfo == null &&
        uri.host in setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com",
            "github-releases.githubusercontent.com")

internal fun copyVerifiedApk(
    release: GitHubRelease, input: InputStream, output: OutputStream, progress: (Long) -> Unit
) {
    val md = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(64 * 1024)
    var copied = 0L
    while (true) {
        val n = input.read(buf)
        if (n < 0) break
        copied += n
        if (copied > release.size) throw UpdateError("下載超出預期大小，已停止")
        md.update(buf, 0, n)
        output.write(buf, 0, n)
        progress(copied)
    }
    if (copied != release.size) throw UpdateError("下載不完整，請重新下載")
    val hex = md.digest().joinToString("") { "%02x".format(it) }
    if (hex != release.sha256) throw UpdateError("SHA-256 核對失敗，已捨棄安裝檔")
}

internal data class InstallIdentity(
    val id: String, val version: String?, val code: Long, val signers: Set<String>
)

internal fun verifyUpgrade(installed: InstallIdentity, candidate: InstallIdentity, expected: String) {
    if (candidate.id != installed.id || candidate.version != expected || candidate.code <= installed.code ||
        installed.version == null || versionNumber(expected) <= versionNumber(installed.version)) {
        throw UpdateError("安裝檔套件或版本不符，無法升級")
    }
    if (installed.signers.isEmpty() || candidate.signers != installed.signers) {
        throw UpdateError("簽章與目前的天台不同，已停止安裝。請使用原本的發行來源。")
    }
}
