package ai.hearth.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * Pulls plain text out of an attached file.
 *
 * Plain-text formats are read directly. PDFs are parsed here rather than with a
 * library: we inflate the content streams and read the text-showing operators.
 * That covers ordinary text PDFs; scanned/image PDFs have no text to find, and
 * the caller is told so plainly instead of getting silent nonsense.
 */
object DocExtract {

    private val TEXT_EXT = Regex(
        "\\.(txt|md|markdown|csv|tsv|json|log|xml|yml|yaml|html|htm|js|py|kt|java|c|cpp|h|css|sh|ini|conf)$",
        RegexOption.IGNORE_CASE
    )

    data class Doc(val name: String, val text: String, val fullLength: Int)

    fun displayName(context: Context, uri: Uri): String {
        var name = "attachment"
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0 && c.moveToFirst()) name = c.getString(i)
            }
        } catch (_: Exception) { }
        return name
    }

    suspend fun extract(context: Context, uri: Uri, maxChars: Int): Result<Doc> =
        withContext(Dispatchers.IO) {
            val name = displayName(context, uri)
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: return@withContext Result.failure(Exception("Could not open that file."))

                val raw: String = when {
                    TEXT_EXT.containsMatchIn(name) -> String(bytes, Charsets.UTF_8)
                    name.endsWith(".pdf", true)    -> extractPdf(bytes)
                    else -> {
                        // Unknown extension — if it looks like text, treat it as text.
                        val sample = bytes.take(2000)
                        val printable = sample.count { it in 9..13 || it in 32..126 || it.toInt() < 0 }
                        if (sample.isNotEmpty() && printable.toFloat() / sample.size > 0.85f)
                            String(bytes, Charsets.UTF_8)
                        else
                            return@withContext Result.failure(
                                Exception("That file type isn't supported. Try PDF, TXT, MD or CSV.")
                            )
                    }
                }

                val cleaned = raw.replace("\u0000", "").replace(Regex("[ \\t]{3,}"), "  ")
                    .replace(Regex("\n{3,}"), "\n\n").trim()

                if (cleaned.isBlank()) {
                    return@withContext Result.failure(
                        Exception("No readable text found. If this is a scanned PDF, the pages are images — there's no text to extract.")
                    )
                }

                val trimmed = if (cleaned.length > maxChars) cleaned.take(maxChars) else cleaned
                Result.success(Doc(name, trimmed, cleaned.length))
            } catch (e: Exception) {
                Result.failure(Exception("Couldn't read that file (${e.message ?: "unknown error"})."))
            }
        }

    // ---------------- PDF ----------------

    private fun extractPdf(bytes: ByteArray): String {
        val out = StringBuilder()
        var i = 0
        val streamTag = "stream".toByteArray()
        val endTag = "endstream".toByteArray()

        while (i < bytes.size) {
            val s = indexOf(bytes, streamTag, i)
            if (s < 0) break
            var start = s + streamTag.size
            // skip CR/LF after the keyword
            if (start < bytes.size && bytes[start] == '\r'.code.toByte()) start++
            if (start < bytes.size && bytes[start] == '\n'.code.toByte()) start++

            val e = indexOf(bytes, endTag, start)
            if (e < 0) break

            val chunk = bytes.copyOfRange(start, e)
            val text = inflate(chunk) ?: chunk   // some streams aren't compressed
            out.append(readTextOperators(String(text, Charsets.ISO_8859_1)))

            i = e + endTag.size
        }
        return out.toString()
    }

    private fun inflate(data: ByteArray): ByteArray? {
        return try {
            val inf = Inflater()
            inf.setInput(data)
            val buf = ByteArray(1 shl 16)
            val bos = ByteArrayOutputStream()
            var guard = 0
            while (!inf.finished() && guard < 5000) {
                val n = inf.inflate(buf)
                if (n == 0) { if (inf.needsInput() || inf.needsDictionary()) break }
                bos.write(buf, 0, n)
                guard++
            }
            inf.end()
            val result = bos.toByteArray()
            if (result.isEmpty()) null else result
        } catch (e: Exception) { null }
    }

    /** Reads (...)Tj and [...]TJ text-showing operators out of a content stream. */
    private fun readTextOperators(content: String): String {
        if (!content.contains("Tj") && !content.contains("TJ")) return ""
        val sb = StringBuilder()
        var i = 0
        val pending = StringBuilder()

        while (i < content.length) {
            val c = content[i]
            if (c == '(') {
                val (text, next) = readLiteral(content, i)
                pending.append(text)
                i = next
                continue
            }
            if (c == 'T' && i + 1 < content.length) {
                when (content[i + 1]) {
                    'j', 'J' -> { sb.append(pending); pending.clear(); sb.append(' ') }
                    '*'      -> { sb.append(pending); pending.clear(); sb.append('\n') }
                    'd'      -> { sb.append(pending); pending.clear(); sb.append('\n') }
                }
                i += 2
                continue
            }
            if (c == '\'' || c == '"') {
                sb.append('\n').append(pending); pending.clear(); i++
                continue
            }
            i++
        }
        sb.append(pending)
        return sb.toString().replace(Regex("[ ]{2,}"), " ")
    }

    /** Reads a PDF literal string starting at '(' and returns it plus the next index. */
    private fun readLiteral(s: String, open: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var i = open + 1
        var depth = 1
        while (i < s.length) {
            val c = s[i]
            when {
                c == '\\' && i + 1 < s.length -> {
                    val n = s[i + 1]
                    when (n) {
                        'n' -> { sb.append('\n'); i += 2 }
                        'r' -> { sb.append('\r'); i += 2 }
                        't' -> { sb.append('\t'); i += 2 }
                        'b', 'f' -> { i += 2 }
                        '(' -> { sb.append('('); i += 2 }
                        ')' -> { sb.append(')'); i += 2 }
                        '\\' -> { sb.append('\\'); i += 2 }
                        in '0'..'7' -> {
                            var oct = ""
                            var k = i + 1
                            while (k < s.length && oct.length < 3 && s[k] in '0'..'7') { oct += s[k]; k++ }
                            val code = oct.toIntOrNull(8) ?: 0
                            if (code in 9..255) sb.append(code.toChar())
                            i = k
                        }
                        '\n' -> i += 2
                        else -> { sb.append(n); i += 2 }
                    }
                }
                c == '(' -> { depth++; sb.append(c); i++ }
                c == ')' -> { depth--; if (depth == 0) return Pair(sb.toString(), i + 1); sb.append(c); i++ }
                else -> { sb.append(c); i++ }
            }
        }
        return Pair(sb.toString(), i)
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray, from: Int): Int {
        outer@ for (i in from..haystack.size - needle.size) {
            for (j in needle.indices) if (haystack[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
