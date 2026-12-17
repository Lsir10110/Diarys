package dev.localdiary.app.feature.reader

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.localdiary.app.domain.model.ReadingChapter
import dev.localdiary.app.ui.theme.DiaryColors
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Geometry of the paper sheet and its text area, in the reader canvas' pixel
 * coordinates. Kept separate from the composable so the same frame code can be
 * driven by the lab and the reader.
 */
internal data class ReaderPageGeometry(
    val pageLeft: Float,
    val pageTop: Float,
    val pageWidth: Float,
    val pageHeight: Float,
    val contentLeft: Float,
    val contentTop: Float,
    val contentRight: Float,
    val contentBottom: Float,
    val cornerRadius: Float,
)

internal sealed interface TurnPageVisual {
    data class Chapter(
        val chapter: ReadingChapter,
        val layout: ReaderChapterLayout,
        val pageIndex: Int,
    ) : TurnPageVisual

    data class Cover(
        val titleLayout: TextLayoutResult,
        val clothColor: Color,
        val coverWidthPx: Float,
        val coverHeightPx: Float,
    ) : TurnPageVisual

    data class End(
        val titleLayout: TextLayoutResult,
        val bookTitleLayout: TextLayoutResult?,
        val captionLayout: TextLayoutResult,
    ) : TurnPageVisual

    data object Blank : TurnPageVisual
}

internal data class ReaderImageKey(
    val chapterId: String,
    val imageIndex: Int,
)

internal data class ReaderPageDrawSpec(
    val geometry: ReaderPageGeometry,
    val colors: DiaryColors,
    val placeholderTitle: TextLayoutResult,
    val placeholderHint: TextLayoutResult,
    val hintGapPx: Float,
    val grainBrush: ShaderBrush?,
)

/**
 * Draws the reader's current page and the in-flight turn. When [direction] is
 * null only [current] is drawn. Otherwise the target page is laid down first
 * and the current page is moved over it:
 *
 *  - [TurnMode.FLAT]: the current page slides sideways across the page area.
 *  - [TurnMode.FOLD]: the current page is clipped at the fold line, its back
 *    is drawn mirrored on the other side of the fold with a paper veil, and
 *    the crease gets a soft shadow plus a narrow highlight band.
 */
