package ai.hearth.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// ---------- data model ----------
data class Msg(
    val role: String,               // "user" | "assistant"
    var content: String,
    var tokensPerSec: Float = 0f,
    var docName: String = ""        // set when the message carried an attached file
)

data class Chat(
    val id: String,
    var title: String,
    val messages: MutableList<Msg> = mutableListOf(),
    var updatedAt: Long = System.currentTimeMillis()
)

data class Project(
    val id: String,
    var name: String,
    val chats: MutableList<Chat> = mutableListOf()
)

data class Settings(
    var systemPrompt: String = DEFAULT_SYSTEM,
    var temperature: Float = 0.7f,
    var topP: Float = 0.95f,
    var topK: Int = 40,
    var repeatPenalty: Float = 1.1f,
    var maxTokens: Int = 512,
    var historyTurns: Int = 8,
    var speakReplies: Boolean = false
) {
    fun toGen() = GenSettings(temperature, topP, topK, repeatPenalty, maxTokens)
}

const val DEFAULT_SYSTEM =
    "You are Hearth, a private AI assistant running entirely on the user's phone. " +
    "Be helpful, clear and concise."

fun newId(): String = System.currentTimeMillis().toString(36) + (0..9999).random().toString(36)

/**
 * Everything is stored as two small JSON files in the app's private folder.
 * Deliberately dependency-free: org.json ships with Android.
 */
class Store(private val context: Context) {

    private val chatsFile: File get() = File(context.filesDir, "chats.json")
    private val settingsFile: File get() = File(context.filesDir, "settings.json")

    // ---------- chats / projects ----------
    fun loadProjects(): MutableList<Project> {
        try {
            if (!chatsFile.exists()) return defaultProjects()
            val root = JSONObject(chatsFile.readText())
            val projects = mutableListOf<Project>()
            val pArr = root.optJSONArray("projects") ?: return defaultProjects()
            for (i in 0 until pArr.length()) {
                val po = pArr.getJSONObject(i)
                val project = Project(
                    id = po.optString("id", newId()),
                    name = po.optString("name", "Personal")
                )
                val cArr = po.optJSONArray("chats") ?: JSONArray()
                for (j in 0 until cArr.length()) {
                    val co = cArr.getJSONObject(j)
                    val chat = Chat(
                        id = co.optString("id", newId()),
                        title = co.optString("title", "New chat"),
                        updatedAt = co.optLong("updatedAt", System.currentTimeMillis())
                    )
                    val mArr = co.optJSONArray("messages") ?: JSONArray()
                    for (k in 0 until mArr.length()) {
                        val mo = mArr.getJSONObject(k)
                        chat.messages.add(
                            Msg(
                                role = mo.optString("role", "user"),
                                content = mo.optString("content", ""),
                                tokensPerSec = mo.optDouble("tps", 0.0).toFloat(),
                                docName = mo.optString("doc", "")
                            )
                        )
                    }
                    project.chats.add(chat)
                }
                if (project.chats.isEmpty()) project.chats.add(Chat(newId(), "New chat"))
                projects.add(project)
            }
            return if (projects.isEmpty()) defaultProjects() else projects
        } catch (e: Exception) {
            return defaultProjects()
        }
    }

    private fun defaultProjects(): MutableList<Project> =
        mutableListOf(Project(newId(), "Personal", mutableListOf(Chat(newId(), "New chat"))))

    fun saveProjects(projects: List<Project>, activeProject: String, activeChat: String) {
        try {
            val root = JSONObject()
            val pArr = JSONArray()
            for (p in projects) {
                val po = JSONObject()
                po.put("id", p.id); po.put("name", p.name)
                val cArr = JSONArray()
                for (c in p.chats) {
                    val co = JSONObject()
                    co.put("id", c.id); co.put("title", c.title); co.put("updatedAt", c.updatedAt)
                    val mArr = JSONArray()
                    for (m in c.messages) {
                        val mo = JSONObject()
                        mo.put("role", m.role); mo.put("content", m.content)
                        mo.put("tps", m.tokensPerSec.toDouble()); mo.put("doc", m.docName)
                        mArr.put(mo)
                    }
                    co.put("messages", mArr)
                    cArr.put(co)
                }
                po.put("chats", cArr)
                pArr.put(po)
            }
            root.put("projects", pArr)
            root.put("activeProject", activeProject)
            root.put("activeChat", activeChat)
            chatsFile.writeText(root.toString())
        } catch (_: Exception) { /* storage is best-effort */ }
    }

    fun loadActive(): Pair<String, String> {
        return try {
            val root = JSONObject(chatsFile.readText())
            Pair(root.optString("activeProject", ""), root.optString("activeChat", ""))
        } catch (e: Exception) { Pair("", "") }
    }

    // ---------- settings ----------
    fun loadSettings(): Settings {
        return try {
            val o = JSONObject(settingsFile.readText())
            Settings(
                systemPrompt = o.optString("systemPrompt", DEFAULT_SYSTEM),
                temperature = o.optDouble("temperature", 0.7).toFloat(),
                topP = o.optDouble("topP", 0.95).toFloat(),
                topK = o.optInt("topK", 40),
                repeatPenalty = o.optDouble("repeatPenalty", 1.1).toFloat(),
                maxTokens = o.optInt("maxTokens", 512),
                historyTurns = o.optInt("historyTurns", 8),
                speakReplies = o.optBoolean("speakReplies", false)
            )
        } catch (e: Exception) { Settings() }
    }

    fun saveSettings(s: Settings) {
        try {
            val o = JSONObject()
            o.put("systemPrompt", s.systemPrompt)
            o.put("temperature", s.temperature.toDouble())
            o.put("topP", s.topP.toDouble())
            o.put("topK", s.topK)
            o.put("repeatPenalty", s.repeatPenalty.toDouble())
            o.put("maxTokens", s.maxTokens)
            o.put("historyTurns", s.historyTurns)
            o.put("speakReplies", s.speakReplies)
            settingsFile.writeText(o.toString())
        } catch (_: Exception) { }
    }
}

/** Ready-made prompts — small models do much better with a clear instruction. */
data class Preset(val label: String, val instruction: String)

object Presets {
    val all = listOf(
        Preset("Summarize", "Summarize the following clearly in a few short bullet points:\n\n"),
        Preset("Explain simply", "Explain the following in simple words, as if to a beginner:\n\n"),
        Preset("Fix grammar", "Rewrite the following with correct grammar and spelling. Return only the corrected text:\n\n"),
        Preset("Translate to Hindi", "Translate the following into Hindi:\n\n"),
        Preset("Key points", "List the most important points from the following:\n\n"),
        Preset("Reply to this", "Write a short, polite reply to the following message:\n\n")
    )
}
