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
import com.gikoko.glocal.core.engine.NativeLlama
import com.gikoko.glocal.core.storage.ModelImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChatLine(val role: String, val text: String)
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
    val maxTokens: Int = 128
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
        runCatching { withContext(Dispatchers.Default) { engine.nativeLoadModel(model.localPath, _state.value.contextSize, _state.value.threads) } }
            .onSuccess { _state.update { it.copy(busy = false, loaded = true, status = "Loaded ${model.displayName}") } }
            .onFailure { e -> _state.update { it.copy(busy = false, loaded = false, status = e.message ?: "Load failed") } }
    }

    fun send(text: String) = viewModelScope.launch {
        if (text.isBlank() || !_state.value.loaded || _state.value.busy) return@launch
        val user = ChatLine("You", text.trim())
        _state.update { it.copy(messages = it.messages + user, busy = true, status = "Generating locally…") }
        val s = _state.value
        val history = s.messages
        val roles = history.map { if (it.role == "You") "user" else "assistant" }.toTypedArray()
        val contents = history.map(ChatLine::text).toTypedArray()
        runCatching {
            withContext(Dispatchers.Default) {
                val prompt = engine.nativeApplyChatTemplate(
                    "You are G LOCAL, a helpful private AI assistant running entirely on the user's device.",
                    roles,
                    contents
                )
                engine.nativeGenerate(prompt, s.maxTokens, s.temperature, 40, 0.95f, 1.1f)
            }
        }.onSuccess { answer ->
            _state.update { it.copy(messages = it.messages + ChatLine("G LOCAL", answer), busy = false, status = "Offline • private") }
            persist(user.text, answer)
        }.onFailure { e -> _state.update { it.copy(busy = false, status = e.message ?: "Generation failed") } }
    }

    fun stop() { engine.nativeCancel(); _state.update { it.copy(status = "Stopping…") } }
    fun unload() { engine.nativeUnload(); _state.update { it.copy(loaded = false, status = "Model unloaded") } }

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

    override fun onCleared() { engine.nativeCancel(); super.onCleared() }
}
