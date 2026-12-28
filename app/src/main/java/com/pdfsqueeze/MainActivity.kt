package com.pdfsqueeze

import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.work.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        }
        setContent { MaterialTheme { Screen() } }
    }

    @Composable
    private fun Screen() {
        val workManager = remember { WorkManager.getInstance(applicationContext) }
        var sourceUri by rememberSaveable { mutableStateOf<Uri?>(null) }
        var level by rememberSaveable { mutableStateOf(Level.BALANCED) }
        val jobs by workManager.getWorkInfosForUniqueWorkFlow("pdfsqueeze_job")
            .collectAsState(emptyList())
        val job = jobs.firstOrNull()
        val busy = job != null && !job.state.isFinished

        val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            sourceUri = uri
            if (uri != null) {
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
        }
        val createOutput = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/pdf")
        ) { destinationUri ->
            if (destinationUri != null && sourceUri != null) {
                val request = OneTimeWorkRequestBuilder<CompressWorker>()
                    .setInputData(
                        workDataOf(
                            "src" to sourceUri.toString(),
                            "dst" to destinationUri.toString(),
                            "level" to level.name
                        )
                    )
                    .build()
                workManager.enqueueUniqueWork("pdfsqueeze_job", ExistingWorkPolicy.REPLACE, request)
            }
        }

        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("PDF Squeeze", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Private, on-device PDF optimisation",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = { pickPdf.launch(arrayOf("application/pdf")) }, enabled = !busy) {
                Text(if (sourceUri == null) "Choose PDF" else "PDF selected · Change")
            }

            Text("Compression strength", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Level.entries.forEach { option ->
                    FilterChip(
                        selected = level == option,
                        onClick = { level = option },
                        label = { Text(option.name.lowercase().replaceFirstChar { it.uppercase() }) }
                    )
                }
            }
            Text(
                when (level) {
                    Level.LIGHT -> "Light · prioritises visual quality"
                    Level.BALANCED -> "Balanced · recommended for everyday PDFs"
                    Level.STRONG -> "Strong · smaller images, more compression"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = { createOutput.launch("compressed.pdf") },
                enabled = sourceUri != null && !busy,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Compress PDF") }

            if (busy) {
                val percent = job!!.progress.getInt("pct", 0)
                LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                Text("Optimising · $percent%")
                TextButton(onClick = { workManager.cancelUniqueWork("pdfsqueeze_job") }) { Text("Cancel") }
            }

            when (job?.state) {
                WorkInfo.State.SUCCEEDED -> {
                    val before = job.outputData.getLong("before", 0L)
                    val after = job.outputData.getLong("after", 0L)
                    val saved = job.outputData.getFloat("saved", 0f)
                    val compressed = job.outputData.getBoolean("used_compressed", false)
                    val pages = job.outputData.getInt("pages", 0)
                    val objects = job.outputData.getInt("objects", 0)
                    val images = job.outputData.getInt("images_rewritten", 0)
                    val imageFailures = job.outputData.getInt("image_failures", 0)
                    val fonts = job.outputData.getBoolean("fonts_subset", false)
                    Text("Saved successfully", style = MaterialTheme.typography.titleMedium)
                    Text("${formatBytes(before)} → ${formatBytes(after)}")
                    Text(
                        if (compressed) "Reduced by ${"%.1f".format(saved)}%"
                        else "Already optimised · original preserved"
                    )
                    Text(
                        "Verified $pages pages · inspected $objects PDF objects · " +
                            "recompressed $images JPEG images"
                    )
                    Text(
                        "$imageFailures image streams could not be rewritten · " +
                            if (fonts) "font subsetting completed" else "font subsetting unavailable"
                    )
                }
                WorkInfo.State.FAILED -> {
                    Text("Compression failed", style = MaterialTheme.typography.titleMedium)
                    Text(job.outputData.getString("error") ?: "Unknown error")
                }
                else -> Unit
            }

            Spacer(Modifier.weight(1f))
            Text(
                "Offline processing. Signed PDFs are protected from signature-breaking rewrites. " +
                    "The original is preserved if optimisation would increase its size.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return "%.1f KB".format(kb)
        return "%.2f MB".format(kb / 1024.0)
    }
}
