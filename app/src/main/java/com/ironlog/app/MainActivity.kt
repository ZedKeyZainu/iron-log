package com.ironlog.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            fileUploadCallback?.onReceiveValue(uris)
            fileUploadCallback = null
        }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            // Permissions handled; user can tap Start Native Tracker immediately
        }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestTrackingPermissions()

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.allowFileAccess = true
            settings.setGeolocationEnabled(true)
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.mediaPlaybackRequiresUserGesture = false

            addJavascriptInterface(IronNativeBridge(), "IronNative")

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    return assetLoader.shouldInterceptRequest(request.url)
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    super.onPageFinished(view, url)
                    injectNativeOverlayPanel()
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?
                ) {
                    callback?.invoke(origin, true, false)
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    fileUploadCallback?.onReceiveValue(null)
                    fileUploadCallback = filePathCallback
                    return try {
                        val intent = fileChooserParams?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            type = "*/*"
                        }
                        fileChooserLauncher.launch(intent)
                        true
                    } catch (_: Exception) {
                        fileUploadCallback = null
                        false
                    }
                }
            }
        }

        setContentView(webView)
        webView.loadUrl("https://appassets.androidplatform.net/assets/index.html")
    }

    private fun requestTrackingPermissions() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            perms.add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun injectNativeOverlayPanel() {
        val js = """
            (function() {
              if (!window.IronNative || document.getElementById('native-apk-panel')) return;
              var stepsPage = document.getElementById('page-steps');
              if (!stepsPage) return;

              var panel = document.createElement('div');
              panel.id = 'native-apk-panel';
              panel.className = 'panel';
              panel.innerHTML =
                '<div class="panel-title"><span>ANDROID BACKGROUND & FLOATING CIRCLE</span><span id="nat-badge" class="status-badge">OFF</span></div>' +
                '<div id="nat-status" class="alert-box">RUNS WHEN MINIMIZED OR IN OTHER APPS VIA FOREGROUND NOTIFICATION + FLOATING CIRCLE.</div>' +
                '<div style="display:grid;grid-template-columns:1fr 1fr;gap:8px;margin-bottom:8px;">' +
                  '<button id="nat-start" type="button" class="btn-primary">START BUBBLE + BG</button>' +
                  '<button id="nat-stop" type="button">STOP BG TRACKER</button>' +
                '</div>' +
                '<div style="display:grid;grid-template-columns:1fr 1fr;gap:8px;">' +
                  '<button id="nat-perm" type="button">ALLOW FLOATING CIRCLE</button>' +
                  '<button id="nat-sync" type="button">SYNC INTO WALK LOG</button>' +
                '</div>';
              stepsPage.insertBefore(panel, stepsPage.firstChild);

              function readBio() {
                try {
                  var u = getCurrentUser();
                  if (u && u.biometrics) {
                    return { h: Number(u.biometrics.heightCm) || 180, w: Number(u.biometrics.weightKg) || 80 };
                  }
                } catch(e) {}
                return { h: 180, w: 80 };
              }

              function syncNativeToWeb(resetAfter) {
                try {
                  var st = JSON.parse(window.IronNative.getNativeStateJson());
                  var badge = document.getElementById('nat-badge');
                  var status = document.getElementById('nat-status');
                  if (badge) {
                    badge.textContent = st.isRunning ? (st.isPaused ? 'PAUSED' : 'LIVE BG') : 'OFF';
                    badge.classList.toggle('inverted', st.isRunning);
                  }
                  if (status) {
                    status.textContent = 'NATIVE: ' + st.steps + ' STEPS | ' +
                      (st.distanceMeters / 1000).toFixed(2) + ' KM | ' +
                      Number(st.kcal).toFixed(1) + ' KCAL | OVERLAY: ' +
                      (window.IronNative.hasOverlayPermission() ? 'GRANTED' : 'PERMISSION NEEDED');
                  }
                  if (st.steps > 0 || (st.points && st.points.length > 0)) {
                    var u = getCurrentUser();
                    if (u && u.walkDraft) {
                      if (st.steps > u.walkDraft.steps) u.walkDraft.steps = st.steps;
                      if (st.distanceMeters > u.walkDraft.distanceMeters) u.walkDraft.distanceMeters = st.distanceMeters;
                      if (st.lastLat != null && st.lastLon != null) {
                        u.walkDraft.lastFix = { lat: st.lastLat, lon: st.lastLon, accuracy: 10, ts: Date.now() };
                      }
                      if (Array.isArray(st.points) && st.points.length > u.walkDraft.points.length) {
                        u.walkDraft.points = st.points;
                      }
                      if (!u.walkDraft.startedAt && st.startedAtMs) u.walkDraft.startedAt = st.startedAtMs;
                      saveDB();
                      renderStepUI();
                    }
                  }
                  if (resetAfter) window.IronNative.resetNativeWalk();
                } catch(e) {}
              }

              document.getElementById('nat-start').addEventListener('click', function() {
                var b = readBio();
                window.IronNative.startNativeTracker(b.h, b.w);
                setTimeout(function() { syncNativeToWeb(false); }, 300);
              });
              document.getElementById('nat-stop').addEventListener('click', function() {
                syncNativeToWeb(false);
                window.IronNative.stopNativeTracker();
                setTimeout(function() { syncNativeToWeb(false); }, 300);
              });
              document.getElementById('nat-perm').addEventListener('click', function() {
                window.IronNative.requestOverlayPermission();
              });
              document.getElementById('nat-sync').addEventListener('click', function() {
                syncNativeToWeb(false);
              });

              setInterval(function() { syncNativeToWeb(false); }, 2000);
              syncNativeToWeb(false);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    inner class IronNativeBridge {
        @JavascriptInterface
        fun startNativeTracker(heightCm: Double, weightKg: Double) {
            runOnUiThread {
                val intent = Intent(this@MainActivity, StepOverlayService::class.java).apply {
                    action = StepOverlayService.ACTION_START
                    putExtra(StepOverlayService.EXTRA_HEIGHT, heightCm)
                    putExtra(StepOverlayService.EXTRA_WEIGHT, weightKg)
                }
                ContextCompat.startForegroundService(this@MainActivity, intent)
            }
        }

        @JavascriptInterface
        fun stopNativeTracker() {
            runOnUiThread {
                val intent = Intent(this@MainActivity, StepOverlayService::class.java).apply {
                    action = StepOverlayService.ACTION_STOP
                }
                startService(intent)
            }
        }

        @JavascriptInterface
        fun resetNativeWalk() {
            runOnUiThread {
                val intent = Intent(this@MainActivity, StepOverlayService::class.java).apply {
                    action = StepOverlayService.ACTION_RESET
                }
                startService(intent)
            }
        }

        @JavascriptInterface
        fun getNativeStateJson(): String = NativeStepState.toJson()

        @JavascriptInterface
        fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(this@MainActivity)

        @JavascriptInterface
        fun requestOverlayPermission() {
            runOnUiThread {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            moveTaskToBack(true)
        }
    }
}
