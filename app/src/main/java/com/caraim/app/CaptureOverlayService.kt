package com.caraim.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.*
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat

class CaptureOverlayService : Service() {
    companion object { const val RESULT_CODE = "capture_result_code"; const val RESULT_DATA = "capture_result_data"; private const val CHANNEL = "caraim_capture" }
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var wm: WindowManager? = null
    private var guide: GuideView? = null
    private var controls: LinearLayout? = null
    private var statusLabel: TextView? = null
    private var visible = true
    private var analysisThread: HandlerThread? = null
    private var analysisHandler: Handler? = null
    private val analyzer = FrameAnalyzer()
    @Volatile private var vision: VisionResult? = null
    @Volatile private var selectedShot = 0
    @Volatile private var pathMode = "ALL"
    @Volatile private var openCvReady = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        makeChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("CarAim active").setContentText("Local board and coin analysis running").setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(7, notification)
        val code = intent?.getIntExtra(RESULT_CODE, 0) ?: 0
        val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(RESULT_DATA, Intent::class.java) else @Suppress("DEPRECATION") intent?.getParcelableExtra(RESULT_DATA)
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        try {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = mgr.getMediaProjection(code, data)
            projection?.registerCallback(object : MediaProjection.Callback() { override fun onStop() { stopSelf() } }, null)
            openCvReady = FrameAnalyzer.initializeOpenCv()
            beginCapture()
            addViews()
        } catch (e: Exception) { android.util.Log.e("CarAim", "Capture startup failed", e); stopSelf() }
        return START_NOT_STICKY
    }

    private fun beginCapture() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val w = metrics.widthPixels; val h = metrics.heightPixels
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        analysisThread = HandlerThread("CarAimVision").also { it.start() }
        analysisHandler = Handler(analysisThread!!.looper)
        reader?.setOnImageAvailableListener({ source ->
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                if (openCvReady) {
                    vision = analyzer.analyze(image)
                    guide?.postInvalidate()
                    statusLabel?.post { statusLabel?.text = vision?.status ?: "Analysing board…" }
                }
            } catch (e: Exception) {
                android.util.Log.w("CarAim", "Frame analysis failed", e)
                statusLabel?.post { statusLabel?.text = "Vision error · check device log" }
            } finally { image.close() }
        }, analysisHandler)
        virtualDisplay = projection?.createVirtualDisplay("CarAim", w, h, metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, analysisHandler)
    }

    private fun addViews() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        guide = GuideView(this)
        wm?.addView(guide, WindowManager.LayoutParams(-1, -1, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setBackgroundColor(0xE91A2633.toInt())
        }
        val header = TextView(this).apply {
            text = "CarAim · V0.3     ☰"
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        panel.addView(header)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        statusLabel = TextView(this).apply {
            text = if (openCvReady) "Waiting for game frame…" else "OpenCV failed to load"
            setTextColor(Color.WHITE); textSize = 11f; setPadding(dp(6), dp(2), dp(6), dp(5))
        }
        body.addView(statusLabel)
        body.addView(Button(this).apply {
            text = "Path mode: ALL"
            setOnClickListener {
                pathMode = when (pathMode) { "ALL" -> "DIRECT"; "DIRECT" -> "BANK"; else -> "ALL" }
                text = "Path mode: $pathMode"; selectedShot = 0; guide?.invalidate()
            }
        })
        body.addView(Button(this).apply {
            text = "Next recommended shot"
            setOnClickListener { val n = filteredShots().size; if (n > 0) selectedShot = (selectedShot + 1) % n; guide?.invalidate() }
        })
        body.addView(Button(this).apply {
            text = "Show / hide paths"
            setOnClickListener { visible = !visible; guide?.invalidate() }
        })
        body.addView(Button(this).apply { text = "Close CarAim"; setOnClickListener { stopSelf() } })
        panel.addView(body)
        header.setOnClickListener { body.visibility = if (body.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        controls = panel
        val params = WindowManager.LayoutParams(dp(190), -2, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.END; x = dp(8); y = dp(90) }
        wm?.addView(panel, params)
        header.setOnTouchListener(object : View.OnTouchListener {
            private var downX = 0f; private var downY = 0f; private var initialX = 0; private var initialY = 0; private var moved = false
            override fun onTouch(v: View, event: android.view.MotionEvent): Boolean {
                when (event.action) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX; downY = event.rawY; initialX = params.x; initialY = params.y; moved = false; return true
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - downX).toInt(); val dy = (event.rawY - downY).toInt()
                        if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(5)) moved = true
                        if (moved) { params.x = (initialX - dx).coerceAtLeast(0); params.y = (initialY + dy).coerceAtLeast(0); try { wm?.updateViewLayout(panel, params) } catch (_: Exception) {} }
                        return true
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        if (!moved) body.visibility = if (body.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                        return true
                    }
                }
                return false
            }
        })
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun filteredShots(): List<ShotPath> = when (pathMode) {
        "DIRECT" -> vision?.shots?.filter { it.kind == "DIRECT" } ?: emptyList()
        "BANK" -> vision?.shots?.filter { it.kind == "BANK" } ?: emptyList()
        else -> vision?.shots ?: emptyList()
    }

    inner class GuideView(ctx: Context) : View(ctx) {
        private val boardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA00E5FF.toInt(); strokeWidth = 3f; style = Paint.Style.STROKE }
        private val coinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.YELLOW; strokeWidth = 3f; style = Paint.Style.STROKE }
        private val strikerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.CYAN; strokeWidth = 4f; style = Paint.Style.STROKE }
        private val directPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.GREEN; strokeWidth = 5f; style = Paint.Style.STROKE }
        private val bankPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.MAGENTA; strokeWidth = 5f; style = Paint.Style.STROKE }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 27f; style = Paint.Style.FILL; setShadowLayer(4f, 1f, 1f, Color.BLACK) }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!visible) return
            val result = vision
            if (result == null) { canvas.drawText(if (openCvReady) "CarAim: analysing screen…" else "CarAim: OpenCV unavailable", 24f, 44f, textPaint); return }
            val sx = width / result.frameWidth.toFloat(); val sy = height / result.frameHeight.toFloat()
            result.board?.let { canvas.drawRect(it.left * sx, it.top * sy, it.right * sx, it.bottom * sy, boardPaint) }
            result.coins.forEach { coin -> canvas.drawCircle(coin.x * sx, coin.y * sy, (coin.radius * sx).coerceAtLeast(6f), if (coin.isStriker) strikerPaint else coinPaint) }
            val paths = filteredShots()
            if (paths.isNotEmpty()) {
                val index = selectedShot.coerceIn(0, paths.lastIndex)
                // Show several candidate trajectories at once, like the reference
                // aiming overlay. The selected path is emphasized; alternatives
                // remain visible but translucent.
                paths.forEachIndexed { pathIndex, shot ->
                    val basePaint = if (shot.kind == "BANK") bankPaint else directPaint
                    val paint = Paint(basePaint).apply {
                        alpha = if (pathIndex == index) 245 else 105
                        strokeWidth = if (pathIndex == index) 5.5f else 3f
                    }
                    for (i in 0 until shot.points.lastIndex) {
                        val a = shot.points[i]; val b = shot.points[i + 1]
                        canvas.drawLine(a.x * sx, a.y * sy, b.x * sx, b.y * sy, paint)
                    }
                    // Ghost-ball/contact point is the second point in each path.
                    if (shot.points.size >= 3) {
                        val ghost = shot.points[1]
                        canvas.drawCircle(ghost.x * sx, ghost.y * sy, (shot.target.radius * sx * 0.82f).coerceAtLeast(8f), paint)
                    }
                    canvas.drawCircle(shot.target.x * sx, shot.target.y * sy,
                        (shot.target.radius * sx + 4f).coerceAtLeast(9f), paint)
                    val pocket = shot.points.last()
                    canvas.drawCircle(pocket.x * sx, pocket.y * sy, 10f, paint)
                }
                val shot = paths[index]
                canvas.drawText("Best: ${shot.kind} · ${index + 1}/${paths.size}", 24f, 44f, textPaint)
                canvas.drawText("Detected: ${result.coins.size} · candidate paths: ${paths.size}", 24f, height - 38f, textPaint)
            } else {
                canvas.drawText(result.status, 24f, 44f, textPaint)
                canvas.drawText("Detected circles: ${result.coins.size}", 24f, 78f, textPaint)
            }
        }
    }

    private fun makeChannel() {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "CarAim capture", NotificationManager.IMPORTANCE_LOW))
    }
    override fun onDestroy() {
        try { controls?.let { wm?.removeView(it) } } catch (_: Exception) {}
        try { guide?.let { wm?.removeView(it) } } catch (_: Exception) {}
        reader?.setOnImageAvailableListener(null, null); virtualDisplay?.release(); reader?.close(); projection?.stop(); analysisThread?.quitSafely()
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
