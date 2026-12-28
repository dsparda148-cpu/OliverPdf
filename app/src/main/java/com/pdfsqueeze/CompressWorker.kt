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
import java.io.OutputStream
import java.util.UUID

class CompressWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val src = inputData.getString("src")?.let(Uri::parse)
            ?: return Result.failure(workDataOf("error" to "Missing source PDF"))
        val dst = inputData.getString("dst")?.let(Uri::parse)
            ?: return Result.failure(workDataOf("error" to "Missing destination"))
        val level = CompressionPolicy.resolveLevel(inputData.getString("level"))

        val token = UUID.randomUUID().toString()
        val input = File(applicationContext.cacheDir, "pdfsqueeze_in_$token.pdf")
        val output = File(applicationContext.cacheDir, "pdfsqueeze_out_$token.pdf")
        val resolver = applicationContext.contentResolver
        var exportStarted = false
        var exportComplete = false

        return try {
            setForegroundAsync(info(0)).get()
            val source = resolver.openInputStream(src) ?: error("Unable to open the selected PDF")
            source.use { stream ->
                input.outputStream().use { target ->
                    val buffer = ByteArray(256 * 1024)
                    var total = 0L
                    while (true) {
                        check(!isStopped) { "Compression cancelled" }
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total += read
                        check(total <= CompressionPolicy.MAX_INPUT_BYTES) {
                            "PDF exceeds the 2 GB safety limit"
                        }
                        target.write(buffer, 0, read)
                    }
                    target.flush()
                }
            }
            check(CompressionPolicy.isInputWithinLimit(input.length())) {
                "The selected PDF is empty or exceeds the 2 GB safety limit"
            }

            val report = Compressor.compress(input, output, level, { isStopped }) { pct ->
                val overall = CompressionPolicy.overallCompressionProgress(pct)
                setProgressAsync(workDataOf("pct" to overall))
                setForegroundAsync(info(overall))
            }

            check(!isStopped) { "Compression cancelled" }
            val useCompressed =
                CompressionPolicy.shouldUseCompressedOutput(input.length(), output.length())
            val best = if (useCompressed) output else input
            val before = input.length()
            val after = best.length()
            check(after > 0L) { "The selected output is empty" }

            exportStarted = true
            val destination = resolver.openOutputStream(dst, "wt")
                ?: error("Unable to write the destination PDF")
            var copied = 0L
            destination.use { target ->
                best.inputStream().use { source ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        check(!isStopped) { "Compression cancelled" }
                        val read = source.read(buffer)
                        if (read < 0) break
                        target.write(buffer, 0, read)
                        copied += read
                        if (copied == after || copied % (1024L * 1024L) < buffer.size) {
                            val pct = CompressionPolicy.exportProgress(copied, after)
                            setProgressAsync(workDataOf("pct" to pct))
                            setForegroundAsync(info(pct))
                        }
                    }
                }
                target.flush()
            }
            check(copied == after) {
                "Output copy was incomplete ($copied of $after bytes written)"
            }
            check(!isStopped) { "Compression cancelled" }
            exportComplete = true
            setProgressAsync(workDataOf("pct" to 100))

            Result.success(
                workDataOf(
                    "before" to before,
                    "after" to after,
                    "saved" to CompressionPolicy.percentageSaved(before, after),
                    "used_compressed" to useCompressed,
                    "pages" to report.pageCount,
                    "objects" to report.objectsVisited,
                    "images_rewritten" to report.jpegImagesRewritten,
                    "image_failures" to report.imageRewriteFailures,
                    "fonts_subset" to report.fontsSubset
                )
            )
        } catch (e: Exception) {
            // A failed/cancelled export must not leave a knowingly partial destination behind.
            if (exportStarted && !exportComplete) {
                runCatching { resolver.openOutputStream(dst, "wt")?.use { } }
            }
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
}
