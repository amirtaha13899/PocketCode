package com.pocketcode.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.em

sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class Code(val lang: String, val code: String) : MdBlock
    data class ListBlock(val ordered: Boolean, val start: Int, val items: List<MdListItem>) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Rule(val unused: Int = 0) : MdBlock
}

data class MdListItem(val text: String, val depth: Int, val marker: String)

private val HEADING = Regex("^#{1,6}\\s+.*")
private val RULE = Regex("^([-*_])(\\s*\\1){2,}\\s*$")
private val BULLET = Regex("^([-*+])\\s+(.*)$")
private val ORDERED = Regex("^(\\d{1,3})[.)]\\s+(.*)$")

fun parseMarkdown(source: String): List<MdBlock> {
    val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val out = ArrayList<MdBlock>()
    val para = StringBuilder()

    fun flushPara() {
        if (para.isNotBlank()) out.add(MdBlock.Paragraph(para.toString().trim()))
        para.setLength(0)
    }

    var i = 0
    while (i < lines.size) {
        val raw = lines[i]
        val line = raw.trim()

        if (line.startsWith("```") || line.startsWith("~~~")) {
            val fence = line.take(3)
            flushPara()
            val lang = line.removePrefix(fence).trim().substringBefore(' ')
            val code = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith(fence)) {
                code.append(lines[i]).append('\n')
                i++
            }
            if (i < lines.size) i++ // closing fence
            out.add(MdBlock.Code(lang, code.toString().trimEnd('\n')))
            continue
        }
        if (line.isEmpty()) {
            flushPara()
            i++
            continue
        }
        if (HEADING.matches(line)) {
            flushPara()
            val level = line.takeWhile { it == '#' }.length
            out.add(MdBlock.Heading(level.coerceIn(1, 4), line.drop(level).trim()))
            i++
            continue
        }
        if (RULE.matches(line)) {
            flushPara()
            out.add(MdBlock.Rule())
            i++
            continue
        }
        if (line.startsWith(">")) {
            flushPara()
            val q = StringBuilder()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                q.append(lines[i].trim().removePrefix(">").trim()).append('\n')
                i++
            }
            out.add(MdBlock.Quote(q.toString().trim()))
            continue
        }
        val bulletMatch = BULLET.matchEntire(raw.trimStart())
        val orderedMatch = ORDERED.matchEntire(raw.trimStart())
        if (bulletMatch != null || orderedMatch != null) {
            flushPara()
            val ordered = orderedMatch != null
            val start = orderedMatch?.groupValues?.get(1)?.toIntOrNull() ?: 1
            val items = ArrayList<MdListItem>()
            while (i < lines.size) {
                val l = lines[i]
                val t = l.trim()
                if (t.isEmpty()) break
                val indent = l.length - l.trimStart().length
                val depth = (indent / 2).coerceAtMost(3)
                val bm = BULLET.matchEntire(t)
                val om = ORDERED.matchEntire(t)
                if (bm != null && !ordered) {
                    items.add(MdListItem(bm.groupValues[2], depth, "•"))
                    i++
                } else if (om != null && ordered) {
                    items.add(MdListItem(om.groupValues[2], depth, om.groupValues[1] + "."))
                    i++
                } else if (t.startsWith("```")) {
                    break
                } else if (items.isNotEmpty() && !t.startsWith("#")) {
                    // Continuation line of the previous item.
                    val last = items.removeAt(items.size - 1)
                    items.add(last.copy(text = last.text + " " + t))
                    i++
                } else {
                    break
                }
            }
            out.add(MdBlock.ListBlock(ordered, start, items))
            continue
        }
        if (para.isNotEmpty()) para.append('\n')
        para.append(raw.trimEnd())
        i++
    }
    flushPara()
    return out
}

data class InlineColors(
    val link: Color,
    val inlineCodeBg: Color,
    val inlineCodeFg: Color,
)

fun inlineMarkdown(text: String, colors: InlineColors, rtl: Boolean = false): AnnotatedString {
    val b = AnnotatedString.Builder()
    appendInline(b, text, SpanStyle(), colors, rtl, 0)
    return b.toAnnotatedString()
}

