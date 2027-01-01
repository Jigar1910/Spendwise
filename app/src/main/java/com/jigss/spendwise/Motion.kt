package com.jigss.spendwise

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

// Small animations used in the app. When animations are turned off in the phone's
// settings, everything is simply shown at once.

// A page that slides in from the right and out again
@Composable
fun SlidePage(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(200)),
        exit = slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(200))
    ) {
        // Stops touches from reaching the page underneath
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) { }
        ) {
            content()
        }
    }
}

// An amount that counts up, and on to the new amount when it changes.
// Only this text is drawn again while it counts, not the page around it.
@Composable
fun CountUpMoney(value: Double, fontSize: TextUnit) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(value) {
        shown.animateTo(value.toFloat(), tween(700, easing = FastOutSlowInEasing))
    }
    // The last value is always the exact one
    val now = if (shown.value == value.toFloat()) value else shown.value.toDouble()
    Text(
        rupees(now),
        color = Color.White,
        fontSize = fontSize,
        fontWeight = FontWeight.Bold,
        maxLines = 1
    )
}

// Goes from 0 to 1, again for every new key. Used by bars that grow.
// Read it inside graphicsLayer, then nothing else has to be worked out again.
@Composable
fun growIn(key: Any?): () -> Float {
    val part = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { part.animateTo(1f, tween(650, easing = FastOutSlowInEasing)) }
    return remember(key) { { part.value } }
}

// A little smaller while the finger is on it
@Composable
fun pressScale(touches: MutableInteractionSource): Float {
    val pressed by touches.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, tween(120), label = "press")
    return scale
}

private class Piece(
    val x: Float,
    val delay: Float,
    val sway: Float,
    val turn: Float,
    val size: Float,
    val color: Color
)

private val confettiColors = listOf(
    Color(0xFF34D399), Color(0xFFFBBF24), Color(0xFFF472B6), Color(0xFF60A5FA), Color(0xFFA78BFA)
)

// Paper pieces fall once, then onEnd is called. Touches go through it.
@Composable
fun Confetti(onEnd: () -> Unit) {
    val time = remember { Animatable(0f) }
    val pieces = remember {
        List(70) {
            Piece(
                x = Random.nextFloat(),
                delay = Random.nextFloat() * 0.35f,
                sway = Random.nextFloat() * 2f - 1f,
                turn = Random.nextFloat() * 720f - 360f,
                size = 0.6f + Random.nextFloat() * 0.6f,
                color = confettiColors[it % confettiColors.size]
            )
        }
    }
    LaunchedEffect(Unit) {
        time.animateTo(1f, tween(2200, easing = LinearEasing))
        onEnd()
    }
    Canvas(modifier = Modifier.fillMaxSize()) {
        val unit = 11f * density
        pieces.forEach { p ->
            val t = ((time.value - p.delay) / 0.65f).coerceIn(0f, 1f)
            if (t > 0f && t < 1f) {
                val x = p.x * size.width + sin(t * 2 * PI).toFloat() * p.sway * unit * 3
                val y = -unit + t * t * (size.height + unit * 2)
                val piece = Size(unit * p.size, unit * p.size * 0.55f)
                rotate(p.turn * t, pivot = Offset(x + piece.width / 2, y + piece.height / 2)) {
                    drawRect(
                        color = p.color.copy(alpha = 1f - t * t * t),
                        topLeft = Offset(x, y),
                        size = piece
                    )
                }
            }
        }
    }
}