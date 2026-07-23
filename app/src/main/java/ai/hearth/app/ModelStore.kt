package ai.hearth.app

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ModelInfo(
    val id: String,
    val name: String,
    val sizeLabel: String,
    val note: String,
    val url: String,
    val fileName: String
)

/**
 * Small, ungated GGUF models that run on a phone's CPU.
 * Q4_K_M keeps the file small; llama.cpp memory-maps it so RAM use stays low.
 */
object ModelCatalog {
    val models = listOf(
        ModelInfo(
            id = "qwen05",
            name = "Qwen2.5 0.5B Instruct",
            sizeLabel = "~400 MB",
            note = "Fastest. Best pick for older or low-RAM phones.",
            url = "https://huggingface.co/bartowski/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/Qwen2.5-0.5B-Instruct-Q4_K_M.gguf?download=true",
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf"
        ),
        ModelInfo(
            id = "llama1b",
            name = "Llama 3.2 1B Instruct",
            sizeLabel = "~810 MB",
            note = "Smarter replies. Needs a phone with ~3 GB+ RAM.",
            url = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf?download=true",
            fileName = "llama-3.2-1b-instruct-q4_k_m.gguf"
        )
    )
}

class ModelStore(private val context: Context) {

    private val dir: File
        get() = File(context.filesDir, "models").apply { mkdirs() }

    fun fileFor(name: String): File = File(dir, name)

    fun isDownloaded(m: ModelInfo): Boolean {
        val f = fileFor(m.fileName)
        return f.exists() && f.length() > 50L * 1024 * 1024
    }

    /** Any .gguf already on the device (downloaded or imported). */
    fun installed(): List<File> =
        dir.listFiles()?.filter { it.name.endsWith(".gguf") }?.sortedBy { it.name } ?: emptyList()

    fun delete(file: File): Boolean = file.delete()

    /**
     * Downloads a model with progress (0f..1f). Resumes are not attempted — a
     * partial file is deleted so a retry starts clean.
     */
    suspend fun download(m: ModelInfo, onProgress: (Float, Long, Long) -> Unit): Result<File> =
        withContext(Dispatchers.IO) {
            val target = fileFor(m.fileName)
            val tmp = File(dir, m.fileName + ".part")
            try {
                if (target.exists()) return@withContext Result.success(target)

                val conn = (URL(m.url).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 30_000
                    readTimeout = 60_000
                    setRequestProperty("User-Agent", "HearthAI-Android")
                }
                conn.connect()

                if (conn.responseCode !in 200..299) {
                    return@withContext Result.failure(
                        Exception("Download failed (HTTP ${conn.responseCode}). Check your connection, or paste a custom model URL.")
                    )
                }

                val total = conn.contentLengthLong
                var done = 0L
                conn.inputStream.use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress(done.toFloat() / total, done, total)
                            else onProgress(-1f, done, -1L)
                        }
                    }
                }
                conn.disconnect()

                if (tmp.length() < 10L * 1024 * 1024) {
                    tmp.delete()
                    return@withContext Result.failure(Exception("Downloaded file looks too small — the link may have moved."))
                }
                if (!tmp.renameTo(target)) {
                    tmp.delete()
                    return@withContext Result.failure(Exception("Could not save the model file."))
                }
                Result.success(target)
            } catch (e: Exception) {
                tmp.delete()
                Result.failure(e)
            }
        }

    /** Copies a .gguf the user picked from their device storage. */
    suspend fun importFrom(uri: Uri, displayName: String, onProgress: (Long) -> Unit): Result<File> =
        withContext(Dispatchers.IO) {
            val safeName = if (displayName.endsWith(".gguf")) displayName else "$displayName.gguf"
            val target = fileFor(safeName)
            try {
                context.contentResolver.openInputStream(uri).use { input ->
                    if (input == null) return@withContext Result.failure(Exception("Could not open that file."))
                    target.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress(done)
                        }
                    }
                }
                Result.success(target)
            } catch (e: Exception) {
                target.delete()
                Result.failure(e)
            }
        }
}
