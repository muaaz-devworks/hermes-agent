package com.nousresearch.hermes

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : AppCompatActivity() {

    companion object {
        private const val RELEASE_API_URL =
            "https://api.github.com/repos/muaaz-devworks/hermes-agent/releases/tags/android-latest"
        private const val DIRECT_APK_URL =
            "https://github.com/muaaz-devworks/hermes-agent/releases/latest/download/hermes-agent-android.apk"
    }

    private lateinit var webView: WebView
    private lateinit var webContainer: LinearLayout
    private lateinit var panelUrlText: TextView
    private lateinit var updateButton: Button
    private lateinit var statusOverlay: LinearLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var statusTitle: TextView
    private lateinit var statusDetail: TextView
    private var loadedUrl: String? = null
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        fileUploadCallback?.onReceiveValue(uris.toTypedArray())
        fileUploadCallback = null
    }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val status = intent?.getStringExtra(HermesService.EXTRA_STATUS) ?: return
            val url = intent.getStringExtra(HermesService.EXTRA_URL)
            val error = intent.getStringExtra(HermesService.EXTRA_ERROR)
            applyServiceState(status, url, error)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HermesService.warmPython(applicationContext)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0B0D12"))
        }

        panelUrlText = TextView(this).apply {
            setTextColor(Color.parseColor("#D4DCE8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            text = "Web Panel: starting..."
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        updateButton = Button(this).apply {
            text = "Update"
            visibility = View.GONE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DIRECT_APK_URL)))
            }
        }

        val reloadButton = Button(this).apply {
            text = "Reload"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setOnClickListener { webView.reload() }
        }

        val browserButton = Button(this).apply {
            text = "Browser"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setOnClickListener {
                val url = loadedUrl ?: return@setOnClickListener
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#131822"))
            setPadding(24, 12, 16, 12)
            addView(panelUrlText)
            addView(updateButton)
            addView(reloadButton)
            addView(browserButton)
        }

        webView = WebView(this).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                allowFileAccess = false
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    val host = uri.host ?: return false
                    if (host == "127.0.0.1" || host == "localhost") {
                        return false
                    }
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    return true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    fileUploadCallback?.onReceiveValue(null)
                    fileUploadCallback = filePathCallback
                    val mimeTypes = fileChooserParams?.acceptTypes
                        ?.filter { it.isNotBlank() }
                        ?.toTypedArray()
                        ?.takeIf { it.isNotEmpty() }
                        ?: arrayOf("*/*")
                    fileChooserLauncher.launch(mimeTypes)
                    return true
                }
            }
        }

        webContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(
                topBar,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            addView(
                webView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            )
        }

        progressBar = ProgressBar(this)
        statusTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            text = "Starting Hermes Agent..."
        }
        statusDetail = TextView(this).apply {
            setTextColor(Color.parseColor("#A5B0C2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(32, 24, 32, 24)
            text = "Initializing embedded Python runtime and local Web Panel."
        }

        val detailScroll = ScrollView(this).apply {
            addView(statusDetail)
        }

        statusOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            addView(progressBar)
            addView(statusTitle)
            addView(detailScroll)
        }

        root.addView(
            webContainer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            statusOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webContainer.visibility == View.VISIBLE && webView.canGoBack()) {
                    webView.goBack()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        requestNotificationsIfNeeded()
        startHermesService()
        checkForAppUpdate()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(HermesService.ACTION_STATE_CHANGED)
        ContextCompat.registerReceiver(
            this,
            serviceReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        applyServiceState(
            HermesService.currentStatus,
            HermesService.serverUrl,
            HermesService.lastError
        )
    }

    override fun onStop() {
        unregisterReceiver(serviceReceiver)
        super.onStop()
    }

    private fun checkForAppUpdate() {
        Thread({
            try {
                val currentCode = packageManager.getPackageInfo(packageName, 0).longVersionCode
                val conn = (URL(RELEASE_API_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
                if (conn.responseCode == 200) {
                    val json = JSONObject(conn.inputStream.bufferedReader().readText())
                    val body = json.optString("body", "")
                    val match = Regex("versionCode=(\\d+)").find(body)
                    val remoteCode = match?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    if (remoteCode > currentCode) {
                        runOnUiThread {
                            updateButton.text = "Update #$remoteCode"
                            updateButton.visibility = View.VISIBLE
                        }
                    }
                }
                conn.disconnect()
            } catch (_: Throwable) {
                // Offline or rate-limited; skip update banner silently.
            }
        }, "hermes-update-check").start()
    }

    private fun applyServiceState(status: String, url: String?, error: String?) {
        when (status) {
            HermesService.STATUS_READY -> {
                if (!url.isNullOrBlank()) {
                    statusOverlay.visibility = View.GONE
                    webContainer.visibility = View.VISIBLE
                    panelUrlText.text = "Web Panel: $url"
                    if (loadedUrl != url) {
                        loadedUrl = url
                        webView.loadUrl(url)
                    }
                }
            }
            HermesService.STATUS_ERROR -> {
                webContainer.visibility = View.GONE
                statusOverlay.visibility = View.VISIBLE
                progressBar.visibility = View.GONE
                statusTitle.text = "Hermes failed to start"
                statusDetail.text = error ?: "Unknown startup error"
            }
            else -> {
                webContainer.visibility = View.GONE
                statusOverlay.visibility = View.VISIBLE
                progressBar.visibility = View.VISIBLE
                statusTitle.text = "Starting Hermes Agent..."
                statusDetail.text = "Initializing embedded Python runtime and local Web Panel."
            }
        }
    }

    private fun startHermesService() {
        val intent = Intent(this, HermesService::class.java)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
