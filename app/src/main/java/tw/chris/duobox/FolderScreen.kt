// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*

@Composable
fun FolderScreen(a:MainActivity,b:Box) {
    val paused=b.busy!=null || b.page!=null
    LaunchedEffect(a,paused,b.spaces) {
        if(!paused) a.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            withContext(Dispatchers.IO) {
                a.applicationContext.watchHub { state ->
                    withContext(Dispatchers.Main.immediate) {
                        b.hub=state
                        b.sharedSelection=b.sharedSelection.intersect(state.items.map { it.key }.toSet())
                    }
                }
            }
        }
    }
    val hub=b.hub
    val selected=b.sharedSelection
    val picking=selected.isNotEmpty()
    Column(Modifier.widthIn(max=760.dp).fillMaxSize().padding(horizontal=12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.heightIn(min=64.dp)) {
            Tool(if(picking) icons.Close else Icons.AutoMirrored.Rounded.ArrowBack,if(picking) "取消選取" else "返回") {
                if(!picking) b.folder=false
                b.clearSelection()
            }
            Text(if(picking) "已選 ${selected.size} 項" else "天台資料夾",Modifier.weight(1f),
                fontSize=21.sp,fontWeight=FontWeight.Bold)
            if(picking) TextButton({b.sharedSelection=hub.items.map { it.key }.toSet()}) { Text("全選") }
            else if(hub.active) TextButton({ b.page=DialogPage.HUB_OFF }) { Text("停用") }
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                Surface(color=colors.primaryContainer,shape=MaterialTheme.shapes.extraLarge,modifier=Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text(when {
                            hub.linked -> "${b.spaces.here}  ↔  ${b.spaces.there}"
                            hub.active -> "暫時只顯示本機檔案"
                            else -> "兩個空間，同一個資料夾"
                        },fontWeight=FontWeight.Bold,fontSize=17.sp)
                        Text(when {
                            hub.linked -> "檔案只放在來源空間。匯出到${b.spaces.here}的下載後，兩邊清單都會移除。"
                            hub.active -> hub.warning.ifEmpty { "請確認工作空間已開啟、解鎖並允許連接。" }
                            else -> "啟用後，兩邊都能開啟或移走放在這裡的檔案。「我的檔案」仍為私有。"
                        },style=MaterialTheme.typography.bodyMedium)
                        if(!hub.linked) Button({
                            if(hub.active) a.guide()
                            else if(a.connected("hub")) b.page=DialogPage.HUB_ON
                        }) { Text(if(hub.active) "連接設定" else "啟用互通") }
                    }
                }
                Text("${hub.items.size} 個檔案",Modifier.padding(12.dp,14.dp),style=MaterialTheme.typography.labelLarge,color=colors.onSurfaceVariant)
                if(hub.items.isEmpty() && hub.linked)
                    Text("從「我的檔案」選擇「移入天台資料夾」，或按下方按鈕從裝置加入。",Modifier.padding(12.dp))
            }
            items(hub.items,key={it.key}) { item ->
                val checked=item.key in selected
                val toggle={ b.sharedSelection=if(checked) selected-item.key else selected+item.key }
                Surface(color=if(checked) colors.secondaryContainer else colors.surface,shape=MaterialTheme.shapes.large) {
                    Row(Modifier.fillMaxWidth().combinedClickable(onLongClick=toggle,onClick={
                        if(picking) toggle() else a.openShared(item)
                    }).padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(checked,{toggle()})
                        Column(Modifier.weight(1f)) {
                            Text(item.name,maxLines=2,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium)
                            Text("${if(item.remote) b.spaces.there else b.spaces.here}  ·  ${bytes(item.size)}",
                                style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                        }
                        if(!picking) Tool(icons.Download,"匯出 ${item.name}") {
                            b.sharedSelection=setOf(item.key)
                            b.page=DialogPage.EXPORT
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(picking) {
                if(b.sharedPicked.none { it.remote }) OutlinedButton({b.page=DialogPage.RECLAIM}) { Text("收回") }
                Button({b.page=DialogPage.EXPORT},Modifier.weight(1f)) { Text("匯出到下載") }
            } else if(hub.linked) Button(a::pickHub,Modifier.weight(1f).heightIn(min=52.dp)) {
                Icon(icons.Add,null)
                Text("加入檔案")
            }
        }
    }
}
