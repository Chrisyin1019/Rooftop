// SPDX-License-Identifier: GPL-3.0-only
package tw.chris.duobox

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
private fun Step(n: Int, done: Boolean, title: String, detail: String) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(26.dp).background(if(done) colors.secondary else colors.primaryContainer,CircleShape),
            contentAlignment=Alignment.Center) {
            if(done) Icon(icons.Check,"已完成",Modifier.size(18.dp),tint=colors.surface)
            else Text(n.toString(),color=colors.onPrimaryContainer,fontWeight=FontWeight.Bold)
        }
        Column {
            Text(title,color=colors.onSurface,fontSize=16.sp,fontWeight=FontWeight.Bold,lineHeight=23.sp)
            if(detail.isNotBlank()) Text(detail,Modifier.padding(top=3.dp),lineHeight=21.sp)
        }
    }
}

@Composable
fun ConnectionGuide(a: MainActivity,b: Box,close: () -> Unit) {
    val s=b.spaces
    val both=s.target!=null && !s.paused && !s.locked
    val canConnect=both && (s.ready || s.canAsk)
    val resume=s.ready && b.retryAction!=null
    val shelter=!s.work && !s.ready && a.hasShelter()
    AlertDialog(onDismissRequest=close,
        title={Text(if(s.ready) "已連接${s.there}" else "連接兩個空間",fontSize=21.sp,fontWeight=FontWeight.Bold)},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                val first=when {
                    s.paused -> "工作空間已暫停。請在快速設定開啟「工作應用程式」。"
                    s.locked -> "請先解鎖${s.there}，再回來檢查。"
                    !both && shelter -> "請開啟工作空間，在 Shelter 將天台複製到工作分頁，解除凍結並各開啟一次。兩邊都要更新到相同版本。"
                    !both -> "尚未找到另一邊的天台。請啟用工作空間，確認個人與工作空間皆已安裝同版本天台，並解除凍結。"
                    else -> ""
                }
                Step(1,both,if(both) "兩邊皆可使用天台" else "確認安裝與啟用",first)
                Step(2,s.ready,when {
                    s.ready -> "允許跨空間互動"
                    shelter || s.work -> "檢查 Shelter 設定"
                    else -> "檢查工作空間管理權限"
                },when {
                    s.ready -> ""
                    shelter || s.work -> "在個人空間開啟 Shelter → 工作分頁 → 天台，勾選「Allow Cross-Profile Interaction」。"
                    else -> "未找到可開啟的 Shelter。若尚未建立工作空間，請先安裝並完成 Shelter 設定。已有公司管理的工作空間，請由管理員允許天台跨空間互動。"
                })
                if (shelter) {
                    OutlinedButton(onClick={a.shelter()},modifier=Modifier.fillMaxWidth()){Text("開啟 Shelter")}
                }
                if(!s.ready && b.problem.isNotBlank()) Text(b.problem,color=colors.primary)
                Step(3,s.ready,if(s.ready) "Android 已授權" else "在 Android 同意連接",when {
                    s.ready -> "可雙向複製或轉移。只在信任另一個空間時保持連接。"
                    canConnect -> "按「前往連接」並開啟開關。如開關為灰色，請先檢查上一步或詢問管理員。"
                    else -> "完成前兩步後重新檢查。若仍無法連接，請確認裝置管理政策允許。"
                })
                if(!s.ready) {
                    HorizontalDivider()
                    Text("只需副本時，可在系統分享選單切到「個人」或「工作」並選擇天台。可用選項依政策而定。",lineHeight=21.sp)
                    if(b.retryAction in listOf("send","move") && b.picked.isNotEmpty())
                        OutlinedButton(onClick={b.retryAction=null;a.send(false)},modifier=Modifier.fillMaxWidth()){Text("系統分享副本")}
                }
                if(canConnect && !s.ready) TextButton(onClick={b.spaces=a.spaces();b.problem="仍未連接，請確認跨空間互動與系統開關。"}) { Text("重新檢查") }
            }
        },confirmButton={
            TextButton(onClick={
                when {
                    resume -> a.retry()
                    canConnect -> a.connect()
                    else -> { b.spaces=a.spaces();b.problem="仍未連接，請逐步確認工作空間與管理權限。" }
                }
            }) { Text(when { resume -> "繼續操作"; s.ready -> "管理連接"; canConnect -> "前往連接"; else -> "重新檢查" }) }
        },dismissButton={TextButton(onClick=close){Text("關閉")}})
}

@Composable
fun PermissionGuide(a: MainActivity,b: Box,close: () -> Unit) {
    AlertDialog(onDismissRequest=close,title={Text("檢查檔案權限")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            Text(b.problem,color=colors.error,lineHeight=22.sp)
            Step(1,false,"讀取或分享","請在檔案所在的空間重新選檔。從其他 App 分享時，請保持來源可用。")
            Step(2,false,"刪除原檔","要轉移外部原檔，請從首頁選「選檔轉移」，在系統檔案中選取可刪除的項目。唯讀檔案可先複製，確認後自行在原 App 刪除。")
            Step(3,false,"兩邊未連接","檢查工作空間是否啟用、Shelter 授權及 Android 連接設定。")
        }
    },confirmButton={TextButton(onClick={close();a.guide()}){Text("連接指引")}},
        dismissButton={TextButton(onClick=close){Text("關閉")}})
}

@Composable
fun PickMode(a: MainActivity,b: Box,close: () -> Unit) {
    val chosen=b.selecting && b.picked.isNotEmpty()
    AlertDialog(onDismissRequest=close,title={Text("傳到${b.spaces.there}",fontWeight=FontWeight.Bold,fontSize=21.sp)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(if(chosen) "已選取 ${b.picked.size} 個檔案" else "從系統選檔器選取照片、影片或文件。",lineHeight=21.sp)
            listOf(false,true).forEach { move ->
                val title=(if(chosen) "" else "選檔")+(if(move) "轉移" else "複製")
                Surface(onClick={
                    if(!chosen) a.pick(true,move) else if(move) a.moveFiles() else a.send(true)
                },modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),
                    color=if(move) colors.surface else colors.primaryContainer) {
                    Column(Modifier.padding(15.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Icon(if(move) icons.SwapHoriz else icons.ContentCopy,null,tint=colors.primary)
                            Text(title,fontWeight=FontWeight.Bold,fontSize=17.sp,color=colors.onSurface)
                        }
                        Text(when {
                            !move && !chosen -> "保留原檔，兩邊的天台各存一份。"
                            !move -> "來源檔案會保留。"
                            chosen -> "接收驗證後，刪除來源天台內的檔案。"
                            else -> "接收驗證後，刪除選取的外部原檔。"
                        },fontSize=14.sp,lineHeight=21.sp,color=colors.onSurfaceVariant)
                    }
                }
            }
        }
    },confirmButton={TextButton(onClick=close){Text("取消")}})
}

@Composable
fun ConfirmTransfer(a: MainActivity,b: Box,close: () -> Unit) {
    val plan=b.plan ?: return
    val blocked=plan.blocked>0
    AlertDialog(onDismissRequest=close,title={
        Text(if(blocked) "無法刪除原檔" else "轉移 ${plan.names.size} 個檔案？",fontWeight=FontWeight.Bold,fontSize=21.sp)
    },text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("${b.spaces.here}  →  ${b.spaces.there}",color=colors.primary,fontWeight=FontWeight.Bold,fontSize=16.sp)
            if(blocked) {
                Text("有 ${plan.blocked} 個檔案未取得刪除權限，這批檔案尚未傳送或刪除。",color=colors.error,lineHeight=22.sp)
                Text("請在來源空間的系統檔案中，從內部儲存空間的 Download 或 DCIM 重新選取。雲端或唯讀來源可改用複製。",lineHeight=22.sp)
                OutlinedButton(onClick={close();a.pick(true,true)},modifier=Modifier.fillMaxWidth()){Text("重新選檔")}
            } else {
                Text(if(plan.external) "將刪除你在系統選檔器選取的原檔。若來源有同步功能，也可能影響雲端檔案。"
                    else "只刪除來源天台內選取的檔案。先前從相簿或下載匯入的外部原檔不受影響。",color=colors.error,lineHeight=22.sp)
                Text("接收端確認並驗證全部檔案後才會刪除。此操作無法在天台內復原。",lineHeight=22.sp)
            }
            HorizontalDivider()
            Text(plan.names.mapIndexed { i,name -> if(i in plan.denied) "無刪除授權 · $name" else name }.joinToString("\n"),fontSize=14.sp,lineHeight=22.sp)
        }
    },confirmButton={
        if(blocked) TextButton(onClick={close();b.import(Incoming(plan.documents),true)}) { Text("改用複製") }
        else TextButton(onClick=b::moveAcross){Text("轉移並刪除原檔",color=colors.error)}
    },dismissButton={TextButton(onClick=close){Text("取消")}})
}
