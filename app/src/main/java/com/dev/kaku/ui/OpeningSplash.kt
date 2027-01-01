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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dev.kaku.R
import kotlinx.coroutines.delay

/**
 * Brief touch-blocking opening overlay inspired by Mushafku's OpeningSplash,
 * adapted to draw Kaku's open enso arc, 核 kanji vector, and hanko seal before fading out.
 */
@Composable
fun OpeningSplash(onFinished: () -> Unit) {
    val arcProgress = remember { Animatable(0f) }
    val kanjiProgress = remember { Animatable(0f) }
    val labelProgress = remember { Animatable(0f) }
    val currentOnFinished by rememberUpdatedState(onFinished)
    val labelOffsetPx = with(LocalDensity.current) { 10.dp.toPx() }

    LaunchedEffect(Unit) {
        arcProgress.animateTo(1f, tween(durationMillis = 320, easing = FastOutSlowInEasing))
        kanjiProgress.animateTo(1f, tween(durationMillis = 220, easing = FastOutSlowInEasing))
        labelProgress.animateTo(1f, tween(durationMillis = 160, easing = FastOutSlowInEasing))
        delay(80L)
        currentOnFinished()
    }

    val arcColor = MaterialTheme.colorScheme.primary
    val kanjiColor = MaterialTheme.colorScheme.onBackground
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
            Box(
                modifier = Modifier.size(76.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val stroke = w * 0.075f
                    val r = (w - stroke * 2f) / 2f
                    val sweep = 291f * arcProgress.value
                    if (sweep > 0f) {
                        drawArc(
                            color = arcColor,
                            startAngle = 25f,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(stroke, stroke),
                            size = Size(w - stroke * 2f, w - stroke * 2f),
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                    }
                    val sealAlpha = kanjiProgress.value.coerceIn(0f, 1f)
                    if (sealAlpha > 0f) {
                        drawCircle(
                            color = sealColor.copy(alpha = sealAlpha),
                            radius = w * 0.068f * (0.7f + 0.3f * sealAlpha),
                            center = Offset(w / 2f + r * 0.754f, w / 2f - r * 0.421f),
                        )
                    }
                }
                Icon(
                    painter = painterResource(R.drawable.ic_kaku_kanji),
                    contentDescription = null,
                    tint = kanjiColor,
                    modifier = Modifier
                        .size(62.dp)
                        .graphicsLayer {
                            val p = kanjiProgress.value
                            alpha = p
                            val s = 0.86f + 0.14f * p
                            scaleX = s
                            scaleY = s
                        },
                )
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
