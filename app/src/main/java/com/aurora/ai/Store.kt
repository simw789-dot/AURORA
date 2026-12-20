package com.aurora.ai

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Conversation(val id: Long, val title: String, val updatedAt: String)

class Store(ctx: Context) : SQLiteOpenHelper(ctx, "aurora.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE conversations(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL DEFAULT 'محادثة جديدة', created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP)")
        db.execSQL("INSERT INTO conversations(id,title) VALUES(1,'محادثة جديدة')")
        db.execSQL("CREATE TABLE messages(id INTEGER PRIMARY KEY AUTOINCREMENT, conversation_id INTEGER NOT NULL DEFAULT 1, role TEXT NOT NULL, body TEXT NOT NULL, created_at DATETIME DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(conversation_id) REFERENCES conversations(id) ON DELETE CASCADE)")
        db.execSQL("CREATE INDEX idx_messages_conversation ON messages(conversation_id,id)")
        db.execSQL("CREATE TABLE knowledge(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, url TEXT UNIQUE, body TEXT, created_at DATETIME DEFAULT CURRENT_TIMESTAMP)")
        db.execSQL("CREATE TABLE research_queue(query TEXT PRIMARY KEY, queued_at DATETIME DEFAULT CURRENT_TIMESTAMP, attempts INTEGER NOT NULL DEFAULT 0, processed INTEGER NOT NULL DEFAULT 0)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS conversations(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL DEFAULT 'محادثة جديدة', created_at DATETIME DEFAULT CURRENT_TIMESTAMP, updated_at DATETIME DEFAULT CURRENT_TIMESTAMP)")
            db.execSQL("INSERT OR IGNORE INTO conversations(id,title) VALUES(1,'المحادثات السابقة')")
            db.execSQL("ALTER TABLE messages ADD COLUMN conversation_id INTEGER NOT NULL DEFAULT 1")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_messages_conversation ON messages(conversation_id,id)")
        }
        if (oldVersion < 3) {
            db.execSQL("CREATE TABLE IF NOT EXISTS research_queue(query TEXT PRIMARY KEY, queued_at DATETIME DEFAULT CURRENT_TIMESTAMP, attempts INTEGER NOT NULL DEFAULT 0, processed INTEGER NOT NULL DEFAULT 0)")
        }
    }

    fun ensureConversation(): Long {
        readableDatabase.rawQuery("SELECT id FROM conversations ORDER BY updated_at DESC,id DESC LIMIT 1", null).use {
            if (it.moveToFirst()) return it.getLong(0)
        }
        val values = ContentValues().apply { put("title", "محادثة جديدة") }
        return writableDatabase.insert("conversations", null, values)
    }

    fun createConversation(): Long {
        val values = ContentValues().apply { put("title", "محادثة جديدة") }
        return writableDatabase.insert("conversations", null, values)
    }

    fun conversations(limit: Int = 100): List<Conversation> {
        val out = mutableListOf<Conversation>()
        readableDatabase.rawQuery(
            "SELECT id,title,updated_at FROM conversations ORDER BY updated_at DESC,id DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) out.add(Conversation(c.getLong(0), c.getString(1), c.getString(2) ?: ""))
        }
        return out
    }

    fun renameConversation(id: Long, title: String) {
        val clean = title.trim().take(60).ifBlank { "محادثة جديدة" }
        writableDatabase.execSQL("UPDATE conversations SET title=?,updated_at=CURRENT_TIMESTAMP WHERE id=?", arrayOf(clean, id))
    }

    fun updateConversationTitleIfDefault(id: Long, firstMessage: String) {
        val title = firstMessage.trim().replace(Regex("\\s+"), " ").take(42)
        if (title.isBlank()) return
        writableDatabase.execSQL(
            "UPDATE conversations SET title=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND title IN ('محادثة جديدة','المحادثات السابقة')",
            arrayOf(title, id)
        )
    }

    fun deleteConversation(id: Long) {
        writableDatabase.delete("messages", "conversation_id=?", arrayOf(id.toString()))
        writableDatabase.delete("conversations", "id=?", arrayOf(id.toString()))
    }

    fun addMessage(role: String, body: String, conversationId: Long = 1L) {
        writableDatabase.execSQL(
            "INSERT INTO messages(conversation_id,role,body) VALUES(?,?,?)",
            arrayOf(conversationId, role, body)
        )
        writableDatabase.execSQL("UPDATE conversations SET updated_at=CURRENT_TIMESTAMP WHERE id=?", arrayOf(conversationId))
    }

    fun recentMessages(limit: Int = 10, conversationId: Long = 1L): List<Pair<String,String>> {
        val out = mutableListOf<Pair<String,String>>()
        readableDatabase.rawQuery(
            "SELECT role,body FROM messages WHERE conversation_id=? ORDER BY id DESC LIMIT ?",
            arrayOf(conversationId.toString(), limit.toString())
        ).use { c ->
            while(c.moveToNext()) out.add(c.getString(0) to c.getString(1))
        }
        return out.reversed()
    }

    fun savePage(title: String, url: String, body: String) {
        writableDatabase.execSQL(
            "INSERT OR REPLACE INTO knowledge(title,url,body) VALUES(?,?,?)",
            arrayOf(title,url,body.take(24000))
        )
    }

    fun findKnowledge(query: String): String {
        val terms = query.split(Regex("\\s+")).filter { it.length > 3 }.take(5)
        if (terms.isEmpty()) return ""
        val where = terms.joinToString(" OR ") { "body LIKE ? OR title LIKE ?" }
        val args = terms.flatMap { listOf("%$it%","%$it%") }.toTypedArray()
        val rows = mutableListOf<String>()
        readableDatabase.rawQuery(
            "SELECT title,url,body FROM knowledge WHERE $where ORDER BY id DESC LIMIT 4", args
        ).use { c ->
            while(c.moveToNext()) rows.add("Source: ${c.getString(0)} (${c.getString(1)})\n${c.getString(2).take(1800)}")
        }
        return rows.joinToString("\n\n")
    }

    fun queueResearch(query: String) {
        val clean = query.trim().take(300)
        if (clean.isNotBlank()) writableDatabase.execSQL(
            "INSERT OR IGNORE INTO research_queue(query) VALUES(?)", arrayOf(clean)
        )
    }

    fun pendingResearch(limit: Int = 3): List<String> {
        val out = mutableListOf<String>()
        readableDatabase.rawQuery(
            "SELECT query FROM research_queue WHERE processed=0 AND attempts<3 ORDER BY queued_at LIMIT ?",
            arrayOf(limit.toString())
        ).use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        return out
    }

    fun markResearch(query: String, success: Boolean) {
        if (success) writableDatabase.execSQL(
            "UPDATE research_queue SET processed=1 WHERE query=?", arrayOf(query)
        ) else writableDatabase.execSQL(
            "UPDATE research_queue SET attempts=attempts+1 WHERE query=?", arrayOf(query)
        )
    }

    fun counts(): Pair<Int,Int> {
        fun count(table: String): Int {
            readableDatabase.rawQuery("SELECT COUNT(*) FROM $table",null).use { c -> c.moveToFirst(); return c.getInt(0) }
        }
        return count("messages") to count("knowledge")
    }
}
