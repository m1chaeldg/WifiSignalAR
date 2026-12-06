package com.kodersoft.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ScanSessionEntity::class, SignalPointEntity::class],
    version = 1,
    exportSchema = false
)
abstract class SignalArDatabase : RoomDatabase() {
    abstract fun scanDao(): ScanDao

    companion object {
        @Volatile
        private var INSTANCE: SignalArDatabase? = null

        fun getInstance(context: Context): SignalArDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SignalArDatabase::class.java,
                    "signalar_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
