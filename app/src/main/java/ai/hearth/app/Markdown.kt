package ai.hearth.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp

/**
 * A small markdown renderer. Deliberately hand-written instead of pulling in a
 * library — it keeps the build simple and covers what small models actually emit:
 * fenced code, inline code, bold, italic, headings and bullet/numbered lists.
 */

/** One piece of a reply: either prose (with inline styling) or a code block. */
sealed class MdBlock {
    data class Text(val text: AnnotatedString) : MdBlock()
    data class Code(val code: String, val lang: String) : MdBlock()
}

fun parseMarkdown(src: String, accent: Color, muted: Color): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val parts = src.split("```")

    for ((index, part) in parts.withIndex()) {
        if (index % 2 == 1) {
            // fenced code block — first line may be the language
            val nl = part.indexOf('\n')
            val lang: String
            val code: String
            if (nl >= 0 && part.substring(0, nl).trim().matches(Regex("[A-Za-z0-9+#-]{0,15}"))) {
                lang = part.substring(0, nl).trim()
                code = part.substring(nl + 1)
            } else {
                lang = ""
                code = part
            }
            blocks.add(MdBlock.Code(code.trimEnd('\n'), lang))
        } else {
            if (part.isBlank() && blocks.isNotEmpty()) continue
            blocks.add(MdBlock.Text(renderInline(part.trim('\n'), accent, muted)))
        }
    }
    if (blocks.isEmpty()) blocks.add(MdBlock.Text(AnnotatedString(src)))
    return blocks
}

private fun renderInline(src: String, accent: Color, muted: Color): AnnotatedString =
    buildAnnotatedString {
        val lines = src.split("\n")
        for ((i, rawLine) in lines.withIndex()) {
            var line = rawLine

            // headings
            var headingLevel = 0
            val h = Regex("^(#{1,4})\\s+(.*)").find(line)
            if (h != null) {
                headingLevel = h.groupValues[1].length
                line = h.groupValues[2]
            }

            // list markers
            var bullet = ""
            val ul = Regex("^\\s*[-*+]\\s+(.*)").find(line)
            val ol = Regex("^\\s*(\\d+)[.)]\\s+(.*)").find(line)
            if (ul != null) { bullet = "  •  "; line = ul.groupValues[1] }
            else if (ol != null) { bullet = "  ${ol.groupValues[1]}.  "; line = ol.groupValues[2] }

            if (bullet.isNotEmpty()) withStyle(SpanStyle(color = accent)) { append(bullet) }

            if (headingLevel > 0) {
                withStyle(
                    SpanStyle(
                        fontWeight = FontWeight.Bold,
                        fontSize = when (headingLevel) { 1 -> 18.sp; 2 -> 16.5.sp; else -> 15.5.sp }
                    )
                ) { appendStyled(line, accent) }
            } else {
                appendStyled(line, accent)
            }

            if (i != lines.lastIndex) append("\n")
        }
    }

/** Handles `code`, **bold** and *italic* inside one line. */
private fun androidx.compose.ui.text.AnnotatedString.Builder.appendStyled(line: String, accent: Color) {
    var i = 0
    while (i < line.length) {
        val c = line[i]

        // inline code
        if (c == '`') {
            val end = line.indexOf('`', i + 1)
            if (end > i) {
                withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = accent)) {
                    append(line.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }

        // bold
        if (c == '*' && i + 1 < line.length && line[i + 1] == '*') {
            val end = line.indexOf("**", i + 2)
            if (end > i) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(line.substring(i + 2, end)) }
                i = end + 2
                continue
            }
        }

        // italic
        if (c == '*') {
            val end = line.indexOf('*', i + 1)
            if (end > i && end - i > 1) {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(line.substring(i + 1, end)) }
                i = end + 1
                continue
            }
        }

        append(c)
        i++
    }
}
