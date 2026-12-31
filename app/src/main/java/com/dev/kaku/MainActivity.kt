package com.dev.kaku

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dev.kaku.data.model.ThemePreference
import com.dev.kaku.ui.KakuRoot
import com.dev.kaku.ui.KakuViewModel
import com.dev.kaku.ui.theme.KakuTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: KakuViewModel = viewModel()
            val state by vm.uiState.collectAsState()
            val darkTheme = when (state.themePreference) {
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }
            KakuTheme(
                darkTheme = darkTheme,
                dynamicColor = state.dynamicColor,
            ) {
                KakuRoot(state = state, vm = vm)
            }
        }
    }
}
