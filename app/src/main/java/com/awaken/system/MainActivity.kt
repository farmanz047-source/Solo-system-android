package com.awaken.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val appUrl = "https://player-awakening-rpg.ai.studio"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.parseColor("#040711")
        window.navigationBarColor = Color.parseColor("#040711")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    101
                )
            }
        }

        webView = WebView(this)
        setContentView(webView)

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccess = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(AndroidOverlayBridge(), "AndroidOverlay")
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val host = request?.url?.host ?: return false
                if (host.endsWith("ai.studio") ||
                    host.endsWith("google.com") ||
                    host.endsWith("firebaseapp.com") ||
                    host.endsWith("googleapis.com")
                ) {
                    return false
                }
                startActivity(Intent(Intent.ACTION_VIEW, request.url))
                return true
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack()
                } else {
                    moveTaskToBack(true)
                }
            }
        })

        webView.loadUrl(appUrl)
    }

    override fun onStart() {
        super.onStart()
        stopService(Intent(this, DungeonOverlayService::class.java))
    }

    override fun onStop() {
        super.onStop()
        val prefs = getSharedPreferences("dungeon_prefs", Context.MODE_PRIVATE)
        val endMs = prefs.getLong("dungeon_end_ms", 0L)
        if (endMs > System.currentTimeMillis() && Settings.canDrawOverlays(this)) {
            val intent = Intent(this, DungeonOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        }
    }

    inner class AndroidOverlayBridge {
        @JavascriptInterface
        fun startDungeon(endTimeMs: Long, title: String) {
            val prefs = getSharedPreferences("dungeon_prefs", Context.MODE_PRIVATE)
            prefs.edit()
                .putLong("dungeon_end_ms", endTimeMs)
                .putString("dungeon_title", title)
                .apply()

            runOnUiThread {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(
                        this@MainActivity,
                        "Allow 'Display over other apps' for floating Dungeon timer",
                        Toast.LENGTH_LONG
                    ).show()
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                }
            }
        }

        @JavascriptInterface
        fun stopDungeon() {
            val prefs = getSharedPreferences("dungeon_prefs", Context.MODE_PRIVATE)
            prefs.edit().remove("dungeon_end_ms").remove("dungeon_title").apply()
            stopService(Intent(this@MainActivity, DungeonOverlayService::class.java))
        }

        @JavascriptInterface
        fun hasOverlayPermission(): Boolean {
            return Settings.canDrawOverlays(this@MainActivity)
        }
    }
}
