package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.sin

@Composable
fun AudioWaveformMeter(
  localLevel: Float,
  remoteLevel: Float,
  isTransmitting: Boolean,
  modifier: Modifier = Modifier,
) {
  val targetLevel =
    when {
      isTransmitting -> localLevel.coerceAtLeast(0.18f)
      remoteLevel > 0.02f -> remoteLevel
      else -> 0.04f
    }
  val smoothed by
    animateFloatAsState(
      targetValue = targetLevel,
      animationSpec = spring(stiffness = 450f, dampingRatio = 0.7f),
      label = "audioLevel",
    )

  val activeColor: Color =
    when {
      isTransmitting -> MaterialTheme.colorScheme.error
      remoteLevel > 0.02f -> MaterialTheme.colorScheme.secondary
      else -> MaterialTheme.colorScheme.outlineVariant
    }

  Canvas(modifier = modifier.fillMaxWidth().height(44.dp)) {
    val barCount = 24
    val spacing = size.width / (barCount * 2f - 1f)
    val barWidth = spacing
    val centerY = size.height / 2f

    for (i in 0 until barCount) {
      val posRatio = i.toFloat() / (barCount - 1)
      val envelope = sin(posRatio * Math.PI).toFloat().coerceAtLeast(0.25f)
      val ripple =
        0.65f + 0.35f * sin((i * 1.3f + smoothed * 14f).toDouble()).toFloat()
      val barHeight = (size.height * (0.12f + smoothed * 0.88f * envelope * ripple))
        .coerceIn(4.dp.toPx(), size.height)

      val x = i * (barWidth + spacing)
      drawRoundRect(
        color = activeColor,
        topLeft = Offset(x, centerY - barHeight / 2f),
        size = Size(barWidth, barHeight),
        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
      )
    }
  }
}
