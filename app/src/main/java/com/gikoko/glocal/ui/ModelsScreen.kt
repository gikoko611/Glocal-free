package com.gikoko.glocal.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gikoko.glocal.core.database.ModelEntity
import com.gikoko.glocal.core.model.Verdict

@Composable
fun ModelsScreen(state: UiState, vm: GlocalViewModel, import: () -> Unit, openDownloads: () -> Unit) {
    var details by remember { mutableStateOf<ModelEntity?>(null) }
    var confirmDelete by remember { mutableStateOf<ModelEntity?>(null) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = import, enabled = !state.busy) { Text("Import GGUF") }
                OutlinedButton(onClick = openDownloads) { Text("Download") }
                if (state.loaded) OutlinedButton(onClick = vm::unload) { Text("Unload") }
            }
        }
        item { Text(state.status, color = Neon) }
        item { Text("${state.models.size} models • ${state.modelsStorageMb} MB on device • ${state.device.availableRamMb} MB RAM free", color = Color.LightGray) }
        if (state.models.isEmpty()) item { Text("No models yet. Import a .gguf file or open the Download Center.", color = Color.Gray) }
        items(state.models, key = { it.uri }) { model ->
            val selected = state.selected?.uri == model.uri
            val report = vm.compatibility(model)
            Card(
                onClick = { vm.select(model) },
                colors = CardDefaults.cardColors(containerColor = if (selected) Color(0xFF173221) else Panel),
                border = BorderStroke(1.dp, Neon.copy(alpha = if (selected) .9f else .4f))
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(model.displayName, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        IconButton(onClick = { vm.toggleFavorite(model) }) {
                            Icon(if (model.favorite) Icons.Filled.Star else Icons.Outlined.StarBorder, "Favorite", tint = if (model.favorite) Neon else Color.Gray)
                        }
                    }
                    Text("${model.sizeBytes / 1024 / 1024} MB • ${model.architecture} • ${model.quantization}" + if (model.contextLength > 0) " • ${model.contextLength} ctx" else "", color = Color.LightGray)
                    VerdictChip(report.verdict, report.estimatedTotalMb)
                    if (selected) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.loadSelected() }, enabled = !state.busy && !state.loaded) { Text("Load model") }
                        if (report.verdict == Verdict.RISKY) OutlinedButton(onClick = { vm.loadSelected(force = true) }, enabled = !state.busy && !state.loaded) { Text("Load anyway") }
                        TextButton(onClick = { details = model }) { Text("Details") }
                    }
                }
            }
        }
    }

    details?.let { model ->
        val report = vm.compatibility(model)
        AlertDialog(
            onDismissRequest = { details = null },
            confirmButton = { TextButton(onClick = { details = null }) { Text("Close") } },
            dismissButton = { TextButton(onClick = { confirmDelete = model; details = null }) { Text("Delete", color = Color(0xFFFF6B6B)) } },
            containerColor = Panel,
            title = { Text(model.displayName, color = Neon) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DetailRow("Architecture", model.architecture)
                    DetailRow("Quantization", model.quantization)
                    DetailRow("File size", "${model.sizeBytes / 1024 / 1024} MB")
                    DetailRow("Trained context", if (model.contextLength > 0) "${model.contextLength} tokens" else "unknown")
                    DetailRow("GGUF version", model.ggufVersion.toString())
                    DetailRow("Tensors", model.tensorCount.toString())
                    DetailRow("Metadata keys", model.metadataCount.toString())
                    DetailRow("Source", model.sourceUrl ?: "Local import")
                    DetailRow("SHA-256", model.sha256?.take(16)?.plus("…") ?: "not computed")
                    HorizontalDivider(color = Neon.copy(alpha = .3f))
                    Text("MEMORY ESTIMATE (${state.contextSize} ctx)", color = Neon, fontWeight = FontWeight.Bold)
                    DetailRow("Weights + buffers", "~${report.estimatedModelMb} MB")
                    DetailRow("KV cache + compute", "~${report.estimatedKvMb} MB")
                    DetailRow("Total vs free RAM", "~${report.estimatedTotalMb} / ${report.availableRamMb} MB")
                    report.notes.forEach { Text("• $it", color = Color(0xFFFFD166)) }
                }
            }
        )
    }

    confirmDelete?.let { model ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            confirmButton = { TextButton(onClick = { vm.deleteModel(model); confirmDelete = null }) { Text("Delete", color = Color(0xFFFF6B6B)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
            containerColor = Panel,
            title = { Text("Delete ${model.displayName}?") },
            text = { Text("Removes the ${model.sizeBytes / 1024 / 1024} MB file from this device.") }
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) = Row { Text(label, color = Color.LightGray, modifier = Modifier.width(140.dp)); Text(value) }

@Composable
private fun VerdictChip(verdict: Verdict, totalMb: Long) {
    val (label, color) = when (verdict) {
        Verdict.GOOD -> "Fits: ~$totalMb MB" to Neon
        Verdict.CAUTION -> "Tight: ~$totalMb MB" to Color(0xFFFFD166)
        Verdict.RISKY -> "Too large: ~$totalMb MB" to Color(0xFFFF6B6B)
    }
    Text(label, color = color, style = MaterialTheme.typography.labelMedium)
}
