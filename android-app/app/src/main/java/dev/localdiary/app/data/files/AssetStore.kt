package dev.localdiary.app.data.files

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.room.withTransaction
import dev.localdiary.app.core.WriteGate
import dev.localdiary.app.data.db.entity.AssetEntity
import dev.localdiary.app.data.db.DiaryDb
import dev.localdiary.app.domain.DraftRules
import dev.localdiary.app.domain.model.ImageIssue
import dev.localdiary.app.domain.model.ImageSource
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/** One process-wide store. Import and staging cleanup take stagingLock before the write gate. */
class AssetStore(
    privateDir: File,
    cacheDir: File,
) {
    private val digestPrefix = Regex("[0-9a-f]{2}")
    private val cacheName = Regex("[0-9]+[.]png")
    private val jobName = Regex("image-[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
    private val assets = File(privateDir, "assets")
    private val staging = File(privateDir, "staging")
    private val thumbnails = File(cacheDir, "thumb")
    private val stagingLock = Mutex()
    private val decodeLock = Mutex()

    internal fun original(hash: String): File {
        require(DraftRules.digest.matches(hash))
        return File(File(assets, hash.take(2)), hash)
    }

    internal suspend fun <T> stage(source: ImageSource, consume: suspend (StagedImage) -> T): T =
        withContext(Dispatchers.IO) {
            stagingLock.withLock {
                val job = File(staging, "image-" + UUID.randomUUID())
                if (!job.mkdirs()) throw ImageRejected(ImageIssue.WRITE_FAILED)
                try {
                    val image = try {
                        stageImage(source, job)
                    } catch (_: OutOfMemoryError) {
                        throw ImageRejected(ImageIssue.TOO_LARGE)
                    }
                    consume(image)
                } finally {
                    clearJob(job)
                }
            }
        }

    private fun clearJob(job: File) {
        if (Files.isSymbolicLink(job.toPath())) return
        File(job, "source").delete()
        File(job, "encoded").delete()
        job.delete()
    }

    /** Caller holds WriteGate throughout promotion and the following Room transaction. */
    internal fun promote(image: StagedImage) {
        val target = original(image.asset.sha256)
        if (target.exists()) {
            if (target.length() != image.asset.bytes || target.digest() != image.asset.sha256) {
                throw ImageRejected(ImageIssue.WRITE_FAILED)
            }
        } else {
            target.parentFile!!.mkdirs()
            Files.move(image.file.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        }
    }

    /** Caller holds WriteGate. Reuses an identical existing file; returns a newly moved target for rollback. */
    internal fun promoteRestore(source: File, asset: AssetEntity): File? {
        val target = original(asset.sha256)
        if (!source.isFile || source.length() != asset.bytes || source.digest() != asset.sha256) {
            throw ImageRejected(ImageIssue.WRITE_FAILED)
        }
        if (target.exists()) {
            if (target.length() != asset.bytes || target.digest() != asset.sha256) {
                throw ImageRejected(ImageIssue.WRITE_FAILED)
            }
            return null
        }
        target.parentFile!!.mkdirs()
        Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        return target
    }
    /** Thumbnails are replaceable. A cache hit must never hide a missing original. */
    suspend fun load(hash: String, edge: Int, thumbnail: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        decodeLock.withLock {
            try {
                val source = original(hash)
                if (!source.isFile || source.length() == 0L) return@withLock null
                val limit = edge.coerceIn(1, if (thumbnail) 384 else 2560)
                val cache = File(File(thumbnails, hash), "$limit.png")
                if (thumbnail && cache.isFile) {
                    BitmapFactory.decodeFile(cache.absolutePath)?.let { return@withLock it }
                }
                val bounds = source.bounds()
                val longest = maxOf(bounds.outWidth, bounds.outHeight)
                val options = BitmapFactory.Options().apply {
                    inSampleSize = 1
                    while (longest / (inSampleSize * 2) >= limit) inSampleSize *= 2
                }
                val decoded = BitmapFactory.decodeFile(source.absolutePath, options) ?: return@withLock null
                val result = decoded.resized(limit.toDouble() / maxOf(decoded.width, decoded.height))
                if (thumbnail) {
                    try {
                        cache.parentFile!!.mkdirs()
                        cache.outputStream().use { result.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    } catch (_: IOException) {
                        cache.delete()
                    }
                }
                result
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }

    // Recheck all kinds, including deleted entries, before removing a file. Never unlink on DB error.
    internal suspend fun reclaimLocked(db: DiaryDb, hashes: Collection<String>) {
        val candidates = hashes.filter(DraftRules.digest::matches)
        if (candidates.isEmpty()) return
        val unused = db.withTransaction {
            val unreferenced = candidates - db.assetDao().referenced(candidates).toSet()
            if (unreferenced.isNotEmpty()) db.assetDao().deleteUnused(unreferenced)
            unreferenced
        }
        if (unused.isEmpty()) return
        withContext(Dispatchers.IO) {
            decodeLock.withLock {
                unused.forEach { hash ->
                    val file = original(hash)
                    if (!Files.isSymbolicLink(file.parentFile!!.toPath())) file.delete()
                    val dir = File(thumbnails, hash)
                    if (!Files.isSymbolicLink(dir.toPath())) {
                        dir.listFiles()?.filter { it.name.matches(cacheName) }?.forEach { it.delete() }
                        dir.delete()
                    }
                }
            }
        }
    }

    suspend fun recover(db: DiaryDb, gate: WriteGate) = withContext(Dispatchers.IO) {
        val orphans = gate.withLock { db.assetDao().orphanAssets() }
        stagingLock.withLock {
            staging.listFiles()?.filter {
                it.name.matches(jobName)
            }?.forEach(::clearJob)
        }
        suspend fun reclaim(hashes: List<String>) {
            for (batch in hashes.chunked(50)) {
                gate.withLock { reclaimLocked(db, batch) }
                yield()
            }
        }
        reclaim(orphans)
        for (dir in assets.listFiles().orEmpty()) {
            if (!dir.name.matches(digestPrefix) || Files.isSymbolicLink(dir.toPath())) continue
            reclaim(dir.listFiles().orEmpty().filter {
                it.isFile && it.name.startsWith(dir.name) && DraftRules.digest.matches(it.name)
            }.map { it.name })
        }
        reclaim(thumbnails.list().orEmpty().filter { DraftRules.digest.matches(it) })
    }
}
