package dev.localdiary.app.feature.reader

import androidx.annotation.DrawableRes
import dev.localdiary.app.R

data class SampleChapter(
    val title: String,
    val dateLabel: String,
    val text: String,
)

data class ReaderSample(
    val id: String,
    val chapters: List<SampleChapter>,
    @param:DrawableRes val imageRes: Int? = null,
    val imageOnly: Boolean = false,
)

private val shortChapterText = """
    天刚亮，窗外的山影还淡。炉上的水响了，雾气慢慢爬上玻璃。
    我在本子上写下今天的第一行字：愿日子像这杯热茶，缓慢而清醒。
""".trimIndent()

private val longParagraphPool = listOf(
    "清晨的渡口还浮着薄雾，竹篙一点，水面便荡开细细的银纹。🌊",
    "岸边的石阶被昨夜的雨打湿，苔痕深绿，像一封没有寄出的信。",
    "船夫说，过了前面的山坳，就能看见整片稻田和慢慢升起的太阳。🌄",
    "我把手伸进微凉的水里，指尖碰到一尾小鱼，它倏地钻进芦苇深处。🐟",
    "远处有人在唱山歌，声音顺着河风飘过来，又被桨声轻轻打散。",
    "日记不必写满，只记下此刻的风、水、鸟鸣，还有心里忽然安静的一瞬。",
    "等雾散尽，渡口又恢复成寻常模样，仿佛刚才一切都只是水面的倒影。✨",
    "同行的小满举起相机，把我们一家人的笑脸和远山一起留在了画面里。👨‍👩‍👧‍👦",
    "午后在树下读书，阳光从叶缝落下来，字里行间都是晃动的金色斑点。",
    "傍晚回程时，天边烧起一片橘红，船桨划开水面，像把暮色轻轻对折。",
)

private fun longChapters(): List<SampleChapter> {
    val chapters = mutableListOf<SampleChapter>()
    for (index in 1..16) {
        val paragraphCount = if (index == 8) 12 else 4
        val body = buildString {
            repeat(paragraphCount) { paragraph ->
                if (paragraph > 0) append("\n\n")
                append(longParagraphPool[(index + paragraph) % longParagraphPool.size])
            }
        }
        chapters += SampleChapter(
            title = "第 ${index} 程",
            dateLabel = "十二月十六日",
            text = body,
        )
    }
    return chapters
}

/** Three offline samples for the T03 turn lab: short, multi-page, image-only. */
val readerSamples: List<ReaderSample> = listOf(
    ReaderSample(
        id = "short",
        chapters = listOf(
            SampleChapter(
                title = "清晨",
                dateLabel = "十二月十六日",
                text = shortChapterText,
            ),
        ),
    ),
    ReaderSample(
        id = "long",
        chapters = longChapters(),
    ),
    ReaderSample(
        id = "image",
        chapters = emptyList(),
        imageRes = R.drawable.shanxin_art,
        imageOnly = true,
    ),
)
