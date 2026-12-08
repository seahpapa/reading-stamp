package com.syntaxerror.readingstamp.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        ChildEntity::class,
        BookEntity::class,
        SessionEntity::class,
        RecordingEntity::class,
        PhotoEntity::class,
        ReviewEntity::class
    ],
    version = DatabaseMigrations.VERSION_V3,
    exportSchema = true
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun readingDao(): ReadingDao

    companion object {
        private const val DB_NAME = "readingstamp.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME
                )
                    // v1.0~1.2 기록을 보존하며 올린다. fallbackToDestructiveMigration은 쓰지 않는다.
                    .addMigrations(*DatabaseMigrations.ALL)
                    .build()
                    .also { instance = it }
            }
    }
}
