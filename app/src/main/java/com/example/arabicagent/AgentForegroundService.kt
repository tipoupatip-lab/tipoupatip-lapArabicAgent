package com.example.arabicagent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*

class AgentForegroundService : Service() {

    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var isRunning = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(1, buildNotification("الوكيل جاهز للعمل"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val command = intent?.getStringExtra("command")
        val apiKey = intent?.getStringExtra("apiKey") ?: getSharedPreferences("agent_prefs", MODE_PRIVATE).getString("api_key", "") ?: ""

        if (!command.isNullOrEmpty() && apiKey.isNotEmpty() && !isRunning) {
            runAgentLoop(command, apiKey)
        }
        return START_STICKY
    }

    private fun runAgentLoop(command: String, apiKey: String) {
        isRunning = true
        val client = GeminiAgentClient(apiKey)

        scope.launch {
            var steps = 0
            while (steps < 20 && isRunning) {
                steps++
                updateNotification("جاري تنفيذ الخطوة $steps...")
                val service = AgentAccessibilityService.instance
                if (service == null) {
                    updateNotification("خطأ: خدمة إمكانية الوصول غير مفعّلة")
                    break
                }

                val uiTree = service.dumpUiTree()
                val action = client.getNextAction(command, uiTree) ?: break

                when (action.optString("action")) {
                    "tap" -> {
                        val x = action.optDouble("x", 0.0).toFloat()
                        val y = action.optDouble("y", 0.0).toFloat()
                        service.performTap(x, y)
                    }
                    "type" -> {
                        service.inputText(action.optString("text"))
                    }
                    "swipe" -> {
                        service.performSwipe(
                            action.optDouble("x1").toFloat(),
                            action.optDouble("y1").toFloat(),
                            action.optDouble("x2").toFloat(),
                            action.optDouble("y2").toFloat()
                        )
                    }
                    "back" -> service.pressBack()
                    "home" -> service.pressHome()
                    "done" -> {
                        updateNotification(action.optString("message", "تم الانتهاء من المهمة"))
                        break
                    }
                }
                delay(1800)
            }
            isRunning = false
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel("agent_channel", "Arabic Agent", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, "agent_channel")
            .setContentTitle("ArabicAgent")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(1, buildNotification(text))
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        scope.cancel()
    }
}
