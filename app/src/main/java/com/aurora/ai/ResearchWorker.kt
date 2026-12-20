package com.aurora.ai

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.net.URLDecoder

/**
 * Quiet background knowledge indexing.
 * It only processes questions the user already asked; it never crawls at random
 * and never changes model weights.
 */
class ResearchWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val store = Store(applicationContext)
        val queries = store.pendingResearch(2).filterNot { query ->
            val q = query.lowercase()
            listOf("سلاح", "أسلحة", "اسلحة", "ذخيرة", "مسدس", "بندقية", "سكين",
                "weapon", "firearm", "gun", "ammunition", "explosive", "knife")
                .any { q.contains(it) }
        }
        if (queries.isEmpty()) return Result.success()

        var shouldRetry = false
        for (query in queries) {
            try {
                val address = "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(query, "UTF-8")
                val doc = Jsoup.connect(address)
                    .userAgent("Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
                    .header("Accept-Language", "ar,en-US;q=0.9,en;q=0.8")
                    .timeout(15000)
                    .maxBodySize(1024 * 1024)
                    .followRedirects(true)
                    .get()
                val results = doc.select(".result, .web-result, .result__body").take(3)
                var saved = 0
                for (item in results) {
                    val link = item.selectFirst("a.result__a, a.result-link, a[href]") ?: continue
                    val title = link.text().trim()
                    val rawUrl = link.absUrl("href")
                    val url = try {
                        val parsed = java.net.URL(rawUrl)
                        if (parsed.host.contains("duckduckgo.com") && parsed.path.contains("/l/")) {
                            val encoded = parsed.query.orEmpty().split("&").firstOrNull { it.startsWith("uddg=") }?.substringAfter("uddg=")
                            if (encoded.isNullOrBlank()) rawUrl else URLDecoder.decode(encoded, "UTF-8")
                        } else rawUrl
                    } catch (_: Exception) { rawUrl }
                    val snippet = item.selectFirst(".result__snippet, .result-snippet, .snippet")?.text().orEmpty().trim()
                    if (title.isNotBlank() && url.startsWith("http")) {
                        store.savePage(title, url, snippet)
                        saved++
                    }
                }
                if (saved > 0) store.markResearch(query, true)
                else {
                    store.markResearch(query, false)
                    shouldRetry = true
                }
            } catch (_: Exception) {
                store.markResearch(query, false)
                shouldRetry = true
            }
        }
        return if (shouldRetry) Result.retry() else Result.success()
    }
}
