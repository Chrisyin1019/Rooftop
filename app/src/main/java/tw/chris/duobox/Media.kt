// SPDX-License-Identifier: GPL-3.0-only
@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tw.chris.duobox

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.*
import java.io.File
import kotlinx.coroutines.*
import kotlin.math.roundToInt

private fun compressPhoto(input: File, output: File, compact: Boolean) {
    val limit = if (compact) 1280 else 2048
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(input)) { decoder, info, _ ->
        val ratio = minOf(1.0, limit.toDouble() / maxOf(info.size.width,info.size.height))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSize(maxOf(1, (info.size.width*ratio).roundToInt()), maxOf(1,(info.size.height*ratio).roundToInt()))
    }
    try {
        output.outputStream().buffered().use {
            check(bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, if (compact) 70 else 85, it)) { "照片無法壓縮" }
        }
    } finally { bitmap.recycle() }
}

private suspend fun Transfer.video(file: File, output: File, compact: Boolean, title: String) {
    val scale = MediaMetadataRetriever().use { meta ->
        meta.setDataSource(file.path)
        val w = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
        val h = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
        require(minOf(w,h)>0) { "無法讀取影片尺寸" }
        minOf(1f, (if (compact) 854f else 1280f) / maxOf(w,h))
    }
    val effect = ScaleAndRotateTransformation.Builder().setScale(scale,scale).build()
    val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(file)))
        .setEffects(Effects(emptyList(), listOf(effect))).build()
    withContext(Dispatchers.Main.immediate) {
        val completion = CompletableDeferred<Unit>()
        val settings = VideoEncoderSettings.Builder().setBitrate(if (compact) 850000 else 2100000).build()
        val transformer = Transformer.Builder(ctx)
            .setEncoderFactory(DefaultEncoderFactory.Builder(ctx).setRequestedVideoEncoderSettings(settings).build())
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (exportResult.videoFrameCount > 0) completion.complete(Unit)
                    else completion.completeExceptionally(IllegalStateException("影片輸出沒有畫面"))
                }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    completion.completeExceptionally(IllegalStateException("此裝置無法轉換影片（${exportException.errorCode}）"))
                }
            }).build()
        try {
            transformer.start(item, output.path)
            val holder = ProgressHolder()
            while (!completion.isCompleted) {
                delay(200)
                if (!completion.isCompleted && transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE)
                    report(Status(title,file.name,holder.progress))
            }
            completion.await()
        } finally {
            if (!completion.isCompleted) transformer.cancel()
        }
    }
}

suspend fun Transfer.reduce(items: List<Item>, compact: Boolean): String {
    var total = 0L
    var count = 0
    items.forEachIndexed { index,item ->
        currentCoroutineContext().ensureActive()
        val title = "壓縮媒體 ${index+1} / ${items.size}"
        report(Status(title,item.name))
        val isPhoto = item.kind == Kind.PHOTO
        val ext = if (isPhoto) "webp" else "mp4"
        val out = unique(stage,safeName("${item.file.nameWithoutExtension}・精簡.$ext"))
        if (isPhoto) compressPhoto(item.file,out,compact) else video(item.file,out,compact,title)
        check(out.length()>0) { "媒體轉換失敗" }
        if (out.length() >= item.size) {
            check(out.delete()) { "無法清理暫存檔" }
        } else {
            count++
            total += item.size - out.length()
        }
    }
    return if (count == 0) "原檔已較小，未新增副本"
    else "已建立 $count 份副本，比原檔小 ${bytes(total)}" + if (count < items.size) "，已略過較小的原檔" else ""
}
