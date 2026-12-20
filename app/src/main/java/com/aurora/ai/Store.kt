package com.aurora.ai

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class Store(ctx: Context) : SQLiteOpenHelper(ctx, "aurora.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE messages(id INTEGER PRIMARY KEY AUTOINCREMENT, role TEXT, body TEXT, created_at DATETIME DEFAULT CURRENT_TIMESTAMP)")
        db.execSQL("CREATE TABLE knowledge(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, url TEXT UNIQUE, body TEXT, created_at DATETIME DEFAULT CURRENT_TIMESTAMP)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun addMessage(role: String, body: String) {
        writableDatabase.execSQL("INSERT INTO messages(role,body) VALUES(?,?)", arrayOf(role, body))
    }
    fun recentMessages(limit: Int = 10): List<Pair<String,String>> {
        val out = mutableListOf<Pair<String,String>>()
        readableDatabase.rawQuery("SELECT role,body FROM messages ORDER BY id DESC LIMIT ?", arrayOf(limit.toString())).use { c ->
            while(c.moveToNext()) out.add(c.getString(0) to c.getString(1))
        }
        return out.reversed()
    }
    fun savePage(title: String, url: String, body: String) {
        writableDatabase.execSQL("INSERT OR REPLACE INTO knowledge(title,url,body) VALUES(?,?,?)", arrayOf(title,url,body.take(24000)))
    }
    fun findKnowledge(query: String): String {
        val terms = query.split(Regex("\\s+")).filter { it.length > 3 }.take(5)
        if (terms.isEmpty()) return ""
        val where = terms.joinToString(" OR ") { "body LIKE ? OR title LIKE ?" }
        val args = terms.flatMap { listOf("%$it%","%$it%") }.toTypedArray()
        val rows = mutableListOf<String>()
        readableDatabase.rawQuery("SELECT title,url,body FROM knowledge WHERE $where ORDER BY id DESC LIMIT 4",args).use { c ->
            while(c.moveToNext()) rows.add("Source: ${c.getString(0)} (${c.getString(1)})\n${c.getString(2).take(1800)}")
        }
        return rows.joinToString("\n\n")
    }
    fun counts(): Pair<Int,Int> {
        fun count(table: String): Int {
            readableDatabase.rawQuery("SELECT COUNT(*) FROM $table",null).use { c -> c.moveToFirst(); return c.getInt(0) }
        }
        return count("messages") to count("knowledge")
    }
}
