// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Paths and delete functions are created locally from the user's current
// selection. No incoming Intent or receipt ever supplies a deletion target.
data class Stamp(val name: String, val size: Long, val modified: Long, val key: String)
data class Original(
    val stamp: Stamp,
    val inspect: () -> Stamp?,
    val open: () -> InputStream,
    val erase: () -> Boolean,
)

fun localOriginal(root: File, file: File): Original {
    fun inspect(): Stamp? {
        if (!file.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()) || !file.toPath().startsWith(root.toPath())) return null
        val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (!attrs.isRegularFile) return null
        return Stamp(file.name, attrs.size(), attrs.lastModifiedTime().toMillis(), attrs.fileKey().toString())
    }
    return Original(checkNotNull(inspect()) { "找不到原檔，請重新選取" }, ::inspect, file::inputStream, file::delete)
}

suspend fun fingerprint(input: InputStream, changed: (Long) -> Unit = {}): ByteArray = input.use {
    val hash = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(128 * 1024)
    var bytes = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val n = it.read(buffer)
        if (n < 0) break
        hash.update(buffer, 0, n)
        bytes += n
        changed(bytes)
    }
    hash.digest()
}

data class Cleanup(val total: Int, val deleted: Int, val explanation: String) {
    val message get() = when (deleted) {
        total -> "已轉移 $total 個檔案，來源原檔已刪除。"
        0 -> "已接收 $total 個檔案，來源原檔全部保留。$explanation"
        else -> "已接收 $total 個檔案。來源已刪除 $deleted 個，另有 ${total-deleted} 個未刪除。$explanation"
    }
}

// Called only after a validated, successful receipt. Check the entire batch
// before removing any source, and check each identity again just before delete.
suspend fun finishMove(
    originals: List<Original>,
    proof: List<ByteArray>,
    progress: (Int, Long) -> Unit,
    authorized: () -> Boolean
): Cleanup {
    val total = originals.size
    fun keep(msg: String) = Cleanup(total, 0, msg)
    if (total == 0 || proof.size != total || !authorized()) return keep("請檢查兩個空間的連接。")
    for ((i, src) in originals.withIndex()) {
        currentCoroutineContext().ensureActive()
        val unchanged = try {
            src.inspect() == src.stamp && fingerprint(src.open()) { progress(i, it) }.contentEquals(proof[i])
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { false }
        if (!unchanged) return keep("原檔已變更或讀取權限失效，請重新確認。")
    }
    currentCoroutineContext().ensureActive()
    if (!authorized() || originals.any { runCatching { it.inspect() }.getOrNull() != it.stamp })
        return keep("來源狀態或連接已改變，請重新確認。")
    var count = 0
    for (src in originals) {
        currentCoroutineContext().ensureActive()
        val removed = runCatching { authorized() && src.inspect() == src.stamp && src.erase() }.getOrDefault(false)
        if (!removed) break
        count++
    }
    return Cleanup(total, count, if (count == total) "" else "請到來源的「檔案」或相簿確認剩餘項目，檢查刪除權限。")
}
