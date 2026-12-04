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
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.*
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat

class CaptureOverlayService : Service() {
    companion object {
        const val RESULT_CODE="capture_result_code"
        const val RESULT_DATA="capture_result_data"
        private const val CHANNEL="caraim_capture"
    }
    private var projection:MediaProjection?=null
    private var reader:ImageReader?=null
    private var virtualDisplay:VirtualDisplay?=null
    private var wm:WindowManager?=null
    private var guide:GuideView?=null
    private var controls:LinearLayout?=null
    private var length=280f
    private var visible=true

    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        makeChannel()
        val notification = NotificationCompat.Builder(this,CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("CarAim active").setContentText("Screen capture session running").setOngoing(true).build()\n        if (Build.VERSION.SDK_INT >= 29) startForeground(7, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(7, notification)
        val code=intent?.getIntExtra(RESULT_CODE,0) ?: 0
        val data=if(Build.VERSION.SDK_INT>=33) intent?.getParcelableExtra(RESULT_DATA,Intent::class.java)
                 else @Suppress("DEPRECATION") intent?.getParcelableExtra(RESULT_DATA)
        if(data==null){stopSelf();return START_NOT_STICKY}
        val mgr=getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection=mgr.getMediaProjection(code,data)
        projection?.registerCallback(object:MediaProjection.Callback(){override fun onStop(){stopSelf()}},null)
        beginCapture()
        addViews()
        return START_NOT_STICKY
    }
    private fun beginCapture(){
        val metrics=DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        reader=ImageReader.newInstance(metrics.widthPixels,metrics.heightPixels,PixelFormat.RGBA_8888,2)
        virtualDisplay=projection?.createVirtualDisplay("CarAim",metrics.widthPixels,metrics.heightPixels,metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader?.surface,null,null)
    }
    private fun addViews(){
        wm=getSystemService(WINDOW_SERVICE) as WindowManager
        val type=if(Build.VERSION.SDK_INT>=26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        guide=GuideView(this)
        wm?.addView(guide,WindowManager.LayoutParams(-1,-1,type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT))
        controls=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL;setPadding(8,6,8,6);setBackgroundColor(0xDD17232D.toInt())
            addView(TextView(this@CaptureOverlayService).apply{text="CarAim";setTextColor(Color.WHITE)})
            addView(Button(this@CaptureOverlayService).apply{text="Show / hide";setOnClickListener{visible=!visible;guide?.invalidate()}})
            addView(Button(this@CaptureOverlayService).apply{text="Guide +";setOnClickListener{length=(length+40).coerceAtMost(900f);guide?.invalidate()}})
            addView(Button(this@CaptureOverlayService).apply{text="Guide −";setOnClickListener{length=(length-40).coerceAtLeast(80f);guide?.invalidate()}})
            addView(Button(this@CaptureOverlayService).apply{text="Close";setOnClickListener{stopSelf()}})
        }
        wm?.addView(controls,WindowManager.LayoutParams(-2,-2,type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.END;x=12;y=140})
    }
    inner class GuideView(ctx:Context):View(ctx){
        private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.CYAN;strokeWidth=4f;style=Paint.Style.STROKE}
        override fun onDraw(c:Canvas){
            super.onDraw(c);if(!visible)return
            val x=width*0.5f;val y=height*0.72f
            c.drawLine(x,y,x,(y-length).coerceAtLeast(20f),p)
            p.style=Paint.Style.FILL;c.drawCircle(x,y,8f,p);p.style=Paint.Style.STROKE
        }
    }
    private fun makeChannel(){
        if(Build.VERSION.SDK_INT>=26)getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL,"CarAim capture",NotificationManager.IMPORTANCE_LOW))
    }
    override fun onDestroy(){
        try{controls?.let{wm?.removeView(it)}}catch(_:Exception){}
        try{guide?.let{wm?.removeView(it)}}catch(_:Exception){}
        virtualDisplay?.release();reader?.close();projection?.stop()
        super.onDestroy()
    }
    override fun onBind(intent:Intent?):IBinder?=null
}
