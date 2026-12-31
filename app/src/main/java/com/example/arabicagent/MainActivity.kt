package com.example.arabicagent

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("agent_prefs", MODE_PRIVATE)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 80, 48, 48)
        }

        val title = TextView(this).apply {
            text = "ArabicAgent"
            textSize = 24f
            setPadding(0, 0, 0, 32)
        }

        val apiKeyInput = EditText(this).apply {
            hint = "أدخل مفتاح Gemini API"
            setText(prefs.getString("api_key", ""))
        }

        val saveKeyBtn = Button(this).apply {
            text = "حفظ المفتاح"
            setOnClickListener {
                val key = apiKeyInput.text.toString().trim()
                prefs.edit().putString("api_key", key).apply()
                Toast.makeText(this@MainActivity, "تم حفظ المفتاح", Toast.LENGTH_SHORT).show()
            }
        }

        val accessBtn = Button(this).apply {
            text = "تفعيل إمكانية الوصول"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val commandInput = EditText(this).apply {
            hint = "اكتب الأمر (مثال: افتح يوتيوب)"
        }

        val runBtn = Button(this).apply {
            text = "تشغيل الوكيل"
            setOnClickListener {
                val key = prefs.getString("api_key", "") ?: ""
                val cmd = commandInput.text.toString().trim()
                if (key.isEmpty()) {
                    Toast.makeText(this@MainActivity, "يرجى حفظ المفتاح أولاً", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (cmd.isEmpty()) {
                    Toast.makeText(this@MainActivity, "يرجى كتابة أمر", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val intent = Intent(this@MainActivity, AgentForegroundService::class.java).apply {
                    putExtra("apiKey", key)
                    putExtra("command", cmd)
                }
                ContextCompat.startForegroundService(this@MainActivity, intent)
                Toast.makeText(this@MainActivity, "بدأ التنفيذ...", Toast.LENGTH_SHORT).show()
            }
        }

        val stopBtn = Button(this).apply {
            text = "إيقاف الوكيل"
            setOnClickListener {
                stopService(Intent(this@MainActivity, AgentForegroundService::class.java))
                Toast.makeText(this@MainActivity, "تم الإيقاف", Toast.LENGTH_SHORT).show()
            }
        }

        layout.addView(title)
        layout.addView(apiKeyInput)
        layout.addView(saveKeyBtn)
        layout.addView(accessBtn)
        layout.addView(commandInput)
        layout.addView(runBtn)
        layout.addView(stopBtn)

        setContentView(layout)
    }
}
