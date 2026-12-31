package com.example.arabicagent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class GeminiAgentClient(apiKey: String) {

    private val cleanKey = apiKey.trim()

    private val candidateModels = listOf(
        "gemini-2.5-flash-lite",
        "gemini-2.5-flash",
        "gemini-2.0-flash-lite",
        "gemini-2.0-flash",
        "gemini-1.5-flash"
    )

    private var workingModel: String? = null

    private fun isTextModel(name: String, methods: String): Boolean {
        val lower = name.lowercase()
        val banned = listOf("image", "tts", "audio", "whisper", "embedding", "live", "veo", "imagen", "robotics", "computer-use")
        return methods.contains("generateContent") &&
            lower.contains("gemini") &&
            banned.none { lower.contains(it) }
    }

    private fun fetchAvailableModels(): List<String> {
        val result = mutableListOf<String>()
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models?key=$cleanKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
            }
            if (conn.responseCode in 200..299) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val models = JSONObject(text).optJSONArray("models") ?: return result
                for (i in 0 until models.length()) {
                    val m = models.getJSONObject(i)
                    val name = m.optString("name").removePrefix("models/")
                    val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
                    if (isTextModel(name, methods) && name.contains("flash")) {
                        result.add(name)
                    }
                }
            } else {
                conn.disconnect()
            }
            result
        } catch (_: Exception) {
            result
        }
    }

    suspend fun getNextAction(
        command: String,
        uiTree: String,
        history: List<String> = emptyList(),
        batteryLevel: Int = 100
    ): JSONObject? = withContext(Dispatchers.IO) {
        val modelsToTry = if (workingModel != null) {
            (listOf(workingModel!!) + candidateModels).distinct()
        } else {
            (candidateModels + fetchAvailableModels()).distinct()
        }

        val recentHistory = history.takeLast(14).joinToString("\n")
        val prompt = """
            أنت وكيل تحكم ذكي جداً (مستوى متقدم) لهاتف أندرويد. تفهم جميع الأوامر:
            افتح، ابحث، اعمل، سوي، أكمل، بدّل، اصنع، تعاون، اسأل، اشرح، اكتب، العب X مباريات/مراحل.
            أمر المستخدم: "$command"
            نسبة البطارية الحالية: $batteryLevel%

            منهجية التفكير الإلزامية قبل كل حركة:
            1. اقرأ عناصر الشاشة الحالية (uiTree) بدقة واعرف في أي تطبيق وشاشة أنت الآن.
            2. قارن الشاشة الحالية بما طلبه المستخدم، وإذا كان الأمر فيه تكرار (مثل 5 مباريات أو عدة مراحل)، احسب كم أنجزت من السجل السابق ولا تتوقف حتى تكتمل كلها.
            3. إذا تكررت نفس الخطوة مرتين بدون تغيير في الشاشة، غيّر استراتيجيتك فوراً (استخدم back أو swipe أو launch_app أو save_note).
            4. افهم العربية، الدارجة الجزائرية، الفرنسية، الإنجليزية، والأخطاء الإملائية (مثلاً: "يوتو" = YouTube، "فيس" = Facebook، "انستا" = Instagram، "واتس" = WhatsApp، "بيس" = eFootball).
            5. إذا طلب المستخدم "اشرح" أو "اكتب في الملاحظات" ما هو ظاهر على الشاشة، استخدم إجراء "save_note" وضع فيه النص الكامل أو الشرح المطلوب.

            الخطوات المنفذة سابقاً:
            $recentHistory

            عناصر الشاشة الحالية (مع إحداثياتها x, y):
            $uiTree

            أجب بكائن JSON واحد فقط (بدون أي نص خارج JSON):
            1) فتح تطبيق فوراً: {"action":"launch_app","package":"com.google.android.youtube","app_name":"YouTube","reason":"فتح التطبيق"}
            2) نقرة عادية: {"action":"tap","x":540,"y":1200,"reason":"سبب قصير"}
            3) ضغط مطوّل (للألعاب أو القوائم): {"action":"long_press","x":900,"y":1700,"duration":1200,"reason":"ضغط مطوّل"}
            4) سحب (للألعاب أو التمرير): {"action":"swipe","x1":500,"y1":1500,"x2":500,"y2":500,"duration":600,"reason":"سحب"}
            5) كتابة نص: {"action":"type","text":"النص المطلوب","reason":"كتابة النص"}
            6) حفظ شرح أو معلومة في الملاحظات أو مشاركتها: {"action":"save_note","title":"عنوان قصير","text":"النص أو الشرح الكامل هنا","reason":"حفظ في الملاحظات"}
            7) إظهار شرح سريع للمستخدم في الإشعار بدون مغادرة الشاشة: {"action":"explain","message":"الشرح المختصر الواضح","reason":"شرح"}
            8) زر رجوع: {"action":"back","reason":"رجوع"}
            9) الشاشة الرئيسية: {"action":"home","reason":"الرئيسية"}
            10) انتظار: {"action":"wait","ms":2000,"reason":"انتظار"}
            11) إنهاء المهمة فقط عند التحقق المؤكد من اكتمال كل أجزاء الطلب: {"action":"done","message":"تم تنفيذ المهمة بالكامل"}

            قواعد حاسمة:
            - ممنوع إرسال "done" قبل التأكد الفعلي من الشاشة أن كل ما طلبه المستخدم تم إنجازه.
            - إذا ظهر إعلان: انتظر إذا كان فيه عداد، اضغط X / Skip / Close / تخطي / إغلاق عند ظهورها، وإذا فتح Google Play اضغط "back" فوراً.
        """.trimIndent()

        val body = JSONObject().apply {
            put("contents", JSONArray().put(
                JSONObject().put("parts", JSONArray().put(
                    JSONObject().put("text", prompt)
                ))
            ))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.1)
            })
        }

        var lastError = ""
        for (model in modelsToTry) {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$cleanKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    connectTimeout = 15000
                    readTimeout = 20000
                    doOutput = true
                }

                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val responseText = stream.bufferedReader().use { it.readText() }
                conn.disconnect()

                if (code == 404 || code == 400 || code == 503 || code == 429) {
                    lastError = "$code ($model)"
                    continue
                }
                if (code !in 200..299) {
                    val errMsg = try {
                        JSONObject(responseText).optJSONObject("error")?.optString("message") ?: responseText.take(150)
                    } catch (_: Exception) {
                        responseText.take(150)
                    }
                    throw Exception("API $code:$errMsg")
                }

                workingModel = model
                val root = JSONObject(responseText)
                val rawText = root
                    .optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?.trim()
                    ?: return@withContext null

                val startIdx = rawText.indexOf('{')
                val endIdx = rawText.lastIndexOf('}')
                val cleaned = if (startIdx != -1 && endIdx > startIdx) {
                    rawText.substring(startIdx, endIdx + 1)
                } else {
                    rawText.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                }

                return@withContext JSONObject(cleaned)
            } catch (e: Exception) {
                lastError = e.message ?: "Error"
                if (!lastError.contains("404") && !lastError.contains("400") && !lastError.contains("503") && !lastError.contains("429")) {
                    throw e
                }
            }
        }
        throw Exception("الخدمة مشغولة حالياً: $lastError")
    }
}
