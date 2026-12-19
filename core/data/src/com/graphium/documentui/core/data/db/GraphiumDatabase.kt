package com.graphium.documentui.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        IndexedFileEntity::class,
        FavoriteEntity::class,
        RecentSearchEntity::class,
        TrashEntity::class,
        VaultEntity::class,
        PdfAnnotationEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class GraphiumDatabase : RoomDatabase() {
    abstract fun indexedFileDao(): IndexedFileDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun recentSearchDao(): RecentSearchDao
    abstract fun trashDao(): TrashDao
    abstract fun vaultDao(): VaultDao
    abstract fun pdfAnnotationDao(): PdfAnnotationDao

    companion object {
        @Volatile
        private var instance: GraphiumDatabase? = null

        fun getInstance(context: Context): GraphiumDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    GraphiumDatabase::class.java,
                    "graphium_documentui.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
    }
}
