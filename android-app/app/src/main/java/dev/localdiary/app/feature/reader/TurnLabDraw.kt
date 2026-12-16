package dev.localdiary.app.feature.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

data class LabDrawMetrics(
    val contentLeftPx: Float,
    val contentTopPx: Float,
    val contentWidthPx: Float,
    val contentHeightPx: Float,
    val titleGapPx: Float,
    val dateGapPx: Float,
    val foldBandPx: Float,
    val paper: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val print: Color,
)

fun DrawScope.drawTurnScene(
    pages: List<LabPage>,
    state: TurnUiState,
    mode: TurnMode,
    metrics: LabDrawMetrics,
) {
    if (pages.isEmpty()) return
    clipRect(
        left = 0f,
        top = metrics.contentTopPx,
        right = size.width,
        bottom = metrics.contentTopPx + metrics.contentHeightPx,
    ) {
        drawTurnSceneContent(pages, state, mode, metrics)
    }
}

private fun DrawScope.drawTurnSceneContent(
    pages: List<LabPage>,
    state: TurnUiState,
    mode: TurnMode,
    metrics: LabDrawMetrics,
) {
    val pageIndex = state.page.coerceIn(0, pages.lastIndex)
    val current = pages[pageIndex]
    val direction = state.direction
    val progress = state.progress.coerceIn(0f, 1f)

    if (direction == null) {
        drawLabPage(current, metrics)
        return
    }

    val targetIndex = (pageIndex + direction.step).coerceIn(0, pages.lastIndex)
    val target = pages[targetIndex]
    drawLabPage(target, metrics)

    if (mode == TurnMode.FLAT) {
        val offsetX = if (direction == TurnDirection.NEXT) {
            -progress * size.width
        } else {
            progress * size.width
        }
        withTransform({ translate(left = offsetX, top = 0f) }) {
            drawLabPage(current, metrics)
        }
        return
    }

    val foldX = if (direction == TurnDirection.NEXT) {
        size.width * (1f - progress)
    } else {
        size.width * progress
    }
    val offsetX = if (direction == TurnDirection.NEXT) {
        -progress * size.width
    } else {
        progress * size.width
    }

    // The confirmed (current) page stays on its side of the fold.
    val currentLeft = if (direction == TurnDirection.NEXT) 0f else foldX
    val currentRight = if (direction == TurnDirection.NEXT) foldX else size.width
    if (currentRight > currentLeft) {
        clipRect(left = currentLeft, top = 0f, right = currentRight, bottom = size.height) {
            withTransform({ translate(left = offsetX, top = 0f) }) {
                drawLabPage(current, metrics)
            }
        }
    }

    // The paper back is the current page mirrored around the fold, with only
    // about 6% show-through; fold shadow/highlight return to zero at both ends.
    if (progress > 0.001f) {
        val backLeft = if (direction == TurnDirection.NEXT) foldX else 0f
        val backRight = if (direction == TurnDirection.NEXT) size.width else foldX
        if (backRight > backLeft) {
            clipRect(left = backLeft, top = 0f, right = backRight, bottom = size.height) {
                withTransform({
                    translate(left = 2f * foldX - offsetX, top = 0f)
                    scale(scaleX = -1f, scaleY = 1f, pivot = Offset.Zero)
                }) {
                    drawLabPage(current, metrics)
                }
                drawRect(
                    color = metrics.paper,
                    topLeft = Offset(backLeft, 0f),
                    size = Size(backRight - backLeft, size.height),
                    alpha = 0.94f,
                )

                val strength = sin(PI * progress).toFloat().coerceIn(0f, 1f)
                val band = metrics.foldBandPx.coerceAtLeast(1f)

                val shadowBrush = if (direction == TurnDirection.NEXT) {
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.16f * strength),
                            Color.Transparent,
                        ),
                        startX = foldX,
                        endX = (foldX + band).coerceAtMost(size.width),
                    )
                } else {
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.16f * strength),
                        ),
                        startX = (foldX - band).coerceAtLeast(0f),
                        endX = foldX,
                    )
                }
                drawRect(
                    brush = shadowBrush,
                    topLeft = Offset(backLeft, 0f),
                    size = Size(backRight - backLeft, size.height),
                )

                val highlightLeft = (foldX - band * 0.55f).coerceAtLeast(0f)
                val highlightRight = (foldX + band * 0.55f).coerceAtMost(size.width)
                if (highlightRight > highlightLeft) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.30f * strength),
                                Color.Transparent,
                            ),
                            startX = highlightLeft,
                            endX = highlightRight,
                        ),
                        topLeft = Offset(highlightLeft, 0f),
                        size = Size(highlightRight - highlightLeft, size.height),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawLabPage(page: LabPage, metrics: LabDrawMetrics) {
    drawRect(color = metrics.paper)

    when (page) {
        is CoverLabPage -> drawCoverPage(page, metrics)
        is TextLabPage -> drawTextPage(page, metrics)
        is ImageLabPage -> drawImagePage(page, metrics)
    }
}

