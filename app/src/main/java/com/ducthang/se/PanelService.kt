package com.ducthang.se

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView

class PanelService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var root: View
    private lateinit var btnLock: ImageView
    private lateinit var btnMin: ImageView
    private lateinit var body: View
    private lateinit var tvState: TextView
    private lateinit var tvAccuracy: TextView
    private lateinit var sbAccuracy: SeekBar

    private var projection: MediaProjection? = null
    private var vDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val bgThread = HandlerThread("aim-bg").also { it.start() }
    private val bg = Handler(bgThread.looper)

    private var running = false
    private var prevX = -1f
    private var prevY = -1f
    private var holding = false
    private var minimized = false

    override fun onCreate() {
        super.onCreate()
        Config.load(this)
        startForegroundCompat(1, buildNotification())

        val dm = resources.displayMetrics
        Config.screenW = dm.widthPixels
        Config.screenH = dm.heightPixels
        Config.crossX = Config.screenW / 2
        Config.crossY = Config.screenH / 2

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        root = LayoutInflater.from(this).inflate(R.layout.panel_dthang, null)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 160
        }
        wm.addView(root, lp)
        bindUi(lp)
    }

    private fun bindUi(lp: WindowManager.LayoutParams) {
        val header = root.findViewById<View>(R.id.header)
        header.setOnTouchListener(object : View.OnTouchListener {
            var dx0 = 0f
            var dy0 = 0f
            var sx = 0
            var sy = 0
            override fun onTouch(v: View?, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        dx0 = e.rawX; dy0 = e.rawY; sx = lp.x; sy = lp.y; return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        lp.x = sx + (e.rawX - dx0).toInt()
                        lp.y = sy + (e.rawY - dy0).toInt()
                        wm.updateViewLayout(root, lp); return true
                    }
                }
                return false
            }
        })

        tvState = root.findViewById(R.id.tvState)
        tvAccuracy = root.findViewById(R.id.tvAccuracy)
        sbAccuracy = root.findViewById(R.id.sbAccuracy)
        btnLock = root.findViewById(R.id.btnLock)
        btnMin = root.findViewById(R.id.btnMin)
        body = root.findViewById(R.id.body)

        val sw = root.findViewById<View>(R.id.swAimNeck)

        fun paint() {
            sw.setBackgroundResource(if (Config.aimNeck) R.drawable.bg_switch_on else R.drawable.bg_switch_off)
            tvState.text = if (Config.aimNeck) "Đang bám cổ" else "Tắt"
        }
        fun paintLock() {
            btnLock.setBackgroundResource(
                if (Config.dotLocked) R.drawable.bg_switch_on else R.drawable.bg_switch_off)
        }
        fun paintMin() {
            body.visibility = if (minimized) View.GONE else View.VISIBLE
            btnMin.rotation = if (minimized) 180f else 0f
            btnMin.setBackgroundResource(
                if (minimized) R.drawable.bg_switch_on else R.drawable.bg_switch_off)
        }
        fun paintAccuracy() {
            tvAccuracy.text = "${Config.accuracy}%"
            sbAccuracy.progress = Config.accuracy - 55
        }
        paint()
        paintLock()
        paintMin()
        paintAccuracy()

        sw.setOnClickListener {
            Config.aimNeck = !Config.aimNeck
            if (Config.aimNeck) {
                Config.dotLocked = true
                applyTouchThrough(true)
            } else {
                Config.dotLocked = false
                applyTouchThrough(false)
                stopHolding()
                AimEngine.reset()
            }
            Config.save(this)
            paint()
            paintLock()
        }

        btnLock.setOnClickListener {
            if (Config.aimNeck) return@setOnClickListener
            Config.dotLocked = !Config.dotLocked
            paintLock()
        }

        btnMin.setOnClickListener {
            minimized = !minimized
            paintMin()
            runCatching { wm.updateViewLayout(root, lp) }
        }

        sbAccuracy.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                Config.accuracy = (55 + progress).coerceIn(55, 99)
                tvAccuracy.text = "${Config.accuracy}%"
                Config.save(this@PanelService)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        root.findViewById<View>(R.id.btnClose).setOnClickListener {
            Config.aimNeck = false
            Config.dotLocked = false
            Config.save(this)
            applyTouchThrough(false)
            stopHolding()
            AimEngine.reset()
            stopSelf()
            stopService(Intent(this, FloatingDotService::class.java))
        }
    }

    private fun applyTouchThrough(on: Boolean, retry: Int = 0) {
        val svc = FloatingDotService.instance
        if (svc != null) {
            svc.setTouchThrough(on)
        } else if (retry < 15) {
            bg.postDelayed({ applyTouchThrough(on, retry + 1) }, 150)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra("code", 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra("data", Intent::class.java)
        else
            @Suppress("DEPRECATION") intent?.getParcelableExtra("data")
        if (code != 0 && data != null && projection == null)
            startProjectionCompat(code, data)
        return START_STICKY
    }

    private fun startProjectionCompat(code: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(code, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                running = false
                stopHolding()
                runCatching { vDisplay?.release() }
                runCatching { reader?.close() }
            }
        }, bg)

        val w = Config.screenW / Config.downScale
        val h = Config.screenH / Config.downScale
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        vDisplay = projection?.createVirtualDisplay(
            "dthang", w, h, resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader?.surface, null, bg
        )
        running = true
        bg.post(aimLoop)
    }

    private val aimLoop = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                if (Config.aimNeck) step()
            } catch (_: Throwable) { }
            bg.postDelayed(this, Config.loopMs)
        }
    }

    private fun step() {
        val img = reader?.acquireLatestImage() ?: return
        val plane = img.planes[0]
        val w = img.width
        val h = img.height
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val row = ByteArray(rowStride)
        val out = IntArray(w * h)
        buf.rewind()
        for (y in 0 until h) {
            val toRead = rowStride.coerceAtMost(buf.remaining())
            if (toRead <= 0) break
            buf.get(row, 0, toRead)
            var ox = 0
            for (x in 0 until w) {
                val r = row[ox].toInt() and 0xFF
                val g = row[ox + 1].toInt() and 0xFF
                val b = row[ox + 2].toInt() and 0xFF
                out[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                ox += pixelStride
            }
        }
        bmp.setPixels(out, 0, w, 0, 0, w, h)
        img.close()

        val cx = Config.crossX / Config.downScale
        val cy = Config.crossY / Config.downScale

        val neck = AimEngine.findNeck(bmp, cx, cy)
        bmp.recycle()

        if (neck == null) {
            prevX = -1f
            prevY = -1f
            return
        }

        var tx = neck.x
        var ty = neck.y

        if (prevX > 0) {
            tx += (neck.x - prevX) * 0.85f
            ty += (neck.y - prevY) * 0.85f
        }
        prevX = neck.x
        prevY = neck.y

        val dx = (tx - cx) * Config.downScale
        val dy = (ty - cy) * Config.downScale

        val density = resources.displayMetrics.density
        val anchorX = Config.dotX + 29f * density
        val anchorY = Config.dotY + 29f * density

        val acc = AimAccessibilityService.instance ?: return

        // 55% -> 1.2x | 75% -> 2.7x | 99% -> 4.5x
        val accNorm = (Config.accuracy - 55) / 44f
        val sensMul = 1.2f + accNorm * 3.3f

        if (!holding) {
            FloatingDotService.instance?.setTouchThrough(true)
            acc.startHold(anchorX, anchorY)
            holding = true
            acc.continueTo(
                anchorX + dx * sensMul,
                anchorY + dy * sensMul,
                8
            )
        } else {
            acc.continueTo(
                anchorX + dx * sensMul,
                anchorY + dy * sensMul,
                Config.loopMs
            )
        }
    }

    private fun stopHolding() {
        if (holding) {
            AimAccessibilityService.instance?.endHold()
            holding = false
        }
    }

    private fun startForegroundCompat(id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else
            startForeground(id, n)
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    override fun onDestroy() {
        running = false
        stopHolding()
        applyTouchThrough(false)
        runCatching { vDisplay?.release() }
        runCatching { reader?.close() }
        runCatching { projection?.stop() }
        bgThread.quitSafely()
        if (::root.isInitialized) runCatching { wm.removeView(root) }
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val ch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val c = NotificationChannel("panel", "Panel", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(c)
            "panel"
        } else ""
        return Notification.Builder(this, ch)
            .setContentTitle("DTHANG")
            .setContentText("Đang chạy")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
