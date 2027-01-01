package com.jigss.spendwise

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.jigss.spendwise.ui.theme.*
import kotlin.math.ceil

// The background of every page: the soft colour, and small faint pictures that
// belong to the chosen colour. Emerald has money, Rose has hearts, and so on.

private class Doodle(data: String, val filled: Boolean) {
    // Drawn in a box of 24 x 24
    val path: Path by lazy { PathParser().parsePathString(data).toPath() }
}

private val coin = Doodle(
    "M12 2 A10 10 0 0 1 12 22 A10 10 0 0 1 12 2 Z M8.5 7 H16 M8.5 10.2 H16 " +
            "M8.5 7 H10.5 A3.3 3.3 0 0 1 10.5 13.5 H8.5 L13.5 18", false
)
private val note = Doodle(
    "M1.5 6 H22.5 V18 H1.5 Z M12 9 A3 3 0 0 1 12 15 A3 3 0 0 1 12 9 Z M4.5 12 H5.5 M18.5 12 H19.5", false
)
private val heart = Doodle(
    "M12 21 C4 15 1.5 11 1.5 7.5 C1.5 4.5 4 2.5 6.8 2.5 C9 2.5 11 3.7 12 5.7 " +
            "C13 3.7 15 2.5 17.2 2.5 C20 2.5 22.5 4.5 22.5 7.5 C22.5 11 20 15 12 21 Z", true
)
private val heartLine = Doodle(
    "M12 21 C4 15 1.5 11 1.5 7.5 C1.5 4.5 4 2.5 6.8 2.5 C9 2.5 11 3.7 12 5.7 " +
            "C13 3.7 15 2.5 17.2 2.5 C20 2.5 22.5 4.5 22.5 7.5 C22.5 11 20 15 12 21 Z", false
)
private val flower = Doodle(
    "M12 12 C8 8 9 2 12 2 C15 2 16 8 12 12 Z M12 12 C14.5 7 20.5 6 21.5 8.9 C22.4 11.8 17.1 14.5 12 12 Z " +
            "M12 12 C17.5 13 20.3 18.3 17.9 20.1 C15.4 21.9 11.2 17.6 12 12 Z " +
            "M12 12 C12.8 17.6 8.6 21.9 6.1 20.1 C3.7 18.3 6.5 13 12 12 Z " +
            "M12 12 C6.9 14.5 1.6 11.8 2.5 8.9 C3.5 6 9.5 7 12 12 Z", true
)
private val petal = Doodle("M12 2 C20 8 19 17 12 22 C5 17 4 8 12 2 Z M12 7 V22", false)
private val sparkle = Doodle(
    "M12 2 Q13 11 22 12 Q13 13 12 22 Q11 13 2 12 Q11 11 12 2 Z", true
)
private val cup = Doodle(
    "M3 9 H17 V14 A6 6 0 0 1 11 20 H9 A6 6 0 0 1 3 14 Z M17 10.5 H18.5 A2.8 2.8 0 0 1 18.5 16 H16.7 " +
            "M7.5 2.5 Q9 4.3 7.5 6 M12.5 2.5 Q14 4.3 12.5 6", false
)
private val bean = Doodle(
    "M12 2.5 C17 2.5 19 7.5 19 12 C19 16.5 17 21.5 12 21.5 C7 21.5 5 16.5 5 12 C5 7.5 7 2.5 12 2.5 Z " +
            "M12 2.5 C8.5 8 15.5 15 12 21.5", false
)
private val moon = Doodle("M20.5 14.5 A9 9 0 1 1 9.5 3.5 A7.2 7.2 0 0 0 20.5 14.5 Z", true)

private fun doodlesOf(key: String): List<Doodle> = when (key) {
    "rose" -> listOf(heart, heartLine, heart)
    "lavender" -> listOf(flower, sparkle, flower)
    "wine" -> listOf(petal, sparkle, petal)
    "mocha" -> listOf(cup, bean, bean)
    "midnight" -> listOf(moon, sparkle, sparkle)
    else -> listOf(coin, note, coin)
}

// Always the same places, so nothing jumps while you use the app
private fun mix(row: Int, column: Int, salt: Int): Float {
    val n = (row * 73_856_093) xor (column * 19_349_663) xor (salt * 83_492_791)
    return ((n ushr 7) and 1023) / 1023f
}

// The finished picture is kept, so moving pages only have to copy it.
// Drawing all the small shapes again for every frame made the app slow.
private class Picture(val key: String, val dark: Boolean, val image: ImageBitmap)

private var kept: Picture? = null

private fun DrawScope.pictureFor(key: String, dark: Boolean): ImageBitmap {
    val width = ceil(size.width).toInt().coerceAtLeast(1)
    val height = ceil(size.height).toInt().coerceAtLeast(1)
    val old = kept
    // A taller picture also fits, for example while the keyboard is open
    if (old != null && old.key == key && old.dark == dark &&
        old.image.width == width && old.image.height >= height
    ) return old.image

    val image = ImageBitmap(width, height)
    CanvasDrawScope().draw(
        Density(density, fontScale), LayoutDirection.Ltr, Canvas(image),
        Size(width.toFloat(), height.toFloat())
    ) {
        drawRect(Brush.verticalGradient(listOf(GradientTop, GradientMiddle, GradientBottom)))
        drawDoodles(doodlesOf(key), AccentText, if (dark) 0.10f else 0.13f)
    }
    kept = Picture(key, dark, image)
    return image
}

private fun DrawScope.drawDoodles(doodles: List<Doodle>, tint: Color, strength: Float) {
    val cell = 92f * density
    val columns = (size.width / cell).toInt() + 1
    val rows = (size.height / cell).toInt() + 1
    for (row in 0 until rows) {
        for (column in 0 until columns) {
            val doodle = doodles[(row * 2 + column) % doodles.size]
            val big = (15f + 13f * mix(row, column, 1)) * density
            val shift = if (row % 2 == 0) 0f else cell / 2
            val x = column * cell + shift + (mix(row, column, 2) - 0.5f) * cell * 0.4f
            val y = row * cell + mix(row, column, 3) * cell * 0.5f
            val zoom = big / 24f
            withTransform({
                translate(x, y)
                rotate(mix(row, column, 4) * 50f - 25f, Offset(big / 2, big / 2))
                scale(zoom, zoom, Offset.Zero)
            }) {
                drawPath(
                    path = doodle.path,
                    color = tint,
                    alpha = strength * (0.6f + 0.4f * mix(row, column, 5)),
                    style = if (doodle.filled) Fill
                    else Stroke(width = 1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }
    }
}

fun Modifier.themeBackground(): Modifier = this.drawBehind {
    val area = IntSize(ceil(size.width).toInt(), ceil(size.height).toInt())
    if (area.width > 0 && area.height > 0) {
        drawImage(
            image = pictureFor(ThemeState.palette.key, ThemeState.isDark),
            srcOffset = IntOffset.Zero,
            srcSize = area,
            dstOffset = IntOffset.Zero,
            dstSize = area
        )
    }
}