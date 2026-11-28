package com.gikoko.glocal

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gikoko.glocal.ui.*

class MainActivity : ComponentActivity() {
    private val viewModel: GlocalViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GlocalTheme { App(viewModel) } }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshDevice()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(vm: GlocalViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importModel) }
    val import = { picker.launch(arrayOf("application/octet-stream", "*/*")) }
    Scaffold(
        containerColor = Ink,
        topBar = {
            TopAppBar(
                title = { Column { Text("G LOCAL", fontWeight = FontWeight.Black, color = Neon); Text("OFFLINE AI STUDIO", style = MaterialTheme.typography.labelSmall) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF08100B)) {
                listOf(
                    Icons.Default.Home to "Home",
                    Icons.Default.Chat to "Chat",
                    Icons.Default.Memory to "Models",
                    Icons.Default.Download to "Download",
                    Icons.Default.Settings to "Settings"
                ).forEachIndexed { i, item ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(item.first, item.second) }, label = { Text(item.second) })
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> Home(state, import, { tab = 1 }, { tab = 3 })
                1 -> ChatScreen(state, vm::send, vm::stop)
                2 -> ModelsScreen(state, vm, import, { tab = 3 })
                3 -> DownloadCenterScreen(state, vm)
                else -> SettingsScreen(state)
            }
        }
    }
}

@Composable
private fun Home(s: UiState, import: () -> Unit, chat: () -> Unit, downloads: () -> Unit) = LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    item { Text("YOUR AI. YOUR DEVICE. YOUR PRIVACY.", color = Neon, fontWeight = FontWeight.Bold) }
    item {
        NeonPanel {
            Text("DEVICE STATUS", color = Neon)
            Text("RAM free: ${s.device.availableRamMb} MB of ${s.device.totalRamMb} MB" + if (s.device.lowMemory) " (low memory)" else "")
            Text("Storage free: ${s.device.freeStorageMb} MB")
            Text("Installed models: ${s.models.size} (${s.modelsStorageMb} MB)")
            Text("Model: " + (if (s.loaded) s.selected?.displayName ?: "loaded" else "none loaded"))
            s.lastStats?.let { Text(String.format(java.util.Locale.US, "Last speed: %.1f tok/s", it.tokensPerSecond)) }
            Text(s.status, color = Color.LightGray)
        }
    }
    item {
        NeonPanel {
            Text("QUICK ACTIONS", color = Neon)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = import) { Text("Import GGUF") }
                OutlinedButton(onClick = downloads) { Text("Download") }
                OutlinedButton(onClick = chat) { Text("Chat") }
            }
        }
    }
    item { Text("Recommended for Redmi 9A: 0.5B–1B Q4 GGUF, 1024 context, 3 threads.", color = Color.LightGray) }
}

@Composable
private fun ChatScreen(s: UiState, send: (String) -> Unit, stop: () -> Unit) {
    var input by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text(if (s.loaded) "● ${s.status}" else "Import and load a model first", color = if (s.loaded) Neon else Color.Gray)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
            items(s.messages) { line -> Card(colors = CardDefaults.cardColors(containerColor = if (line.role == "You") Color(0xFF16351F) else Panel), modifier = Modifier.fillMaxWidth(if (line.role == "You") .88f else 1f)) { Column(Modifier.padding(12.dp)) { Text(line.role, color = Neon, fontWeight = FontWeight.Bold); Text(line.text) } } }
            if (s.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), label = { Text("Message") }, enabled = s.loaded && !s.busy)
            if (s.busy) Button(onClick = stop) { Text("Stop") } else Button(onClick = { send(input); input = "" }, enabled = s.loaded && input.isNotBlank()) { Text("Send") }
        }
    }
}

@Composable
private fun SettingsScreen(s: UiState) = Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    NeonPanel { Text("BALANCED MODE", color = Neon); Text("Context: ${s.contextSize} tokens"); Text("CPU threads: ${s.threads}"); Text("Maximum output: ${s.maxTokens} tokens"); Text("Temperature: ${s.temperature}") }
    NeonPanel { Text("PRIVACY", color = Neon); Text("Inference, chats, and models stay on this device. Internet is used only when you start a download yourself.") }
    Text("G LOCAL • Powered by G.I KO KO", color = Color.Gray)
}
