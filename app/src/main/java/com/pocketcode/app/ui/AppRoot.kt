package com.pocketcode.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pocketcode.app.core.AppLanguage
import com.pocketcode.app.core.FixAction
import com.pocketcode.app.core.Stage
import com.pocketcode.app.core.ThemeMode
import com.pocketcode.app.engine.Engine

@Composable
fun AppRoot(engine: Engine) {
    val lang by engine.language.collectAsStateWithLifecycle()
    val theme by engine.theme.collectAsStateWithLifecycle()
    val status by engine.runtimeStatus.collectAsStateWithLifecycle()
    val dark = when (theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val layoutDir = if (lang == AppLanguage.FA) LayoutDirection.Rtl else LayoutDirection.Ltr

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
        PocketCodeTheme(darkTheme = dark) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                val target = when {
                    showSettings -> "settings"
                    status.stage == Stage.READY -> "main"
                    else -> "setup"
                }
                AnimatedContent(
                    targetState = target,
                    transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(180)) },
                    label = "root",
                ) { screen ->
                    when (screen) {
                        "settings" -> SettingsScreen(engine = engine, onBack = { showSettings = false })
                        "main" -> ChatScreen(engine = engine, onOpenSettings = { showSettings = true })
                        else -> SetupScreen(
                            status = status,
                            lang = lang,
                            onOpenSettings = { showSettings = true },
                            onFix = { fix ->
                                if (fix == FixAction.OPEN_SETTINGS) showSettings = true else engine.retrySetup(fix)
                            },
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
