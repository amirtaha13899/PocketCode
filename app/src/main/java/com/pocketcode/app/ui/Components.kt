package com.pocketcode.app.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.R
import com.pocketcode.app.core.AppLanguage
import com.pocketcode.app.core.Block
import com.pocketcode.app.core.ChatMessage
import com.pocketcode.app.core.FixAction
import com.pocketcode.app.core.PermissionRequestData
import com.pocketcode.app.core.Str
import com.pocketcode.app.core.Usage
import com.pocketcode.app.core.t
import com.pocketcode.app.engine.UiError
import org.json.JSONObject
import java.util.Locale

@Composable
fun LogoMark(size: Dp, modifier: Modifier = Modifier) {
    val brand = LocalBrand.current
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(Brush.linearGradient(listOf(brand.logoStart, brand.logoEnd))),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
fun MessageItem(msg: ChatMessage, lang: AppLanguage, modifier: Modifier = Modifier) {
    val brand = LocalBrand.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    if (msg.role == "user") {
        Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                color = brand.userBubble,
                contentColor = brand.onUserBubble,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                modifier = Modifier.widthIn(max = 330.dp),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (b in msg.blocks) {
                        if (b is Block.Text) {
                            val annotated = remember(b.text) {
                                inlineMarkdown(
                                    b.text,
                                    InlineColors(link = Color.White, inlineCodeBg = Color.White.copy(alpha = 0.22f), inlineCodeFg = Color.White),
                                    rtl,
                                )
                            }
                            Text(text = annotated, style = MaterialTheme.typography.bodyLarge, color = brand.onUserBubble)
                        }
                    }
                }
            }
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoMark(20.dp)
            Spacer(Modifier.width(8.dp))
            Text(
                text = Str.Assistant.t(lang),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(6.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (b in msg.blocks) {
                when (b) {
                    is Block.Text -> {
                        if (msg.isError) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                                    Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(b.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                }
                            }
                        } else {
                            MarkdownContent(text = b.text, lang = lang)
                        }
                    }
                    is Block.ToolUse -> ToolCard(b, lang)
                }
            }
        }
    }
}

private fun toolIcon(name: String): ImageVector = when (name) {
    "Bash", "BashOutput", "KillShell" -> Icons.Outlined.Terminal
    "Read", "NotebookRead" -> Icons.Outlined.Description
    "Edit", "MultiEdit", "NotebookEdit" -> Icons.Outlined.Edit
    "Write" -> Icons.Outlined.NoteAdd
    "Glob", "Grep", "LS" -> Icons.Outlined.Search
    "WebFetch", "WebSearch" -> Icons.Outlined.Language
    "Task", "Agent" -> Icons.Outlined.SmartToy
    "TodoWrite" -> Icons.Outlined.Checklist
    else -> Icons.Outlined.Build
}

private fun isEditTool(name: String): Boolean = name == "Edit" || name == "MultiEdit"

@Composable
fun ToolCard(tool: Block.ToolUse, lang: AppLanguage) {
    val brand = LocalBrand.current
    var expanded by remember { mutableStateOf(false) }
    val input = remember(tool.inputJson) { runCatching { JSONObject(tool.inputJson) }.getOrNull() }
    val summary = remember(tool.inputJson, tool.name) { toolSummary(tool.name, input) }
    val shape = RoundedCornerShape(14.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(brand.toolCard)
            .clickable { expanded = !expanded }
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(toolIcon(tool.name), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = tool.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(8.dp))
                    ToolStatus(tool, lang)
                }
                if (summary.isNotBlank()) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) 4 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            if (isEditTool(tool.name) && input != null && input.has("old_string")) {
                val old = input.optString("old_string")
                val new = input.optString("new_string").ifEmpty { input.optString("new_str") }
                DiffView(old, new)
            } else if (tool.name == "Write" && input != null && input.optString("content").isNotBlank()) {
                CodeBlock(
                    lang = input.optString("file_path").substringAfterLast('/').ifBlank { "file" },
                    code = input.optString("content").take(6000),
                    rtl = false,
                )
            } else {
                val pretty = input?.toString(2) ?: tool.inputJson
                CodeBlock(lang = Str.Input.t(lang), code = pretty.take(3000), rtl = false)
            }
            if (tool.result != null) {
                Spacer(Modifier.height(8.dp))
                CodeBlock(
                    lang = if (tool.isError) Str.ToolFailed.t(lang) else Str.Output.t(lang),
                    code = tool.result.take(6000).ifBlank { " " },
                    rtl = false,
                )
            }
        }
    }
}

