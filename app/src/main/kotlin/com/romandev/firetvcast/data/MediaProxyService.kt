package com.romandev.firetvcast.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.romandev.firetvcast.R

/**
 * Mantiene viva en primer plano la app mientras el video pasa por [MediaProxyServer]. Sin esto,
 * se vio en vivo que MIUI congela la red de la app en segundo plano a los pocos segundos
 * (`SmartPower: ...background->idle`), y la tele no puede terminar de conectarse al proxy.
 */
class MediaProxyService : Service() {

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    startForeground(NOTIFICATION_ID, buildNotification())
    return START_STICKY
  }

  override fun onDestroy() {
    super.onDestroy()
    MediaProxyServer.stopHttpServer()
  }

  private fun buildNotification(): Notification {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val channel = NotificationChannel(
        CHANNEL_ID,
        "Envío a la tele",
        NotificationManager.IMPORTANCE_LOW,
      )
      getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setContentTitle("Fire TV Cast")
      .setContentText("Enviando video a la tele…")
      .setSmallIcon(R.drawable.ic_notification_cast)
      .setOngoing(true)
      .build()
  }

  companion object {
    private const val CHANNEL_ID = "media_proxy"
    private const val NOTIFICATION_ID = 1001

    fun start(context: Context) {
      ContextCompat.startForegroundService(context, Intent(context, MediaProxyService::class.java))
    }

    fun stop(context: Context) {
      context.stopService(Intent(context, MediaProxyService::class.java))
    }
  }
}
