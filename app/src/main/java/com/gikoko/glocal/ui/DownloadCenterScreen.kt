package com.gikoko.glocal.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gikoko.glocal.core.database.DownloadEntity
import com.gikoko.glocal.core.database.DownloadStatus
import com.gikoko.glocal.core.download.DownloadCatalog
import com.gikoko.glocal.core.download.ModelDownloadWorker

@Composable
fun DownloadCenterScreen(state: UiState, vm: GlocalViewModel) {
    var url by remember { mutableStateOf("") }
    var sha by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("DOWNLOAD CENTER", color = Neon, fontWeight = FontWeight.Black)
            Text("Optional online feature. Models are saved to this device only.", color = Color.LightGray)
        }
        item {
            NeonPanel {
                Text("DIRECT URL", color = Neon, fontWeight = FontWeight.Bold)
                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("https://…/model.gguf or Hugging Face file link") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = sha, onValueChange = { sha = it }, label = { Text("SHA-256 (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.startDownload(url, sha.ifBlank { null }); url = ""; sha = "" }, enabled = url.isNotBlank()) { Text("Download") }
                    Text("Free storage: ${state.device.freeStorageMb} MB", color = Color.LightGray, modifier = Modifier.align(androidx.compose.ui.Alignment.CenterVertically))
                }
                state.downloadMessage?.let { Text(it, color = Neon) }
            }
        }
        if (state.downloads.isNotEmpty()) {
            item { Text("TRANSFERS", color = Neon, fontWeight = FontWeight.Bold) }
            items(state.downloads, key = { it.id }) { entry -> DownloadRow(entry, vm) }
        }
        item { Text("RECOMMENDED FOR REDMI 9A", color = Neon, fontWeight = FontWeight.Bold) }
        items(DownloadCatalog.recommendations) { model ->
            NeonPanel {
                Text(model.name, fontWeight = FontWeight.Bold)
                Text("${model.category} • ${model.quantization} • ${model.estimatedSize} (estimate)", color = Color.LightGray)
                Text(model.compatibility, color = if (model.category == "0.5B") Neon else Color(0xFFFFD166))
                Button(onClick = { vm.startDownload(model.url, null) }) { Text("Download") }
            }
        }
        item { Text("Memory use depends on the model's layers and your context size, not only on parameter count. The analyzer on the Models tab checks each file before loading.", color = Color.Gray) }
    }
}

@Composable
private fun DownloadRow(entry: DownloadEntity, vm: GlocalViewModel) {
    NeonPanel {
        Text(entry.fileName, fontWeight = FontWeight.Bold)
        val progress = if (entry.totalBytes > 0) (entry.bytesDownloaded.toFloat() / entry.totalBytes).coerceIn(0f, 1f) else null
        when (entry.status) {
            DownloadStatus.DOWNLOADING, DownloadStatus.CONNECTING, DownloadStatus.QUEUED, DownloadStatus.VERIFYING -> {
                if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            else -> if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = if (entry.status == DownloadStatus.COMPLETED) Neon else Color.Gray)
        }
        val sizeText = "${ModelDownloadWorker.formatBytes(entry.bytesDownloaded)} / ${if (entry.totalBytes > 0) ModelDownloadWorker.formatBytes(entry.totalBytes) else "?"}"
        Text("${entry.status.lowercase().replaceFirstChar { it.uppercase() }} • $sizeText", color = Color.LightGray)
        entry.error?.let { Text(it, color = if (entry.status == DownloadStatus.FAILED) Color(0xFFFF6B6B) else Color(0xFFFFD166)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (entry.status) {
                DownloadStatus.DOWNLOADING, DownloadStatus.CONNECTING, DownloadStatus.QUEUED -> OutlinedButton(onClick = { vm.pauseDownload(entry) }) { Text("Pause") }
                DownloadStatus.FAILED, DownloadStatus.CANCELLED -> Button(onClick = { vm.resumeDownload(entry) }) { Text("Resume") }
                else -> {}
            }
            if (entry.status != DownloadStatus.DOWNLOADING && entry.status != DownloadStatus.VERIFYING) TextButton(onClick = { vm.removeDownload(entry) }) { Text(if (entry.status == DownloadStatus.COMPLETED) "Clear" else "Remove") }
        }
    }
}

@Composable
fun NeonPanel(content: @Composable ColumnScope.() -> Unit) = Card(
    colors = CardDefaults.cardColors(containerColor = Panel),
    border = BorderStroke(1.dp, Neon.copy(alpha = .45f)),
    modifier = Modifier.fillMaxWidth()
) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }
