// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.CrossProfileApps
import android.net.Uri
import android.os.Build
import android.os.UserHandle
import android.os.UserManager
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import java.io.File
import java.io.FileNotFoundException

class ShareProvider : FileProvider() {
    override fun openFile(uri: Uri, mode: String) =
        if (mode == "r") super.openFile(uri, mode) else throw FileNotFoundException("唯讀")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("唯讀")
}

data class Spaces(val work: Boolean, val target: UserHandle?, val allowed: Boolean, val canAsk: Boolean, val paused: Boolean = false, val locked: Boolean = false) {
    val here get() = if (work) "工作空間" else "個人空間"
    val there get() = if (work) "個人空間" else "工作空間"
    val ready get() = target != null && allowed && !paused && !locked
}

fun Context.spaces(): Spaces {
    val cp = getSystemService(CrossProfileApps::class.java)
    val users = getSystemService(UserManager::class.java)
    val work = users?.isManagedProfile == true
    return try {
        val target = cp?.targetUserProfiles?.filter { user ->
            Build.VERSION.SDK_INT < 35 || if (work) !cp.isProfile(user) else cp.isManagedProfile(user)
        }?.singleOrNull()
        val paused = !work && target != null && users?.isQuietModeEnabled(target) == true
        val locked = !paused && target != null && users?.isUserUnlocked(target) == false
        Spaces(work, target, cp?.canInteractAcrossProfiles() == true, cp?.canRequestInteractAcrossProfiles() == true, paused, locked)
    } catch (_: RuntimeException) { Spaces(work, null, false, false) }
}

fun File.mime(): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension.lowercase())
    ?: "application/octet-stream"

fun Context.readUri(file: File): Uri = FileProvider.getUriForFile(this, "$packageName.files", file)

fun Activity.openItem(file: File) {
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(readUri(file), file.mime())
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(view, "開啟檔案"))
}

fun Activity.sendItems(files: List<File>, direct: Boolean, move: MoveEnvelope? = null) {
    require(files.isNotEmpty() && files.size <= 150) { "一次最多分享 150 個檔案，更多請先打包 ZIP" }
    require(files.all { it.isFile }) { "請先將資料夾打包成 ZIP" }
    // CrossProfileApps starts the explicit Intent without the profile URI
    // rewrite performed by Android's chooser. Scope only our own, read-only
    // FileProvider URIs to the sender. Android UserHandle.PER_USER_RANGE
    // is 100000. Never assume the work profile is user 10 or the parent is 0.
    val source = android.os.Process.myUid() / 100_000
    val uris = files.mapTo(ArrayList()) {
        val uri = readUri(it)
        if (direct) uri.buildUpon().encodedAuthority("$source@${uri.encodedAuthority}").build()
        else uri
    }
    require(uris.sumOf { it.toString().length } < 90000) { "檔案路徑太長，請先打包 ZIP" }
    val types = files.map { it.mime() }.distinct()
    val common = types.map { it.substringBefore('/') }.distinct().singleOrNull()
    val intent = Intent().apply {
        type = types.singleOrNull() ?: common?.let { "$it/*" } ?: "*/*"
        if (uris.size == 1) {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            action = Intent.ACTION_SEND_MULTIPLE
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        clipData = ClipData(getString(R.string.app_name), types.toTypedArray(), ClipData.Item(uris.first())).also {
            for (i in 1 until uris.size) it.addItem(ClipData.Item(uris[i]))
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    if (!direct) {
        require(move==null)
        startActivity(Intent.createChooser(intent, "分享檔案"))
        return
    }
    val destination = spaces()
    check(destination.ready) { "請先連接兩個空間，或使用系統分享" }
    if (move!=null) {
        check(move.peer==destination.target) { "目標空間已變更，請重新選取" }
        move.addTo(intent)
    }
    intent.setClass(this, MainActivity::class.java)
    // Keep the two singleTask activities in their own profile tasks. Passing
    // this Activity as the caller attaches the peer to our task. Sending back
    // then clears the sender and its pending receipt before it can finish.
    getSystemService(CrossProfileApps::class.java)!!.startActivity(intent, destination.target!!, null)
}

data class Incoming(val items: List<Uri>, val text: String? = null, val move: MoveEnvelope? = null) {
    val label get() = if (items.isEmpty()) "一則文字" else "${items.size} 個檔案"
}
fun Intent.incoming(ctx: Context): Incoming? {
    if (action != Intent.ACTION_SEND && action != Intent.ACTION_SEND_MULTIPLE) return null
    val list = linkedSetOf<Uri>()
    if (action == Intent.ACTION_SEND_MULTIPLE) {
        IntentCompat.getParcelableArrayListExtra(this, Intent.EXTRA_STREAM, Uri::class.java)?.let { list.addAll(it) }
    } else {
        IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)?.let { list.add(it) }
    }
    clipData?.let { data -> for (i in 0 until data.itemCount) data.getItemAt(i).uri?.let { list.add(it) } }
    require(list.size <= 500) { "一次最多接收 500 個檔案" }
    require(list.all { it.scheme == "content" && !it.authority.isNullOrBlank() }) { "請透過系統選檔器重新分享" }
    if (list.isNotEmpty()) return Incoming(list.toList(),move=moveEnvelope(ctx,list.toList()))
    val text = getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        ?: clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
    require(!text.isNullOrBlank()) { "沒有可讀取的檔案，請重新分享" }
    return Incoming(emptyList(), text)
}
