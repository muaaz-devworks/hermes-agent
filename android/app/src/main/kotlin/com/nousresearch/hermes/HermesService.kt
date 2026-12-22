package com.nousresearch.hermes

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean

class HermesService : Service() {

    companion object {
        const val ACTION_STATE_CHANGED = "com.nousresearch.hermes.STATE_CHANGED"
        const val EXTRA_STATUS = "status"
        const val EXTRA_URL = "url"
        const val EXTRA_ERROR = "error"

        const val STATUS_STARTING = "starting"
        const val STATUS_READY = "ready"
        const val STATUS_ERROR = "error"

        private const val CHANNEL_ID = "hermes_runtime"
        private const val NOTIF_ID = 1001

        @Volatile
        var currentStatus: String = STATUS_STARTING
            private set

        @Volatile
        var serverUrl: String? = null
            private set

        @Volatile
        var lastError: String? = null
            private set

        // Share one interpreter initialization between the UI and service, even
        // when Android restarts the service without creating the activity.
        private var pythonInit: FutureTask<Unit>? = null

        @Synchronized
        fun warmPython(context: Context): FutureTask<Unit> {
            pythonInit?.let { return it }
            val app = context.applicationContext
            val task = FutureTask<Unit> {
                if (!Python.isStarted()) {
                    Python.start(AndroidPlatform(app))
                }
                Unit
            }
            pythonInit = task
            Thread(task, "hermes-python-init").start()
            return task
        }

        private val started = AtomicBoolean(false)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        val notification = buildNotification("Starting Hermes runtime...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (started.compareAndSet(false, true)) {
            Thread(::bootPythonServer, "hermes-python-boot").start()
        } else {
            broadcastState()
        }
        return START_STICKY
    }

    private fun bootPythonServer() {
        updateState(STATUS_STARTING, null, null)
        try {
            val init = warmPython(applicationContext)
            val webDistDir = extractWebAssets()
            init.get()
            val port = findAvailablePort(9119)
            val dataDir = File(filesDir, "hermes_data").apply { mkdirs() }

            val serverThread = Thread(
                {
                    try {
                        val py = Python.getInstance()
                        val entry = py.getModule("hermes_android_entry")
                        entry.callAttr(
                            "start_android_server",
                            dataDir.absolutePath,
                            webDistDir.absolutePath,
                            port
                        )
                    } catch (t: Throwable) {
                        val msg = t.stackTraceToString()
                        updateState(STATUS_ERROR, null, msg)
                    }
                },
                "hermes-uvicorn"
            )
            serverThread.start()

            val targetUrl = "http://127.0.0.1:$port/"
            // A slow cold start is not a failure. Keep probing until ready or stopped.
            var attempts = 0
            while (serverThread.isAlive && currentStatus == STATUS_STARTING) {
                if (isServerResponding(targetUrl)) {
                    updateNotification("Hermes Agent is running locally")
                    updateState(STATUS_READY, targetUrl, null)
                    return
                }
                attempts++
                if (attempts == 30) {
                    updateNotification("Hermes is still starting locally")
                }
                Thread.sleep(if (attempts < 30) 250L else 1000L)
            }
            if (currentStatus == STATUS_STARTING) {
                updateState(STATUS_ERROR, null, "Local Hermes server exited before startup completed")
            }
        } catch (t: Throwable) {
            updateState(STATUS_ERROR, null, t.stackTraceToString())
        }
    }

    private fun extractWebAssets(): File {
        val targetRoot = File(filesDir, "web_dist")
        val stampFile = File(filesDir, ".web_dist_version")
        val versionStamp = try {
            val pkg = packageManager.getPackageInfo(packageName, 0)
            "${pkg.versionName}:${pkg.longVersionCode}"
        } catch (_: Throwable) {
            "1"
        }

        if (targetRoot.exists() && stampFile.exists() && stampFile.readText() == versionStamp) {
            return targetRoot
        }

        if (targetRoot.exists()) {
            targetRoot.deleteRecursively()
        }
        targetRoot.mkdirs()
        copyAssetTree("web_dist", targetRoot)
        stampFile.writeText(versionStamp)
        return targetRoot
    }

    private fun copyAssetTree(assetPath: String, destDir: File) {
        val children = assets.list(assetPath) ?: return
        if (children.isEmpty()) {
            assets.open(assetPath).use { input ->
                FileOutputStream(destDir).use { output ->
                    input.copyTo(output)
                }
            }
            return
        }
        destDir.mkdirs()
        for (child in children) {
            val childAssetPath = "$assetPath/$child"
            val sub = assets.list(childAssetPath)
            val target = File(destDir, child)
            if (sub != null && sub.isNotEmpty()) {
                copyAssetTree(childAssetPath, target)
            } else {
                try {
                    assets.open(childAssetPath).use { input ->
                        FileOutputStream(target).use { output ->
                            input.copyTo(output)
                        }
                    }
                } catch (_: Throwable) {
                    target.mkdirs()
                }
            }
        }
    }

    private fun findAvailablePort(preferred: Int): Int {
        return try {
            ServerSocket(preferred).use { it.localPort }
        } catch (_: Throwable) {
            ServerSocket(0).use { it.localPort }
        }
    }

    private fun isServerResponding(urlString: String): Boolean {
        return try {
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 500
                readTimeout = 2_000
                requestMethod = "GET"
            }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..499
        } catch (_: Throwable) {
            false
        }
    }

    private fun updateState(status: String, url: String?, error: String?) {
        currentStatus = status
        serverUrl = url
        lastError = error
        broadcastState()
    }

    private fun broadcastState() {
        sendBroadcast(
            Intent(ACTION_STATE_CHANGED).apply {
                setPackage(packageName)
                putExtra(EXTRA_STATUS, currentStatus)
                putExtra(EXTRA_URL, serverUrl)
                putExtra(EXTRA_ERROR, lastError)
            }
        )
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Hermes Agent Runtime",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Hermes Agent")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.sym_def_app_icon)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIF_ID, buildNotification(text))
    }
}
