package lk.himasha.wakeme.ui.trip

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import lk.himasha.wakeme.core.Tick

/**
 * The trip as a track: the train sits at the real progress point, stations are ticks,
 * the destination is a flag. Wheels turn and the train bobs only while it's actually moving.
 */
@Composable
fun TrainTrack(
    fraction: Float,
    ticks: List<Tick>,
    moving: Boolean,
    modifier: Modifier = Modifier,
) {
    val progress by animateFloatAsState(fraction, tween(1200, easing = FastOutSlowInEasing), label = "progress")
    val loop = rememberInfiniteTransition(label = "loop")
    val phase by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Restart), label = "phase")

    val c = MaterialTheme.colorScheme
    val trackColor = c.outlineVariant
    val doneColor = c.primary
    val trainColor = c.primary
    val windowColor = c.onPrimary
    val wheelColor = c.onSurface
    val flagColor = c.tertiary
    val bg = c.surface

    Canvas(modifier.fillMaxWidth().height(120.dp)) {
        val pad = 28.dp.toPx()
        val left = pad
        val right = size.width - pad
        val w = right - left
        val railY = size.height * 0.72f
        val x = left + w * progress.coerceIn(0f, 1f)

        // Sleepers, scrolling past slowly while moving for a sense of motion.
        val gap = 12.dp.toPx()
        val shift = if (moving) -phase * gap else 0f
        clipRect(left, 0f, right, size.height) {
            var sx = left + shift
            while (sx < right + gap) {
                drawLine(trackColor, Offset(sx, railY - 4.dp.toPx()), Offset(sx, railY + 4.dp.toPx()), 2.dp.toPx())
                sx += gap
            }
        }
        // Rail: grey ahead, coloured behind the train.
        drawLine(trackColor, Offset(left, railY), Offset(right, railY), 3.dp.toPx(), StrokeCap.Round)
        drawLine(doneColor, Offset(left, railY), Offset(x, railY), 4.dp.toPx(), StrokeCap.Round)

        // Station ticks.
        ticks.forEach { t ->
            val tx = left + w * t.fraction.coerceIn(0f, 1f)
            val r = 4.dp.toPx()
            if (t.passed || t.fraction <= progress) {
                drawCircle(doneColor, r, Offset(tx, railY))
            } else {
                drawCircle(bg, r, Offset(tx, railY))
                drawCircle(trackColor, r, Offset(tx, railY), style = Stroke(2.dp.toPx()))
            }
        }
        // Start dot.
        drawCircle(doneColor, 5.dp.toPx(), Offset(left, railY))

        // Destination flag.
        drawCircle(flagColor, 7.dp.toPx(), Offset(right, railY))
        drawCircle(bg, 3.dp.toPx(), Offset(right, railY))
        val poleTop = railY - 46.dp.toPx()
        drawLine(flagColor, Offset(right, railY - 7.dp.toPx()), Offset(right, poleTop), 2.dp.toPx())
        drawPath(
            Path().apply {
                moveTo(right, poleTop)
                lineTo(right - 18.dp.toPx(), poleTop + 7.dp.toPx())
                lineTo(right, poleTop + 14.dp.toPx())
                close()
            },
            flagColor,
        )

        val bob = if (moving) (if (phase < 0.5f) 0f else -1.5f) * density else 0f
        drawTrain(x, railY + bob, trainColor, windowColor, wheelColor, if (moving) phase else 0f, left)
    }
}

/** A small locomotive + two coaches, nose at [noseX], travelling right. Coaches are clipped at the track start. */
private fun DrawScope.drawTrain(noseX: Float, railY: Float, body: Color, window: Color, wheel: Color, spin: Float, clipLeft: Float) {
    val h = 22.dp.toPx()
    val bottom = railY - 5.dp.toPx()
    val top = bottom - h
    val locoW = 46.dp.toPx()
    val coachW = 40.dp.toPx()
    val gap = 3.dp.toPx()
    val corner = CornerRadius(5.dp.toPx())
    val wheelR = 3.5.dp.toPx()

    clipRect(left = clipLeft - 1f, top = 0f, right = size.width, bottom = size.height) {
        // Coaches behind the loco.
        for (i in 1..2) {
            val r = noseX - locoW - gap - (coachW + gap) * (i - 1)
            val l = r - coachW
            drawRoundRect(body.copy(alpha = 0.85f), Offset(l, top + 2.dp.toPx()), Size(coachW, h - 2.dp.toPx()), corner)
            for (k in 0..2) {
                val wx = l + 5.dp.toPx() + k * 11.dp.toPx()
                drawRoundRect(window, Offset(wx, top + 6.dp.toPx()), Size(7.dp.toPx(), 6.dp.toPx()), CornerRadius(1.5.dp.toPx()))
            }
            drawWheel(l + 9.dp.toPx(), railY - wheelR, wheelR, wheel, spin)
            drawWheel(r - 9.dp.toPx(), railY - wheelR, wheelR, wheel, spin)
        }
        // Loco with a sloped nose.
        val l = noseX - locoW
        val nose = Path().apply {
            moveTo(l, top + 4.dp.toPx())
            quadraticTo(l, top, l + 4.dp.toPx(), top)
            lineTo(noseX - 14.dp.toPx(), top)
            quadraticTo(noseX - 2.dp.toPx(), top + 2.dp.toPx(), noseX, bottom - 4.dp.toPx())
            lineTo(noseX, bottom)
            lineTo(l, bottom)
            close()
        }
        drawPath(nose, body)
        // Windscreen and side window.
        drawRoundRect(window, Offset(noseX - 16.dp.toPx(), top + 4.dp.toPx()), Size(8.dp.toPx(), 7.dp.toPx()), CornerRadius(1.5.dp.toPx()))
        drawRoundRect(window, Offset(l + 6.dp.toPx(), top + 5.dp.toPx()), Size(12.dp.toPx(), 6.dp.toPx()), CornerRadius(1.5.dp.toPx()))
        // Stripe.
        drawRect(window.copy(alpha = 0.6f), Offset(l, bottom - 7.dp.toPx()), Size(locoW - 2.dp.toPx(), 2.dp.toPx()))
        drawWheel(l + 10.dp.toPx(), railY - wheelR, wheelR, wheel, spin)
        drawWheel(noseX - 12.dp.toPx(), railY - wheelR, wheelR, wheel, spin)
    }
}

private fun DrawScope.drawWheel(cx: Float, cy: Float, r: Float, color: Color, spin: Float) {
    drawCircle(color, r, Offset(cx, cy))
    val a = spin * 2 * Math.PI
    val dx = (kotlin.math.cos(a) * r * 0.7).toFloat()
    val dy = (kotlin.math.sin(a) * r * 0.7).toFloat()
    drawLine(Color.White.copy(alpha = 0.7f), Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), 1.dp.toPx())
}
