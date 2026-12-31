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
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash",
        "gemini-2.0-flash-lite",
        "gemini-1.5-flash",
        "gemini-1.5-pro"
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
                connectTimeout = 10000
                readTimeout = 10000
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
                for (i in 0 until models.length()) {
                    val m = models.getJSONObject(i)
                    val name = m.optString("name").removePrefix("models/")
                    val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
                    if (isTextModel(name, methods) && !result.contains(name)) {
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
        history: List<String> = emptyList()
    ): JSONObject? = withContext(Dispatchers.IO) {
        val modelsToTry = if (workingModel != null) {
            listOf(workingModel!!)
        } else {
            val autoModels = fetchAvailableModels()
            (candidateModels + autoModels).distinct()
        }

        val recentHistory = history.takeLast(8).joinToString("\n")
        val prompt = """
            أنت وكيل تحكم ذكي لهاتف أندرويد باللغة العربية.
            مهمة المستخدم الكاملة: "$command"
            
            الخطوات التي نفذتها سابقاً (لا تكرر خطوة ناجحة بدون سبب):
            $recentHistory
            
            عناصر الشاشة الحالية (مع إحداثياتها x, y):
            $uiTree
            
            أجب بكائن JSON واحد فقط (بدون أي نص خارج JSON) يمثل الخطوة التالية الدقيقة:
            الإجراءات المتاحة:
            1) نقرة عادية: {"action":"tap","x":540,"y":1200,"reason":"سبب قصير بالعربية"}
            2) ضغط مطوّل (للسرعة أو التثبيت في الألعاب أو القوائم): {"action":"long_press","x":900,"y":1700,"duration":1500,"reason":"ضغط مطوّل"}
            3) سحب أو تحريك عصا التحكم (مثلاً التقدم في بيس): {"action":"swipe","x1":250,"y1":1700,"x2":450,"y2":1700,"duration":1200,"reason":"التقدم للأمام"}
            4) كتابة نص في خانة البحث: {"action":"type","text":"الأستاذ عبد الكريم","reason":"كتابة اسم القناة"}
            5) زر رجوع: {"action":"back","reason":"رجوع"}
            6) زر الشاشة الرئيسية: {"action":"home","reason":"الذهاب للرئيسية"}
            7) انتظار (أثناء تحميل فيديو أو مباراة): {"action":"wait","ms":2500,"reason":"انتظار التحميل"}
            8) إنهاء فقط عندما تكتمل المهمة بالكامل فعلياً: {"action":"done","message":"تم تنفيذ المهمة"}
            
            مهم جداً:
            - إذا لم تكن داخل التطبيق المطلوب (مثل يوتيوب)، ابحث عن أيقونته في الشاشة واضغط عليها أو استخدم الإحداثيات الظاهرة.
            - إذا كان المطلوب فتح فيديو معين، اكتب اسم القناة/الدرس بعد الضغط على شريط البحث، ثم اختر النتيجة المناسبة، ولا ترسل "done" إلا بعد فتح الفيديو فعلياً.
            - في الألعاب مثل eFootball/بيس، استخدم "long_press" للسرعة أو "swipe" بمدة duration من 800 إلى 1800ms للتحرك.
        """.trimIndent()

        val body = JSONObject().apply {
            put("contents", JSONArray().put(
                JSONObject().put("parts", JSONArray().put(
                    JSONObject().put("text", prompt)
                ))
            ))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.2)
            })
        }

        var lastError = ""
        for (model in modelsToTry) {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$cleanKey")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    connectTimeout = 20000
                    readTimeout = 30000
                    doOutput = true
                }

                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val responseText = stream.bufferedReader().use { it.readText() }
                conn.disconnect()

                if (code == 404 || code == 400) {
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
                if (!lastError.contains("404") && !lastError.contains("400")) throw e
            }
        }
        throw Exception("لا يوجد موديل نصي متاح: $lastError")
    }
}
