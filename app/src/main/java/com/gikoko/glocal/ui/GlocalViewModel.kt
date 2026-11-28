package com.gikoko.glocal.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gikoko.glocal.GlocalApplication
import com.gikoko.glocal.core.database.ConversationEntity
import com.gikoko.glocal.core.database.DownloadEntity
import com.gikoko.glocal.core.database.MessageEntity
import com.gikoko.glocal.core.database.ModelEntity
import com.gikoko.glocal.core.download.DownloadManager
import com.gikoko.glocal.core.engine.GenerationStats
import com.gikoko.glocal.core.engine.NativeLlama
import com.gikoko.glocal.core.model.Compatibility
import com.gikoko.glocal.core.model.CompatibilityReport
import com.gikoko.glocal.core.model.DeviceSnapshot
import com.gikoko.glocal.core.model.Verdict
import com.gikoko.glocal.core.storage.ModelImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class ChatLine(val role: String, val text: String, val streaming: Boolean = false)

data class UiState(
    val models: List<ModelEntity> = emptyList(),
    val selected: ModelEntity? = null,
    val messages: List<ChatLine> = emptyList(),
    val busy: Boolean = false,
    val loaded: Boolean = false,
    val status: String = "No model loaded",
    val device: DeviceSnapshot = DeviceSnapshot(0, 0, 0, false),
    val contextSize: Int = 1024,
    val threads: Int = 3,
    val temperature: Float = 0.7f,
    val maxTokens: Int = 128,
    val lastStats: GenerationStats? = null,
    val chatTemplateFallback: Boolean = false,
    val downloads: List<DownloadEntity> = emptyList(),
    val downloadMessage: String? = null,
    val modelsStorageMb: Long = 0
) {
    val availableRamMb: Long get() = device.availableRamMb
}

class GlocalViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = (application as GlocalApplication).database.dao()
    private val importer = ModelImporter(application)
    private val engine = NativeLlama()
    val downloads = DownloadManager(application, dao)
    private val _state = MutableStateFlow(UiState(device = Compatibility.snapshot(application)))
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var activeConversationId: Long? = null

    init {
        viewModelScope.launch {
            dao.models().collect { list ->
                _state.update { s -> s.copy(models = list, selected = list.firstOrNull { it.uri == s.selected?.uri } ?: list.firstOrNull(), modelsStorageMb = list.sumOf { it.sizeBytes } / 1024 / 1024) }
            }
        }
        viewModelScope.launch { dao.downloads().collect { list -> _state.update { it.copy(downloads = list) } } }
    }

    fun select(model: ModelEntity) = _state.update { it.copy(selected = model) }

    fun compatibility(model: ModelEntity): CompatibilityReport = Compatibility.analyze(model, _state.value.contextSize, _state.value.device.availableRamMb)

    fun toggleFavorite(model: ModelEntity) = viewModelScope.launch { dao.toggleFavorite(model.uri) }

    fun deleteModel(model: ModelEntity) = viewModelScope.launch {
        if (_state.value.loaded && _state.value.selected?.uri == model.uri) unloadInternal()
        withContext(Dispatchers.IO) { File(model.localPath).delete() }
        dao.deleteModel(model.uri)
        _state.update { it.copy(status = "Deleted ${model.displayName}", device = Compatibility.snapshot(getApplication())) }
    }

    fun importModel(uri: Uri) = viewModelScope.launch {
        _state.update { it.copy(busy = true, status = "Importing GGUF…") }
        runCatching { importer.import(uri) }.onSuccess { (model, warning) ->
            dao.upsertModel(model)
            _state.update { it.copy(selected = model, busy = false, status = warning ?: "Imported ${model.displayName}", device = Compatibility.snapshot(getApplication())) }
        }.onFailure { error -> _state.update { it.copy(busy = false, status = error.message ?: "Import failed") } }
    }

    fun loadSelected(force: Boolean = false) = viewModelScope.launch {
        val model = _state.value.selected ?: return@launch
        val report = compatibility(model)
        if (report.verdict == Verdict.RISKY && !force) {
            _state.update { it.copy(status = "Not loaded: needs ~${report.estimatedTotalMb} MB, ${report.availableRamMb} MB free. Close apps or tap Load anyway.") }
            return@launch
        }
        _state.update { it.copy(busy = true, status = "Loading ${model.displayName}…") }
        runCatching {
            withContext(Dispatchers.Default) {
                engine.nativeLoadModel(model.localPath, _state.value.contextSize, _state.value.threads)
                engine.nativeHasChatTemplate()
            }
        }.onSuccess { hasTemplate ->
            val note = if (hasTemplate) "" else " (no chat template in GGUF, using ChatML)"
            _state.update { it.copy(busy = false, loaded = true, chatTemplateFallback = !hasTemplate, status = "Loaded ${model.displayName}$note", device = Compatibility.snapshot(getApplication())) }
        }.onFailure { e -> _state.update { it.copy(busy = false, loaded = false, status = e.message ?: "Load failed", device = Compatibility.snapshot(getApplication())) } }
    }

    fun send(text: String) = viewModelScope.launch {
        if (text.isBlank() || !_state.value.loaded || _state.value.busy) return@launch
        val user = ChatLine("You", text.trim())
        _state.update { it.copy(messages = it.messages + user + ChatLine("G LOCAL", "", streaming = true), busy = true, status = "Generating locally…") }
        val s = _state.value
        val history = s.messages.dropLast(1)
        val assistantIndex = history.size
        val roles = history.map { if (it.role == "You") "user" else "assistant" }.toTypedArray()
        val contents = history.map(ChatLine::text).toTypedArray()
        val builder = StringBuilder()
        runCatching {
            withContext(Dispatchers.Default) {
                val prompt = engine.nativeApplyChatTemplate(
                    "You are G LOCAL, a helpful private AI assistant running entirely on the user's device.",
                    roles,
                    contents
                )
                engine.generate(prompt, s.maxTokens, s.temperature, 40, 0.95f, 1.1f) { chunk ->
                    builder.append(chunk)
                    val snapshot = builder.toString()
                    _state.update { st -> st.copy(messages = st.messages.replaceAt(assistantIndex, ChatLine("G LOCAL", snapshot, streaming = true))) }
                    true
                }
            }
        }.onSuccess { stats ->
            val answer = builder.toString()
            _state.update {
                it.copy(
                    messages = it.messages.replaceAt(assistantIndex, ChatLine("G LOCAL", answer)),
                    busy = false,
                    lastStats = stats,
                    status = String.format(Locale.US, "%d tokens • %.1f tok/s • prompt %d ms", stats.generatedTokens, stats.tokensPerSecond, stats.promptMillis),
                    device = Compatibility.snapshot(getApplication())
                )
            }
            if (answer.isNotBlank()) persist(user.text, answer)
        }.onFailure { e ->
            val partial = builder.toString()
            _state.update {
                val msgs = if (partial.isBlank()) it.messages.filterIndexed { i, _ -> i != assistantIndex } else it.messages.replaceAt(assistantIndex, ChatLine("G LOCAL", partial))
                it.copy(messages = msgs, busy = false, status = e.message ?: "Generation failed")
            }
        }
    }

    fun stop() { engine.nativeCancel(); _state.update { it.copy(status = "Stopping…") } }

    fun unload() = viewModelScope.launch { unloadInternal() }

    private suspend fun unloadInternal() {
        engine.nativeCancel()
        _state.update { it.copy(status = "Unloading…") }
        withContext(Dispatchers.Default) { engine.nativeUnload() }
        _state.update { it.copy(loaded = false, status = "Model unloaded", device = Compatibility.snapshot(getApplication())) }
    }

    fun refreshDevice() = _state.update { it.copy(device = Compatibility.snapshot(getApplication())) }

    // Download center
    fun startDownload(rawUrl: String, sha256: String?) = viewModelScope.launch {
        val url = downloads.normalizeUrl(rawUrl)
        if (url == null) {
            _state.update { it.copy(downloadMessage = "Enter an https:// link to a .gguf file or a Hugging Face file page") }
            return@launch
        }
        downloads.enqueue(url, sha256)
        _state.update { it.copy(downloadMessage = "Queued ${downloads.fileNameFor(url)}") }
    }

    fun resumeDownload(entry: DownloadEntity) = viewModelScope.launch {
        downloads.enqueue(entry.url, entry.expectedSha256)
        _state.update { it.copy(downloadMessage = "Resuming ${entry.fileName}") }
    }

    fun pauseDownload(entry: DownloadEntity) { downloads.pause(entry.id); _state.update { it.copy(downloadMessage = "Pausing ${entry.fileName}") } }

    fun removeDownload(entry: DownloadEntity) = viewModelScope.launch { downloads.remove(entry); _state.update { it.copy(downloadMessage = null) } }

    fun clearDownloadMessage() = _state.update { it.copy(downloadMessage = null) }

    private fun persist(user: String, ai: String) = viewModelScope.launch {
        val conversationId = activeConversationId ?: dao.insertConversation(ConversationEntity(title = user.take(50))).also { activeConversationId = it }
        dao.insertMessage(MessageEntity(conversationId = conversationId, role = "user", content = user))
        dao.insertMessage(MessageEntity(conversationId = conversationId, role = "assistant", content = ai))
        dao.touchConversation(conversationId)
    }

    private fun List<ChatLine>.replaceAt(index: Int, line: ChatLine): List<ChatLine> =
        if (index !in indices) this else toMutableList().also { it[index] = line }

    override fun onCleared() { engine.nativeCancel(); super.onCleared() }
}
