package com.byeonggon.latent.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.byeonggon.latent.R
import kotlin.math.min
import kotlin.math.roundToInt

/** Geometry helper mapping the fitted picture rectangle and split divider position on the canvas. */
internal class SplitCompareLayout(canvas: Size, pictureWidth: Float, pictureHeight: Float) {
    private val scale = if (pictureWidth > 0f && pictureHeight > 0f) {
        min(canvas.width / pictureWidth, canvas.height / pictureHeight).coerceAtLeast(0f)
    } else {
        0f
    }

    val picture: Rect = Rect(
        offset = Offset((canvas.width - pictureWidth * scale) / 2f, (canvas.height - pictureHeight * scale) / 2f),
        size = Size(pictureWidth * scale, pictureHeight * scale),
    )

    fun dividerX(split: Float): Float = picture.left + split.coerceIn(MIN_SPLIT, MAX_SPLIT) * picture.width

    fun splitAt(canvasX: Float): Float {
        if (picture.width <= 0f) return 0.5f
        return ((canvasX - picture.left) / picture.width).coerceIn(MIN_SPLIT, MAX_SPLIT)
    }

    companion object {
        const val MIN_SPLIT = 0.05f
        const val MAX_SPLIT = 0.95f
    }
}

/**
 * Draggable Before/After split-screen curtain: shows [before] (original) on the left of [split]
 * and [after] (edited) on the right, updating live as adjustments change.
 */
@Composable
internal fun SplitCompareView(
    before: ImageBitmap,
    after: ImageBitmap,
    split: Float,
    onSplit: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.split_compare_area)
    val currentSplit by rememberUpdatedState(split)
    val setSplit by rememberUpdatedState(onSplit)

    Box(modifier.fillMaxSize()) {
        Canvas(
            Modifier
                .fillMaxSize()
                .semantics { contentDescription = label }
                .pointerInput(after.width, after.height) {
                    detectTapGestures { position ->
                        val layout = SplitCompareLayout(Size(size.width.toFloat(), size.height.toFloat()), after.width.toFloat(), after.height.toFloat())
                        setSplit(layout.splitAt(position.x))
                    }
                }
                .pointerInput(after.width, after.height) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        val layout = SplitCompareLayout(Size(size.width.toFloat(), size.height.toFloat()), after.width.toFloat(), after.height.toFloat())
                        if (layout.picture.width > 0f) {
                            setSplit((currentSplit + dragAmount / layout.picture.width).coerceIn(SplitCompareLayout.MIN_SPLIT, SplitCompareLayout.MAX_SPLIT))
                        }
                    }
                },
        ) {
            val layout = SplitCompareLayout(size, after.width.toFloat(), after.height.toFloat())
            val rect = layout.picture
            if (rect.width <= 0f || rect.height <= 0f) return@Canvas
            val dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt())
            val dstSize = IntSize(rect.width.roundToInt().coerceAtLeast(1), rect.height.roundToInt().coerceAtLeast(1))
            val dividerX = layout.dividerX(split)

            // Left half: original (before).
            clipRect(left = rect.left, top = rect.top, right = dividerX, bottom = rect.bottom) {
                drawImage(before, dstOffset = dstOffset, dstSize = dstSize)
            }
            // Right half: edited (after).
            clipRect(left = dividerX, top = rect.top, right = rect.right, bottom = rect.bottom) {
                drawImage(after, dstOffset = dstOffset, dstSize = dstSize)
            }

            // Crisp vertical divider line with subtle shadow for visibility over bright skies.
            drawLine(Color.Black.copy(alpha = 0.45f), Offset(dividerX, rect.top), Offset(dividerX, rect.bottom), strokeWidth = 4.dp.toPx())
            drawLine(Color.White, Offset(dividerX, rect.top), Offset(dividerX, rect.bottom), strokeWidth = 2.dp.toPx())

            // Centered drag handle pill with left/right chevrons.
            val handleCentre = Offset(dividerX, rect.center.y)
            val radius = 16.dp.toPx()
            drawCircle(Color.Black.copy(alpha = 0.65f), radius = radius, center = handleCentre)
            drawCircle(Color.White, radius = radius, center = handleCentre, style = Stroke(width = 1.7.dp.toPx()))
            val arrowOffset = 5.dp.toPx()
            val arrowHeight = 4.dp.toPx()
            val arrowWidth = 3.5.dp.toPx()
            val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val leftArrow = Path().apply {
                moveTo(handleCentre.x - arrowOffset + arrowWidth, handleCentre.y - arrowHeight)
                lineTo(handleCentre.x - arrowOffset, handleCentre.y)
                lineTo(handleCentre.x - arrowOffset + arrowWidth, handleCentre.y + arrowHeight)
            }
            val rightArrow = Path().apply {
                moveTo(handleCentre.x + arrowOffset - arrowWidth, handleCentre.y - arrowHeight)
                lineTo(handleCentre.x + arrowOffset, handleCentre.y)
                lineTo(handleCentre.x + arrowOffset - arrowWidth, handleCentre.y + arrowHeight)
            }
            drawPath(leftArrow, Color.White, style = stroke)
            drawPath(rightArrow, Color.White, style = stroke)
        }
        SplitLabel(stringResource(R.string.original), Modifier.align(Alignment.TopStart))
        SplitLabel(stringResource(R.string.edited_label), Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun SplitLabel(text: String, modifier: Modifier = Modifier) {
    Surface(
        color = Color.Black.copy(alpha = 0.55f),
        contentColor = Color.White,
        shape = RoundedCornerShape(50),
        modifier = modifier.padding(12.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}
