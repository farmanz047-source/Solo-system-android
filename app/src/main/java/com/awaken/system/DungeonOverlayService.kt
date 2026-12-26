package com.awaken.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class DungeonOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var bubbleView: View? = null
    private lateinit var timerText: TextView
    private val handler = Handler(Looper.getMainLooper())

    private val channelId = "dungeon_overlay_channel"
    private val alertChannelId = "dungeon_complete_channel"
    private val notifId = 7001

    private val ticker = object : Runnable {
        override fun run() {
            val prefs = getSharedPreferences("dungeon_prefs", Context.MODE_PRIVATE)
            val endMs = prefs.getLong("dungeon_end_ms", 0L)
            val title = prefs.getString("dungeon_title", "Instant Dungeon") ?: "Instant Dungeon"
            val remainingMs = endMs - System.currentTimeMillis()

            if (remainingMs <= 0L) {
                prefs.edit().remove("dungeon_end_ms").remove("dungeon_title").apply()
                triggerCompleteAlert(title)
                stopSelf()
                return
            }

            val formatted = formatDuration(remainingMs)
            timerText.text = formatted
            updateOngoingNotification(title, formatted)
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannels()
        val notification = buildOngoingNotification("Instant Dungeon", "Active")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(notifId, notification)
        }
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        showBubble()
        handler.post(ticker)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(ticker)
        bubbleView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {}
        }
        bubbleView = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun showBubble() {
        if (bubbleView != null) return

        val size = dp(76)

        val circleMaskBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#040711"))
        }

        val container = FrameLayout(this).apply {
            background = circleMaskBg
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            elevation = dp(10).toFloat()
        }

        val avatarView = ImageView(this).apply {
            setImageResource(R.drawable.hunter_launcher)
            scaleType = ImageView.ScaleType.CENTER_CROP
        }

        val bottomScrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.TRANSPARENT,
                    Color.parseColor("#BF040711"),
                    Color.parseColor("#F0040711")
                )
            )
        }

        timerText = TextView(this).apply {
            text = "00:00"
            textSize = 13.5f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setShadowLayer(6f, 0f, 1.5f, Color.BLACK)
        }

        val ringOverlay = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(3), Color.parseColor("#00E5FF"))
            }
        }

        val fullParams = FrameLayout.LayoutParams(size, size)
        val scrimParams = FrameLayout.LayoutParams(size, dp(36)).apply {
            gravity = Gravity.BOTTOM
        }
        val timerParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(8)
        }

        container.addView(avatarView, fullParams)
        container.addView(bottomScrim, scrimParams)
        container.addView(timerText, timerParams)
        container.addView(ringOverlay, fullParams)

        val params = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(20)
            y = dp(180)
        }

        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initX + (event.rawX - touchX).toInt()
                    params.y = initY + (event.rawY - touchY).toInt()
                    windowManager.updateViewLayout(container, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = abs(event.rawX - touchX)
                    val dy = abs(event.rawY - touchY)
                    if (dx < 12 && dy < 12) {
                        val openIntent = Intent(this@DungeonOverlayService, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        startActivity(openIntent)
                    }
                    true
                }
                else -> false
            }
        }

        bubbleView = container
        windowManager.addView(container, params)
    }

    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0) {
            String.format("%02d:%02d:%02d", hours, mins, secs)
        } else {
            String.format("%02d:%02d", mins, secs)
        }
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Dungeon Overlay Timer", NotificationManager.IMPORTANCE_LOW)
            )
            nm.createNotificationChannel(
                NotificationChannel(alertChannelId, "Dungeon Cleared Alerts", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    private fun buildOngoingNotification(title: String, timeText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("[ DUNGEON ACTIVE ] $title")
            .setContentText("Remaining: $timeText • Tap bubble to return")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun updateOngoingNotification(title: String, timeText: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(notifId, buildOngoingNotification(title, timeText))
    }

    private fun triggerCompleteAlert(title: String) {
        val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 120, 80, 200), -1))
        } else {
            @Suppress("DEPRECATION")
            vibrator?.vibrate(300)
        }

        val openIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val nm = getSystemService(NotificationManager::class.java)
        val completeNotif = NotificationCompat.Builder(this, alertChannelId)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("[ DUNGEON CLEARED! ]")
            .setContentText("$title completed! Open app to claim rewards.")
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        nm.notify(7002, completeNotif)
    }
}
