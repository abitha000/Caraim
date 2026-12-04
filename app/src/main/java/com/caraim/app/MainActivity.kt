package com.caraim.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {
    private lateinit var permissionStatus: TextView

    private val capture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            try {
                startForegroundService(Intent(this, CaptureOverlayService::class.java).apply {
                    putExtra(CaptureOverlayService.RESULT_CODE, result.resultCode)
                    putExtra(CaptureOverlayService.RESULT_DATA, result.data)
                })
            } catch (e: Exception) {
                Toast.makeText(this, "Could not start CarAim: ${e.message}", Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(this, "Screen capture was not approved. Tap Start overlay and allow capture.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 36, 28, 24)
        }
        root.addView(TextView(this).apply {
            text = "CarAim\n\n1. Allow display over other apps.\n2. Return to CarAim.\n3. Tap Start overlay and approve screen capture.\n\nAndroid may show a separate permission page. Turn on ‘Allow display over other apps’ there, then press Back."
            textSize = 16f
        })
        permissionStatus = TextView(this).apply {
            textSize = 15f
            setPadding(0, 22, 0, 22)
        }
        root.addView(permissionStatus)
        root.addView(Button(this).apply {
            text = "Open overlay permission settings"
            setOnClickListener { openOverlaySettings() }
        })
        root.addView(Button(this).apply {
            text = "Start overlay"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Enable ‘Allow display over other apps’, then return here.", Toast.LENGTH_LONG).show()
                    openOverlaySettings()
                } else {
                    val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
                    capture.launch(mgr.createScreenCaptureIntent())
                }
            }
        })
        root.addView(Button(this).apply {
            text = "Stop overlay"
            setOnClickListener { stopService(Intent(this@MainActivity, CaptureOverlayService::class.java)) }
        })
        setContentView(root)
        refreshPermissionStatus()
    }

    override fun onResume() {
        super.onResume()
        if (::permissionStatus.isInitialized) refreshPermissionStatus()
    }

    private fun refreshPermissionStatus() {
        val granted = Settings.canDrawOverlays(this)
        permissionStatus.text = if (granted) {
            "Overlay permission: ENABLED ✓\nYou can start CarAim."
        } else {
            "Overlay permission: NOT ENABLED\nOpen settings below → select CarAim → enable ‘Allow display over other apps’ → press Back."
        }
    }

    private fun openOverlaySettings() {
        if (Settings.canDrawOverlays(this)) {
            refreshPermissionStatus()
            Toast.makeText(this, "Overlay permission is already enabled.", Toast.LENGTH_SHORT).show()
            return
        }
        val appUri = Uri.parse("package:$packageName")
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, appUri))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri))
            } catch (_: Exception) {
                Toast.makeText(this, "Open Android Settings → Apps → CarAim → Special app access → Display over other apps.", Toast.LENGTH_LONG).show()
            }
        }
    }
}
