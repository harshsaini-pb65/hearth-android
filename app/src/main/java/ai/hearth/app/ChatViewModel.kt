package ai.hearth.app

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ChatMessage(val role: String, val content: String)

enum class Stage { PICK_MODEL, DOWNLOADING, LOADING, READY, ERROR }

const val SYSTEM_PROMPT =
    "You are Hearth, a private AI assistant running entirely on the user's phone. " +
    "Be helpful, clear and concise."

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val store = ModelStore(app)
    private val llama = LlamaBridge()

    var stage by mutableStateOf(Stage.PICK_MODEL)
        private set
    var statusText by mutableStateOf("")
        private set
    var progress by mutableStateOf(0f)
        private set
    var errorText by mutableStateOf<String?>(null)
        private set
    var modelLabel by mutableStateOf("")
        private set
    var isGenerating by mutableStateOf(false)
        private set

    val messages = mutableStateListOf<ChatMessage>()
    private var genJob: Job? = null

    val catalog = ModelCatalog.models
    fun installedModels(): List<File> = store.installed()
    fun isDownloaded(m: ModelInfo) = store.isDownloaded(m)

    init {
        // If a model is already on the device, load it straight away.
        val existing = store.installed().firstOrNull()
        if (existing != null) loadModel(existing)
    }

    // ---------- model management ----------
    fun downloadAndLoad(m: ModelInfo) {
        errorText = null
        stage = Stage.DOWNLOADING
        statusText = "Downloading ${m.name}…"
        progress = 0f
        viewModelScope.launch {
            val res = store.download(m) { p, done, total ->
                progress = if (p >= 0f) p else 0f
                val mbDone = done / 1_048_576
                statusText = if (total > 0)
                    "Downloading ${m.name} — $mbDone MB of ${total / 1_048_576} MB"
                else
                    "Downloading ${m.name} — $mbDone MB"
            }
            res.fold(
                onSuccess = { loadModel(it) },
                onFailure = {
                    stage = Stage.ERROR
                    errorText = it.message ?: "Download failed."
                }
            )
        }
    }

    fun downloadCustom(url: String) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http")) {
            errorText = "That doesn't look like a link."
            return
        }
        val name = trimmed.substringAfterLast('/').substringBefore('?').ifBlank { "custom.gguf" }
        val info = ModelInfo("custom", "Custom model", "", "", trimmed,
            if (name.endsWith(".gguf")) name else "$name.gguf")
        downloadAndLoad(info)
    }

    fun importModel(uri: Uri, displayName: String) {
        errorText = null
        stage = Stage.DOWNLOADING
        statusText = "Importing $displayName…"
        progress = -1f
        viewModelScope.launch {
            val res = store.importFrom(uri, displayName) { done ->
                statusText = "Importing $displayName — ${done / 1_048_576} MB"
            }
            res.fold(
                onSuccess = { loadModel(it) },
                onFailure = {
                    stage = Stage.ERROR
                    errorText = it.message ?: "Import failed."
                }
            )
        }
    }

    fun loadModel(file: File) {
        errorText = null
        stage = Stage.LOADING
        statusText = "Loading ${file.name}…"
        viewModelScope.launch {
            val ok = withContext(Dispatchers.Default) { llama.load(file.absolutePath) }
            if (ok) {
                modelLabel = file.name.removeSuffix(".gguf")
                stage = Stage.READY
                statusText = ""
            } else {
                stage = Stage.ERROR
                errorText = "Couldn't load that model. It may be corrupted, or too large for this phone's memory. Try the 0.5B model."
            }
        }
    }

    fun deleteModel(file: File) {
        store.delete(file)
        if (store.installed().isEmpty()) {
            llama.free()
            stage = Stage.PICK_MODEL
            modelLabel = ""
        }
    }

    fun backToModels() {
        stage = Stage.PICK_MODEL
        errorText = null
    }

    // ---------- chat ----------
    fun send(text: String) {
        val prompt = text.trim()
        if (prompt.isEmpty() || isGenerating || stage != Stage.READY) return

        messages.add(ChatMessage("user", prompt))
        messages.add(ChatMessage("assistant", ""))
        val replyIndex = messages.lastIndex
        isGenerating = true

        genJob = viewModelScope.launch {
            // Keep the context small: system prompt + the last few turns.
            val history = buildList {
                add(ChatMessage("system", SYSTEM_PROMPT))
                addAll(messages.dropLast(1).takeLast(8))
            }

            val formatted = withContext(Dispatchers.Default) { llama.formatChat(history) }

            withContext(Dispatchers.Default) {
                llama.generate(formatted, maxTokens = 512, sink = object : TokenSink {
                    override fun onToken(token: String): Boolean {
                        val current = messages.getOrNull(replyIndex) ?: return false
                        messages[replyIndex] = current.copy(content = current.content + token)
                        return isGenerating
                    }
                })
            }

            if (messages.getOrNull(replyIndex)?.content.isNullOrBlank()) {
                messages[replyIndex] = ChatMessage("assistant", "(no reply — try a shorter message)")
            }
            isGenerating = false
        }
    }

    fun stopGenerating() {
        isGenerating = false
        llama.stop()
    }

    fun newChat() {
        if (isGenerating) stopGenerating()
        genJob?.cancel()
        messages.clear()
        llama.reset()
    }

    override fun onCleared() {
        super.onCleared()
        llama.stop()
        llama.free()
    }
}
