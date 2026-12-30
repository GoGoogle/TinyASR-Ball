package com.tinyasr.ball

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * 前台服务（麦克风类型）：只在识别期间运行，保证后台录音不被系统杀掉。
 * 识别结果通过 AsrBus 发送给无障碍服务，由它写入输入框。
 */
class AsrService : Service() {

    private var engine: AsrEngine? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getStringExtra(EXTRA_PRIORITY).orEmpty()
        when (intent?.action) {
            ACTION_START -> startRecognition(Lang.fromCode(code))
            ACTION_STOP -> {
                val e = engine
                if (e != null) e.stop() else stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startRecognition(lang: Lang) {
        if (engine != null) return
        createChannel()
        // 必须尽快调用 startForeground，否则系统会判定超时
        ServiceCompat.startForeground(
            this,
            NOTIF_ID,
            buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )

        if (!Permissions.hasMic(this)) {
            AsrBus.post(AsrEvent.Error("需要麦克风权限"))
            MainActivity.requestPermission(this, MainActivity.REQ_MIC)
            shutdown()
            return
        }

        val e = AsrEngine(applicationContext, lang) { event ->
            AsrBus.post(event)
            if (event is AsrEvent.Finished) main.post { shutdown() }
        }
        engine = e
        e.start()
    }

    private fun shutdown() {
        engine = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        engine?.stop()
        engine = null
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AsrService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("正在本地语音识别…")
            .setOngoing(true)
            .addAction(0, "停止", stopIntent)
            .build()
    }

    companion object {
        const val ACTION_START = "com.tinyasr.ball.action.START"
        const val ACTION_STOP = "com.tinyasr.ball.action.STOP"
        const val EXTRA_PRIORITY = "priority"
        private const val CHANNEL_ID = "tinyasr_asr"
        private const val NOTIF_ID = 1001

        fun start(context: Context, priorityCode: String) {
            val intent = Intent(context, AsrService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_PRIORITY, priorityCode)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, AsrService::class.java).setAction(ACTION_STOP))
        }
    }
}
