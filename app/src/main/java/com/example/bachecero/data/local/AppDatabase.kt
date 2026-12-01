package com.example.bachecero.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [BacheEntity::class, BacheEventoEntity::class], version = 3, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun bacheDao(): BacheDao
    abstract fun eventoDao(): EventoDao

    companion object {
        private val MIGRACION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE baches ADD COLUMN eliminacionPendiente INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRACION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `bache_eventos` (`id` INTEGER NOT NULL, " +
                        "`bacheId` TEXT NOT NULL, `estatus` TEXT NOT NULL, `nota` TEXT, `autor` TEXT, " +
                        "`creadoEn` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bache_eventos_bacheId` ON `bache_eventos` (`bacheId`)")
            }
        }

        fun crear(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "bachecero.db")
                .addMigrations(MIGRACION_1_2, MIGRACION_2_3)
                .build()
    }
}
