package com.pocketcode.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pocketcode.app.core.AppError
import com.pocketcode.app.core.AppLanguage
import com.pocketcode.app.core.ErrorKind
import com.pocketcode.app.core.FixAction
import com.pocketcode.app.core.RuntimeStatus
import com.pocketcode.app.core.Stage
import com.pocketcode.app.core.Str
import com.pocketcode.app.core.t

fun stageLabel(stage: Stage, lang: AppLanguage): String = when (stage) {
    Stage.CHECKING -> Str.StageChecking.t(lang)
    Stage.ROOTFS_DOWNLOAD -> Str.StageDownload.t(lang)
    Stage.ROOTFS_VERIFY -> Str.StageVerify.t(lang)
    Stage.ROOTFS_EXTRACT -> Str.StageExtract.t(lang)
    Stage.BOOTSTRAP -> Str.StageBootstrap.t(lang)
    Stage.CLAUDE_INSTALL -> Str.StageClaude.t(lang)
    Stage.CLI_VERIFY -> Str.StageVerifyCli.t(lang)
    Stage.READY -> Str.StageReady.t(lang)
    Stage.ERROR -> Str.StageFailed.t(lang)
    Stage.IDLE -> Str.StageChecking.t(lang)
}

fun errTitle(kind: ErrorKind, lang: AppLanguage): String = when (kind) {
    ErrorKind.UNSUPPORTED_DEVICE -> Str.ErrUnsupported.t(lang)
    ErrorKind.STORAGE -> Str.ErrStorage.t(lang)
    ErrorKind.NETWORK -> Str.ErrNetwork.t(lang)
    ErrorKind.CHECKSUM -> Str.ErrChecksum.t(lang)
    ErrorKind.EXTRACTION -> Str.ErrExtraction.t(lang)
    ErrorKind.BOOTSTRAP -> Str.ErrBootstrap.t(lang)
    ErrorKind.CLAUDE_INSTALL, ErrorKind.CLAUDE_NOT_FOUND -> Str.ErrClaudeInstall.t(lang)
    ErrorKind.API_CONFIG -> Str.ErrApiConfig.t(lang)
    ErrorKind.PROCESS -> Str.ErrProcess.t(lang)
    ErrorKind.UNKNOWN -> Str.ErrUnknown.t(lang)
}

fun errHint(kind: ErrorKind, lang: AppLanguage): String = when (kind) {
    ErrorKind.UNSUPPORTED_DEVICE -> Str.ErrUnsupportedDetail.t(lang)
    ErrorKind.STORAGE -> Str.ErrStorageDetail.t(lang)
    ErrorKind.NETWORK -> Str.ErrNetworkDetail.t(lang)
    ErrorKind.CHECKSUM -> Str.ErrNetworkDetail.t(lang)
    ErrorKind.EXTRACTION -> Str.ErrStorageDetail.t(lang)
    else -> ""
}

@Composable
fun SetupScreen(
    status: RuntimeStatus,
    lang: AppLanguage,
    onOpenSettings: () -> Unit,
    onFix: (FixAction) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize().background(cs.background).systemBarsPadding()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Spacer(Modifier.height(16.dp))
            LogoMark(88.dp)
            Spacer(Modifier.height(18.dp))
            Text(Str.AppName.t(lang), style = MaterialTheme.typography.headlineSmall, color = cs.onBackground)
            Spacer(Modifier.height(4.dp))
            Text(Str.Tagline.t(lang), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(26.dp))

            val err = status.error
            if (status.stage == Stage.ERROR && err != null) {
                SetupErrorCard(err, lang, onFix)
            } else {
                SetupProgressCard(status, lang)
            }

            Spacer(Modifier.height(22.dp))
            Text(Str.SetupIntro.t(lang), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(Str.SetupNeeds.t(lang), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = onOpenSettings) { Text(Str.SetupApiSettings.t(lang)) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SetupProgressCard(status: RuntimeStatus, lang: AppLanguage) {
    val cs = MaterialTheme.colorScheme
    val animated by animateFloatAsState(
        targetValue = status.progress.coerceIn(0f, 1f),
        animationSpec = tween(350),
        label = "setup-progress",
    )
    Surface(shape = RoundedCornerShape(22.dp), color = cs.surface, tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (status.stage == Stage.READY) {
                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = cs.secondary, modifier = Modifier.size(24.dp))
                } else {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = cs.primary)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (status.stage == Stage.READY && status.claudeVersion != null) {
                            Str.ClaudeReady.t(lang, status.claudeVersion ?: "")
                        } else stageLabel(status.stage, lang),
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                    )
                    if (status.stage == Stage.ROOTFS_DOWNLOAD && !status.detail.isNullOrBlank()) {
                        val parts = status.detail.split("/")
                        val done = parts.getOrNull(0)?.toLongOrNull() ?: 0L
                        val total = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                        if (total > 0) {
                            Text(
                                text = Str.BytesOf.t(lang, formatBytes(done), formatBytes(total)),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (status.stage != Stage.READY) {
                    Text(
                        text = Str.Percent.t(lang, (animated * 100).toInt()),
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            LinearProgressIndicator(
                progress = { animated },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = cs.primary,
                trackColor = cs.surfaceVariant,
            )
            if (status.stage != Stage.READY) {
                Spacer(Modifier.height(10.dp))
                Text(Str.SetupTakesWhile.t(lang), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SetupErrorCard(error: AppError, lang: AppLanguage, onFix: (FixAction) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cs.errorContainer,
        contentColor = cs.onErrorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = cs.error, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(Str.StageFailed.t(lang), style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            Text(errTitle(error.kind, lang), style = MaterialTheme.typography.titleSmall)
            val hint = errHint(error.kind, lang)
            if (hint.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(hint, style = MaterialTheme.typography.bodySmall)
            }
            if (error.detail.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Surface(color = cs.surface.copy(alpha = 0.6f), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = error.detail.take(900),
                        modifier = Modifier.padding(10.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = cs.onSurface,
                    )
                }
            }
            if (error.fix != null) {
                Spacer(Modifier.height(12.dp))
                Button(onClick = { onFix(error.fix) }) { Text(fixLabel(error.fix, lang)) }
            }
        }
    }
}