@Composable
private fun ToolStatus(tool: Block.ToolUse, lang: AppLanguage) {
    val cs = MaterialTheme.colorScheme
    when {
        tool.running -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(11.dp), strokeWidth = 1.6.dp, color = cs.primary)
                Spacer(Modifier.width(5.dp))
                Text(Str.ToolRunning.t(lang), style = MaterialTheme.typography.labelSmall, color = cs.primary)
            }
        }
        tool.isError -> Text(Str.ToolFailed.t(lang), style = MaterialTheme.typography.labelSmall, color = cs.error)
        else -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CheckCircle, null, tint = cs.secondary, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(4.dp))
                Text(Str.ToolDone.t(lang), style = MaterialTheme.typography.labelSmall, color = cs.secondary)
            }
        }
    }
}

private fun toolSummary(name: String, input: JSONObject?): String {
    if (input == null) return ""
    val value = when (name) {
        "Bash" -> input.optString("command").ifBlank { input.optString("description") }
        "Read", "Edit", "MultiEdit", "Write", "NotebookEdit", "NotebookRead" -> input.optString("file_path")
        "Glob" -> input.optString("pattern")
        "Grep" -> input.optString("pattern")
        "WebFetch" -> input.optString("url")
        "WebSearch" -> input.optString("query")
        "Task", "Agent" -> input.optString("description")
        "TodoWrite" -> {
            val todos = input.optJSONArray("todos")
            if (todos != null) "${todos.length()} items" else ""
        }
        else -> input.toString()
    }
    return value.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: ""
}

