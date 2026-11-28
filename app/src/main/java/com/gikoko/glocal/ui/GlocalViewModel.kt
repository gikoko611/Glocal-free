package com.gikoko.glocal.ui

import android.app.Application
import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gikoko.glocal.GlocalApplication
import com.gikoko.glocal.core.database.ConversationEntity
import com.gikoko.glocal.core.database.MessageEntity
import com.gikoko.glocal.core.database.ModelEntity
import com.gikoko.glocal.core.engine.GenerationStats
import com.gikoko.glocal.core.engine.NativeLlama
import com.gikoko.glocal.core.storage.ModelImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

data class ChatLine(val role: String, val text: String, val streaming: Boolean = false)
data class UiState(
    val models: List<ModelEntity> = emptyList(),
    val selected: ModelEntity? = null,
    val messages: List<ChatLine> = emptyList(),
    val busy: Boolean = false,
    val loaded: Boolean = false,
    val status: String = "No model loaded",
    val availableRamMb: Long = 0,
    val contextSize: Int = 1024,
    val threads: Int = 3,
    val temperature: Float = 0.7f,
    val maxTokens: Int = 128,
    val lastStats: GenerationStats? = null,
    val chatTemplateFallback: Boolean = false
)

class GlocalViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = (application as GlocalApplication).database.dao()
    private val importer = ModelImporter(application)
    private val engine = NativeLlama()
    private val _state = MutableStateFlow(UiState(availableRamMb = availableRam()))
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var activeConversationId: Long? = null

    init {
        viewModelScope.launch { dao.models().collect { list -> _state.update { s -> s.copy(models = list, selected = s.selected ?: list.firstOrNull()) } } }
    }

    fun select(model: ModelEntity) = _state.update { it.copy(selected = model) }

    fun importModel(uri: Uri) = viewModelScope.launch {
        _state.update { it.copy(busy = true, status = "Importing GGUF…") }
        runCatching { importer.import(uri) }.onSuccess { (model, warning) ->
            dao.upsertModel(model)
            _state.update { it.copy(selected = model, busy = false, status = warning ?: "Model imported") }
        }.onFailure { error -> _state.update { it.copy(busy = false, status = error.message ?: "Import failed") } }
    }

    fun loadSelected() = viewModelScope.launch {
        val model = _state.value.selected ?: return@launch
        _state.update { it.copy(busy = true, status = "Loading ${model.displayName}…") }
        runCatching {
            withContext(Dispatchers.Default) {
                engine.nativeLoadModel(model.localPath, _state.value.contextSize, _state.value.threads)
                engine.nativeHasChatTemplate()
            }
        }.onSuccess { hasTemplate ->
            val note = if (hasTemplate) "" else " (no chat template in GGUF, using ChatML)"
            _state.update { it.copy(busy = false, loaded = true, chatTemplateFallback = !hasTemplate, status = "Loaded ${model.displayName}$note", availableRamMb = availableRam()) }
        }.onFailure { e -> _state.update { it.copy(busy = false, loaded = false, status = e.message ?: "Load failed", availableRamMb = availableRam()) } }
    }

    fun send(text: String) = viewModelScope.launch {
        if (text.isBlank() || !_state.value.loaded || _state.value.busy) return@launch
        val user = ChatLine("You", text.trim())
        // Add the user turn and an empty assistant bubble that fills in as tokens stream.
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
                    availableRamMb = availableRam()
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

    // nativeUnload waits for the engine lock, which a running generation holds. Cancel first and
    // free the model on a worker thread so the UI thread never blocks on it.
    fun unload() = viewModelScope.launch {
        engine.nativeCancel()
        _state.update { it.copy(status = "Unloading…") }
        withContext(Dispatchers.Default) { engine.nativeUnload() }
        _state.update { it.copy(loaded = false, status = "Model unloaded", availableRamMb = availableRam()) }
    }

    fun refreshRam() = _state.update { it.copy(availableRamMb = availableRam()) }

    private fun persist(user: String, ai: String) = viewModelScope.launch {
        val conversationId = activeConversationId ?: dao.insertConversation(ConversationEntity(title = user.take(50))).also { activeConversationId = it }
        dao.insertMessage(MessageEntity(conversationId = conversationId, role = "user", content = user))
        dao.insertMessage(MessageEntity(conversationId = conversationId, role = "assistant", content = ai))
        dao.touchConversation(conversationId)
    }

    private fun availableRam(): Long {
        val manager = getApplication<Application>().getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return ActivityManager.MemoryInfo().also(manager::getMemoryInfo).availMem / 1024 / 1024
    }

    private fun List<ChatLine>.replaceAt(index: Int, line: ChatLine): List<ChatLine> =
        if (index !in indices) this else toMutableList().also { it[index] = line }

    override fun onCleared() { engine.nativeCancel(); super.onCleared() }
}
