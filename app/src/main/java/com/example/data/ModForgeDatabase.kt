package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class ModTypeConverters {
    @TypeConverter
    fun fromPatchType(value: PatchType): String = value.name

    @TypeConverter
    fun toPatchType(value: String): PatchType =
        runCatching { PatchType.valueOf(value) }.getOrDefault(PatchType.EDIT_TEXT)
}

@Database(
    entities = [ModProjectEntity::class, ModPatchEntity::class, BuildRecordEntity::class],
    version = 2,
    exportSchema = false
)
@TypeConverters(ModTypeConverters::class)
abstract class ModForgeDatabase : RoomDatabase() {
    abstract fun projectDao(): ModProjectDao
    abstract fun patchDao(): ModPatchDao
    abstract fun buildRecordDao(): BuildRecordDao

    companion object {
        @Volatile
        private var INSTANCE: ModForgeDatabase? = null

        fun getInstance(context: Context): ModForgeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ModForgeDatabase::class.java,
                    "modforge_workspace.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
