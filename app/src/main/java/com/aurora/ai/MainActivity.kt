package com.aurora.ai

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.os.Build
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.*
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import org.jsoup.Jsoup
import java.net.URL
import java.net.URLEncoder
import java.net.URLDecoder
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var store: Store
    private lateinit var modelManager: ModelManager
    private var modelVerified = false
    private lateinit var chatList: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var prompt: EditText
    private lateinit var status: TextView
    private var currentConversationId: Long = 1L
    private val bg = 0xFF101522.toInt()
    private val panel = 0xFF1B2638.toInt()
    private val accent = 0xFF72D7F5.toInt()
    private val mainText = 0xFFF0F4FA.toInt()
    private val muted = 0xFFA8B6C9.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        store = Store(this)
        currentConversationId = store.ensureConversation()
        modelManager = ModelManager(this)
        ResearchScheduler.schedule(this)
        buildUi()
        renderHistory()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int = 18) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
    }
    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = value; textSize = size; setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(14), dp(6), dp(14), dp(8))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(12))
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(text("✦ AURORA", 22f, accent, true))
        brand.addView(text("مساعدك المحلي • خصوصيتك أولاً", 11f, muted))
        top.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(topButton("☰") { showConversationsDialog() })
        top.addView(topButton("＋") { newChat() })
        top.addView(topButton("⋮") { showMenu() })
        root.addView(top)

        status = text("جاهز • الوضع المحلي", 12f, muted)
        status.setPadding(dp(12), dp(8), dp(12), dp(8))
        status.background = rounded(panel, 12)
        root.addView(status)

        scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, dp(10), 0, dp(10))
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        chatList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(chatList)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val tools = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        tools.addView(toolButton("⌕  بحث ويب") { searchDialog() }, toolParams())
        tools.addView(toolButton("▤  الذاكرة") { memoryDialog() }, toolParams())
        tools.addView(toolButton("◈  النموذج") { modelDialog() }, toolParams())
        root.addView(tools, LinearLayout.LayoutParams(-1, -2))

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(4), dp(4))
            background = rounded(panel, 24)
        }
        prompt = EditText(this).apply {
            hint = "اكتب رسالتك إلى AURORA..."
            setTextColor(mainText); setHintTextColor(muted); textSize = 15f
            minLines = 1; maxLines = 4; background = null
            setPadding(dp(8), dp(8), dp(8), dp(8))
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, action, _ ->
                if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) { chat(); true } else false
            }
        }
        composer.addView(prompt, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(TextView(this).apply {
            text = "↑"; textSize = 23f; gravity = Gravity.CENTER; setTextColor(bg)
            background = rounded(accent, 20)
            setOnClickListener { chat() }
        }, LinearLayout.LayoutParams(dp(46), dp(46)))
        root.addView(composer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        setContentView(root)
        applyWindowInsets(root)
    }

    private fun topButton(value: String, action: () -> Unit) = TextView(this).apply {
        text = value; textSize = 21f; gravity = Gravity.CENTER; setTextColor(mainText)
        contentDescription = when (value) { "☰" -> "المحادثات"; "＋" -> "محادثة جديدة"; else -> "القائمة" }
        background = rounded(panel, 14); setOnClickListener { action() }
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(6) }
    }
    private fun toolParams() = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
        marginStart = dp(3); marginEnd = dp(3)
    }

    private fun toolButton(value: String, action: () -> Unit) = TextView(this).apply {
        text = value; textSize = 12f; gravity = Gravity.CENTER; setTextColor(mainText)
        maxLines = 1; isSingleLine = true
        background = rounded(panel, 13)
        setPadding(dp(4), 0, dp(4), 0)
        setOnClickListener { action() }
    }

    private fun applyWindowInsets(root: View) {
        val baseLeft = dp(14)
        val baseTop = dp(6)
        val baseRight = dp(14)
        val baseBottom = dp(8)
        root.setOnApplyWindowInsetsListener { view, insets ->
            val left: Int
            val top: Int
            val right: Int
            val bottom: Int
            val imeBottom: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                left = bars.left
                top = bars.top
                right = bars.right
                bottom = bars.bottom
                imeBottom = insets.getInsets(WindowInsets.Type.ime()).bottom
            } else {
                @Suppress("DEPRECATION")
                val legacyLeft = insets.systemWindowInsetLeft
                @Suppress("DEPRECATION")
                val legacyTop = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                val legacyRight = insets.systemWindowInsetRight
                @Suppress("DEPRECATION")
                val legacyBottom = insets.systemWindowInsetBottom
                left = legacyLeft
                top = legacyTop
                right = legacyRight
                bottom = legacyBottom
                imeBottom = 0
            }
            view.setPadding(
                baseLeft + left,
                baseTop + top,
                baseRight + right,
                baseBottom + maxOf(bottom, imeBottom)
            )
            insets
        }
        root.requestApplyInsets()
    }

    private fun addBubble(message: String, user: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (user) Gravity.END else Gravity.START
            setPadding(0, dp(5), 0, dp(5))
        }
        val bubble = TextView(this).apply {
            text = message; textSize = 15f; setTextColor(mainText)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            includeFontPadding = true
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            gravity = if (user) Gravity.END else Gravity.START
            setTextIsSelectable(true)
            background = rounded(if (user) 0xFF24445B.toInt() else panel, 18)
        }
        row.addView(bubble, LinearLayout.LayoutParams(0, -2, if (user) 0.90f else 0.94f))
        chatList.addView(row)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun renderHistory() {
        chatList.removeAllViews()
        val history = store.recentMessages(80, currentConversationId)
        if (history.isEmpty()) addBubble(
            "مرحباً بك في AURORA.\n\nمشروع مساعد محلي يهدف إلى العمل على جهازك مع ذاكرة خاصة. البحث وحفظ الصفحات متاحان الآن. تشغيل النموذج وتوليد الإجابات محلياً يتطلبان دمج محرك الاستدلال واختباره.",
            false
        ) else history.forEach { (role, body) -> addBubble(body, role == "user") }
    }

    private fun reply(message: String, conversationId: Long = currentConversationId) {
        store.addMessage("assistant", message, conversationId)
        runOnUiThread {
            if (currentConversationId == conversationId) {
                addBubble(message, false)
                status.text = "جاهز • محفوظ محلياً"
            }
        }
    }

    private fun hasValidatedInternet(): Boolean {
        val connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val network = connectivity.activeNetwork ?: return false
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun needsWebSearch(query: String): Boolean {
        val q = query.lowercase()
        val explicit = listOf("ابحث", "بحث عن", "ابحث عن", "فتش عن", "search for", "search the web", "look up", "recherche", "chercher")
        val freshness = listOf("اليوم", "الآن", "حاليا", "حالياً", "آخر الأخبار", "احدث", "أحدث", "آخر تحديث", "latest", "today", "right now", "currently", "current version", "recent", "actualités", "aujourd'hui", "actuellement")
        return explicit.any { q.contains(it) } || freshness.any { q.contains(it) }
    }

    /** Skip web search for greetings, social chat and simple arithmetic. */
    private fun shouldSearchForNewKnowledge(query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.length < 5) return false
        val smallTalk = listOf(
            "اهلا", "أهلا", "مرحبا", "مرحباً", "السلام عليكم", "وعليكم السلام",
            "كيف حالك", "كيفك", "شكرا", "شكراً", "صباح الخير", "مساء الخير",
            "hi", "hello", "hey", "how are you", "thanks", "thank you",
            "bonjour", "salut", "merci", "ça va"
        )
        if (smallTalk.any { q == it || q.startsWith("$it ") }) return false
        if (Regex("^[\\d\\s+\\-*/().,=]+$").matches(q)) return false
        val knowledgeIntents = listOf(
            "ما هو", "ماهي", "ما هي", "من هو", "من هي", "متى", "أين", "اين",
            "لماذا", "كيف يعمل", "كيف تعمل", "اشرح", "فسر", "معلومات عن",
            "حدثني عن", "عرف", "عرّف", "قارن", "ما الفرق", "كم عدد",
            "what is", "who is", "when did", "where is", "why does", "how does",
            "explain", "tell me about", "information about", "compare",
            "qu'est-ce", "qui est", "explique", "informations sur", "pourquoi"
        )
        return q.contains("?") || q.contains("؟") ||
            knowledgeIntents.any { q.contains(it) } ||
            q.split(Regex("\\s+")).size >= 4
    }

    private fun quickReply(query: String): String? {
        val q = query.trim().lowercase().replace(Regex("[؟?!.,،؛:]+$"), "")
        return when (q) {
            "أهلا", "اهلا", "أهلاً", "اهلاً", "مرحبا", "مرحباً", "السلام عليكم",
            "hi", "hello", "hey", "bonjour", "salut" ->
                when {
                    q in listOf("hi", "hello", "hey") -> "Hello! I'm AURORA, your AI assistant. How can I help?"
                    q in listOf("bonjour", "salut") -> "Bonjour ! Je suis AURORA. Comment puis-je vous aider ?"
                    else -> "أهلاً بك! أنا AURORA، مساعدك الذكي. كيف أستطيع مساعدتك؟"
                }
            "ما اسمك", "ماهو اسمك", "ما هو اسمك", "من أنت", "من انت", "عرف بنفسك",
            "what is your name", "what's your name", "who are you" ->
                when {
                    q.startsWith("what") || q.startsWith("who") -> "I'm AURORA, your AI assistant. I can answer questions using the knowledge available on this device and search the web when needed."
                    else -> "أنا AURORA، مساعد ذكاء اصطناعي. أساعدك في الإجابة عن الأسئلة والاستفادة من المعرفة المحفوظة والبحث عند الحاجة."
                }
            else -> null
        }
    }

    private fun chat() {
        val value = prompt.text.toString().trim()
        if (value.isEmpty()) return
        prompt.setText("")
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(prompt.windowToken, 0)
        store.addMessage("user", value, currentConversationId)
        store.updateConversationTitleIfDefault(currentConversationId, value)
        addBubble(value, true)
        val instant = quickReply(value)
        if (instant != null) {
            reply(instant, currentConversationId)
            return
        }
        status.text = "أراجع الذاكرة المحلية أولاً..."
        val conversationId = currentConversationId
        executor.execute {
            fun respond(message: String) = reply(message, conversationId)
            if (!isSafeSearchQuery(value)) {
                respond("لا أستطيع إجراء بحث يساعد في العثور على أسلحة أو أدوات مؤذية. يمكنني تقديم معلومات عامة عن السلامة والوقاية.")
                return@execute
            }
            val online = hasValidatedInternet()
            val model = modelManager.modelFile()
            val modelAvailable = model.exists() && model.length() >= 300_000_000L
            val verified = modelAvailable && (modelVerified || modelManager.verifyModelFile())
            if (!verified) {
                // The optional local model must never be a prerequisite for the conversation.
                val local = store.findKnowledge(value)
                val shouldSearch = online && (needsWebSearch(value) || (local.isBlank() && shouldSearchForNewKnowledge(value)))
                val webContext = if (shouldSearch) {
                    runOnUiThread { status.text = "أبحث عن معلومات وأقرأ الصفحات المتاحة..." }
                    try { searchWeb(value) } catch (e: Exception) {
                        "تعذر جلب محتوى موثوق: \${e.message ?: "خطأ اتصال"}"
                    }
                } else ""
                val evidence = listOf(local, webContext)
                    .filter { it.isNotBlank() && !it.startsWith("لم أتمكن") && !it.startsWith("تعذر جلب") }
                    .joinToString("\n\n")
                val answer = when {
                    evidence.isNotBlank() -> summarizeAvailableKnowledge(value, evidence)
                    shouldSearch -> "لم أتمكن من جلب محتوى موثوق لهذا السؤال الآن. لم أستخدم مصدراً غير متاح، ويمكنك إعادة المحاولة لاحقاً."
                    modelManager.isDownloadInProgress() ->
                        "ما زال تنزيل النموذج المحلي جارياً. يمكنني استخدام المعرفة المحفوظة والبحث عند توفر الإنترنت، لكن التوليد الحر يحتاج إلى اكتمال النموذج."
                    else ->
                        "لا يتوفر حالياً نموذج توليد محلي، ولم أعثر على معرفة محفوظة كافية للإجابة. يمكنك تنزيل النموذج من قسم «النموذج»؛ ولن يمنع غيابه استخدام الذاكرة أو البحث."
                }
                respond(answer)
                return@execute
            }
            modelVerified = true

            // Understand the user's intent before searching; reuse the already-loaded local model.
            val local = store.findKnowledge(value)
            val shouldSearch = online && (needsWebSearch(value) || (local.isBlank() && shouldSearchForNewKnowledge(value)))
            val searchQuery = if (shouldSearch) {
                runOnUiThread { status.text = "أفهم سؤالك وأحدد ما يجب البحث عنه..." }
                try {
                    val plannerPrompt = """
                        حلّل طلب المستخدم وحدد عبارة بحث دقيقة تجيب عن مقصده.
                        لا تجب عن السؤال ولا تشرح. أخرج عبارة بحث واحدة فقط، قصيرة ومحددة.
                        حافظ على أسماء الأشخاص والأماكن والتواريخ والمصطلحات المهمة.
                        إذا كان السؤال عن آخر الأخبار أو أحدث المعلومات، أضف ما يدل على الحداثة.
                        طلب المستخدم: ${value.take(500)}
                        عبارة البحث:
                    """.trimIndent()
                    cleanModelOutput(NativeModelRuntime.generate(model.absolutePath, plannerPrompt, 48))
                        .lineSequence().firstOrNull().orEmpty()
                        .replace(Regex("^[\\s\\\"'*#:-]+|[\\s\\\"'*#:-]+$"), "")
                        .take(180).ifBlank { value }
                } catch (_: Exception) { value }
            } else value
            val webContext = if (shouldSearch) {
                runOnUiThread { status.text = "أبحث في أكثر من محرك وأقارن المصادر..." }
                try { searchWeb(searchQuery) } catch (e: Exception) {
                    "لم أتمكن من جلب محتوى موثوق: ${e.message ?: "خطأ اتصال"}"
                }
            } else ""
            val searchFailed = shouldSearch && (
                webContext.startsWith("لم أتمكن من جلب محتوى") ||
                webContext.startsWith("لم تظهر نتائج مرتبطة")
            )
            try {
                if (!NativeModelRuntime.isLoaded()) {
                    runOnUiThread { status.text = "جارٍ تحميل Qwen لأول مرة... سيبقى جاهزاً للمحادثات التالية" }
                }

                // Keep prompts comfortably below the 2048-token context on low-memory phones.
                // Older turns are stored in the database, but only a small relevant tail is sent to llama.
                val history = store.recentMessages(6, conversationId)
                    .joinToString("\n") { (role, body) ->
                        (if (role == "user") "المستخدم" else "AURORA") + ": " + body.take(180)
                    }.takeLast(650)
                val promptContext = buildString {
                    if (local.isNotBlank()) {
                        append("ذاكرة محلية ذات صلة:\n")
                        append(local.take(650))
                        append("\n\n")
                    }
                    if (webContext.isNotBlank() && !searchFailed) {
                        append("مصادر ومعلومات البحث:\n")
                        append(webContext.take(1400))
                        append("\n\n")
                        append("لخّص المعلومات مباشرة بالعربية السليمة. اكتب 3 إلى 5 نقاط قصيرة فقط، ثم خلاصة من جملة واحدة. لا تكرر العناوين ولا تسرد المقتطفات. استخدم جملاً طبيعية بترتيب لغوي صحيح. احذف التفاصيل الثانوية والتكرار. لا تتجاوز 100 كلمة إلا إذا طلب المستخدم التفصيل.\n\n")
                    } else if (!online) {
                        append("أجب دون إنترنت من معرفتك والذاكرة فقط.\n\n")
                    } else if (searchFailed) {
                        append("تعذر البحث؛ لا تدّعِ أنك بحثت ولا تخترع مصادر.\n\n")
                    }
                    append("محادثة مختصرة:\n")
                    append(history)
                    append("\n\nمهمتك فهم مقصد السؤال أولاً ثم الإجابة عنه تحديداً. حلّل المعلومات المستخرجة من جميع المصادر وقارن بينها، واستخرج النقاط المشتركة والاختلافات، ثم اكتب خلاصة أصلية بأسلوبك. ممنوع نسخ فقرات المواقع أو لصق مقتطفاتها أو سرد نتائج البحث كما هي. لا تذكر إلا ما يساعد في إجابة السؤال، ولا تخترع معلومات غير موجودة. إذا تعارضت المصادر فاذكر ذلك باختصار. نفّذ المطلوب نفسه لا تشرح فقط كيف يُنفذ. أجب بالعربية ما لم يطلب المستخدم لغة أخرى، وباختصار مفيد. لا تعرض التفكير أو وسومه.")
                }
                runOnUiThread { status.text = "Qwen يولّد الإجابة محلياً..." }
                val outputBudget = if (webContext.isNotBlank() && !searchFailed) 192 else 512
                val answer = cleanModelOutput(NativeModelRuntime.generate(model.absolutePath, promptContext, outputBudget))
                respond(if (answer.isBlank()) {
                    if (local.isNotBlank()) "لم ينتج النموذج إجابة. هذه المادة المحلية المتاحة:\n\n$local"
                    else if (webContext.isNotBlank()) "لم أتمكن من صياغة إجابة موثوقة من نتائج البحث. حاول تضييق السؤال." else "لم ينتج النموذج إجابة. حاول صياغة السؤال بطريقة أخرى."
                } else answer)
            } catch (e: Exception) {
                val fallback = if (local.isNotBlank()) "\n\nالمعرفة المحلية المتاحة:\n$local" else ""
                respond("تعذر تشغيل النموذج المحلي: " + (e.message ?: "خطأ غير معروف") +
                    "\nتحقق من مساحة الذاكرة وملف النموذج." + fallback)
            }
        }
    }

    /**
     * Conservative extractive fallback used when the optional local model is unavailable.
     * It ranks available sentences by query-term overlap and never invents missing facts.
     */
    private fun summarizeAvailableKnowledge(query: String, evidence: String): String {
        val terms = Regex("[\\p{L}\\p{N}]{2,}")
            .findAll(query.lowercase()).map { it.value }.distinct().take(12).toList()
        val sentences = evidence
            .replace(Regex("(?m)^عنوان المصدر:\\s*"), "المصدر: ")
            .split(Regex("(?<=[.!?؟])\\s+|\\n+"))
            .map { it.trim() }
            .filter { it.length >= 35 }
        val ranked = sentences.mapIndexed { index, sentence ->
            val lower = sentence.lowercase()
            val score = terms.count { lower.contains(it) }
            Triple(index, sentence, score)
        }.filter { it.third > 0 }
            .sortedWith(compareByDescending<Triple<Int, String, Int>> { it.third }.thenBy { it.first })
            .take(5)
            .sortedBy { it.first }
            .map { it.second }
        val selected = if (ranked.isNotEmpty()) ranked.joinToString("\n• ", prefix = "• ") else evidence.take(1000)
        return "اعتمدت على المعرفة المتاحة دون تشغيل نموذج توليد. هذه خلاصة مقتطفة من المعلومات المحفوظة/المصادر التي أمكن الوصول إليها، وقد تكون أقل ترابطاً من إجابة النموذج:\n\n$selected"
            .take(1800)
    }

    private fun cleanModelOutput(raw: String): String {
        var value = raw
        // Convert literal escaped line breaks into real line breaks.
        value = value.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\\r", "\n")
        value = value.replace(Regex("(?is)<think>.*?</think>"), "")
        value = value.replace(Regex("(?is)<think>.*$"), "")
        value = value.replace(Regex("<\\|[^|>]+\\|>"), "")
        value = value.replace(Regex("(?m)^\\s*(assistant|final)\\s*:?"), "")
        value = value.replace(Regex("[ \\t]+\\n"), "\n")
        value = value.replace(Regex("\\n{3,}"), "\n\n")
        return value.trim()
    }

    private fun isSafeSearchQuery(query: String): Boolean {
        val q = query.lowercase()
        val restricted = listOf(
            "سلاح", "أسلحة", "اسلحة", "ذخيرة", "مسدس", "بندقية", "سكين",
            "weapon", "firearm", "gun", "ammunition", "explosive", "knife"
        )
        return restricted.none { q.contains(it) }
    }

    private fun unwrapSearchUrl(raw: String): String {
        return try {
            val parsed = URL(raw)
            if (parsed.host.contains("duckduckgo.com") && parsed.path.contains("/l/")) {
                val encoded = parsed.query.orEmpty().split("&").firstOrNull { it.startsWith("uddg=") }
                    ?.substringAfter("uddg=")
                if (encoded.isNullOrBlank()) raw else URLDecoder.decode(encoded, "UTF-8")
            } else raw
        } catch (_: Exception) { raw }
    }

    /** Searches online with resilient parsing; search results are indexed locally for offline retrieval. */
    private fun searchWeb(query: String): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        // Independent search engines; collect results from both before opening pages.
        val engines = listOf(
            "https://html.duckduckgo.com/html/?q=$encoded" to "duckduckgo",
            "https://www.google.com/search?q=$encoded&num=8" to "google"
        )
        val failures = mutableListOf<String>()
        val candidates = linkedMapOf<String, Pair<String, String>>()
        for ((endpoint, engine) in engines) {
            try {
                val response = Jsoup.connect(endpoint)
                    .userAgent("Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
                    .header("Accept-Language", "ar,en-US;q=0.9,en;q=0.8")
                    .timeout(15000).maxBodySize(2 * 1024 * 1024)
                    .followRedirects(true).get()
                val blocks = if (engine == "duckduckgo") {
                    response.select(".result, .web-result, .result__body")
                } else {
                    response.select("div.MjjYud, div.g")
                }
                for (block in blocks) {
                    val link = if (engine == "duckduckgo") {
                        block.selectFirst("a.result__a, a.result-link, a[href]")
                    } else {
                        block.selectFirst("a:has(h3)")
                    } ?: continue
                    val title = link.text().trim()
                    val url = unwrapSearchUrl(link.absUrl("href"))
                    val snippet = block.selectFirst(
                        if (engine == "duckduckgo") ".result__snippet, .result-snippet, .snippet"
                        else ".VwiC3b, .aCOpRe, .ITZIwc"
                    )?.text().orEmpty().trim()
                    if (title.length < 3 || !url.startsWith("http") ||
                        url.contains("duckduckgo.com") || url.contains("google.com/search") ||
                        url.contains("javascript:")) continue
                    candidates.putIfAbsent(url, title to snippet)
                }
            } catch (e: Exception) {
                failures.add("${engine}: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        val terms = query.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }.toSet()
        val ranked = candidates.entries.map { entry ->
            val searchable = (entry.value.first + " " + entry.value.second).lowercase()
            Triple(entry.key, entry.value, terms.count { searchable.contains(it) })
        }.filter { it.third > 0 }.sortedByDescending { it.third }.take(5)
        if (ranked.isEmpty()) {
            return "لم تظهر نتائج مرتبطة بوضوح من محركات البحث. " + failures.distinct().joinToString("؛ ")
        }

        val evidence = mutableListOf<String>()
        for ((url, pair, _) in ranked) {
            val (title, snippet) = pair
            try {
                val page = Jsoup.connect(url)
                    .userAgent("Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
                    .header("Accept-Language", "ar,en-US;q=0.9,en;q=0.8")
                    .timeout(9000).maxBodySize(1024 * 1024)
                    .followRedirects(true).get()
                page.select("script,style,nav,header,footer,aside,form,noscript,svg").remove()
                val article = page.selectFirst("article, main, [role=main], .mw-parser-output, .article-content")
                val body = (article ?: page.body()).text().trim()
                val useful = (if (body.length >= 180) body.take(1500) else snippet).trim()
                if (useful.length < 50) continue
                evidence.add("عنوان المصدر: $title\nمقتطف للتحليل:\n${useful}")
                store.savePage(title, url, useful)
            } catch (_: Exception) {
                if (snippet.length >= 50) {
                    evidence.add("عنوان المصدر: $title\nمقتطف نتيجة البحث:\n$snippet")
                    store.savePage(title, url, snippet)
                }
            }
        }
        if (evidence.isEmpty()) return "لم أتمكن من جلب محتوى صفحات النتائج."
        return evidence.joinToString("\n\n---\n\n")
    }

    private fun newChat() {
        currentConversationId = store.createConversation()
        renderHistory()
        status.text = "محادثة جديدة • محفوظة محلياً"
        prompt.requestFocus()
    }

    private fun showConversationsDialog() {
        val items = store.conversations()
        if (items.isEmpty()) {
            newChat()
            return
        }
        val labels = items.map { it.title }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("محادثات AURORA • ${items.size}")
            .setItems(labels) { _, which -> showConversationActions(items[which]) }
            .setNeutralButton("＋ محادثة جديدة") { _, _ -> newChat() }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun showConversationActions(conversation: Conversation) {
        val actions = arrayOf("فتح المحادثة", "إعادة تسمية", "حذف المحادثة")
        AlertDialog.Builder(this)
            .setTitle(conversation.title)
            .setItems(actions) { _, choice ->
                when (choice) {
                    0 -> {
                        currentConversationId = conversation.id
                        renderHistory()
                        status.text = "تم فتح المحادثة • محفوظة محلياً"
                    }
                    1 -> renameConversationDialog(conversation)
                    2 -> AlertDialog.Builder(this)
                        .setTitle("حذف المحادثة؟")
                        .setMessage("سيتم حذف رسائل هذه المحادثة نهائياً من الجهاز.")
                        .setNegativeButton("إلغاء", null)
                        .setPositiveButton("حذف") { _, _ ->
                            store.deleteConversation(conversation.id)
                            if (currentConversationId == conversation.id) {
                                currentConversationId = store.createConversation()
                                renderHistory()
                            }
                            status.text = "تم حذف المحادثة"
                        }.show()
                }
            }
            .setNegativeButton("رجوع") { _, _ -> showConversationsDialog() }
            .show()
    }

    private fun renameConversationDialog(conversation: Conversation) {
        val input = EditText(this).apply {
            setText(conversation.title)
            setSelection(text.length)
            hint = "اسم المحادثة"
        }
        AlertDialog.Builder(this)
            .setTitle("إعادة تسمية المحادثة")
            .setView(input)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("حفظ") { _, _ ->
                store.renameConversation(conversation.id, input.text.toString())
                status.text = "تم تحديث اسم المحادثة"
                showConversationsDialog()
            }
            .show()
    }

    private fun showMenu() {
        val items = arrayOf("حالة النموذج", "إحصاءات الذاكرة", "حفظ صفحة من رابط", "حول AURORA", "المحادثات")
        AlertDialog.Builder(this).setTitle("AURORA").setItems(items) { _, which ->
            when (which) {
                0 -> modelDialog()
                1 -> memoryDialog()
                2 -> learnDialog()
                3 -> AlertDialog.Builder(this).setTitle("حول AURORA")
                    .setMessage("AURORA مشروع مساعد محلي. هدفه تشغيل نموذج على الجهاز مع بحث اختياري وذاكرة محلية قابلة للمراجعة. لا يعتمد على مزود نماذج سحابي.")
                    .setPositiveButton("حسناً", null).show()
                4 -> showConversationsDialog()
            }
        }.show()
    }

    private fun searchDialog() {
        val input = EditText(this).apply { hint = "ما الذي تريد البحث عنه؟" }
        AlertDialog.Builder(this).setTitle("بحث الويب").setView(input)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("بحث") { _, _ -> runSearch(input.text.toString().trim()) }.show()
    }

    private fun runSearch(
        query: String,
        userAlreadyAdded: Boolean = false,
        conversationId: Long = currentConversationId
    ) {
        if (query.isBlank()) return
        if (!isSafeSearchQuery(query)) {
            reply("لا أستطيع إجراء بحث يساعد في العثور على أسلحة أو أدوات مؤذية. يمكنني تقديم معلومات عامة عن السلامة والوقاية.", conversationId)
            return
        }
        if (!userAlreadyAdded) {
            store.addMessage("user", "بحث: $query", conversationId)
            store.updateConversationTitleIfDefault(conversationId, query)
            if (currentConversationId == conversationId) addBubble("أبحث عن: $query", true)
        }
        if (currentConversationId == conversationId) status.text = "جارٍ البحث..."
        executor.execute {
            try {
                val results = if (hasValidatedInternet()) searchWeb(query) else "لا يوجد اتصال إنترنت متحقق. جرّب عند الاتصال بالشبكة."
                reply(if (results.isBlank()) "لم يعِد محرك البحث نتائج قابلة للقراءة."
                    else results, conversationId)
            } catch (e: Exception) {
                reply("تعذر إكمال البحث: " + (e.message ?: "خطأ اتصال"), conversationId)
            }
        }
    }

    private fun learnDialog() {
        val input = EditText(this).apply { hint = "https://example.com"; setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("إضافة معرفة إلى الذاكرة").setView(input)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("قراءة وحفظ") { _, _ -> savePage(input.text.toString().trim()) }.show()
    }

    private fun savePage(link: String) {
        if (link.isBlank()) return
        status.text = "جارٍ قراءة الصفحة..."
        executor.execute {
            try {
                val parsed = URL(link)
                if (parsed.protocol != "http" && parsed.protocol != "https") throw Exception("يسمح بروابط HTTP وHTTPS فقط")
                val doc = Jsoup.connect(link).userAgent("Mozilla/5.0").timeout(25000).get()
                val title = doc.title().ifBlank { link }
                doc.select("script,style,nav,footer,header,noscript").remove()
                val body = doc.text().take(24000)
                if (body.isBlank()) throw Exception("لا يوجد نص قابل للحفظ")
                store.savePage(title, link, body)
                reply("تم حفظ الصفحة محلياً.\nالعنوان: $title\nعدد الأحرف: " + body.length + "\nالمصدر: $link")
            } catch (e: Exception) { reply("تعذرت قراءة الصفحة: " + (e.message ?: "خطأ غير معروف")) }
        }
    }

    private fun memoryDialog() {
        val (messages, knowledge) = store.counts()
        val file = modelManager.modelFile()
        val modelState = if (file.exists()) "موجود (" + file.length() / 1_000_000 + " MB)" else "غير منزّل"
        AlertDialog.Builder(this).setTitle("ذاكرة AURORA")
            .setMessage("الرسائل: $messages\nصفحات المعرفة: $knowledge\nملف النموذج: $modelState\n\nالتطوير الهادئ: يبحث دورياً في الأسئلة التي طرحتها ويحفظ مقتطفات مفيدة، مرة يومياً عند الشحن وعلى Wi-Fi غير محدود والبطارية بحالة جيدة. لا يغيّر أوزان النموذج ولا يجمع بيانات عشوائية.")
            .setPositiveButton("حسناً", null)
            .setNeutralButton("البحث في الذاكرة") { _, _ -> memorySearchDialog() }.show()
    }

    private fun memorySearchDialog() {
        val input = EditText(this).apply { hint = "كلمات للبحث في الصفحات المحفوظة" }
        AlertDialog.Builder(this).setTitle("استرجاع من الذاكرة").setView(input)
            .setNegativeButton("إلغاء", null)
            .setPositiveButton("استرجاع") { _, _ ->
                executor.execute {
                    val found = store.findKnowledge(input.text.toString().trim())
                    reply(if (found.isBlank()) "لم أجد صفحات محفوظة تطابق الكلمات." else "نتائج من الذاكرة المحلية:\n\n$found")
                }
            }.show()
    }

    private fun modelDialog() {
        val file = modelManager.modelFile()
        val state = when {
            modelManager.isDownloadInProgress() -> "التنزيل جارٍ: " + modelManager.checkDownload()
            file.exists() && modelManager.verifyModelFile() -> "الملف موجود وسليم: " + file.length() / 1_000_000 + " MB"
            file.exists() -> "يوجد ملف جزئي أو غير متحقق: " + file.length() / 1_000_000 + " MB"
            else -> "لم يتم تنزيل النموذج. الحجم المتوقع نحو 414 MB."
        }
        val dialog = AlertDialog.Builder(this).setTitle("العقل المحلي")
            .setMessage("Qwen3-0.6B • Q3_K_M\n\n$state\n\nالتنزيل والتحقق متاحان، ومحرك llama.cpp مدمج عبر NDK/JNI. سيُحمّل Qwen تلقائياً عند أول سؤال محلي بعد التحقق من سلامة الملف. التوليد يعمل على المعالج وقد يستغرق وقتاً.")
            .setNegativeButton("إغلاق", null).setNeutralButton("التحقق", null)
            .setPositiveButton(if (modelManager.isDownloadInProgress()) "متابعة التنزيل" else if (file.exists()) "إعادة التنزيل" else "تنزيل النموذج", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (modelManager.isDownloadInProgress()) {
                    reply("التنزيل جارٍ بالفعل: " + modelManager.checkDownload())
                    dialog.dismiss()
                    return@setOnClickListener
                }
                if (modelManager.verifyModelFile()) {
                    modelVerified = true
                    reply("النموذج موجود وسليم بالفعل؛ لن أكرر تنزيله.")
                    dialog.dismiss()
                    return@setOnClickListener
                }
                NativeModelRuntime.releaseForMemoryPressure()
                modelVerified = false
                val id = modelManager.startDownload()
                reply("بدأ تنزيل النموذج أو أن التنزيل جارٍ بالفعل. رقم المهمة: $id. لن أنشئ مهمة مكررة.")
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                status.text = "جارٍ التحقق..."
                executor.execute { reply(modelManager.checkDownload()) }
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Keep the model resident while the app is merely backgrounded.
        // Release only at the strongest system memory-pressure level.
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE) {
            executor.execute { NativeModelRuntime.releaseForMemoryPressure() }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Do not unload llama here: Activity recreation and chat switching
        // must reuse the process-wide model instance.
        executor.shutdown()
    }
}
