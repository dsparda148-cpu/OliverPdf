package com.pdfsqueeze

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import java.io.File
import java.util.UUID

class CompressWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val src = inputData.getString("src")?.let(Uri::parse)
            ?: return Result.failure(workDataOf("error" to "Missing source PDF"))
        val dst = inputData.getString("dst")?.let(Uri::parse)
            ?: return Result.failure(workDataOf("error" to "Missing destination"))
        val level = runCatching {
            Level.valueOf(inputData.getString("level") ?: Level.BALANCED.name)
        }.getOrDefault(Level.BALANCED)

        val token = UUID.randomUUID().toString()
        val input = File(applicationContext.cacheDir, "pdfsqueeze_in_$token.pdf")
        val output = File(applicationContext.cacheDir, "pdfsqueeze_out_$token.pdf")
        val resolver = applicationContext.contentResolver

        return try {
            setForegroundAsync(info(0)).get()
            val source = resolver.openInputStream(src) ?: error("Unable to open the selected PDF")
            source.use { stream ->
                input.outputStream().use { target ->
                    val buffer = ByteArray(1024 * 1024)
                    var total = 0L
                    while (true) {
                        if (isStopped) error("Compression cancelled")
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total += read
                        check(total <= MAX_INPUT_BYTES) { "PDF exceeds the 2 GB safety limit" }
                        target.write(buffer, 0, read)
                    }
                }
            }
            check(input.length() > 0L) { "The selected PDF is empty" }

            val report = Compressor.compress(input, output, level, { isStopped }) { pct ->
                setProgressAsync(workDataOf("pct" to pct))
                setForegroundAsync(info(pct))
            }

            val useCompressed = output.length() in 1L until input.length()
            val best = if (useCompressed) output else input
            val before = input.length()
            val after = best.length()
            val destination = resolver.openOutputStream(dst, "wt")
                ?: error("Unable to write the destination PDF")
            destination.use { target -> best.inputStream().use { it.copyTo(target, 1024 * 1024) } }

            Result.success(
                workDataOf(
                    "before" to before,
                    "after" to after,
                    "saved" to (if (before > 0) ((before - after) * 100.0 / before).toFloat() else 0f),
                    "used_compressed" to useCompressed,
                    "pages" to report.pageCount,
                    "objects" to report.objectsVisited,
                    "images_rewritten" to report.jpegImagesRewritten,
                    "image_failures" to report.imageRewriteFailures,
                    "fonts_subset" to report.fontsSubset
                )
            )
        } catch (e: Exception) {
            Result.failure(workDataOf("error" to (e.message ?: e.javaClass.simpleName)))
        } finally {
            input.delete()
            output.delete()
        }
    }

    private fun info(pct: Int): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("pdfsqueeze_compression", "PDF compression", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = NotificationCompat.Builder(applicationContext, "pdfsqueeze_compression")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Compressing PDF")
            .setContentText("$pct% complete")
            .setProgress(100, pct, false)
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(1, notification)
        }
    }

    companion object {
        private const val MAX_INPUT_BYTES = 2L * 1024L * 1024L * 1024L
    }
}
