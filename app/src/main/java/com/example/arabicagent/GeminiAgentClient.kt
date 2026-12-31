package com.example.arabicagent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class GeminiAgentClient(private val apiKey: String) {

    suspend fun getNextAction(userCommand: String, uiTree: String): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true

            val prompt = """
                أنت وكيل ذكاء اصطناعي يتحكم بهاتف أندرويد.
                أمر المستخدم: "$userCommand"
                عناصر الشاشة الحالية (JSON): $uiTree
                
                رد فقط بصيغة JSON واحدة بدون أي نص إضافي:
                - للنقر: {"action":"tap","x":500,"y":1000}
                - للكتابة: {"action":"type","text":"النص"}
                - للسحب: {"action":"swipe","x1":500,"y1":1500,"x2":500,"y2":500}
                - للرجوع: {"action":"back"}
                - للرئيسية: {"action":"home"}
                - عند الانتهاء: {"action":"done","message":"تم التنفيذ"}
            """.trimIndent()

            val body = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply { put("text", prompt) })
                        })
                    })
                })
                put("generationConfig", JSONObject().apply {
                    put("responseMimeType", "application/json")
                })
            }

            OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
            val response = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(response)
            val text = json.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
            JSONObject(text)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