private fun appendInline(
    b: AnnotatedString.Builder,
    src: String,
    base: SpanStyle,
    colors: InlineColors,
    rtl: Boolean,
    depth: Int,
) {
    var i = 0
    val plain = StringBuilder()
    fun flush() {
        if (plain.isNotEmpty()) {
            b.pushStyle(base)
            b.append(plain.toString())
            b.pop()
            plain.setLength(0)
        }
    }
    while (i < src.length) {
        if (depth < 6) {
            // Inline code
            if (src[i] == '`') {
                var ticks = 0
                while (i + ticks < src.length && src[i + ticks] == '`') ticks++
                val fence = "`".repeat(ticks)
                val end = src.indexOf(fence, i + ticks)
                if (end > i + ticks) {
                    flush()
                    val code = src.substring(i + ticks, end).trim()
                    b.pushStyle(base.merge(SpanStyle(fontFamily = FontFamily.Monospace, background = colors.inlineCodeBg, color = colors.inlineCodeFg, fontSize = 0.92.em)))
                    b.append(if (rtl) "\u2066$code\u2069" else code)
                    b.pop()
                    i = end + ticks
                    continue
                }
            }
            // Bold
            if (src.startsWith("**", i) || src.startsWith("__", i)) {
                val mk = src.substring(i, i + 2)
                val end = src.indexOf(mk, i + 2)
                if (end > i + 2) {
                    flush()
                    appendInline(b, src.substring(i + 2, end), base.merge(SpanStyle(fontWeight = FontWeight.Bold)), colors, rtl, depth + 1)
                    i = end + 2
                    continue
                }
            }
            // Strikethrough
            if (src.startsWith("~~", i)) {
                val end = src.indexOf("~~", i + 2)
                if (end > i + 2) {
                    flush()
                    appendInline(b, src.substring(i + 2, end), base.merge(SpanStyle(textDecoration = TextDecoration.LineThrough)), colors, rtl, depth + 1)
                    i = end + 2
                    continue
                }
            }
            // Italic
            if (src[i] == '*' || src[i] == '_') {
                val mk = src[i]
                val prevOk = mk != '_' || i == 0 || !src[i - 1].isLetterOrDigit()
                if (prevOk && i + 1 < src.length && !src[i + 1].isWhitespace()) {
                    var end = i + 1
                    while (end < src.length) {
                        if (src[end] == mk && !src[end - 1].isWhitespace() && (mk != '_' || end + 1 >= src.length || !src[end + 1].isLetterOrDigit())) break
                        end++
                    }
                    if (end < src.length && end > i + 1) {
                        flush()
                        appendInline(b, src.substring(i + 1, end), base.merge(SpanStyle(fontStyle = FontStyle.Italic)), colors, rtl, depth + 1)
                        i = end + 1
                        continue
                    }
                }
            }
            // Link [label](url)
            if (src[i] == '[') {
                val close = src.indexOf("](", i + 1)
                if (close > i) {
                    val endParen = src.indexOf(')', close + 2)
                    if (endParen > close + 2) {
                        flush()
                        val label = src.substring(i + 1, close)
                        b.pushStyle(base.merge(SpanStyle(color = colors.link, textDecoration = TextDecoration.Underline)))
                        b.append(label)
                        b.pop()
                        i = endParen + 1
                        continue
                    }
                }
            }
        }
        plain.append(src[i])
        i++
    }
    flush()
}

// ---------- Line diff for Edit tool cards ----------

enum class DiffKind { SAME, ADD, DEL }

data class DiffLine(val kind: DiffKind, val text: String)

fun diffLines(oldText: String, newText: String): List<DiffLine> {
    val a = oldText.split('\n')
    val b = newText.split('\n')
    val n = a.size
    val m = b.size
    if (n.toLong() * m.toLong() > 400_000L) {
        return a.map { DiffLine(DiffKind.DEL, it) } + b.map { DiffLine(DiffKind.ADD, it) }
    }
    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        }
    }
    val out = ArrayList<DiffLine>(n + m)
    var i = 0
    var j = 0
    while (i < n && j < m) {
        when {
            a[i] == b[j] -> {
                out.add(DiffLine(DiffKind.SAME, a[i]))
                i++
                j++
            }
            dp[i + 1][j] >= dp[i][j + 1] -> {
                out.add(DiffLine(DiffKind.DEL, a[i]))
                i++
            }
            else -> {
                out.add(DiffLine(DiffKind.ADD, b[j]))
                j++
            }
        }
    }
    while (i < n) {
        out.add(DiffLine(DiffKind.DEL, a[i]))
        i++
    }
    while (j < m) {
        out.add(DiffLine(DiffKind.ADD, b[j]))
        j++
    }
    return out
}
