package com.pocketcode.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketcode.app.BuildConfig
import com.pocketcode.app.core.ApiConfig
import com.pocketcode.app.core.AppLanguage
import com.pocketcode.app.core.ProviderMode
import com.pocketcode.app.core.Str
import com.pocketcode.app.core.TestHint
import com.pocketcode.app.core.TestResult
import com.pocketcode.app.core.ThemeMode
import com.pocketcode.app.core.t
import com.pocketcode.app.engine.Engine
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(engine: Engine, onBack: () -> Unit) {
    val lang by engine.language.collectAsStateWithLifecycle()
    val theme by engine.theme.collectAsStateWithLifecycle()
    val config by engine.config.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var mode by rememberSaveable { mutableStateOf(config.mode) }
    var baseUrl by rememberSaveable { mutableStateOf(config.baseUrl) }
    var apiKey by rememberSaveable { mutableStateOf(config.apiKey) }
    var model by rememberSaveable { mutableStateOf(config.model) }
    var showKey by rememberSaveable { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<TestResult?>(null) }
    var validation by remember { mutableStateOf<String?>(null) }

    fun currentConfig(): ApiConfig = ApiConfig(baseUrl = baseUrl.trim(), apiKey = apiKey.trim(), model = model.trim(), mode = mode)

    fun validate(c: ApiConfig): String? {
        if (!c.baseUrl.startsWith("http://") && !c.baseUrl.startsWith("https://")) return Str.UrlRequired.t(lang)
        if (c.apiKey.isBlank()) return Str.KeyRequired.t(lang)
        if (c.model.isBlank()) return Str.ModelRequired.t(lang)
        return null
    }

    Scaffold(
        containerColor = cs.background,
        topBar = {
            TopAppBar(
                title = { Text(Str.ApiSettings.t(lang), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = Str.Back.t(lang))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.background, scrolledContainerColor = cs.background),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle(Str.ProviderType.t(lang))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == ProviderMode.ANTHROPIC,
                    onClick = {
                        if (mode != ProviderMode.ANTHROPIC) {
                            if (baseUrl.isBlank() || baseUrl.trimEnd('/') == ApiConfig.DEFAULT_OPENAI_URL) baseUrl = ApiConfig.DEFAULT_ANTHROPIC_URL
                            if (model == ApiConfig.DEFAULT_MODEL || ApiConfig.presetsFor(ProviderMode.OPENAI).any { it.model == model }) model = ApiConfig.DEFAULT_MODEL
                            mode = ProviderMode.ANTHROPIC
                            result = null
                        }
                    },
                    label = { Text(Str.AnthropicCompatible.t(lang)) },
                )
                FilterChip(
                    selected = mode == ProviderMode.OPENAI,
                    onClick = {
                        if (mode != ProviderMode.OPENAI) {
                            if (baseUrl.isBlank() || baseUrl.trimEnd('/') == ApiConfig.DEFAULT_ANTHROPIC_URL) baseUrl = ApiConfig.DEFAULT_OPENAI_URL
                            if (ApiConfig.presetsFor(ProviderMode.ANTHROPIC).any { it.model == model }) model = ApiConfig.presetsFor(ProviderMode.OPENAI).first().model
                            mode = ProviderMode.OPENAI
                            result = null
                        }
                    },
                    label = { Text(Str.OpenAiCompatible.t(lang)) },
                )
            }

            SectionTitle(Str.Presets.t(lang))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (p in ApiConfig.presetsFor(mode)) {
                    AssistChip(
                        onClick = {
                            baseUrl = p.baseUrl
                            model = p.model
                            result = null
                        },
                        label = { Text(p.label, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }

            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it; result = null; validation = null },
                label = { Text(Str.BaseUrl.t(lang)) },
                placeholder = { Text(Str.BaseUrlHint.t(lang)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it; result = null; validation = null },
                label = { Text(Str.ApiKey.t(lang)) },
                placeholder = { Text(Str.ApiKeyHint.t(lang)) },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            imageVector = if (showKey) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (showKey) Str.HideKey.t(lang) else Str.ShowKey.t(lang),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            OutlinedTextField(
                value = model,
                onValueChange = { model = it; result = null; validation = null },
                label = { Text(Str.ModelName.t(lang)) },
                placeholder = { Text(Str.ModelHint.t(lang)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            Surface(color = cs.surfaceVariant, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = if (mode == ProviderMode.OPENAI) Str.OpenAiNote.t(lang) else Str.AnthropicNote.t(lang),
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val c = currentConfig()
                        val err = validate(c)
                        if (err != null) {
                            validation = err
                            result = null
                        } else {
                            validation = null
                            testing = true
                            result = null
                            scope.launch {
                                result = engine.testConnection(c)
                                testing = false
                            }
                        }
                    },
                    enabled = !testing,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (testing) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = cs.onPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text(Str.Testing.t(lang))
                    } else {
                        Text(Str.TestConnection.t(lang))
                    }
                }
                if (!testing) {
                    Text(Str.SavedLocally.t(lang), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
            }

            validation?.let { msg ->
                Surface(color = cs.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(msg, modifier = Modifier.padding(12.dp), color = cs.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                }
            }

            result?.let { r -> TestResultCard(r, lang) }

            Button(
                onClick = {
                    val c = currentConfig()
                    val err = validate(c)
                    if (err != null) {
                        validation = err
                    } else {
                        validation = null
                        engine.saveConfig(c)
                        onBack()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(Str.Save.t(lang), fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(6.dp))
            SectionTitle(Str.Appearance.t(lang))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((m, label) in listOf(ThemeMode.SYSTEM to Str.ThemeSystem, ThemeMode.LIGHT to Str.ThemeLight, ThemeMode.DARK to Str.ThemeDark)) {
                    FilterChip(
                        selected = theme == m,
                        onClick = { engine.setTheme(m) },
                        label = { Text(label.t(lang)) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (l in listOf(AppLanguage.EN, AppLanguage.FA)) {
                    FilterChip(
                        selected = lang == l,
                        onClick = { engine.setLanguage(l) },
                        label = { Text(if (l == AppLanguage.EN) "English" else "فارسی") },
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            SectionTitle(Str.SecurityNote.t(lang))
            Surface(color = cs.surfaceVariant, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(Str.About.t(lang), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                    Text(Str.AboutText.t(lang, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun TestResultCard(result: TestResult, lang: AppLanguage) {
    val cs = MaterialTheme.colorScheme
    val title = when {
        result.ok -> Str.ConnectionOk.t(lang)
        result.hint == TestHint.INCOMPLETE -> Str.FillAllFields.t(lang)
        else -> Str.ConnectionFailed.t(lang)
    }
    val hint = when (result.hint) {
        TestHint.AUTH -> Str.TestHintAuth.t(lang)
        TestHint.MODEL -> Str.TestHintModel.t(lang)
        TestHint.RATE -> Str.TestHintRate.t(lang)
        TestHint.SERVER -> Str.TestHintServer.t(lang)
        TestHint.NETWORK -> Str.TestHintNetwork.t(lang)
        TestHint.BAD_RESPONSE -> Str.TestHintModel.t(lang)
        else -> ""
    }
    Surface(
        color = if (result.ok) cs.secondaryContainer else cs.errorContainer,
        contentColor = if (result.ok) cs.onSecondaryContainer else cs.onErrorContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (result.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = if (result.ok) cs.secondary else cs.error,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodySmall)
            if (!result.detail.isNullOrBlank()) {
                Text(
                    text = result.detail.take(400),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp, lineHeight = 16.sp),
                    color = cs.onSurface.copy(alpha = 0.8f),
                )
            }
        }
    }
}
