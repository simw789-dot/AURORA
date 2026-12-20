package com.aurora.ai

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.jsoup.Jsoup
import java.net.URLEncoder

/**
 * Quiet background knowledge indexing.
 * It only processes questions the user already asked; it never crawls at random
 * and never changes model weights.
 */
class ResearchWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val store = Store(applicationContext)
        val queries = store.pendingResearch(2)
        if (queries.isEmpty()) return Result.success()

        var shouldRetry = false
        for (query in queries) {
            try {
                val address = "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(query, "UTF-8")
                val doc = Jsoup.connect(address)
                    .userAgent("Mozilla/5.0 (Linux; Android) AURORA/0.5")
                    .timeout(10000)
                    .maxBodySize(512 * 1024)
                    .get()
                val results = doc.select(".result").take(3)
                var saved = 0
                for (item in results) {
                    val link = item.selectFirst(".result__a") ?: continue
                    val title = link.text().trim()
                    val url = link.absUrl("href")
                    val snippet = item.selectFirst(".result__snippet")?.text().orEmpty().trim()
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
