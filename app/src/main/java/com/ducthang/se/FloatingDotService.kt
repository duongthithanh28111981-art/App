package com.ducthang.se

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView

class FloatingDotService : Service() {

    companion object {
        @Volatile var instance: FloatingDotService? = null
    }

    private lateinit var wm: WindowManager
    private lateinit var dot: FrameLayout
    private lateinit var lp: WindowManager.LayoutParams
    private var touchThrough = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(2, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(2, buildNotification())
        }

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val size = dp(58)
        dot = FrameLayout(this)
        val iv = ImageView(this).apply {
            setBackgroundResource(R.drawable.bg_dot)
            setImageResource(android.R.drawable.ic_menu_mylocation)
            setColorFilter(0xFFFF0000.toInt())
            val p = dp(16)
            setPadding(p, p, p, p)
        }
        dot.addView(iv, FrameLayout.LayoutParams(size, size))

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        // FLAG_NOT_TOUCH_MODAL: touch ngoài dot vẫn tới game
        lp = WindowManager.LayoutParams(
            size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = Config.dotX
            y = Config.dotY
        }
        wm.addView(dot, lp)

        dot.setOnTouchListener(object : View.OnTouchListener {
            var downX = 0f
            var downY = 0f
            var startX = 0
            var startY = 0
            override fun onTouch(v: View?, e: MotionEvent): Boolean {
                if (touchThrough) return false
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX
                        downY = e.rawY
                        startX = lp.x
                        startY = lp.y
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (Config.dotLocked) return true
                        lp.x = startX + (e.rawX - downX).toInt()
                        lp.y = startY + (e.rawY - downY).toInt()
                        wm.updateViewLayout(dot, lp)
                        Config.dotX = lp.x
                        Config.dotY = lp.y
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        Config.dotX = lp.x
                        Config.dotY = lp.y
                        return true
                    }
                }
                return false
            }
        })
    }

    /**
     * true = dot xuyên touch, mọi touch đi xuống game (dùng khi AimNeck đang chạy)
     * false = dot nhận touch bình thường (kéo được, khi AimNeck tắt)
     */
    fun setTouchThrough(value: Boolean) {
        if (touchThrough == value) return
        touchThrough = value
        if (value) {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            dot.alpha = 0.35f
        } else {
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            dot.alpha = 1f
        }
        runCatching { wm.updateViewLayout(dot, lp) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildNotification(): Notification {
        val ch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val c = NotificationChannel("dot", "Dot", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(c)
            "dot"
        } else ""
        return Notification.Builder(this, ch)
            .setContentTitle("DTHANG")
            .setContentText("Dot running")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .build()
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