internal fun DrawScope.drawReaderTurnScene(
    current: TurnPageVisual?,
    target: TurnPageVisual?,
    direction: TurnDirection?,
    progress: Float,
    mode: TurnMode,
    images: Map<ReaderImageKey, ImageBitmap?>,
    spec: ReaderPageDrawSpec,
) {
    val g = spec.geometry
    if (direction == null) {
        if (current != null) drawReaderPage(current, images, spec)
        return
    }
    val p = progress.coerceIn(0f, 1f)
    drawReaderPage(target ?: TurnPageVisual.Blank, images, spec)
    val shiftX = when (direction) {
        TurnDirection.NEXT -> -p * g.pageWidth
        TurnDirection.PREVIOUS -> p * g.pageWidth
    }
    val pageRight = g.pageLeft + g.pageWidth
    val pageBottom = g.pageTop + g.pageHeight
    when (mode) {
        TurnMode.FLAT -> {
            clipRect(g.pageLeft, g.pageTop, pageRight, pageBottom) {
                translate(left = shiftX) {
                    drawReaderPage(current ?: TurnPageVisual.Blank, images, spec)
                }
            }
        }
        TurnMode.FOLD -> {
            val foldX = when (direction) {
                TurnDirection.NEXT -> pageRight - p * g.pageWidth
                TurnDirection.PREVIOUS -> g.pageLeft + p * g.pageWidth
            }
            val frontLeft: Float
            val frontRight: Float
            val backLeft: Float
            val backRight: Float
            when (direction) {
                TurnDirection.NEXT -> {
                    frontLeft = g.pageLeft
                    frontRight = foldX
                    backLeft = foldX
                    backRight = pageRight
                }
                TurnDirection.PREVIOUS -> {
                    frontLeft = foldX
                    frontRight = pageRight
                    backLeft = g.pageLeft
                    backRight = foldX
                }
            }
            if (frontRight - frontLeft > 0.5f) {
                clipRect(frontLeft, g.pageTop, frontRight, pageBottom) {
                    translate(left = shiftX) {
                        drawReaderPage(current ?: TurnPageVisual.Blank, images, spec)
                    }
                }
            }
            if (backRight - backLeft > 0.5f) {
                clipRect(backLeft, g.pageTop, backRight, pageBottom) {
                    translate(left = 2f * foldX - shiftX) {
                        scale(scaleX = -1f, scaleY = 1f, pivot = Offset.Zero) {
                            drawReaderPage(current ?: TurnPageVisual.Blank, images, spec)
                        }
                    }
                    // The paper's back shows only a faint trace of the ink on its face.
                    drawRect(
                        color = spec.colors.paper.copy(alpha = 0.94f),
                        topLeft = Offset(backLeft, g.pageTop),
                        size = Size(backRight - backLeft, g.pageHeight),
                    )
                }
            }
            val strength = sin(PI * p).toFloat()
            if (strength > 0.01f) {
                val band = (12f + 16f * strength) * density
                clipRect(g.pageLeft, g.pageTop, pageRight, pageBottom) {
                    // Soft shading around the crease.
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.14f * strength),
                                Color.Transparent,
                            ),
                            startX = foldX - band,
                            endX = foldX + band,
                        ),
                        topLeft = Offset(foldX - band, g.pageTop),
                        size = Size(band * 2f, g.pageHeight),
                    )
                    // A few narrow gradient strips fake the rounded crease.
                    for (i in 0 until 8) {
                        val t = i / 7f
                        val lineX = foldX + (t - 0.5f) * band * 0.6f
                        drawLine(
                            color = Color.Black.copy(alpha = 0.03f * strength),
                            start = Offset(lineX, g.pageTop),
                            end = Offset(lineX, pageBottom),
                            strokeWidth = 1f,
                        )
                    }
                    // Light catching the ridge of the folded paper.
                    val highlightHalf = band * 0.55f
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.30f * strength),
                                Color.Transparent,
                            ),
                            startX = foldX - highlightHalf,
                            endX = foldX + highlightHalf,
                        ),
                        topLeft = Offset(foldX - highlightHalf, g.pageTop),
                        size = Size(highlightHalf * 2f, g.pageHeight),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawReaderPage(
    visual: TurnPageVisual,
    images: Map<ReaderImageKey, ImageBitmap?>,
    spec: ReaderPageDrawSpec,
) {
    drawPaper(spec)
    when (visual) {
        is TurnPageVisual.Chapter -> drawChapterPage(visual, images, spec)
        is TurnPageVisual.Cover -> drawCoverTarget(visual, spec)
        is TurnPageVisual.End -> drawEndTarget(visual, spec)
        TurnPageVisual.Blank -> Unit
    }
}

/** Draws the paper sheet, its grain, and the hints of the stack behind it. */
internal fun DrawScope.drawPaper(spec: ReaderPageDrawSpec) {
    val g = spec.geometry
    val colors = spec.colors
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.10f),
        topLeft = Offset(g.pageLeft + 1f, g.pageTop + 2f),
        size = Size(g.pageWidth, g.pageHeight),
        cornerRadius = CornerRadius(g.cornerRadius, g.cornerRadius),
    )
    drawRoundRect(
        color = colors.paper,
        topLeft = Offset(g.pageLeft, g.pageTop),
        size = Size(g.pageWidth, g.pageHeight),
        cornerRadius = CornerRadius(g.cornerRadius, g.cornerRadius),
    )
    val grain = spec.grainBrush
    if (grain != null) {
        clipRect(g.pageLeft, g.pageTop, g.pageLeft + g.pageWidth, g.pageTop + g.pageHeight) {
            drawRect(
                brush = grain,
                topLeft = Offset(g.pageLeft, g.pageTop),
                size = Size(g.pageWidth, g.pageHeight),
                alpha = 0.05f,
            )
        }
    }
    // Stack of pages under the sheet: a hairline on the right edge and the spine on the left.
    drawLine(
        color = colors.edge,
        start = Offset(g.pageLeft + g.pageWidth - 1f, g.pageTop + 2f),
        end = Offset(g.pageLeft + g.pageWidth - 1f, g.pageTop + g.pageHeight - 2f),
        strokeWidth = 1f,
    )
    drawLine(
        color = colors.muted.copy(alpha = 0.18f),
        start = Offset(g.pageLeft, g.pageTop + g.cornerRadius),
        end = Offset(g.pageLeft, g.pageTop + g.pageHeight - g.cornerRadius),
        strokeWidth = 1f,
    )
}

