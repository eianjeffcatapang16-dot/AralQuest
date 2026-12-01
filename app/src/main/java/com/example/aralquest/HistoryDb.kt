package com.example.aralquest

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Attempt(val id: Long = 0, val category: String, val difficulty: String,
                   val score: Int, val total: Int, val seconds: Int, val date: Long,
                   val answers: String) {
    val rawScore: String get() = "$score/$total"
    val percent: Int get() = if (total > 0) score * 100 / total else 0
}

class HistoryDb(context: Context) : SQLiteOpenHelper(context, "aralquest.db", null, 2) {
    private fun createAccounts(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS accounts (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL, email TEXT NOT NULL UNIQUE COLLATE NOCASE,
            password_hash TEXT NOT NULL, password_salt TEXT NOT NULL,
            recovery_hash TEXT NOT NULL, recovery_salt TEXT NOT NULL,
            algorithm TEXT NOT NULL, iterations INTEGER NOT NULL
        )""")
    }

    override fun onCreate(db: SQLiteDatabase) {
        createAccounts(db)
        db.execSQL("""CREATE TABLE attempts (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            category TEXT NOT NULL, difficulty TEXT NOT NULL, score INTEGER NOT NULL,
            total INTEGER NOT NULL, seconds INTEGER NOT NULL, date INTEGER NOT NULL,
            answers TEXT NOT NULL, user_id INTEGER
        )""")
        db.execSQL("CREATE INDEX attempts_user_date ON attempts(user_id, date)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createAccounts(db)
            db.execSQL("ALTER TABLE attempts ADD COLUMN user_id INTEGER")
            db.execSQL("CREATE INDEX IF NOT EXISTS attempts_user_date ON attempts(user_id, date)")
        }
    }

    fun save(userId: Long, attempt: Attempt): Long = writableDatabase.insertOrThrow("attempts", null, ContentValues().apply {
        put("user_id", userId)
        put("category", attempt.category)
        put("difficulty", attempt.difficulty)
        put("score", attempt.score)
        put("total", attempt.total)
        put("seconds", attempt.seconds)
        put("date", attempt.date)
        put("answers", attempt.answers)
    })

    fun all(userId: Long): List<Attempt> {
        val list = mutableListOf<Attempt>()
        readableDatabase.rawQuery("SELECT id, category, difficulty, score, total, seconds, date, answers FROM attempts WHERE user_id=? ORDER BY date DESC, id DESC",
            arrayOf(userId.toString())).use { c ->
            while (c.moveToNext()) list += Attempt(c.getLong(0), c.getString(1), c.getString(2),
                c.getInt(3), c.getInt(4), c.getInt(5), c.getLong(6), c.getString(7))
        }
        return list
    }

    fun guestCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM attempts WHERE user_id IS NULL", null).use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }

    fun importGuest(userId: Long): Int = writableDatabase.update("attempts",
        ContentValues().apply { put("user_id", userId) }, "user_id IS NULL", null)
}
