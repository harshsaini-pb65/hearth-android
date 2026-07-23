package ai.hearth.app

import android.app.Application
import android.net.Uri
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class Stage { PICK_MODEL, DOWNLOADING, LOADING, READY, ERROR }
enum class Screen { CHAT, SETTINGS }

private const val MAX_DOC_CHARS = 6000

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val modelStore = ModelStore(app)
    private val store = Store(app)
    private val llama = LlamaBridge()

    // ---- model / stage ----
    var stage by mutableStateOf(Stage.PICK_MODEL); private set
    var screen by mutableStateOf(Screen.CHAT)
    var statusText by mutableStateOf(""); private set
    var progress by mutableStateOf(0f); private set
    var errorText by mutableStateOf<String?>(null); private set
    var modelLabel by mutableStateOf(""); private set
    var isGenerating by mutableStateOf(false); private set

    // ---- chats ----
    val projects = mutableStateListOf<Project>()
    var activeProjectId by mutableStateOf(""); private set
    var activeChatId by mutableStateOf(""); private set
    val messages = mutableStateListOf<Msg>()

    // ---- settings ----
    var settings by mutableStateOf(Settings())

    // ---- attachment pending on the next message ----
    var attachName by mutableStateOf(""); private set
    var attachText: String = ""
    var attachNote by mutableStateOf(""); private set
    var attachBusy by mutableStateOf(false); private set

    // ---- live speed readout ----
    var liveTps by mutableStateOf(0f); private set

    private var genJob: Job? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    val catalog = ModelCatalog.models
    fun installedModels(): List<File> = modelStore.installed()
    fun isDownloaded(m: ModelInfo) = modelStore.isDownloaded(m)
    val presets = Presets.all

    init {
        settings = store.loadSettings()
        projects.addAll(store.loadProjects())
        val (ap, ac) = store.loadActive()
        val p = projects.firstOrNull { it.id == ap } ?: projects.first()
        val c = p.chats.firstOrNull { it.id == ac } ?: p.chats.first()
        activeProjectId = p.id
        activeChatId = c.id
        messages.addAll(c.messages)

        tts = TextToSpeech(app) { st ->
            if (st == TextToSpeech.SUCCESS) {
                ttsReady = true
                try { tts?.language = Locale.getDefault() } catch (_: Exception) { }
            }
        }

        modelStore.installed().firstOrNull()?.let { loadModel(it) }
    }

    // ---------------- model management ----------------
    fun downloadAndLoad(m: ModelInfo) {
        errorText = null; stage = Stage.DOWNLOADING; progress = 0f
        statusText = "Downloading ${m.name}…"
        viewModelScope.launch {
            val res = modelStore.download(m) { p, done, total ->
                progress = if (p >= 0f) p else 0f
                statusText = if (total > 0)
                    "Downloading ${m.name} — ${done / 1_048_576} MB of ${total / 1_048_576} MB"
                else "Downloading ${m.name} — ${done / 1_048_576} MB"
            }
            res.fold(
                onSuccess = { loadModel(it) },
                onFailure = { stage = Stage.ERROR; errorText = it.message ?: "Download failed." }
            )
        }
    }

    fun downloadCustom(url: String) {
        val t = url.trim()
        if (!t.startsWith("http")) { errorText = "That doesn't look like a link."; return }
        val n = t.substringAfterLast('/').substringBefore('?').ifBlank { "custom.gguf" }
        downloadAndLoad(ModelInfo("custom", "Custom model", "", "", t, if (n.endsWith(".gguf")) n else "$n.gguf"))
    }

    fun importModel(uri: Uri, displayName: String) {
        errorText = null; stage = Stage.DOWNLOADING; progress = -1f
        statusText = "Importing $displayName…"
        viewModelScope.launch {
            modelStore.importFrom(uri, displayName) { done ->
                statusText = "Importing $displayName — ${done / 1_048_576} MB"
            }.fold(
                onSuccess = { loadModel(it) },
                onFailure = { stage = Stage.ERROR; errorText = it.message ?: "Import failed." }
            )
        }
    }

    fun loadModel(file: File) {
        errorText = null; stage = Stage.LOADING
        statusText = "Loading ${file.name}…"
        viewModelScope.launch {
            val ok = withContext(Dispatchers.Default) { llama.load(file.absolutePath) }
            if (ok) {
                modelLabel = file.name.removeSuffix(".gguf")
                stage = Stage.READY; statusText = ""
            } else {
                stage = Stage.ERROR
                errorText = "Couldn't load that model. It may be corrupted, or too large for this phone's memory. Try the 0.5B model."
            }
        }
    }

    fun deleteModel(file: File) {
        modelStore.delete(file)
        if (modelStore.installed().isEmpty()) {
            llama.free(); stage = Stage.PICK_MODEL; modelLabel = ""
        }
    }

    fun backToModels() { stage = Stage.PICK_MODEL; errorText = null }

    // ---------------- chats / projects ----------------
    private fun currentChat(): Chat? =
        projects.firstOrNull { it.id == activeProjectId }?.chats?.firstOrNull { it.id == activeChatId }

    private fun persist() {
        currentChat()?.let { c ->
            c.messages.clear(); c.messages.addAll(messages); c.updatedAt = System.currentTimeMillis()
        }
        store.saveProjects(projects, activeProjectId, activeChatId)
    }

    fun selectChat(projectId: String, chatId: String) {
        if (isGenerating) stopGenerating()
        persist()
        activeProjectId = projectId; activeChatId = chatId
        messages.clear()
        currentChat()?.let { messages.addAll(it.messages) }
        llama.reset(); clearAttachment()
        store.saveProjects(projects, activeProjectId, activeChatId)
    }

    fun newChat(projectId: String = activeProjectId) {
        if (isGenerating) stopGenerating()
        persist()
        val p = projects.firstOrNull { it.id == projectId } ?: projects.first()
        val c = Chat(newId(), "New chat")
        p.chats.add(0, c)
        activeProjectId = p.id; activeChatId = c.id
        messages.clear(); llama.reset(); clearAttachment()
        store.saveProjects(projects, activeProjectId, activeChatId)
    }

    fun newProject(name: String) {
        val n = name.trim(); if (n.isEmpty()) return
        persist()
        val c = Chat(newId(), "New chat")
        val p = Project(newId(), n, mutableListOf(c))
        projects.add(p)
        activeProjectId = p.id; activeChatId = c.id
        messages.clear(); llama.reset()
        store.saveProjects(projects, activeProjectId, activeChatId)
    }

    fun renameProject(projectId: String, name: String) {
        val n = name.trim(); if (n.isEmpty()) return
        val i = projects.indexOfFirst { it.id == projectId }
        if (i >= 0) {
            projects[i] = projects[i].also { it.name = n }
            store.saveProjects(projects, activeProjectId, activeChatId)
        }
    }

    fun renameChat(chatId: String, title: String) {
        val t = title.trim(); if (t.isEmpty()) return
        projects.forEach { p -> p.chats.firstOrNull { it.id == chatId }?.title = t }
        // reassign to trigger recomposition
        val idx = projects.indexOfFirst { p -> p.chats.any { it.id == chatId } }
        if (idx >= 0) projects[idx] = projects[idx]
        store.saveProjects(projects, activeProjectId, activeChatId)
    }

    fun deleteChat(projectId: String, chatId: String) {
        val pi = projects.indexOfFirst { it.id == projectId }
        if (pi < 0) return
        val p = projects[pi]
        p.chats.removeAll { it.id == chatId }
        if (p.chats.isEmpty()) p.chats.add(Chat(newId(), "New chat"))
        projects[pi] = p
        if (activeChatId == chatId) selectChat(p.id, p.chats.first().id)
        else store.saveProjects(projects, activeProjectId, activeChatId)
    }

    fun deleteProject(projectId: String) {
        if (projects.size <= 1) return
        projects.removeAll { it.id == projectId }
        if (activeProjectId == projectId) {
            val p = projects.first(); selectChat(p.id, p.chats.first().id)
        } else store.saveProjects(projects, activeProjectId, activeChatId)
    }

    // ---------------- settings ----------------
    fun updateSettings(block: (Settings) -> Settings) {
        settings = block(settings)
        store.saveSettings(settings)
    }

    // ---------------- attachments ----------------
    fun attach(uri: Uri) {
        attachBusy = true
        attachName = DocExtract.displayName(getApplication<Application>(), uri)
        attachNote = "reading…"
        viewModelScope.launch {
            DocExtract.extract(getApplication<Application>(), uri, MAX_DOC_CHARS).fold(
                onSuccess = { doc ->
                    attachText = doc.text
                    attachName = doc.name
                    attachNote = if (doc.fullLength > MAX_DOC_CHARS)
                        "${doc.fullLength / 1000}k chars · trimmed to fit" else "${doc.text.length} chars"
                    attachBusy = false
                },
                onFailure = { e ->
                    clearAttachment()
                    errorText = e.message
                    attachBusy = false
                }
            )
        }
    }

    fun clearAttachment() { attachName = ""; attachText = ""; attachNote = ""; attachBusy = false }
    fun clearError() { errorText = null }

    // ---------------- chat ----------------
    fun send(text: String, presetPrefix: String = "") {
        val typed = text.trim()
        if ((typed.isEmpty() && attachText.isEmpty()) || isGenerating || stage != Stage.READY) return

        val docName = attachName
        val body = buildString {
            if (presetPrefix.isNotEmpty()) append(presetPrefix)
            if (attachText.isNotEmpty()) {
                append("Document \"").append(docName).append("\":\n\"\"\"\n")
                append(attachText).append("\n\"\"\"\n\n")
                append(typed.ifEmpty { "Read this document and summarize it." })
            } else append(typed)
        }
        // What the user sees can differ from what the model receives (document text,
        // preset instructions) — keep the readable version separately.
        val shown = if (attachText.isNotEmpty() && typed.isEmpty()) "(asking about $docName)" else typed

        messages.add(Msg("user", body, 0f, docName))
        displayOverride[messages.lastIndex] = shown

        messages.add(Msg("assistant", ""))
        val replyIndex = messages.lastIndex

        currentChat()?.let { c ->
            if (c.title == "New chat") {
                c.title = (typed.ifEmpty { docName }).take(38).ifBlank { "Chat" }
                val pi = projects.indexOfFirst { p -> p.chats.any { it.id == c.id } }
                if (pi >= 0) projects[pi] = projects[pi]
            }
        }

        clearAttachment()
        isGenerating = true
        liveTps = 0f

        genJob = viewModelScope.launch {
            val history = mutableListOf<Pair<String, String>>()
            history.add(Pair("system", settings.systemPrompt.ifBlank { DEFAULT_SYSTEM }))
            messages.dropLast(1).takeLast(settings.historyTurns).forEach {
                history.add(Pair(it.role, it.content))
            }

            val prompt = withContext(Dispatchers.Default) { llama.formatChat(history) }
            val started = System.currentTimeMillis()
            var count = 0

            withContext(Dispatchers.Default) {
                llama.generate(prompt, settings.toGen(), object : TokenSink {
                    override fun onToken(token: String): Boolean {
                        val cur = messages.getOrNull(replyIndex) ?: return false
                        count++
                        val secs = (System.currentTimeMillis() - started) / 1000f
                        if (secs > 0.2f) liveTps = count / secs
                        messages[replyIndex] = Msg(cur.role, cur.content + token, liveTps, cur.docName)
                        return isGenerating
                    }
                })
            }

            val final = messages.getOrNull(replyIndex)
            if (final == null || final.content.isBlank()) {
                messages[replyIndex] = Msg("assistant", "(no reply — try a shorter message)")
            } else if (settings.speakReplies) {
                speak(final.content)
            }

            isGenerating = false
            persist()
        }
    }

    /** UI text for a user message (the model sees a longer version with the document). */
    private val displayOverride = mutableMapOf<Int, String>()
    fun displayOf(index: Int, msg: Msg): String =
        if (msg.role == "user") displayOverride[index] ?: msg.content else msg.content

    fun regenerate() {
        if (isGenerating || messages.size < 2) return
        val lastUser = messages.indexOfLast { it.role == "user" }
        if (lastUser < 0) return
        // drop everything after the last user message, then re-run it
        while (messages.size > lastUser + 1) messages.removeAt(messages.size - 1)
        messages.add(Msg("assistant", ""))
        val replyIndex = messages.lastIndex
        isGenerating = true; liveTps = 0f

        genJob = viewModelScope.launch {
            val history = mutableListOf<Pair<String, String>>()
            history.add(Pair("system", settings.systemPrompt.ifBlank { DEFAULT_SYSTEM }))
            messages.dropLast(1).takeLast(settings.historyTurns).forEach {
                history.add(Pair(it.role, it.content))
            }
            val prompt = withContext(Dispatchers.Default) { llama.formatChat(history) }
            val started = System.currentTimeMillis(); var count = 0
            withContext(Dispatchers.Default) {
                llama.generate(prompt, settings.toGen(), object : TokenSink {
                    override fun onToken(token: String): Boolean {
                        val cur = messages.getOrNull(replyIndex) ?: return false
                        count++
                        val secs = (System.currentTimeMillis() - started) / 1000f
                        if (secs > 0.2f) liveTps = count / secs
                        messages[replyIndex] = Msg(cur.role, cur.content + token, liveTps, cur.docName)
                        return isGenerating
                    }
                })
            }
            if (messages.getOrNull(replyIndex)?.content.isNullOrBlank())
                messages[replyIndex] = Msg("assistant", "(no reply)")
            isGenerating = false
            persist()
        }
    }

    fun stopGenerating() {
        isGenerating = false
        llama.stop()
        persist()
    }

    // ---------------- text to speech ----------------
    fun speak(text: String) {
        if (!ttsReady) return
        try {
            tts?.speak(text.take(3500), TextToSpeech.QUEUE_FLUSH, null, "hearth")
        } catch (_: Exception) { }
    }

    fun stopSpeaking() { try { tts?.stop() } catch (_: Exception) { } }

    // ---------------- export ----------------
    fun exportChat(): String {
        val chat = currentChat()
        val sb = StringBuilder()
        sb.append("Hearth AI — ").append(chat?.title ?: "Chat").append("\n\n")
        messages.forEachIndexed { i, m ->
            sb.append(if (m.role == "user") "You: " else "Hearth: ")
            sb.append(displayOf(i, m)).append("\n\n")
        }
        return sb.toString().trim()
    }

    override fun onCleared() {
        super.onCleared()
        persist()
        llama.stop(); llama.free()
        try { tts?.shutdown() } catch (_: Exception) { }
    }
}
