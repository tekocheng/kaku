package com.dev.bootkit.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dev.bootkit.R
import kotlinx.coroutines.delay

/**
 * Brief touch-blocking opening overlay inspired by Mushafku's OpeningSplash,
 * displaying Bootkit's minimalist kernel chip mark before fading into the app.
 */
@Composable
fun OpeningSplash(onFinished: () -> Unit) {
    val markProgress = remember { Animatable(0f) }
    val labelProgress = remember { Animatable(0f) }
    val currentOnFinished by rememberUpdatedState(onFinished)
    val labelOffsetPx = with(LocalDensity.current) { 10.dp.toPx() }

    LaunchedEffect(Unit) {
        markProgress.animateTo(1f, tween(durationMillis = 280, easing = FastOutSlowInEasing))
        labelProgress.animateTo(1f, tween(durationMillis = 180, easing = FastOutSlowInEasing))
        delay(80L)
        currentOnFinished()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent().changes.forEach { it.consume() }
                    }
                }
            }
            .clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_bootkit_mark),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .size(56.dp)
                .graphicsLayer {
                    val p = markProgress.value
                    alpha = p
                    val s = 0.90f + 0.10f * p
                    scaleX = s
                    scaleY = s
                },
        )
        Text(
            text = "Bootkit",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.graphicsLayer {
                val p = labelProgress.value
                alpha = p
                translationY = (1f - p) * labelOffsetPx
            },
        )
    }
}
