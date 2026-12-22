package com.digipandai.dsumultiloader

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AdbPairingService : Service() {
    companion object {
        const val CHANNEL_ID = "dsu_adb_pairing"
        const val NOTIF_ID = 4201
        const val ACTION_START = "com.digipandai.dsumultiloader.ACTION_START_PAIRING"
        const val ACTION_REPLY = "com.digipandai.dsumultiloader.ACTION_PAIR_REPLY"
        const val ACTION_STOP = "com.digipandai.dsumultiloader.ACTION_STOP_PAIRING"
        const val KEY_PAIR_CODE = "key_pair_code"
        const val ACTION_PAIR_STATE_CHANGED = "com.digipandai.dsumultiloader.PAIR_STATE"
        const val EXTRA_MESSAGE = "extra_msg"
        private const val SERVICE_TYPE = "_adb-tls-pairing._tcp."
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var nsdManager: NsdManager? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    @Volatile
    private var detectedPort: Int = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        nsdManager = getSystemService(Context.NSD_SERVICE) as NsdManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopDiscovery()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REPLY -> {
                val results = RemoteInput.getResultsFromIntent(intent)
                val code = results?.getCharSequence(KEY_PAIR_CODE)?.toString()?.filter { it.isDigit() } ?: ""
                handlePairingCode(code)
                return START_STICKY
            }
            else -> {
                val notif = buildSearchingNotification()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    startForeground(NOTIF_ID, notif)
                }
                startDiscovery()
                return START_STICKY
            }
        }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(
            CHANNEL_ID,
            "Wireless ADB Pairing",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Deteksi otomatis port pairing & input kode 6-digit langsung dari notifikasi"
        }
        nm.createNotificationChannel(ch)
    }

    private fun startDiscovery() {
        stopDiscovery()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                nsdManager?.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val port = serviceInfo.port
                        if (port > 0) {
                            detectedPort = port
                            notifyPortDetected(port)
                        }
                    }
                })
            }
            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discoveryListener = listener
        try {
            nsdManager?.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Throwable) {}
    }

    private fun stopDiscovery() {
        discoveryListener?.let {
            try {
                nsdManager?.stopServiceDiscovery(it)
            } catch (_: Throwable) {}
        }
        discoveryListener = null
    }

    private fun buildSearchingNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, AdbPairingService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.notif_searching_title))
            .setContentText(getString(R.string.notif_searching_text))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, getString(R.string.notif_cancel), stopIntent)
            .build()
    }

    private fun notifyPortDetected(port: Int) {
        val remoteInput = RemoteInput.Builder(KEY_PAIR_CODE)
            .setLabel(getString(R.string.notif_code_hint))
            .build()

        val replyIntent = PendingIntent.getService(
            this, 2,
            Intent(this, AdbPairingService::class.java).apply { action = ACTION_REPLY },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            getString(R.string.notif_enter_code),
            replyIntent
        ).addRemoteInput(remoteInput).build()

        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(getString(R.string.notif_port_found_title, port))
            .setContentText(getString(R.string.notif_port_found_text))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(replyAction)
            .build()

        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notif)
    }

    private fun handlePairingCode(code: String) {
        val port = detectedPort
        if (port <= 0 || code.length != 6) {
            postStatus("Kode harus 6 digit (port=$port). Coba lagi!", false)
            return
        }
        scope.launch {
            var resultMsg = ""
            var ok = false
            try {
                val mgr = LocalAdbManager.getInstance(applicationContext)
                val paired = mgr.pair("127.0.0.1", port, code)
                if (paired) {
                    val connected = mgr.autoConnect(applicationContext, 6000)
                    ok = connected
                    resultMsg = if (connected) {
                        "BERHASIL! Wireless ADB internal terhubung & siap pakai DSU!"
                    } else {
                        "Pairing sukses! Buka DSU Multi Loader untuk auto-connect."
                    }
                } else {
                    resultMsg = "Pairing gagal (kode salah / kadaluarsa). Coba lagi."
                }
            } catch (e: Throwable) {
                resultMsg = "Error pairing: ${e.message}"
            }
            postStatus(resultMsg, ok)
            if (ok) {
                stopDiscovery()
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
    }

    private fun postStatus(msg: String, success: Boolean) {
        val openApp = PendingIntent.getActivity(
            this, 3,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(if (success) android.R.drawable.checkbox_on_background else android.R.drawable.ic_dialog_alert)
            .setContentTitle(if (success) "Wireless ADB Aktif!" else "Status Pairing")
            .setContentText(msg)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notif)
        sendBroadcast(Intent(ACTION_PAIR_STATE_CHANGED).apply {
            setPackage(packageName)
            putExtra(EXTRA_MESSAGE, msg)
        })
    }

    override fun onDestroy() {
        stopDiscovery()
        scope.cancel()
        super.onDestroy()
    }
}
