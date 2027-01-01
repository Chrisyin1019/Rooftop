// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.net.toUri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

@Composable
internal fun UpdateDialog(activity: MainActivity, updates: Updates, close: () -> Unit) {
    val state = updates.state
    val release = when (state) {
        is UpdateState.Found -> state.release
        is UpdateState.Ready -> state.release
        is UpdateState.Downloading -> state.release
        else -> null
    }
    val current = BuildConfig.VERSION_NAME
    val newer = release?.newerThan(current) == true
    val busy = state is UpdateState.Checking || state is UpdateState.Downloading
    var hint by remember(state::class) { mutableStateOf("") }
    fun canInstall() = runCatching { activity.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    var allowed by remember(state::class) { mutableStateOf(state is UpdateState.Ready && canInstall()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        allowed = canInstall()
        hint = if (allowed) "" else "尚未允許安裝。若工作空間限制安裝，請在個人空間更新或洽管理員。"
    }
    fun install(file: File) {
        if (!canInstall()) {
            allowed = false
            try {
                permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.fromParts("package", activity.packageName, null)))
            } catch (_: Exception) {
                hint = "無法開啟安裝設定，請從 GitHub 發布頁下載或洽管理員。"
            }
            return
        }
        if (!file.isFile || file.length() != release?.size) {
            hint = "暫存檔已失效。請關閉後重新檢查更新。"
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(activity.readUri(file), "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(intent)
        } catch (_: Exception) {
            hint = "Android 無法啟動安裝程式，請從 GitHub 發布頁下載或洽管理員。"
        }
    }

    AlertDialog(onDismissRequest = close,
        title = { Text(when (state) {
            UpdateState.Checking -> "檢查更新"
            is UpdateState.Found -> when {
                newer -> "有新版本 ${state.release.version}"
                state.release.version == current -> "已是最新版本"
                else -> "目前版本較新"
            }
            is UpdateState.Downloading -> if (state.bytes == state.release.size) "正在核對安裝檔" else "下載更新"
            is UpdateState.Ready -> "安裝檔已驗證"
            is UpdateState.Failed -> "更新未完成"
        }, fontSize = 22.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("天台 $current  ·  GitHub Releases", color = colors.primary, fontWeight = FontWeight.SemiBold)
                when (state) {
                    UpdateState.Checking -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("正在查詢 GitHub 最新正式版，不會傳送你的檔案或檔名。")
                    }
                    is UpdateState.Found -> {
                        val item = state.release
                        Text("GitHub 正式版 ${item.version}  ·  ${bytes(item.size)}")
                        if (item.notes.isNotBlank()) {
                            HorizontalDivider()
                            Text("更新內容", fontWeight = FontWeight.Bold)
                            Text(item.notes, lineHeight = 22.sp)
                        }
                    }
                    is UpdateState.Downloading -> {
                        val total = state.release.size
                        LinearProgressIndicator(progress = { state.bytes.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                        Text("${bytes(state.bytes)} / ${bytes(total)}  ·  ${state.bytes * 100 / total}%")
                    }
                    is UpdateState.Ready -> {
                        Text("天台 ${state.release.version} 的 SHA-256、套件與簽章均已核對。")
                        Text(if (allowed) "請在 Android 安裝畫面確認更新。現有檔案和設定會保留。"
                            else "請在 Android 設定允許「天台」安裝未知應用程式。回來後再按「安裝更新」，完成後可關閉這項授權。")
                    }
                    is UpdateState.Failed -> Text(state.message)
                }
                if (hint.isNotBlank()) Text(hint, color = colors.error)
                if (!busy) TextButton(onClick = {
                    try {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, (release?.page ?: "$RELEASES/latest").toUri()))
                    } catch (_: Exception) {
                        hint = "目前空間沒有可開啟 GitHub 的瀏覽器。"
                    }
                }, contentPadding = PaddingValues(0.dp)) { Text("開啟 GitHub 發布頁") }
            }
        },
        confirmButton = {
            when (state) {
                is UpdateState.Found -> if (newer) {
                    Button({ updates.download(state.release) }) { Text("下載更新") }
                } else TextButton(close) { Text("完成") }
                is UpdateState.Failed -> Button(updates::check) { Text("重新檢查") }
                is UpdateState.Ready -> Button({ install(state.file) }) {
                    Text(if (allowed) "安裝更新" else "前往授權")
                }
                else -> TextButton(close) { Text("取消") }
            }
        },
        dismissButton = {
            if (!busy && (newer || state is UpdateState.Failed)) TextButton(close) { Text("關閉") }
        }
    )
}
