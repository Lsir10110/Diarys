package dev.localdiary.app.data.files

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import android.os.Build
import dev.localdiary.app.data.db.entity.AssetEntity
import dev.localdiary.app.domain.model.ImageIssue
import dev.localdiary.app.domain.model.ImageSource
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.CRC32
import kotlin.math.sqrt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class ImageRejected(val issue: ImageIssue) : IOException()
internal data class StagedImage(val file: File, val asset: AssetEntity)

internal fun File.digest(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().buffered().use { stream ->
        val buffer = ByteArray(65536)
        while (true) {
            val n = stream.read(buffer)
            if (n == -1) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private const val MAX_INPUT = 25 * 1024 * 1024
private const val MAX_OUTPUT = 16 * 1024 * 1024
private const val MAX_PIXELS = 40_000_000L
private const val OUTPUT_PIXELS = 6_000_000
private const val LONG_SIDE = 2560

private fun supported(ok: Boolean) {
    if (!ok) throw ImageRejected(ImageIssue.UNSUPPORTED)
}

internal fun File.bounds(): BitmapFactory.Options {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(absolutePath, options)
    supported(options.outWidth > 0 && options.outHeight > 0)
    if (options.outWidth.toLong() * options.outHeight > MAX_PIXELS) {
        throw ImageRejected(ImageIssue.TOO_LARGE)
    }
    return options
}

// Older BitmapFactory versions return the first frame of animations and accept partial files.
private fun checkContainer(file: File, mime: String?) = RandomAccessFile(file, "r").use { input ->
    when (mime) {
        "image/jpeg" -> {
            input.seek(input.length() - 2)
            supported(input.readUnsignedShort() == 0xffd9)
        }
        "image/png" -> {
            input.seek(8)
            val buffer = ByteArray(16384)
            while (true) {
                val size = input.readInt()
                val type = ByteArray(4).also(input::readFully)
                val name = String(type, Charsets.US_ASCII)
                supported(size >= 0 && input.filePointer + size + 4 <= input.length())
                supported(name !in listOf("acTL", "fcTL", "fdAT"))
                val crc = CRC32().apply { update(type) }
                var left = size
                while (left > 0) {
                    val count = minOf(left, buffer.size)
                    input.readFully(buffer, 0, count)
                    crc.update(buffer, 0, count)
                    left -= count
                }
                supported(input.readInt() == crc.value.toInt())
                if (name == "IEND") {
                    supported(size == 0 && input.filePointer == input.length())
                    break
                }
            }
        }
        "image/webp" -> {
            input.seek(4)
            supported(Integer.reverseBytes(input.readInt()) + 8L == input.length())
            input.seek(12)
            while (input.filePointer < input.length()) {
                val type = input.readInt()
                val size = Integer.reverseBytes(input.readInt())
                val next = input.filePointer + size + (size and 1)
                supported(size >= 0 && next <= input.length())
                supported(type != 0x414e494d && type != 0x414e4d46) // ANIM, ANMF
                if (type == 0x56503858) supported(size >= 1 && input.read() and 2 == 0) // VP8X
                input.seek(next)
            }
        }
        else -> throw ImageRejected(ImageIssue.UNSUPPORTED)
    }
}

internal fun Bitmap.resized(scale: Double): Bitmap {
    if (scale >= 1) return this
    val result = this.scale(
        (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), true,
    )
    if (result !== this) recycle()
    return result
}

internal fun decode(file: File): Bitmap {
    val info = file.bounds()
    checkContainer(file, info.outMimeType)
    val width = info.outWidth
    val height = info.outHeight
    val scale = minOf(1.0, LONG_SIDE.toDouble() / maxOf(width, height),
        sqrt(OUTPUT_PIXELS.toDouble() / (width.toLong() * height)))
    if (Build.VERSION.SDK_INT >= 28) {
        // ImageDecoder applies the orientation, including reflections, and rejects partial images.
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, header, _ ->
            supported(!header.isAnimated)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSize(
                (header.size.width * scale).toInt().coerceAtLeast(1),
                (header.size.height * scale).toInt().coerceAtLeast(1),
            )
        }
    }
    val orientation = if (info.outMimeType == "image/jpeg") {
        ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
    } else 1
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (inSampleSize * 2 * scale <= 1.0 ||
            width.toLong() * height / inSampleSize / inSampleSize > 10_000_000
        ) inSampleSize *= 2
    }
    val decoded = BitmapFactory.decodeFile(file.absolutePath, options)
        ?: throw ImageRejected(ImageIssue.UNSUPPORTED)
    val bitmap = decoded.resized(minOf(LONG_SIDE.toDouble() / maxOf(decoded.width, decoded.height),
        sqrt(OUTPUT_PIXELS.toDouble() / (decoded.width.toLong() * decoded.height))))
    val transform = Matrix()
    when (orientation) {
        2 -> transform.setScale(-1f, 1f)
        3 -> transform.setRotate(180f)
        4 -> transform.setScale(1f, -1f)
        5, 7 -> {
            transform.setRotate(if (orientation == 5) 90f else -90f)
            transform.postScale(-1f, 1f)
        }
        6 -> transform.setRotate(90f)
        8 -> transform.setRotate(-90f)
        else -> return bitmap
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true)
        .also { if (it !== bitmap) bitmap.recycle() }
}

private fun Bitmap.hasTransparency(): Boolean {
    if (!hasAlpha()) return false
    val row = IntArray(width)
    for (y in 0 until height) {
        getPixels(row, 0, width, 0, y, width, 1)
        if (row.any { it ushr 24 != 255 }) return true
    }
    return false
}

internal suspend fun stageImage(source: ImageSource, directory: File): StagedImage {
    val input = File(directory, "source")
    val output = File(directory, "encoded")
    source.open().use { stream ->
        input.outputStream().buffered().use { sink ->
            val buffer = ByteArray(65536)
            var total = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = stream.read(buffer)
                if (count == -1) break
                total += count
                if (total > MAX_INPUT) throw ImageRejected(ImageIssue.TOO_LARGE)
                sink.write(buffer, 0, count)
            }
            supported(total > 0)
        }
    }
    var bitmap = try {
        decode(input)
    } catch (e: ImageRejected) {
        throw e
    } catch (_: IOException) {
        throw ImageRejected(ImageIssue.UNSUPPORTED)
    }
    try {
        val format = if (bitmap.hasTransparency()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        while (true) {
            currentCoroutineContext().ensureActive()
            output.outputStream().use { stream ->
                if (!bitmap.compress(format, 90, stream)) throw ImageRejected(ImageIssue.WRITE_FAILED)
                stream.flush()
                stream.fd.sync()
            }
            if (output.length() <= MAX_OUTPUT) break
            if (maxOf(bitmap.width, bitmap.height) < 512) throw ImageRejected(ImageIssue.TOO_LARGE)
            bitmap = bitmap.resized(0.8)
        }
    } finally {
        bitmap.recycle()
    }
    val verified = BitmapFactory.decodeFile(output.absolutePath) ?: throw ImageRejected(ImageIssue.WRITE_FAILED)
    val width = verified.width
    val height = verified.height
    verified.recycle()
    supported(maxOf(width, height) <= LONG_SIDE && width.toLong() * height <= OUTPUT_PIXELS)
    return StagedImage(output, AssetEntity(output.digest(), output.bounds().outMimeType, output.length(), width, height))
}