private fun DrawScope.drawChapterPage(
    visual: TurnPageVisual.Chapter,
    images: Map<ReaderImageKey, ImageBitmap?>,
    spec: ReaderPageDrawSpec,
) {
    val page = visual.layout.pages.getOrNull(visual.pageIndex) ?: return
    val g = spec.geometry
    val colors = spec.colors
    when (page.kind) {
        ReaderPageKind.IMAGE -> {
            val index = page.imageIndex ?: return
            val contentW = (g.contentRight - g.contentLeft).coerceAtLeast(1f)
            val caption = visual.layout.captions.getOrNull(index)
            val contentH = (g.contentBottom - g.contentTop - (caption?.size?.height ?: 0)).coerceAtLeast(1f)
            if (caption != null) {
                drawText(caption, topLeft = Offset(g.contentLeft + (contentW - caption.size.width) / 2f,
                    g.contentTop + contentH))
            }
            val panelLeft = g.contentLeft + contentW * 0.08f
            val panelTop = g.contentTop + contentH * 0.2f
            val panelWidth = contentW * 0.84f
            val panelHeight = contentH * 0.6f
            val key = ReaderImageKey(visual.chapter.id, index)
            val bitmap = images[key]
            if (bitmap != null) {
                val scale = minOf(contentW / bitmap.width, contentH / bitmap.height)
                val dstW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
                val dstH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
                val left = g.contentLeft + (contentW - dstW) / 2f
                val top = g.contentTop + (contentH - dstH) / 2f
                drawImage(
                    image = bitmap,
                    dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                    dstSize = IntSize(dstW, dstH),
                )
            } else {
                drawRoundRect(
                    color = colors.panel,
                    topLeft = Offset(panelLeft, panelTop),
                    size = Size(panelWidth, panelHeight),
                    cornerRadius = CornerRadius(g.cornerRadius, g.cornerRadius),
                )
                if (images.containsKey(key)) {
                    val centerY = panelTop + panelHeight / 2f
                    val titleX = panelLeft + (panelWidth - spec.placeholderTitle.size.width) / 2f
                    drawText(
                        spec.placeholderTitle,
                        topLeft = Offset(titleX, centerY - spec.placeholderTitle.size.height),
                    )
                    val hintX = panelLeft + (panelWidth - spec.placeholderHint.size.width) / 2f
                    drawText(
                        spec.placeholderHint,
                        topLeft = Offset(hintX, centerY + spec.hintGapPx),
                    )
                }
            }
        }
        ReaderPageKind.TITLE, ReaderPageKind.TEXT -> {
            val layout = visual.layout
            if (page.kind == ReaderPageKind.TITLE) {
                drawText(layout.dateLayout, topLeft = Offset(g.contentLeft, g.contentTop))
                drawText(
                    layout.titleLayout,
                    topLeft = Offset(
                        g.contentLeft,
                        g.contentTop + layout.dateLayout.size.height + layout.dateTitleGapPx,
                    ),
                )
            }
            var y = if (page.kind == ReaderPageKind.TITLE) {
                g.contentTop + layout.titleBlockHeightPx
            } else {
                g.contentTop
            }
            clipRect(g.contentLeft, g.contentTop, g.contentRight, g.contentBottom) {
                for (slice in page.slices) {
                    val line = layout.lines[slice.logicalLine]
                    val textLayout = line.layout
                    if (textLayout != null) {
                        drawText(
                            textLayout,
                            topLeft = Offset(
                                g.contentLeft,
                                y - textLayout.getLineTop(slice.startVisualLine),
                            ),
                        )
                    }
                    y += (slice.startVisualLine until (slice.startVisualLine + slice.lineCount))
                        .sumOf { line.heights[it] }.toFloat()
                }
            }
        }
    }
}