private fun DrawScope.drawCoverPage(page: CoverLabPage, metrics: LabDrawMetrics) {
    val left = metrics.contentLeftPx
    val titleTop = metrics.contentTopPx + metrics.contentHeightPx * 0.20f
    val accentTop = (titleTop - 24.dp.toPx()).coerceAtLeast(metrics.contentTopPx)
    drawRect(
        color = metrics.accent,
        topLeft = Offset(left, accentTop),
        size = Size(36.dp.toPx(), 2.dp.toPx()),
    )
    drawText(
        textLayoutResult = page.titleLayout,
        topLeft = Offset(left, titleTop),
        color = metrics.ink,
    )
    val subtitleTop = titleTop + page.titleLayout.size.height + 18.dp.toPx()
    drawText(
        textLayoutResult = page.subtitleLayout,
        topLeft = Offset(left, subtitleTop),
        color = metrics.muted,
    )
    val hintTop = metrics.contentTopPx + metrics.contentHeightPx - page.hintLayout.size.height
    drawText(
        textLayoutResult = page.hintLayout,
        topLeft = Offset(left, hintTop),
        color = metrics.muted,
    )
}

private fun DrawScope.drawTextPage(page: TextLabPage, metrics: LabDrawMetrics) {
    val left = metrics.contentLeftPx
    var top = metrics.contentTopPx
    if (page.titleLayout != null) {
        drawText(
            textLayoutResult = page.titleLayout,
            topLeft = Offset(left, top),
            color = metrics.ink,
        )
        top += page.titleLayout.size.height + metrics.titleGapPx
    }
    if (page.dateLayout != null) {
        drawText(
            textLayoutResult = page.dateLayout,
            topLeft = Offset(left, top),
            color = metrics.muted,
        )
        top += page.dateLayout.size.height + metrics.dateGapPx
    }
    drawText(
        textLayoutResult = page.bodyLayout,
        topLeft = Offset(left, top),
        color = metrics.print,
    )
}

private fun DrawScope.drawImagePage(page: ImageLabPage, metrics: LabDrawMetrics) {
    val availableWidth = metrics.contentWidthPx
    val availableHeight = metrics.contentHeightPx
    val imageWidth = page.image.width.toFloat()
    val imageHeight = page.image.height.toFloat()
    if (availableWidth <= 0f || availableHeight <= 0f || imageWidth <= 0f || imageHeight <= 0f) return
    val scale = min(availableWidth / imageWidth, availableHeight / imageHeight)
    val drawWidth = (imageWidth * scale).toInt().coerceAtLeast(1)
    val drawHeight = (imageHeight * scale).toInt().coerceAtLeast(1)
    val drawLeft = metrics.contentLeftPx + (availableWidth - drawWidth) / 2f
    val drawTop = metrics.contentTopPx + (availableHeight - drawHeight) / 2f
    drawImage(
        image = page.image,
        dstOffset = IntOffset(drawLeft.toInt(), drawTop.toInt()),
        dstSize = IntSize(drawWidth, drawHeight),
        filterQuality = FilterQuality.Medium,
    )
}
