package dev.localdiary.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import dev.localdiary.app.data.db.dao.AnchorDao
import dev.localdiary.app.data.db.dao.ArchiveDao
import dev.localdiary.app.data.db.dao.AssetDao
import dev.localdiary.app.data.db.dao.BookDao
import dev.localdiary.app.data.db.dao.DocumentDao
import dev.localdiary.app.data.db.dao.DocumentImageDao
import dev.localdiary.app.data.db.dao.DocumentTagDao
import dev.localdiary.app.data.db.entity.AnchorEntity
import dev.localdiary.app.data.db.entity.AssetEntity
import dev.localdiary.app.data.db.entity.BookEntity
import dev.localdiary.app.data.db.entity.DocumentEntity
import dev.localdiary.app.data.db.entity.DocumentImageEntity
import dev.localdiary.app.data.db.entity.DocumentTagEntity

@Database(
    entities = [
        BookEntity::class,
        DocumentEntity::class,
        DocumentTagEntity::class,
        AssetEntity::class,
        DocumentImageEntity::class,
        AnchorEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class DiaryDb : RoomDatabase() {
    abstract fun archiveDao(): ArchiveDao

    abstract fun bookDao(): BookDao

    abstract fun documentDao(): DocumentDao

    abstract fun documentTagDao(): DocumentTagDao

    abstract fun assetDao(): AssetDao

    abstract fun documentImageDao(): DocumentImageDao

    abstract fun anchorDao(): AnchorDao

    companion object {
        const val NAME = "diary.db"
    }
}
