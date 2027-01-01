package com.dev.bootkit

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.dev.bootkit.data.model.ThemePreference
import com.dev.bootkit.data.notify.UpdateNotifier
import com.dev.bootkit.data.notify.WorkflowNotifier
import com.dev.bootkit.ui.BootkitRoot
import com.dev.bootkit.ui.BootkitViewModel
import com.dev.bootkit.ui.OpeningSplash
import com.dev.bootkit.ui.theme.BootkitTheme

class MainActivity : ComponentActivity() {
    private val vm: BootkitViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WorkflowNotifier.ensureChannel(this)
        UpdateNotifier.ensureChannel(this)
        handleOpenTabIntent(intent, fromNewIntent = false)
        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val state by vm.uiState.collectAsState()
            val darkTheme = when (state.themePreference) {
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }
            val animationsEnabled = remember(context) {
                runCatching {
                    Settings.Global.getFloat(
                        context.contentResolver,
                        Settings.Global.ANIMATOR_DURATION_SCALE,
                        1f,
                    ) > 0f
                }.getOrDefault(true)
            }
            var showIntro by rememberSaveable { mutableStateOf(animationsEnabled) }

            BootkitTheme(
                darkTheme = darkTheme,
                dynamicColor = state.dynamicColor,
            ) {
                val appScale by animateFloatAsState(
                    targetValue = if (showIntro) 0.985f else 1f,
                    animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                    label = "openingAppScale",
                )
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = appScale
                                scaleY = appScale
                            },
                    ) {
                        BootkitRoot(state = state, vm = vm)
                    }
                    AnimatedVisibility(
                        visible = showIntro,
                        exit = fadeOut(tween(200)),
                    ) {
                        OpeningSplash(onFinished = { showIntro = false })
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.setForeground(true)
    }

    override fun onStop() {
        vm.setForeground(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpenTabIntent(intent, fromNewIntent = true)
    }

    private fun handleOpenTabIntent(intent: Intent?, fromNewIntent: Boolean) {
        val tab = intent?.getIntExtra(WorkflowNotifier.EXTRA_OPEN_TAB, -1) ?: -1
        if (tab in 0..3) {
            vm.selectTab(tab)
            if (fromNewIntent) {
                if (tab == WorkflowNotifier.ACTIONS_TAB_INDEX && vm.uiState.value.runs.isNotEmpty()) {
                    vm.refreshActions()
                } else if (tab == UpdateNotifier.SETTINGS_TAB_INDEX) {
                    vm.checkAppUpdate(silent = true)
                }
            }
            intent?.removeExtra(WorkflowNotifier.EXTRA_OPEN_TAB)
        }
    }
}
