package com.willykez.liturgx.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import kotlin.random.Random

/** Subtle paper grain drawn over the content; no image asset needed. */
fun Modifier.parchment(): Modifier = drawWithCache {
    val random = Random(7)
    val count = (size.width * size.height / 450f).toInt()
    val dots = List(count) { Offset(random.nextFloat() * size.width, random.nextFloat() * size.height) }
    onDrawWithContent {
        drawContent()
        drawPoints(dots, PointMode.Points, Color(0x228A6A3B), strokeWidth = 2.5f)
    }
}
