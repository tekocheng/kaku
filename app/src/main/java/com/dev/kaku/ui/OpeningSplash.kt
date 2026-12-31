package com.dev.kaku.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Brief touch-blocking opening overlay inspired by Mushafku's OpeningSplash,
 * adapted to draw Kaku's open enso arc and centered kernel core before fading out.
 */
@Composable
fun OpeningSplash(onFinished: () -> Unit) {
    val arcProgress = remember { Animatable(0f) }
    val coreProgress = remember { Animatable(0f) }
    val labelProgress = remember { Animatable(0f) }
    val currentOnFinished by rememberUpdatedState(onFinished)
    val labelOffsetPx = with(LocalDensity.current) { 10.dp.toPx() }

    LaunchedEffect(Unit) {
        arcProgress.animateTo(1f, tween(durationMillis = 320, easing = FastOutSlowInEasing))
        coreProgress.animateTo(1f, tween(durationMillis = 200, easing = FastOutSlowInEasing))
        labelProgress.animateTo(1f, tween(durationMillis = 160, easing = FastOutSlowInEasing))
        delay(80L)
        currentOnFinished()
    }

    val arcColor = MaterialTheme.colorScheme.primary
    val coreColor = MaterialTheme.colorScheme.onBackground
    val sealColor = Color(0xFFD14B3A)

    Box(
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
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Canvas(modifier = Modifier.size(72.dp)) {
                val w = size.width
                val stroke = w * 0.08f
                val sweep = 292f * arcProgress.value
                if (sweep > 0f) {
                    drawArc(
                        color = arcColor,
                        startAngle = -42f,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = Offset(stroke, stroke),
                        size = Size(w - stroke * 2, w - stroke * 2),
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
                val core = coreProgress.value
                if (core > 0f) {
                    val alphaCore = core.coerceIn(0f, 1f)
                    drawCircle(
                        color = coreColor.copy(alpha = alphaCore),
                        radius = w * (0.14f + 0.05f * core),
                        style = Stroke(width = stroke * 0.85f),
                    )
                    val sq = w * 0.14f * (0.7f + 0.3f * core)
                    drawRoundRect(
                        color = coreColor.copy(alpha = alphaCore),
                        topLeft = Offset((w - sq) / 2f, (w - sq) / 2f),
                        size = Size(sq, sq),
                        cornerRadius = CornerRadius(sq * 0.25f, sq * 0.25f),
                    )
                    drawCircle(
                        color = sealColor.copy(alpha = alphaCore),
                        radius = w * 0.075f,
                        center = Offset(w * 0.78f, w * 0.24f),
                    )
                }
            }
            Text(
                text = "Kaku",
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
}
