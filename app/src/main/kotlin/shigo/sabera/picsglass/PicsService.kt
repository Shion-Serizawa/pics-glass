package shigo.sabera.picsglass

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.content.ContextCompat

/**
 * スマホをポケットに入れたままでも受信とグラスへの表示を続けるためのサービス。
 * 処理は Engine にあり、ここはプロセスを生かしておくだけ。
 */
class PicsService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "受信中の表示", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("PICS Glass")
            .setContentText("信号のBLEを受信してグラスに表示しています")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        try {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: RuntimeException) {
            // Bluetooth の権限がないと connectedDevice 型では始められない。画面を開いている間だけ動く
            android.util.Log.w("PicsService", "startForeground", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "scanning"

        fun start(context: Context) {
            runCatching { ContextCompat.startForegroundService(context, Intent(context, PicsService::class.java)) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, PicsService::class.java))
        }
    }
}
