package com.rex.rexy.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject

internal fun openMigratedDatabase(app: Context, name: String): RexyDatabase =
    Room.databaseBuilder(app, RexyDatabase::class.java, name).addMigrations(
        RexyDatabase.MIGRATION_8_9, RexyDatabase.MIGRATION_9_10, RexyDatabase.MIGRATION_10_11,
        RexyDatabase.MIGRATION_11_12, RexyDatabase.MIGRATION_12_13, RexyDatabase.MIGRATION_13_14,
        RexyDatabase.MIGRATION_14_15, RexyDatabase.MIGRATION_15_16, RexyDatabase.MIGRATION_16_17,
        RexyDatabase.MIGRATION_17_18
    ).build()

internal fun createPreviousDatabase(app: Context, name: String, version: Int, seed: (SQLiteDatabase) -> Unit) {
    val old = InstrumentationRegistry.getInstrumentation().context.assets
        .open("com.rex.rexy.data.local.RexyDatabase/$version.json")
        .bufferedReader().use { JSONObject(it.readText()).getJSONObject("database") }
    val path = app.getDatabasePath(name)
    path.parentFile?.mkdirs()
    SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
        val entities = old.getJSONArray("entities")
        for (index in 0 until entities.length()) {
            val entity = entities.getJSONObject(index)
            val table = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices") ?: continue
            for (i in 0 until indices.length()) {
                db.execSQL(indices.getJSONObject(i).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val setup = old.getJSONArray("setupQueries")
        for (index in 0 until setup.length()) db.execSQL(setup.getString(index))
        db.version = version
        seed(db)
    }
}
