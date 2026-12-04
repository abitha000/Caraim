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
import kotlin.math.hypot

class CaptureOverlayService : Service() {
    companion object {
        const val RESULT_CODE = "capture_result_code"
        const val RESULT_DATA = "capture_result_data"
        private const val CHANNEL = "caraim_capture"
    }

    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var wm: WindowManager? = null
    private var guide: GuideView? = null
    private var controls: LinearLayout? = null
    private var length = 280f
    private var visible = true
    private var analysisThread: HandlerThread? = null
    private var analysisHandler: Handler? = null
    private val analyzer = FrameAnalyzer()
    @Volatile private var coins: List<CoinCandidate> = emptyList()
    @Volatile private var prediction: AimPrediction? = null
    @Volatile private var frameWidth = 0
    @Volatile private var frameHeight = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        makeChannel()
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("CarAim active")
            .setContentText("Screen analysis and aiming overlay running")
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(7, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(7, notification)

        val code = intent?.getIntExtra(RESULT_CODE, 0) ?: 0
        val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(RESULT_DATA, Intent::class.java)
                   else @Suppress("DEPRECATION") intent?.getParcelableExtra(RESULT_DATA)
        if (data == null) { stopSelf(); return START_NOT_STICKY }

        try {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = mgr.getMediaProjection(code, data)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }
            }, null)
            beginCapture()
            addViews()
        } catch (e: Exception) {
            android.util.Log.e("CarAim", "Unable to start capture/overlay", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun beginCapture() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        frameWidth = metrics.widthPixels
        frameHeight = metrics.heightPixels
        reader = ImageReader.newInstance(frameWidth, frameHeight, PixelFormat.RGBA_8888, 2)
        analysisThread = HandlerThread("CarAimVision").also { it.start() }
        analysisHandler = Handler(analysisThread!!.looper)
        reader?.setOnImageAvailableListener({ source ->
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val found = analyzer.analyze(image)
                coins = found
                prediction = analyzer.predict(found, frameWidth, frameHeight)
                guide?.postInvalidate()
            } catch (e: Exception) {
                android.util.Log.w("CarAim", "Frame analysis skipped", e)
            } finally {
                image.close()
            }
        }, analysisHandler)
        virtualDisplay = projection?.createVirtualDisplay(
            "CarAim", frameWidth, frameHeight, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, analysisHandler
        )
    }

    private fun addViews() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                   else WindowManager.LayoutParams.TYPE_PHONE
        guide = GuideView(this)
        wm?.addView(guide, WindowManager.LayoutParams(
            -1, -1, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ))
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 6, 8, 6)
            setBackgroundColor(0xDD17232D.toInt())
            addView(TextView(this@CaptureOverlayService).apply {
                text = "CarAim · Vision"
                setTextColor(Color.WHITE)
            })
            addView(Button(this@CaptureOverlayService).apply {
                text = "Show / hide guide"
                setOnClickListener { visible = !visible; guide?.invalidate() }
            })
            addView(Button(this@CaptureOverlayService).apply {
                text = "Guide +"
                setOnClickListener { length = (length + 40).coerceAtMost(900f); guide?.invalidate() }
            })
            addView(Button(this@CaptureOverlayService).apply {
                text = "Guide −"
                setOnClickListener { length = (length - 40).coerceAtLeast(80f); guide?.invalidate() }
            })
            addView(Button(this@CaptureOverlayService).apply {
                text = "Close"
                setOnClickListener { stopSelf() }
            })
        }
        wm?.addView(controls, WindowManager.LayoutParams(
            -2, -2, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = 12; y = 140 })
    }

    inner class GuideView(ctx: Context) : View(ctx) {
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.CYAN; strokeWidth = 4f; style = Paint.Style.STROKE
        }
        private val coinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.YELLOW; strokeWidth = 3f; style = Paint.Style.STROKE
        }
        private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.MAGENTA; strokeWidth = 4f; style = Paint.Style.STROKE
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 28f; style = Paint.Style.FILL
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!visible) return
            val scaleX = if (frameWidth > 0) width / frameWidth.toFloat() else 1f
            val scaleY = if (frameHeight > 0) height / frameHeight.toFloat() else 1f
            val current = coins
            current.forEach { coin ->
                canvas.drawCircle(coin.x * scaleX, coin.y * scaleY, (coin.radius * scaleX).coerceAtLeast(7f), coinPaint)
            }
            val shot = prediction
            if (shot != null) {
                val sx = shot.striker.x * scaleX
                val sy = shot.striker.y * scaleY
                val cx = shot.contactX * scaleX
                val cy = shot.contactY * scaleY
                val tx = shot.target.x * scaleX
                val ty = shot.target.y * scaleY
                val px = shot.pocketX * scaleX
                val py = shot.pocketY * scaleY
                canvas.drawLine(sx, sy, cx, cy, linePaint)
                canvas.drawCircle(tx, ty, (shot.target.radius * scaleX).coerceAtLeast(9f), targetPaint)
                canvas.drawLine(tx, ty, px, py, targetPaint)
                canvas.drawCircle(px, py, 14f, targetPaint)
                canvas.drawText("Coins: ${current.size} · estimate", 24f, 44f, textPaint)
            } else {
                val x = width * 0.5f
                val y = height * 0.72f
                canvas.drawLine(x, y, x, (y - length).coerceAtLeast(20f), linePaint)
                canvas.drawCircle(x, y, 8f, linePaint)
                canvas.drawText("Searching for coloured coins…", 24f, 44f, textPaint)
            }
        }
    }

    private fun makeChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "CarAim capture", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onDestroy() {
        try { controls?.let { wm?.removeView(it) } } catch (_: Exception) {}
        try { guide?.let { wm?.removeView(it) } } catch (_: Exception) {}
        virtualDisplay?.release()
        reader?.setOnImageAvailableListener(null, null)
        reader?.close()
        projection?.stop()
        analysisThread?.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
