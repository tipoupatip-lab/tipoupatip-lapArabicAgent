package com.example.arabicagent

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*

class AgentForegroundService : Service() {

    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var isRunning = false
    private var isExpanded = false

    private var windowManager: WindowManager? = null
    private var cursor1: View? = null
    private var cursor2: View? = null
    private var cursor1Params: WindowManager.LayoutParams? = null
    private var cursor2Params: WindowManager.LayoutParams? = null

    private var bubbleRoot: FrameLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var circleIconView: CircleButtonView? = null
    private var pillContainer: LinearLayout? = null
    private var commandInput: EditText? = null
    private var sendBtn: TextView? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(1, buildNotification("الوكيل جاهز"))
        if (Settings.canDrawOverlays(this)) {
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            setupCursors()
            setupFloatingBubble()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val command = intent?.getStringExtra("command")
        val apiKey = intent?.getStringExtra("apiKey")
            ?: getSharedPreferences("agent_prefs", MODE_PRIVATE).getString("api_key", "")
            ?: ""

        if (Settings.canDrawOverlays(this) && bubbleRoot == null) {
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            setupCursors()
            setupFloatingBubble()
        }

        if (!command.isNullOrEmpty() && apiKey.isNotEmpty() && !isRunning) {
            runAgentLoop(command, apiKey)
        }
        return START_STICKY
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun setupCursors() {
        cursor1 = ArrowCursorView(this)
        cursor2 = ArrowCursorView(this).apply { visibility = View.GONE }

        cursor1Params = WindowManager.LayoutParams(
            80, 80, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 450
            y = 900
        }

        cursor2Params = WindowManager.LayoutParams(
            80, 80, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 650
            y = 900
        }

        try {
            windowManager?.addView(cursor1, cursor1Params)
            windowManager?.addView(cursor2, cursor2Params)
        } catch (_: Exception) {}
    }

    private fun moveCursor(view: View?, params: WindowManager.LayoutParams?, x: Float, y: Float) {
        if (view == null || params == null) return
        params.x = x.toInt()
        params.y = y.toInt()
        try {
            windowManager?.updateViewLayout(view, params)
        } catch (_: Exception) {}
    }

    private fun setupFloatingBubble() {
        val density = resources.displayMetrics.density
        val circleSize = (58 * density).toInt()
        val expandedWidth = (300 * density).toInt()

        bubbleRoot = FrameLayout(this)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        sendBtn = TextView(this).apply {
            text = "إرسال"
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18 * density
                setColor(Color.parseColor("#E6111827"))
                setStroke((1.5 * density).toInt(), Color.parseColor("#00D4FF"))
            }
            visibility = View.GONE
            translationY = -40 * density
            alpha = 0f
            setPadding(40, 18, 40, 18)
            setOnClickListener {
                val cmd = commandInput?.text?.toString()?.trim().orEmpty()
                val key = getSharedPreferences("agent_prefs", MODE_PRIVATE).getString("api_key", "") ?: ""
                if (cmd.isNotEmpty() && key.isNotEmpty()) {
                    collapseBubble()
                    commandInput?.setText("")
                    if (!isRunning) runAgentLoop(cmd, key)
                }
            }
        }

        pillContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 35 * density
                setColor(Color.parseColor("#EEFFFFFF"))
                setStroke((2 * density).toInt(), Color.BLACK)
            }
        }

        commandInput = EditText(this).apply {
            hint = "اكتب أمرك للوكيل..."
            setHintTextColor(Color.GRAY)
            setTextColor(Color.BLACK)
            background = null
            textSize = 14f
            visibility = View.GONE
            setSingleLine(true)
            setPadding((16 * density).toInt(), 0, (8 * density).toInt(), 0)
        }

        circleIconView = CircleButtonView(this).apply {
            setOnClickListener {
                if (isRunning) {
                    isRunning = false
                    updateNotification("تم إيقاف الوكيل")
                    circleIconView?.setRunningState(false)
                } else {
                    if (isExpanded) collapseBubble() else expandBubble(circleSize, expandedWidth, density)
                }
            }
        }

        pillContainer?.addView(commandInput, LinearLayout.LayoutParams(0, circleSize, 1f))
        pillContainer?.addView(circleIconView, LinearLayout.LayoutParams(circleSize, circleSize))

        val sendParams = LinearLayout.LayoutParams(
            (180 * density).toInt(),
            (46 * density).toInt()
        ).apply {
            topMargin = (8 * density).toInt()
            gravity = Gravity.CENTER_HORIZONTAL
        }

        column.addView(pillContainer, LinearLayout.LayoutParams(circleSize, circleSize))
        column.addView(sendBtn, sendParams)
        bubbleRoot?.addView(column)

        bubbleParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 20
            y = 500
        }

        var initialY = 0
        var initialTouchY = 0f
        circleIconView?.setOnTouchListener { _, event ->
            if (isExpanded) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = bubbleParams?.y ?: 0
                    initialTouchY = event.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (kotlin.math.abs(dy) > 10) {
                        bubbleParams?.y = initialY + dy
                        windowManager?.updateViewLayout(bubbleRoot, bubbleParams)
                        true
                    } else false
                }
                else -> false
            }
        }

        try {
            windowManager?.addView(bubbleRoot, bubbleParams)
        } catch (_: Exception) {}
    }

    private fun expandBubble(startW: Int, endW: Int, density: Float) {
        isExpanded = true
        bubbleParams?.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        windowManager?.updateViewLayout(bubbleRoot, bubbleParams)

        ValueAnimator.ofInt(startW, endW).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val lp = pillContainer?.layoutParams
                lp?.width = anim.animatedValue as Int
                pillContainer?.layoutParams = lp
            }
            start()
        }

        commandInput?.visibility = View.VISIBLE
        commandInput?.requestFocus()
        sendBtn?.visibility = View.VISIBLE
        sendBtn?.animate()
            ?.translationY(0f)
            ?.alpha(1f)
            ?.setStartDelay(100)
            ?.setDuration(180)
            ?.start()
    }

    private fun collapseBubble() {
        isExpanded = false
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(commandInput?.windowToken, 0)

        val density = resources.displayMetrics.density
        val startW = pillContainer?.width ?: (300 * density).toInt()
        val endW = (58 * density).toInt()

        sendBtn?.animate()
            ?.translationY(-40 * density)
            ?.alpha(0f)
            ?.setDuration(120)
            ?.withEndAction { sendBtn?.visibility = View.GONE }
            ?.start()

        commandInput?.visibility = View.GONE

        ValueAnimator.ofInt(startW, endW).apply {
            duration = 200
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val lp = pillContainer?.layoutParams
                lp?.width = anim.animatedValue as Int
                pillContainer?.layoutParams = lp
            }
            start()
        }

        bubbleParams?.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        windowManager?.updateViewLayout(bubbleRoot, bubbleParams)
    }

    private fun runAgentLoop(command: String, apiKey: String) {
        isRunning = true
        circleIconView?.setRunningState(true)
        val client = GeminiAgentClient(apiKey)
        val history = mutableListOf<String>()

        scope.launch {
            var step = 0
            while (isRunning) {
                step++
                val service = AgentAccessibilityService.instance
                if (service == null) {
                    updateNotification("خطأ: فعّل إمكانية الوصول")
                    break
                }

                val uiTree = service.dumpUiTree()
                val action = try {
                    client.getNextAction(command, uiTree, history)
                } catch (e: Exception) {
                    updateNotification("خطأ: ${e.message}")
                    delay(1500)
                    continue
                }

                if (action == null) {
                    updateNotification("خطوة $step: رد فارغ من Gemini")
                    delay(800)
                    continue
                }

                val act = action.optString("action")
                val reason = action.optString("reason", act)
                updateNotification("خطوة $step: $reason")
                history.add("$step) $act: $reason")

                when (act) {
                    "launch_app" -> {
                        val pkg = action.optString("package")
                        val appName = action.optString("app_name")
                        val launched = launchAppSmart(pkg, appName)
                        if (launched) {
                            history.add("تم فتح التطبيق: $appName ($pkg)")
                        } else {
                            history.add("لم أجد التطبيق: $appName ($pkg)، سأبحث عنه في الشاشة")
                        }
                        delay(800)
                    }
                    "tap" -> {
                        val x = action.optDouble("x", 0.0).toFloat()
                        val y = action.optDouble("y", 0.0).toFloat()
                        cursor2?.visibility = View.GONE
                        moveCursor(cursor1, cursor1Params, x, y)
                        delay(80)
                        service.performTap(x, y)
                    }
                    "long_press" -> {
                        val x = action.optDouble("x", 0.0).toFloat()
                        val y = action.optDouble("y", 0.0).toFloat()
                        val duration = action.optLong("duration", 1200L)
                        cursor2?.visibility = View.GONE
                        moveCursor(cursor1, cursor1Params, x, y)
                        delay(80)
                        service.performLongPress(x, y, duration)
                        delay(duration)
                    }
                    "swipe" -> {
                        val x1 = action.optDouble("x1").toFloat()
                        val y1 = action.optDouble("y1").toFloat()
                        val x2 = action.optDouble("x2").toFloat()
                        val y2 = action.optDouble("y2").toFloat()
                        val duration = action.optLong("duration", 600L)
                        cursor2?.visibility = View.VISIBLE
                        moveCursor(cursor1, cursor1Params, x1, y1)
                        moveCursor(cursor2, cursor2Params, x2, y2)
                        delay(80)
                        service.performSwipe(x1, y1, x2, y2, duration)
                        delay(duration + 80)
                        cursor2?.visibility = View.GONE
                    }
                    "type" -> {
                        service.inputText(action.optString("text"))
                    }
                    "back" -> service.pressBack()
                    "home" -> service.pressHome()
                    "wait" -> {
                        val ms = action.optLong("ms", 2000L)
                        updateNotification("انتظار ${ms / 1000} ثانية...")
                        delay(ms)
                    }
                    "done" -> {
                        updateNotification(action.optString("message", "تمت المهمة بنجاح"))
                        break
                    }
                }
                delay(550)
            }
            isRunning = false
            cursor2?.visibility = View.GONE
            circleIconView?.setRunningState(false)
        }
    }

    private fun launchAppSmart(packageName: String, appName: String): Boolean {
        return try {
            val pm = packageManager
            val directIntent = if (packageName.isNotBlank()) pm.getLaunchIntentForPackage(packageName) else null
            if (directIntent != null) {
                directIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(directIntent)
                return true
            }
            val query = appName.lowercase()
            val apps = pm.getInstalledApplications(0)
            for (app in apps) {
                val label = pm.getApplicationLabel(app).toString().lowercase()
                if (query.isNotBlank() && (label.contains(query) || query.contains(label))) {
                    val intent = pm.getLaunchIntentForPackage(app.packageName)
                    if (intent != null) {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(intent)
                        return true
                    }
                }
            }
            false
        } catch (_: Exception) {
            false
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
        try {
            cursor1?.let { windowManager?.removeView(it) }
            cursor2?.let { windowManager?.removeView(it) }
            bubbleRoot?.let { windowManager?.removeView(it) }
        } catch (_: Exception) {}
    }

    private class ArrowCursorView(context: android.content.Context) : View(context) {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E0F7FF")
            style = Paint.Style.FILL
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6600D4FF")
            style = Paint.Style.FILL
        }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 5f
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            path.reset()
            path.moveTo(10f, 10f)
            path.lineTo(10f, 62f)
            path.lineTo(26f, 48f)
            path.lineTo(40f, 70f)
            path.lineTo(50f, 64f)
            path.lineTo(36f, 42f)
            path.lineTo(56f, 40f)
            path.close()
            canvas.drawPath(path, glowPaint)
            canvas.drawPath(path, fillPaint)
            canvas.drawPath(path, strokePaint)
        }
    }

    private class CircleButtonView(context: android.content.Context) : View(context) {
        private var running = false
        private val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        private val stopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.RED
            style = Paint.Style.FILL
        }

        fun setRunningState(isRunning: Boolean) {
            running = isRunning
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val r = (minOf(width, height) / 2f) - 10f
            canvas.drawCircle(cx, cy, r, circlePaint)
            if (running) {
                val half = r * 0.42f
                canvas.drawRect(cx - half, cy - half, cx + half, cy + half, stopPaint)
            }
        }
    }
}
