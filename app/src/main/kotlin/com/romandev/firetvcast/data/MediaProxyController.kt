package com.romandev.firetvcast.data

import android.content.Context

/** Pequeña fachada sobre [MediaProxyServer] para poder sustituirla por un fake en los tests
 * (el resto de los colaboradores del ViewModel ya siguen este mismo patrón). */
interface MediaProxyController {
  fun buildProxyUrl(mediaUrl: String, referer: String): String
  fun stop()
}

class DefaultMediaProxyController(context: Context) : MediaProxyController {
  private val appContext = context.applicationContext

  override fun buildProxyUrl(mediaUrl: String, referer: String): String =
    MediaProxyServer.buildProxyUrl(appContext, mediaUrl, referer)

  override fun stop() {
    MediaProxyServer.stop(appContext)
  }
}