@Composable
fun DiffView(oldText: String, newText: String, modifier: Modifier = Modifier) {
    val brand = LocalBrand.current
    val lines = remember(oldText, newText) { diffLines(oldText, newText) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(brand.codeBg)
            .padding(vertical = 6.dp)
    ) {
        for (line in lines) {
            val bg: Color
            val fg: Color
            val prefix: String
            when (line.kind) {
                DiffKind.ADD -> {
                    bg = brand.diffAddBg
                    fg = brand.diffAddFg
                    prefix = "+"
                }
                DiffKind.DEL -> {
                    bg = brand.diffDelBg
                    fg = brand.diffDelFg
                    prefix = "-"
                }
                DiffKind.SAME -> {
                    bg = Color.Transparent
                    fg = brand.codeMuted
                    prefix = " "
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(bg)
                    .padding(horizontal = 10.dp, vertical = 1.dp)
            ) {
                Text(text = prefix, color = fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.width(12.dp))
                Text(text = line.text.ifEmpty { " " }, color = fg, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun PermissionCard(
    req: PermissionRequestData,
    lang: AppLanguage,
    onAllow: () -> Unit,
    onAlways: () -> Unit,
    onDeny: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.tertiaryContainer,
        contentColor = cs.onTertiaryContainer,
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 2.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = cs.tertiary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(Str.PermissionTitle.t(lang), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Surface(color = cs.tertiary.copy(alpha = 0.20f), shape = RoundedCornerShape(8.dp)) {
                    Text(
                        text = req.toolName,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = cs.onTertiaryContainer,
                    )
                }
            }
            Text(req.description ?: Str.PermissionBody.t(lang), style = MaterialTheme.typography.bodyMedium)
            val input = remember(req.inputJson) { runCatching { JSONObject(req.inputJson) }.getOrNull() }
            val preview = when {
                input == null -> req.inputJson
                input.has("command") -> input.optString("command")
                input.has("file_path") -> input.optString("file_path") + "\n" + input.toString(2).take(400)
                else -> input.toString(2)
            }
            Surface(color = cs.surface.copy(alpha = 0.7f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = preview.take(700),
                    modifier = Modifier.padding(10.dp),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = cs.onSurface,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAllow, modifier = Modifier.weight(1f)) { Text(Str.Allow.t(lang)) }
                OutlinedButton(onClick = onDeny, modifier = Modifier.weight(1f)) { Text(Str.Deny.t(lang)) }
            }
            if (!req.suggestionsJson.isNullOrBlank()) {
                TextButton(onClick = onAlways, modifier = Modifier.fillMaxWidth()) { Text(Str.AllowAlways.t(lang)) }
            }
        }
    }
}

@Composable
fun TypingDots(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "typing")
    val alpha0 by transition.animateFloat(0.25f, 1f, infiniteRepeatable(tween(600, delayMillis = 0), RepeatMode.Reverse), label = "d0")
    val alpha1 by transition.animateFloat(0.25f, 1f, infiniteRepeatable(tween(600, delayMillis = 180), RepeatMode.Reverse), label = "d1")
    val alpha2 by transition.animateFloat(0.25f, 1f, infiniteRepeatable(tween(600, delayMillis = 360), RepeatMode.Reverse), label = "d2")
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val color = MaterialTheme.colorScheme.primary
        for (a in listOf(alpha0, alpha1, alpha2)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color.copy(alpha = a)))
        }
    }
}

fun formatTokens(n: Long): String =
    if (n >= 1_000_000L) String.format(Locale.US, "%.1fM", n / 1_000_000.0)
    else if (n >= 1000L) String.format(Locale.US, "%.1fk", n / 1000.0)
    else n.toString()

fun formatCost(usd: Double): String =
    if (usd >= 0.01) String.format(Locale.US, "$%.2f", usd) else String.format(Locale.US, "$%.4f", usd)

fun formatBytes(bytes: Long): String =
    if (bytes >= 1024L * 1024L) String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    else String.format(Locale.US, "%.0f KB", bytes / 1024.0)

@Composable
fun UsageStrip(usage: Usage, lang: AppLanguage, model: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = model,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = Str.UsageLine.t(lang, formatTokens(usage.inputTokens), formatTokens(usage.outputTokens)),
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurfaceVariant,
        )
        if (usage.costUsd > 0.0) {
            Text(
                text = " · " + formatCost(usage.costUsd),
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

fun fixLabel(fix: FixAction, lang: AppLanguage): String = when (fix) {
    FixAction.RETRY -> Str.FixRetry.t(lang)
    FixAction.REDOWNLOAD -> Str.FixRedownload.t(lang)
    FixAction.REINSTALL_CLAUDE -> Str.FixReinstall.t(lang)
    FixAction.OPEN_SETTINGS -> Str.FixOpenSettings.t(lang)
}

@Composable
fun ErrorBanner(error: UiError, lang: AppLanguage, onFix: (FixAction) -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        color = cs.errorContainer,
        contentColor = cs.onErrorContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = cs.error, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(error.message, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = Str.Dismiss.t(lang), tint = cs.onErrorContainer, modifier = Modifier.size(16.dp))
                }
            }
            if (!error.detail.isNullOrBlank()) {
                Text(
                    text = error.detail.take(500),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = cs.onErrorContainer.copy(alpha = 0.85f),
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (error.fix != null) {
                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = { onFix(error.fix) },
                    colors = ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError),
                ) { Text(fixLabel(error.fix, lang)) }
            }
        }
    }
}
