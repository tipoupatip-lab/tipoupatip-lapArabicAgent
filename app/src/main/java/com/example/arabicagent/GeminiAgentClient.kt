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
        history: List<String> = emptyList()
    ): JSONObject? = withContext(Dispatchers.IO) {
        val modelsToTry = if (workingModel != null) {
            val auto = listOf(workingModel!!) + candidateModels
            auto.distinct()
        } else {
            (candidateModels + fetchAvailableModels()).distinct()
        }

        val recentHistory = history.takeLast(10).joinToString("\n")
        val prompt = """
            أنت وكيل تحكم ذكي وفائق السرعة لهاتف أندرويد.
            أمر المستخدم: "$command"
            
            مهم جداً - فهم اللغة والأخطاء الإملائية:
            - افهم العربية، الدارجة الجزائرية، الفرنسية، الإنجليزية، والأخطاء الإملائية أو الكلمات غير المكتملة!
            - أمثلة: "يوتو" أو "يوتوب" أو "yt" تعني YouTube. "فيس" تعني Facebook. "انستا" تعني Instagram. "واتس" تعني WhatsApp. "بيس" تعني eFootball. "كروم" تعني Chrome.
            
            الخطوات المنفذة سابقاً:
            $recentHistory
            
            عناصر الشاشة الحالية (مع إحداثياتها x, y):
            $uiTree
            
            أجب بكائن JSON واحد فقط (بدون أي نص خارج JSON):
            1) فتح تطبيق فوراً وبسرعة (الأولوية القصوى إذا لم تكن داخل التطبيق المطلوب):
               {"action":"launch_app","package":"com.google.android.youtube","app_name":"YouTube","reason":"فتح التطبيق مباشرة"}
               (استخدم اسم الحزمة الصحيح مثل: com.google.android.youtube, com.facebook.katana, com.whatsapp, com.instagram.android, com.android.chrome, jp.konami.pesam, com.zhiliaoapp.musically)
            2) نقرة عادية: {"action":"tap","x":540,"y":1200,"reason":"سبب قصير"}
            3) ضغط مطوّل: {"action":"long_press","x":900,"y":1700,"duration":1200,"reason":"ضغط مطوّل"}
            4) سحب: {"action":"swipe","x1":500,"y1":1500,"x2":500,"y2":500,"duration":600,"reason":"سحب"}
            5) كتابة نص في خانة البحث: {"action":"type","text":"النص المطلوب","reason":"كتابة البحث"}
            6) زر رجوع: {"action":"back","reason":"رجوع"}
            7) الشاشة الرئيسية: {"action":"home","reason":"الرئيسية"}
            8) انتظار (لتحميل صفحة أو عداد إعلان): {"action":"wait","ms":2000,"reason":"انتظار"}
            9) إنهاء المهمة فقط عند التحقق الكامل من إنجازها فعلياً: {"action":"done","message":"تم تنفيذ المهمة بالكامل"}
            
            قواعد حاسمة (لا تخالفها أبداً):
            - ممنوع تماماً إرسال "done" إذا لم ترَ دليلاً حقيقياً في الشاشة الحالية على اكتمال كل أجزاء الأمر!
            - إذا طلب المستخدم فتح تطبيق فقط، لا ترسل "done" إلا بعد أن تتأكد من عناصر الشاشة أن التطبيق فتح فعلاً.
            - إذا ظهر إعلان:
              * إذا كان هناك عداد ثوانٍ، استخدم "wait" بمدة 2500ms.
              * إذا ظهر زر إغلاق أو تخطي ("X", "Skip", "Close", "تخطي", "إغلاق", "No thanks", "Not now") اضغط عليه فوراً.
              * إذا نقلك الإعلان إلى متجر Google Play، استخدم "back" فوراً للعودة ثم أكمل المهمة.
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

                // تجاوز تلقائي عند عدم توفر الموديل أو ضغط الخادم المؤقت 503 أو 429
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
