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
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        setContent { MaterialTheme { Screen() } }
    }

    @Composable
    private fun Screen() {
        val wm = remember { WorkManager.getInstance(applicationContext) }
        var src by rememberSaveable { mutableStateOf<Uri?>(null) }
        var level by rememberSaveable { mutableStateOf(Level.BALANCED) }
        val jobs by wm.getWorkInfosForUniqueWorkFlow("job").collectAsState(emptyList())
        val job = jobs.firstOrNull()
        val busy = job != null && !job.state.isFinished

        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { src = it }
        val save = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/pdf")) { dst ->
            if (dst != null && src != null) {
                val req = OneTimeWorkRequestBuilder<CompressWorker>()
                    .setInputData(workDataOf("src" to src.toString(), "dst" to dst.toString(), "level" to level.name))
                    .build()
                wm.enqueueUniqueWork("job", ExistingWorkPolicy.REPLACE, req)
            }
        }

        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("PDF Squeeze", style = MaterialTheme.typography.headlineMedium)
            OutlinedButton({ pick.launch(arrayOf("application/pdf")) }, enabled = !busy) {
                Text(if (src == null) "Choose PDF" else "PDF selected (change)")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Level.entries.forEach {
                    FilterChip(level == it, { level = it }, { Text(it.name.lowercase()) })
                }
            }
            Button({ save.launch("compressed.pdf") }, enabled = src != null && !busy) { Text("Compress") }
            if (busy) {
                val pct = job!!.progress.getInt("pct", 0)
                LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                Text("$pct%")
                TextButton({ wm.cancelUniqueWork("job") }) { Text("Cancel") }
            }
            when (job?.state) {
                WorkInfo.State.SUCCEEDED -> {
                    val a = job.outputData.getLong("before", 0)
                    val b = job.outputData.getLong("after", 0)
                    Text("Done: ${a / 1048576} MB → ${b / 1048576} MB")
                }
                WorkInfo.State.FAILED -> Text("Failed: ${job.outputData.getString("error")}")
                else -> {}
            }
        }
    }
}
