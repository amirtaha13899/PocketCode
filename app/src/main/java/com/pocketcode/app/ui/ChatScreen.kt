package com.pocketcode.app.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketcode.app.core.ApiConfig
import com.pocketcode.app.core.AppLanguage
import com.pocketcode.app.core.Block
import com.pocketcode.app.core.ChatSession
import com.pocketcode.app.core.ErrorKind
import com.pocketcode.app.core.FixAction
import com.pocketcode.app.core.Preset
import com.pocketcode.app.core.Str
import com.pocketcode.app.core.t
import com.pocketcode.app.engine.Engine
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(engine: Engine, onOpenSettings: () -> Unit) {
    val lang by engine.language.collectAsStateWithLifecycle()
    val config by engine.config.collectAsStateWithLifecycle()
    val sessions by engine.sessions.collectAsStateWithLifecycle()
    val activeId by engine.activeSessionId.collectAsStateWithLifecycle()
    val busy by engine.busy.collectAsStateWithLifecycle()
    val permissions by engine.permissions.collectAsStateWithLifecycle()
    val uiError by engine.uiError.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val session = sessions.firstOrNull { it.id == activeId }

    var input by rememberSaveable { mutableStateOf("") }
    var attachments by remember { mutableStateOf(listOf<Uri>()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) attachments = (attachments + uri).take(6)
    }

    fun send() {
        if (busy) return
        val text = input.trim()
        if (text.isEmpty() && attachments.isEmpty()) return
        engine.sendMessage(text, attachments)
        input = ""
        attachments = emptyList()
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = cs.surface, modifier = Modifier.width(312.dp)) {
                DrawerContent(
                    sessions = sessions,
                    activeId = activeId,
                    busy = busy,
                    lang = lang,
                    onNewChat = {
                        scope.launch { drawerState.close() }
                        engine.newChat()
                        attachments = emptyList()
                    },
                    onSelect = { id ->
                        scope.launch { drawerState.close() }
                        engine.selectSession(id)
                        attachments = emptyList()
                    },
                    onDelete = { id -> engine.deleteSession(id) },
                    onSettings = {
                        scope.launch { drawerState.close() }
                        onOpenSettings()
                    },
                )
            }
        },
    ) {
        Scaffold(
            containerColor = cs.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.background, scrolledContainerColor = cs.background),
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Outlined.Menu, contentDescription = Str.Menu.t(lang))
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = session?.title ?: Str.AppName.t(lang),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (session != null && session.usage.turns > 0) {
                                Text(
                                    text = Str.UsageCost.t(lang, formatCost(session.usage.costUsd), session.usage.turns.toString()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    },
                    actions = {
                        ModelPicker(
                            config = config,
                            lang = lang,
                            onPick = { preset -> engine.saveConfig(config.copy(model = preset.model)) },
                            onCustom = onOpenSettings,
                        )
                        IconButton(onClick = {
                            if (!busy) {
                                engine.newChat()
                                attachments = emptyList()
                            }
                        }) {
                            Icon(Icons.Filled.Add, contentDescription = Str.NewChat.t(lang))
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Outlined.Settings, contentDescription = Str.Settings.t(lang))
                        }
                    },
                )
            },
            bottomBar = {
                InputBar(
                    input = input,
                    onInputChange = { input = it },
                    attachments = attachments,
                    onRemoveAttachment = { uri -> attachments = attachments.filterNot { it == uri } },
                    onPick = { runCatching { picker.launch(arrayOf("*/*")) } },
                    busy = busy,
                    onSend = { send() },
                    onStop = { engine.stop() },
                    lang = lang,
                )
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (session != null) {
                    UsageStrip(
                        usage = session.usage,
                        lang = lang,
                        model = config.model,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (session == null || session.messages.isEmpty()) {
                        EmptyChat(lang)
                    } else {
                        MessageList(session = session, busy = busy, lang = lang)
                    }
                }
                val req = permissions.firstOrNull()
                AnimatedVisibility(
                    visible = req != null,
                    enter = slideInVertically { it / 2 } + fadeIn(),
                    exit = slideOutVertically { it / 2 } + fadeOut(),
                ) {
                    if (req != null) {
                        PermissionCard(
                            req = req,
                            lang = lang,
                            onAllow = { engine.respondPermission(req.requestId, true, false) },
                            onAlways = { engine.respondPermission(req.requestId, true, true) },
                            onDeny = { engine.respondPermission(req.requestId, false, false) },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                val err = uiError
                if (err != null && err.kind != ErrorKind.PROCESS) {
                    ErrorBanner(
                        error = err,
                        lang = lang,
                        onFix = { fix ->
                            if (fix == FixAction.OPEN_SETTINGS) onOpenSettings() else engine.dismissUiError()
                        },
                        onDismiss = { engine.dismissUiError() },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageList(session: ChatSession, busy: Boolean, lang: AppLanguage) {
    val listState = rememberLazyListState()
    val contentKey = session.messages.size * 1_000_003 +
        session.messages.sumOf { m ->
            m.blocks.sumOf { b ->
                when (b) {
                    is Block.Text -> b.text.length
                    is Block.ToolUse -> (b.result?.length ?: 0) + 2
                }
            }
        } + (if (busy) 1 else 0)
    LaunchedEffect(contentKey) {
        val target = (session.messages.size + (if (busy) 1 else 0) - 1).coerceAtLeast(0)
        if (target >= 0) listState.animateScrollToItem(target)
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(session.messages, key = { it.id }) { msg ->
            MessageItem(msg = msg, lang = lang)
        }
        if (busy) {
            item(key = "typing-indicator") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoMark(20.dp)
                    Spacer(Modifier.width(8.dp))
                    TypingDots()
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = Str.Thinking.t(lang),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyChat(lang: AppLanguage) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LogoMark(72.dp)
        Spacer(Modifier.height(18.dp))
        Text(Str.NoChats.t(lang), style = MaterialTheme.typography.titleLarge, color = cs.onBackground)
        Spacer(Modifier.height(8.dp))
        Text(Str.NoChatsHint.t(lang), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
private fun InputBar(
    input: String,
    onInputChange: (String) -> Unit,
    attachments: List<Uri>,
    onRemoveAttachment: (Uri) -> Unit,
    onPick: () -> Unit,
    busy: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    lang: AppLanguage,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    Surface(
        color = cs.surface,
        tonalElevation = 2.dp,
        shadowElevation = 10.dp,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            if (attachments.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (uri in attachments) {
                        val name = remember(uri) { displayName(context, uri) }
                        AttachmentChip(name = name, onRemove = { onRemoveAttachment(uri) })
                    }
                }
            }
            Row(verticalAlignment = Alignment.Bottom) {
                IconButton(onClick = onPick, enabled = !busy) {
                    Icon(
                        imageVector = Icons.Outlined.AttachFile,
                        contentDescription = Str.Attach.t(lang),
                        tint = if (busy) cs.onSurfaceVariant.copy(alpha = 0.4f) else cs.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = onInputChange,
                    modifier = Modifier.weight(1f),
                    placeholder = {
                        Text(
                            text = Str.InputHint.t(lang),
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    maxLines = 5,
                    shape = RoundedCornerShape(22.dp),
                    textStyle = MaterialTheme.typography.bodyLarge,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = cs.primary.copy(alpha = 0.6f),
                        unfocusedBorderColor = cs.outlineVariant,
                        focusedContainerColor = cs.surfaceContainerLow,
                        unfocusedContainerColor = cs.surfaceContainerLow,
                        cursorColor = cs.primary,
                    ),
                )
                Spacer(Modifier.width(6.dp))
                FilledIconButton(
                    onClick = { if (busy) onStop() else onSend() },
                    enabled = busy || input.isNotBlank() || attachments.isNotEmpty(),
                    modifier = Modifier.size(46.dp),
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = cs.primary,
                        contentColor = cs.onPrimary,
                        disabledContainerColor = cs.surfaceVariant,
                        disabledContentColor = cs.onSurfaceVariant.copy(alpha = 0.5f),
                    ),
                ) {
                    Icon(
                        imageVector = if (busy) Icons.Filled.Stop else Icons.AutoMirrored.Filled.Send,
                        contentDescription = if (busy) Str.Stop.t(lang) else Str.Send.t(lang),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AttachmentChip(name: String, onRemove: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(10.dp), color = cs.primaryContainer, contentColor = cs.onPrimaryContainer) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.InsertDriveFile, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp),
            )
            Spacer(Modifier.width(2.dp))
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = null,
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .clickable { onRemove() }
                    .padding(4.dp),
            )
        }
    }
}

private fun displayName(context: Context, uri: Uri): String {
    var name: String? = null
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) name = c.getString(idx)
            }
        }
    }
    return name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
}

@Composable
private fun ModelPicker(config: ApiConfig, lang: AppLanguage, onPick: (Preset) -> Unit, onCustom: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    Box {
        AssistChip(
            onClick = { open = true },
            label = {
                Text(
                    text = config.model.take(18),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = { Icon(Icons.Outlined.SmartToy, contentDescription = null, modifier = Modifier.size(16.dp)) },
            trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = Str.ChangeModel.t(lang), modifier = Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = cs.surface) {
            for (p in ApiConfig.presetsFor(config.mode)) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(p.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                text = "${p.model} · ${p.baseUrl.removePrefix("https://").removePrefix("http://").substringBefore('/')}",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    },
                    onClick = {
                        open = false
                        onPick(p)
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(Str.CustomModel.t(lang)) },
                onClick = {
                    open = false
                    onCustom()
                },
            )
        }
    }
}

@Composable
private fun DrawerContent(
    sessions: List<ChatSession>,
    activeId: String?,
    busy: Boolean,
    lang: AppLanguage,
    onNewChat: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onSettings: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        Row(
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LogoMark(36.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(Str.AppName.t(lang), style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Text(
                    text = Str.Tagline.t(lang),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Surface(
            onClick = onNewChat,
            enabled = !busy,
            shape = RoundedCornerShape(14.dp),
            color = cs.primary,
            contentColor = cs.onPrimary,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        ) {
            Row(
                modifier = Modifier.padding(vertical = 11.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(Str.NewChat.t(lang), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = Str.Chats.t(lang),
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
        )
        if (sessions.isEmpty()) {
            Text(
                text = Str.NoChats.t(lang),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            Spacer(Modifier.weight(1f))
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 4.dp)) {
                items(sessions, key = { it.id }) { s ->
                    val selected = s.id == activeId
                    Surface(
                        color = if (selected) cs.primaryContainer else cs.surface,
                        contentColor = if (selected) cs.onPrimaryContainer else cs.onSurface,
                        shape = RoundedCornerShape(12.dp),
                        onClick = { if (!busy) onSelect(s.id) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = s.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = formatDate(s.updatedAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onDelete(s.id) }, enabled = !busy) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = Str.Delete.t(lang),
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = cs.outlineVariant)
        TextButton(
            onClick = onSettings,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(Str.Settings.t(lang))
        }
        Spacer(Modifier.height(6.dp))
    }
}

private fun formatDate(ts: Long): String = SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(ts))
