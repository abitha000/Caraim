package com.caraim.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {
    private val capture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            startForegroundService(Intent(this, CaptureOverlayService::class.java).apply {
                putExtra(CaptureOverlayService.RESULT_CODE, result.resultCode)
                putExtra(CaptureOverlayService.RESULT_DATA, result.data)
            })
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(28,40,28,24) }
        root.addView(TextView(this).apply {
            text = "CarAim prototype\n\nAllow overlay permission, then grant screen-capture consent. A basic guide and floating controls will appear over your game. Automatic board and coin recognition is not implemented in this first prototype."
            textSize = 17f
        })
        root.addView(Button(this).apply {
            text="Grant overlay permission"
            setOnClickListener { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        })
        root.addView(Button(this).apply {
            text="Start overlay"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    val mgr=getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    capture.launch(mgr.createScreenCaptureIntent())
                }
            }
        })
        root.addView(Button(this).apply {
            text="Stop overlay"
            setOnClickListener { stopService(Intent(this@MainActivity,CaptureOverlayService::class.java)) }
        })
        setContentView(root)
    }
}
