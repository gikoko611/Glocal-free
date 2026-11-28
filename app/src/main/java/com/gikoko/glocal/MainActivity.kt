package com.gikoko.glocal

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(vm: GlocalViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importModel) }
    Scaffold(
        containerColor = Ink,
        topBar = { TopAppBar(title = { Column { Text("G LOCAL", fontWeight = FontWeight.Black, color = Neon); Text("OFFLINE AI STUDIO", style = MaterialTheme.typography.labelSmall) } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink)) },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF08100B)) {
                listOf(Icons.Default.Home to "Home", Icons.Default.Chat to "Chat", Icons.Default.Memory to "Models", Icons.Default.Settings to "Settings").forEachIndexed { i, item ->
                    NavigationBarItem(selected = tab == i, onClick = { tab = i }, icon = { Icon(item.first, item.second) }, label = { Text(item.second) })
                }
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> Home(state, { picker.launch(arrayOf("application/octet-stream", "*/*")) }, { tab = 1 })
                1 -> ChatScreen(state, vm::send, vm::stop)
                2 -> Models(state, vm::select, vm::loadSelected, vm::unload, { picker.launch(arrayOf("application/octet-stream", "*/*")) })
                else -> SettingsScreen(state)
            }
        }
    }
}

@Composable
private fun GlowCard(content: @Composable ColumnScope.() -> Unit) = Card(colors = CardDefaults.cardColors(containerColor = Panel), border = BorderStroke(1.dp, Neon.copy(alpha = .45f)), modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content) }

@Composable
private fun Home(s: UiState, import: () -> Unit, chat: () -> Unit) = LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    item { Text("YOUR AI. YOUR DEVICE. YOUR PRIVACY.", color = Neon, fontWeight = FontWeight.Bold) }
    item { GlowCard { Text("DEVICE STATUS", color = Neon); Text("Available RAM: ${s.availableRamMb} MB"); Text("Installed models: ${s.models.size}"); Text(s.status) } }
    item { GlowCard { Text("QUICK ACTIONS", color = Neon); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button(onClick = import) { Text("Import GGUF") }; OutlinedButton(onClick = chat) { Text("Open Chat") } } } }
    item { Text("Recommended for Redmi 9A: 0.5B–1B Q4 GGUF, ECO mode, 1024 context.", color = Color.LightGray) }
}

@Composable
private fun Models(s: UiState, select: (com.gikoko.glocal.core.database.ModelEntity) -> Unit, load: () -> Unit, unload: () -> Unit, import: () -> Unit) = LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button(onClick = import, enabled = !s.busy) { Text("Import GGUF") }; if (s.loaded) OutlinedButton(onClick = unload) { Text("Unload") } } }
    item { Text(s.status, color = Neon) }
    items(s.models) { model ->
        Card(onClick = { select(model) }, colors = CardDefaults.cardColors(containerColor = if (s.selected?.uri == model.uri) Color(0xFF173221) else Panel), border = BorderStroke(1.dp, Neon.copy(alpha = .4f))) {
            Column(Modifier.padding(14.dp)) { Text(model.displayName, fontWeight = FontWeight.Bold); Text("${model.sizeBytes / 1024 / 1024} MB • Local GGUF"); if (s.selected?.uri == model.uri) Button(onClick = load, enabled = !s.busy && !s.loaded) { Text("Load model") } }
        }
    }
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
    GlowCard { Text("BALANCED MODE", color = Neon); Text("Context: ${s.contextSize} tokens"); Text("CPU threads: ${s.threads}"); Text("Maximum output: ${s.maxTokens} tokens"); Text("Temperature: ${s.temperature}") }
    GlowCard { Text("PRIVACY", color = Neon); Text("Inference, chats, and models stay on this device. Internet is used only when you explicitly download something.") }
    Text("G LOCAL • Powered by G.I KO KO", color = Color.Gray)
}
