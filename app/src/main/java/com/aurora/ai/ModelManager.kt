package com.aurora.ai

import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import java.io.File
import java.security.MessageDigest

/** Downloads, validates and exposes the local GGUF model used by the JNI inference runtime. */
class ModelManager(private val context: Context) {
    companion object {
        const val MODEL_FILE = "Qwen3-0.6B-Q3_K_M.gguf"
        const val MODEL_URL = "https://huggingface.co/tensorblock/Qwen_Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q3_K_M.gguf"
        const val EXPECTED_SHA256 = "a87626e7acd86ff57db4fb48f6cbbbfd130c33f1a8093301c3f8b331162487d9"
        private const val PREFS = "aurora_model"
        private const val KEY_DOWNLOAD = "download_id"
    }

    private val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    fun modelFile(): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, MODEL_FILE)
    }

    fun startDownload(): Long {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val oldIds = mutableListOf<Pair<Long, Int>>()
        manager.query(DownloadManager.Query()).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            val titleCol = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
            val statusCol = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            while (cursor.moveToNext()) {
                if (cursor.getString(titleCol) == "AURORA: تنزيل العقل المحلي") {
                    oldIds.add(cursor.getLong(idCol) to cursor.getInt(statusCol))
                }
            }
        }

        val active = oldIds.firstOrNull {
            it.second == DownloadManager.STATUS_PENDING ||
                it.second == DownloadManager.STATUS_RUNNING ||
                it.second == DownloadManager.STATUS_PAUSED
        }
        if (active != null) {
            oldIds.filter { it.first != active.first }.forEach { manager.remove(it.first) }
            prefs.edit().putLong(KEY_DOWNLOAD, active.first).apply()
            return active.first
        }

        val successful = oldIds.firstOrNull { it.second == DownloadManager.STATUS_SUCCESSFUL }
        if (successful != null && verifyModelFile()) {
            oldIds.filter { it.first != successful.first }.forEach { manager.remove(it.first) }
            prefs.edit().putLong(KEY_DOWNLOAD, successful.first).apply()
            return successful.first
        }

        oldIds.forEach { manager.remove(it.first) }
        val existingFile = modelFile()
        if (existingFile.exists()) existingFile.delete()

        val request = DownloadManager.Request(Uri.parse(MODEL_URL))
            .setTitle("AURORA: تنزيل العقل المحلي")
            .setDescription("Qwen3-0.6B Q3_K_M • 414 MB")
            .setMimeType("application/octet-stream")
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, null, "models/$MODEL_FILE")
        val id = manager.enqueue(request)
        prefs.edit().putLong(KEY_DOWNLOAD, id).apply()
        return id
    }

    fun checkDownload(): String {
        val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_DOWNLOAD, -1L)
        if (id == -1L) return "لا توجد مهمة تنزيل مسجلة."
        val cursor: Cursor = manager.query(DownloadManager.Query().setFilterById(id))
        cursor.use {
            if (!it.moveToFirst()) return "لم يتم العثور على مهمة التنزيل."
            val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
            val downloaded = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val file = modelFile()
                    if (!file.exists()) "اكتمل التنزيل لكن الملف غير موجود في المسار المتوقع."
                    else {
                        val hash = sha256(file)
                        if (hash.equals(EXPECTED_SHA256, true)) "اكتمل التنزيل والتحقق من SHA-256 بنجاح. الملف: ${file.length()/1_000_000} MB"
                        else "اكتمل التنزيل لكن فشل التحقق من سلامة الملف. يُرجى حذف النموذج وإعادة تنزيله."
                    }
                }
                DownloadManager.STATUS_FAILED -> "فشل التنزيل. رمز الخطأ: $reason"
                DownloadManager.STATUS_PAUSED -> "التنزيل متوقف مؤقتاً. السبب: $reason (${downloaded/1_000_000}/${if(total>0) total/1_000_000 else "?"} MB)"
                DownloadManager.STATUS_RUNNING -> "التنزيل جارٍ: ${downloaded/1_000_000}/${if(total>0) total/1_000_000 else "?"} MB"
                DownloadManager.STATUS_PENDING -> "التنزيل ينتظر البدء."
                else -> "حالة تنزيل غير معروفة."
            }
        }
    }

    fun isDownloadInProgress(): Boolean {
        val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_DOWNLOAD, -1L)
        if (id == -1L) return false
        manager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
            if (!cursor.moveToFirst()) return false
            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            return status == DownloadManager.STATUS_PENDING ||
                status == DownloadManager.STATUS_RUNNING ||
                status == DownloadManager.STATUS_PAUSED
        }
    }

    fun verifyModelFile(): Boolean {
        if (isDownloadInProgress()) return false
        val file = modelFile()
        if (!file.isFile || file.length() < 300_000_000L) return false
        return try {
            sha256(file).equals(EXPECTED_SHA256, ignoreCase = true)
        } catch (_: Exception) {
            false
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
