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

class CompressWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val src = Uri.parse(inputData.getString("src"))
        val dst = Uri.parse(inputData.getString("dst"))
        val level = Level.valueOf(inputData.getString("level")!!)
        val input = File(applicationContext.cacheDir, "in.pdf")
        val output = File(applicationContext.cacheDir, "out.pdf")
        val resolver = applicationContext.contentResolver
        return try {
            setForegroundAsync(info(0)).get()
            resolver.openInputStream(src)!!.use { i -> input.outputStream().use { i.copyTo(it, 1 shl 20) } }
            check(input.length() <= 2L * 1024 * 1024 * 1024) { "File is larger than 2 GB" }
            Compressor.compress(input, output, level, { isStopped }) {
                setProgressAsync(workDataOf("pct" to it))
                setForegroundAsync(info(it))
            }
            val best = if (output.length() < input.length()) output else input
            resolver.openOutputStream(dst, "wt")!!.use { o -> best.inputStream().use { it.copyTo(o, 1 shl 20) } }
            Result.success(workDataOf("before" to input.length(), "after" to best.length()))
        } catch (e: Throwable) {
            Result.failure(workDataOf("error" to (e.message ?: e.javaClass.simpleName)))
        } finally {
            input.delete()
            output.delete()
        }
    }

    private fun info(pct: Int): ForegroundInfo {
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("c", "Compression", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(applicationContext, "c")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Compressing PDF")
            .setProgress(100, pct, false)
            .setOngoing(true).build()
        return if (Build.VERSION.SDK_INT >= 29)
            ForegroundInfo(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(1, n)
    }
}
