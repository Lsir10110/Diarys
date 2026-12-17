package dev.localdiary.app.feature.book

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.localdiary.app.R
import dev.localdiary.app.domain.BookRules
import dev.localdiary.app.ui.theme.Ink
import dev.localdiary.app.ui.theme.InkRadius
import dev.localdiary.app.ui.theme.InkType

/** A cloth book cover shared by the shelf, book detail and picker. */
@Composable
fun bookCoverColor(cover: String): Color = when (cover) {
    BookRules.COVER_CLOTH_GREEN -> Color(0xFF3F5F50)
    BookRules.COVER_CLOTH_RED -> Color(0xFF91402D)
    else -> Ink.colors.book
}

@Composable
fun BookCover(
    title: String,
    cover: String,
    modifier: Modifier = Modifier,
) {
    val cloth = bookCoverColor(cover)
    val print = Ink.colors.onPrimary
    Box(
        modifier
            .clip(RoundedCornerShape(InkRadius.base))
            .background(cloth),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val spine = size.width * 0.055f
            drawRect(Color.Black.copy(alpha = 0.16f), size = Size(spine, size.height))
            drawRect(
                Color.White.copy(alpha = 0.10f),
                topLeft = Offset(spine, 0f),
                size = Size(1.dp.toPx(), size.height),
            )
            val step = 9.dp.toPx()
            var y = step
            while (y < size.height) {
                drawLine(
                    Color.White.copy(alpha = 0.045f),
                    Offset(spine, y),
                    Offset(size.width, y),
                    1.dp.toPx(),
                )
                y += step
            }
            drawRect(
                Color.White.copy(alpha = 0.10f),
                topLeft = Offset(spine + 6.dp.toPx(), 10.dp.toPx()),
                size = Size(size.width - spine - 12.dp.toPx(), 1.dp.toPx()),
            )
        }
        Column(
            Modifier.fillMaxSize().padding(start = 13.dp, end = 9.dp, top = 12.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.book_cover_mark),
                style = InkType.tiny.copy(letterSpacing = 2.sp),
                color = print.copy(alpha = 0.82f),
            )
            Text(
                text = title.trim().ifEmpty { stringResource(R.string.book_untitled) },
                style = InkType.sectionHeading,
                color = print,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
