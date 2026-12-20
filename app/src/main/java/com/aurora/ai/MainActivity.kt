package com.aurora.ai

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import android.content.*
import android.app.DownloadManager
import android.net.Uri
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.io.OutputStreamWriter
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var store: Store
    private lateinit var output: TextView
    private lateinit var prompt: EditText
    private lateinit var scroll: ScrollView
    private val prefs by lazy { getSharedPreferences("aurora_settings", MODE_PRIVATE) }
    private lateinit var modelManager: ModelManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        modelManager = ModelManager(this)
        buildUi()
    }

    private fun buildUi() {
        val bg = 0xFF101522.toInt()
        val panel = 0xFF1B2638.toInt()
        val cyan = 0xFF66D9FF.toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 12)
            setBackgroundColor(bg)
        }
        val header = TextView(this).apply {
            text = "✦ AURORA AI  •  v0.3"
            textSize = 23f; setTextColor(cyan); gravity = Gravity.CENTER_VERTICAL
            setPadding(4, 12, 4, 14)
        }
        root.addView(header)
        val sub = TextView(this).apply {
            text = "مساعد بحث وذاكرة — نسخة تجريبية"
            textSize = 13f; setTextColor(0xFFB7C5D9.toInt())
        }
        root.addView(sub)
        scroll = ScrollView(this)
        output = TextView(this).apply {
            text = "مرحباً بك في AURORA. هذه نسخة الانتقال إلى العقل المحلي. نزّل النموذج أولاً؛ تشغيل الاستدلال المحلي سيُفعّل بعد دمج محرك llama.cpp."
            textSize = 15f; setTextColor(0xFFEAF1FF.toInt()); setPadding(14,14,14,14)
            setBackgroundColor(panel)
        }
        scroll.addView(output)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        prompt = EditText(this).apply {
            hint = "اكتب رسالتك أو سؤال البحث..."
            setTextColor(-1); setHintTextColor(0xFF9AAAC0.toInt())
            setBackgroundColor(panel); setPadding(12,10,12,10)
        }
        root.addView(prompt, LinearLayout.LayoutParams(-1, -2).apply { topMargin=10 })
        val row1 = LinearLayout(this)
        row1.addView(makeButton("إرسال") { chat() }, LinearLayout.LayoutParams(0,-2,1f))
        row1.addView(makeButton("بحث ويب") { search() }, LinearLayout.LayoutParams(0,-2,1f))
        root.addView(row1)
        val row2 = LinearLayout(this)
        row2.addView(makeButton("حفظ صفحة") { learnDialog() }, LinearLayout.LayoutParams(0,-2,1f))
        row2.addView(makeButton("العقل المحلي") { modelDialog() }, LinearLayout.LayoutParams(0,-2,1f))
        row2.addView(makeButton("الذاكرة") { showStats() }, LinearLayout.LayoutParams(0,-2,1f))
        root.addView(row2)
        setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit) = Button(this).apply {
        text=label; textSize=12f; setOnClickListener { action() }
    }

    private fun show(text: String) { runOnUiThread { output.text = text; scroll.post { scroll.fullScroll(View.FOCUS_DOWN) } } }
    private fun busy(message: String) { show(message) }

    private fun chat() {
        val text=prompt.text.toString().trim()
        if(text.isEmpty()) return
        prompt.setText("")
        store.addMessage("user",text)
        val model = modelManager.modelFile()
        if (!model.exists() || model.length() < 300_000_000L) {
            show("العقل المحلي غير موجود بعد. افتح «العقل المحلي» لتنزيل النموذج أولاً.\n\nيمكنك استخدام زر «بحث ويب» الآن.")
            return
        }
        show("تم العثور على ملف النموذج (${model.length()/1_000_000} MB).\n\nمحرك الاستدلال المحلي لم يُدمج بعد في هذه النسخة؛ هذه المرحلة تجهّز النموذج وتتحقق من سلامته. لن أرسل سؤالك إلى أي API.")
    }

    private fun modelDialog() {
        val file = modelManager.modelFile()
        val state = if (file.exists()) "ملف النموذج موجود: ${file.length()/1_000_000} MB" else "لم يتم تنزيل النموذج بعد. الحجم المتوقع نحو 414 MB."
        val info = TextView(this).apply {
            text = "Qwen3-0.6B • Q3_K_M\n\n$state\n\nهذا أصغر من Q4 مع احتفاظ أفضل بالجودة من ضغط Q2. يلزم اتصال إنترنت ومساحة فارغة لا تقل عن 1 GB.\n\nتنزيل النموذج لا يعني أن المحرك أصبح يعمل؛ دمج llama.cpp هو المرحلة التالية."
            textSize = 15f; setTextColor(0xFFEAF1FF.toInt()); setPadding(28,24,28,24)
        }
        val dialog = AlertDialog.Builder(this).setTitle("العقل المحلي لـ AURORA").setView(info)
            .setNegativeButton("إغلاق",null)
            .setNeutralButton("التحقق",null)
            .setPositiveButton(if (file.exists()) "إعادة تنزيل" else "تنزيل العقل",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (file.exists()) file.delete()
                val id = modelManager.startDownload()
                show("بدأ تنزيل Qwen3-0.6B Q3_K_M. رقم المهمة: $id\nيمكنك متابعة التنزيل من إشعارات Android.")
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                show("جارٍ التحقق من حالة التنزيل وسلامة الملف...")
                executor.execute { show(modelManager.checkDownload()) }
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun search() {
        val q=prompt.text.toString().trim()
        if(q.isEmpty()) return
        busy("جارٍ البحث في الويب...")
        executor.execute {
            try {
                val url="https://html.duckduckgo.com/html/?q="+URLEncoder.encode(q,"UTF-8")
                val doc=Jsoup.connect(url).userAgent("Mozilla/5.0").timeout(20000).get()
                val results=doc.select(".result").take(7).mapNotNull { el ->
                    val a=el.selectFirst(".result__a") ?: return@mapNotNull null
                    val sn=el.selectFirst(".result__snippet")?.text().orEmpty()
                    "${a.text()}\n${a.absUrl("href")}\n$sn"
                }
                show(if(results.isEmpty()) "لم تظهر نتائج. جرّب صياغة أخرى." else results.joinToString("\n\n"))
            } catch(e:Exception) { show("فشل البحث: ${e.message}") }
        }
    }

    private fun learnDialog() {
        val input=EditText(this).apply { hint="https://example.com"; setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("حفظ صفحة في ذاكرة AURORA").setView(input)
            .setNegativeButton("إلغاء",null).setPositiveButton("قراءة وحفظ") { _,_ ->
                val link=input.text.toString().trim()
                busy("جارٍ قراءة الصفحة...")
                executor.execute {
                    try {
                        val parsed=URL(link)
                        if(parsed.protocol!="http" && parsed.protocol!="https") throw Exception("يسمح بروابط HTTP وHTTPS فقط")
                        val doc=Jsoup.connect(link).userAgent("Mozilla/5.0").timeout(25000).get()
                        val title=doc.title().ifBlank { link }
                        doc.select("script,style,nav,footer,header,noscript").remove()
                        val text=doc.text().take(24000)
                        store.savePage(title,link,text)
                        show("تم حفظ الصفحة في الذاكرة المحلية.\nالعنوان: $title\nعدد الأحرف: ${text.length}")
                    } catch(e:Exception) { show("تعذرت قراءة الصفحة: ${e.message}") }
                }
            }.show()
    }

    private fun showStats() {
        val (messages,knowledge)=store.counts()
        val model = modelManager.modelFile()
        show("إحصاءات AURORA v0.3\n\nالرسائل: $messages\nصفحات المعرفة: $knowledge\nملف العقل: ${if(model.exists()) "موجود (${model.length()/1_000_000} MB)" else "غير منزّل"}\n\nالذاكرة تحفظ المعرفة ولا تعيد تدريب أوزان النموذج.")
    }

    override fun onDestroy() { super.onDestroy(); executor.shutdown() }
}