private fun DrawScope.drawCoverTarget(visual: TurnPageVisual.Cover, spec: ReaderPageDrawSpec) {
    val g = spec.geometry
    val contentW = (g.contentRight - g.contentLeft).coerceAtLeast(1f)
    val contentH = (g.contentBottom - g.contentTop).coerceAtLeast(1f)
    val left = g.contentLeft + (contentW - visual.coverWidthPx) / 2f
    val top = g.contentTop + (contentH - visual.coverHeightPx) / 2f
    drawRoundRect(
        color = Color.Black.copy(alpha = 0.14f),
        topLeft = Offset(left + 2f, top + 3f),
        size = Size(visual.coverWidthPx, visual.coverHeightPx),
        cornerRadius = CornerRadius(2f, 2f),
    )
    drawRoundRect(
        color = visual.clothColor,
        topLeft = Offset(left, top),
        size = Size(visual.coverWidthPx, visual.coverHeightPx),
        cornerRadius = CornerRadius(2f, 2f),
    )
    // Cloth weave: faint horizontal bands and the darker spine.
    val bandStep = visual.coverHeightPx / 9f
    for (i in 1..8) {
        val y = top + bandStep * i
        drawLine(
            color = Color.White.copy(alpha = 0.06f),
            start = Offset(left + 2f, y),
            end = Offset(left + visual.coverWidthPx - 2f, y),
            strokeWidth = 1f,
        )
    }
    drawLine(
        color = Color.Black.copy(alpha = 0.25f),
        start = Offset(left + visual.coverWidthPx * 0.09f, top + 1f),
        end = Offset(left + visual.coverWidthPx * 0.09f, top + visual.coverHeightPx - 1f),
        strokeWidth = 1f,
    )
    val titleX = left + (visual.coverWidthPx - visual.titleLayout.size.width) / 2f
    val titleY = top + visual.coverHeightPx * 0.18f
    drawText(visual.titleLayout, topLeft = Offset(titleX, titleY))
}

private fun DrawScope.drawEndTarget(visual: TurnPageVisual.End, spec: ReaderPageDrawSpec) {
    val g = spec.geometry
    val contentW = (g.contentRight - g.contentLeft).coerceAtLeast(1f)
    val contentH = (g.contentBottom - g.contentTop).coerceAtLeast(1f)
    val gap = 10f * density
    val total = visual.titleLayout.size.height +
        (visual.bookTitleLayout?.let { it.size.height + gap } ?: 0f) +
        gap + visual.captionLayout.size.height
    var y = g.contentTop + (contentH - total) / 2f
    drawText(
        visual.titleLayout,
        topLeft = Offset(g.contentLeft + (contentW - visual.titleLayout.size.width) / 2f, y),
    )
    y += visual.titleLayout.size.height
    val bookTitle = visual.bookTitleLayout
    if (bookTitle != null) {
        y += gap
        drawText(
            bookTitle,
            topLeft = Offset(g.contentLeft + (contentW - bookTitle.size.width) / 2f, y),
        )
        y += bookTitle.size.height
    }
    y += gap
    drawText(
        visual.captionLayout,
        topLeft = Offset(g.contentLeft + (contentW - visual.captionLayout.size.width) / 2f, y),
    )
}
